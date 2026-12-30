package dev.weft.core

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceTest {
    private fun doc(json: String) = Document.decode("""{"id":"t","root":{"type":"column"},$json}""")
    private fun acts(json: String) = WeftJson.parseToJsonElement(json).decodeActions()
    private fun TestScope.session(d: Document, config: WeftConfig) = WeftSession(d, config, backgroundScope).also { it.start(); runCurrent() }
    private class Net(var answer: suspend (HttpRequest) -> HttpResponse) : Transport { val sent = mutableListOf<String>(); override suspend fun send(request: HttpRequest): HttpResponse { sent += request.url; return answer(request) } }

    @Test fun pagesFollowEachOther() = runTest {
        val pages = mapOf("" to """{"items":[{"id":1},{"id":2}],"next":"b"}""", "b" to """{"items":[{"id":2},{"id":3}],"next":null}""")
        val net = Net { delay(10); HttpResponse(200, pages.getValue(it.url.substringAfter("from="))) }; val s = session(doc(""""state":{}"""), WeftConfig(net, baseUrl = "https://x.test", clock = { testScheduler.currentTime }))
        val load = """[{"do":"loadPage","args":{"url":"https://x.test/list?from={{next ?? ''}}","into":"feed"}}]"""
        // A list can reach its end several times before the page is there.
        s.dispatch(acts(load)); s.dispatch(acts(load)); runCurrent(); assertEquals(true, s["feed.loading"]); assertEquals(1, net.sent.size)
        advanceTimeBy(50); assertEquals(false, s["feed.loading"]); assertEquals(false, s["feed.end"]); assertEquals(2, (s["feed.items"] as List<*>).size)
        s.dispatch(acts(load)); advanceTimeBy(50); assertEquals(listOf(1.0, 2.0, 3.0), (s["feed.items"] as List<*>).map { (it as Map<*, *>)["id"] }, "nothing twice"); assertEquals(true, s["feed.end"])
        s.dispatch(acts(load)); advanceTimeBy(50); assertEquals(2, net.sent.size, "the end is the end")
        s.dispatch(acts(load.replace("\"into\"", "\"reset\":true,\"into\""))); runCurrent(); assertEquals(3, (s["feed.items"] as List<*>).size, "old items stay while it refreshes"); assertEquals(true, s["feed.refreshing"])
        advanceTimeBy(50); assertEquals(2, (s["feed.items"] as List<*>).size); assertEquals(false, s["feed.end"])
    }
    @Test fun aPageThatFailsCanBeTriedAgain() = runTest {
        var ok = false; val net = Net { if (ok) HttpResponse(200, "[1,2]") else HttpResponse(400, "") }; val s = session(doc(""""state":{}"""), WeftConfig(net, baseUrl = "https://x.test", clock = { testScheduler.currentTime }))
        val load = acts("""[{"do":"loadPage","args":{"url":"https://x.test/{{page}}","into":"feed","size":2},"catch":[]}]"""); s.dispatch(load); advanceTimeBy(5_000)
        assertNotNull(s["feed.error"]); assertEquals(false, s["feed.loading"]); ok = true; s.dispatch(load); advanceTimeBy(5_000); assertNull(s["feed.error"]); assertEquals(false, s["feed.end"]); assertEquals("https://x.test/1", net.sent.last())
        s.dispatch(load); advanceTimeBy(5_000); assertEquals("https://x.test/2", net.sent.last()); assertEquals(4, (s["feed.items"] as List<*>).size, "plain values have no id and may repeat")
    }
    @Test fun sourcesShowTheLastAnswerFirst() = runTest {
        val storage = MemoryStorage(); var online = true; var n = 1; val net = Net { if (!online) throw OfflineException(); HttpResponse(200, """{"n":${n++}}""") }
        fun open(user: String = "a") = session(doc(""""sources":{"home":{"url":"https://x.test/","cacheMs":1000}}"""), WeftConfig(net, storage, baseUrl = "https://x.test", userId = user, clock = { testScheduler.currentTime })).also { runCurrent() }
        assertEquals(1.0, open()["home.n"]); assertEquals(1.0, open()["home.n"]); assertEquals(1, net.sent.size, "young enough")
        assertEquals(2.0, open("b")["home.n"], "another person asks for their own"); open(); assertEquals(3, net.sent.size)
        advanceTimeBy(2_000); online = false; val s = open(); assertEquals(3.0, s["home.n"], "shown without a network"); advanceTimeBy(60_000); assertEquals(3.0, s["home.n"]); assertNotNull(s.state.value.sources.getValue("home")["error"])
        s.dispatch(acts("""[{"do":"clearCache"}]""")); runCurrent(); assertNull(open()["home"])
    }
    @Test fun secureStateGoesOnlyToTheVault() = runTest {
        val plain = MemoryStorage(); val vault = MemoryStorage(); val d = doc(""""state":{"token":""},"secure":["token"],"persist":["token"]"""); fun config() = WeftConfig(storage = plain, device = DeviceServices(secureStorage = vault), clock = { testScheduler.currentTime })
        val s = session(d, config()); s["token"] = "abc123"; runCurrent(); assertNull(plain.read("weft.state.t.token")); assertEquals("\"abc123\"", vault.read("weft.state.t.token")); assertEquals("x •••", s.redact("x abc123"))
        val again = session(d, config()); assertEquals("abc123", again["token"]); again["token"] = ""; runCurrent(); assertNull(vault.read("weft.state.t.token"))
        val problems = mutableListOf<Problem>(); session(d, WeftConfig(onProblem = { problems += it }, clock = { testScheduler.currentTime })); assertTrue(problems.any { "secureStorage" in it.message })
        val broken = object : Storage { override suspend fun read(key: String): String? = throw IllegalStateException("no key"); override suspend fun write(key: String, value: String?) = throw IllegalStateException("no key") }
        val b = session(d, WeftConfig(device = DeviceServices(secureStorage = broken), clock = { testScheduler.currentTime })); b["token"] = "zzz999"; runCurrent(); assertEquals("zzz999", b["token"], "the screen goes on")
    }
    @Test fun buyingTellsHowItWent() = runTest {
        val opened = mutableListOf<String>(); val shop = PaymentLinks(listOf(PaymentLink(Product("plus", "Plus", "€5"), "https://pay.test/plus")), prepare = { "$it?who=7" }, owned = { listOf(Purchase("old", Purchase.Status.Bought), Purchase("late", Purchase.Status.Pending)) }) { opened += it }
        val s = session(doc(""""state":{}"""), WeftConfig(device = DeviceServices(purchases = shop), clock = { testScheduler.currentTime }))
        s.dispatch(acts("""[{"do":"loadProducts","args":{"products":["plus","none"],"into":"shelf"}},{"do":"purchase","args":{"product":"plus","into":"order"},"then":[{"do":"set","args":{"path":"said","value":"{{result.status}}"}}]},{"do":"restorePurchases","args":{"into":"mine"}}]""")); runCurrent()
        assertEquals("€5", s["shelf[0].price"]); assertEquals("pending", s["said"]); assertEquals(listOf("https://pay.test/plus?who=7"), opened); assertEquals(listOf<Any?>("old"), s["mine"], "not paid yet is not owned"); assertNull(s["order.token"])
        val none = session(doc(""""state":{}"""), WeftConfig(clock = { testScheduler.currentTime })); none.dispatch(acts("""[{"do":"purchase","args":{"product":"plus"},"catch":[{"do":"set","args":{"path":"e","value":"{{error.message}}"}}]}]""")); runCurrent(); assertTrue("purchases" in none["e"].toString())
        assertFailsWith<IllegalArgumentException> { PaymentLinks(listOf(PaymentLink(Product("a", "A", ""), "http://pay.test"))) { } }
    }
    @Test fun remindersComeWhileTheAppIsOpen() = runTest {
        val shown = mutableListOf<Pair<String, Long>>(); val clock = { testScheduler.currentTime }; val timer = OpenAppScheduler(backgroundScope, clock) { shown += it.id to clock(); if (it.id == "bad") error("x") }
        val s = session(doc(""""state":{}"""), WeftConfig(device = DeviceServices(scheduler = timer), clock = clock))
        s.dispatch(acts("""[{"do":"schedule","args":{"id":"tea","inMs":5000,"title":"Tea is ready"}},{"do":"schedule","args":{"id":"tea","inMs":9000,"title":"Tea is ready"}},{"do":"schedule","args":{"id":"sync","inMs":1000,"everyMs":100000,"work":"sync"}},{"do":"schedule","args":{"id":"gone","inMs":2000,"title":"x"}},{"do":"cancelSchedule","args":{"id":"gone"}}]"""))
        advanceTimeBy(210_000); assertEquals(listOf("sync" to 1_000L, "tea" to 9_000L, "sync" to 101_000L, "sync" to 201_000L), shown)
        val said = mutableListOf<Any?>(); for (bad in listOf(""""id":"a","inMs":5""", """"id":"a","title":"x"""", """"id":"a","title":"x","at":1""")) { s.dispatch(acts("""[{"do":"schedule","args":{$bad},"catch":[{"do":"set","args":{"path":"e","value":"{{error.message}}"}}]}]""")); runCurrent(); said += s["e"] }; assertEquals(3, said.filterNotNull().distinct().size, "$said")
    }
    @Test fun platformsCanLookDifferent() = runTest {
        fun look(platform: String, width: String): String { val s = WeftSession(Document.decode("""{"id":"t","root":{"type":"text","props":{"text":"a"},"adaptive":{"medium":{"props":{"text":"b"}},"ios":{"props":{"text":"c"}}}}}"""), WeftConfig(env = mapOf("platform" to platform), clock = { 0 }), backgroundScope); s.setEnv("width", width); return TreeResolver(s).resolve(s.document.value.root)!!.props["text"].toString() }
        assertEquals(listOf("a", "b", "c", "c"), listOf(look("web", "compact"), look("web", "expanded"), look("ios", "compact"), look("ios", "medium")))
    }
}
