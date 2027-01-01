package dev.weft.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
    private fun doc(json: String) = Document.decode("""{"id":"t","root":{"type":"column"},$json}""")
    private fun acts(json: String) = WeftJson.parseToJsonElement(json).decodeActions()

    private fun TestScope.session(d: Document, config: WeftConfig = WeftConfig(clock = { testScheduler.currentTime })) =
        WeftSession(d, config, backgroundScope).also { it.start(); runCurrent() }

    private class FakeTransport(var handler: suspend (HttpRequest) -> HttpResponse) : Transport {
        val sent = mutableListOf<HttpRequest>()
        override suspend fun send(request: HttpRequest): HttpResponse { sent += request; return handler(request) }
    }

    @Test fun stateComputedAndWatch() = runTest {
        val s = session(doc(""""state":{"qty":2,"price":5,"hits":0},"computed":{"total":"qty * price","label":"currency(total)"},
            "watch":[{"when":"total > 20","do":[{"do":"increment","args":{"path":"hits"}}]}]"""))
        assertEquals("$10.00", s.evaluate("label"))
        s["qty"] = 5; runCurrent(); assertEquals("$25.00", s.evaluate("label")); assertEquals(1.0, s["hits"])
        s["qty"] = 6; runCurrent(); assertEquals(1.0, s["hits"], "fires on the change to true, not on every change while true")
    }
    @Test fun computedCycleIsReported() = runTest {
        val s = session(doc(""""computed":{"a":"b","b":"a"}"""))
        assertFailsWith<ExpressionException> { s.evaluate("a") }
    }
    @Test fun runawayWatcherStops() = runTest {
        val problems = mutableListOf<Problem>()
        val s = session(doc(""""state":{"n":1},"watch":[{"when":"n","do":[{"do":"increment","args":{"path":"n"}}]}]"""), WeftConfig(clock = { 0 }, onProblem = { problems += it }))
        s["n"] = 2; runCurrent()
        assertTrue(problems.any { "loop" in it.message })
    }
    @Test fun controlFlowAndErrors() = runTest {
        val s = session(doc(""""state":{"log":[]}"""))
        s.run(acts("""[{"do":"forEach","args":{"items":[1,2,3],"do":[{"do":"append","if":"item != 2","args":{"path":"log","value":"{{item * 10}}"}}]}},
          {"do":"fail","args":{"message":"boom"},"catch":[{"do":"append","args":{"path":"log","value":"{{error.message}}"}}],"finally":[{"do":"append","args":{"path":"log","value":"end"}}]},
          {"do":"when","args":{"test":"size(log) > 3","do":[{"do":"set","args":{"path":"ok","value":true}}]}}]"""))
        assertEquals(listOf(10.0, 30.0, "boom", "end"), s["log"]); assertEquals(true, s["ok"])
    }
    @Test fun aScreenCanShowTheServersOwnMessages() = runTest {
        for ((body, expected) in listOf("""{"errors":{"email":"In use"}}""" to "In use", "plain text" to null)) {
            val s = WeftSession(doc(""""state":{}"""), WeftConfig(transport = { HttpResponse(422, body) }, baseUrl = "https://x.test"), backgroundScope)
            s.run(acts("""[{"do":"request","args":{"url":"/a","method":"POST"},"catch":[{"do":"set","args":{"path":"got","value":"{{error.body.errors.email}}"}},{"do":"set","args":{"path":"status","value":"{{error.status}}"}}]}]"""))
            assertEquals(expected, s["got"]); assertEquals(422.0, s["status"])
        }
    }
    @Test fun failureStopsTheChain() = runTest {
        val s = session(doc(""""state":{}"""))
        assertNull(s.run(acts("""[{"do":"fail"},{"do":"set","args":{"path":"x","value":1}}]"""))); assertNull(s["x"])
    }
    @Test fun undoGroupsOneGesture() = runTest {
        val s = session(doc(""""state":{"todos":["a"],"other":1},"undoable":["todos"]"""))
        s.run(acts("""[{"do":"append","args":{"path":"todos","value":"b"}},{"do":"append","args":{"path":"todos","value":"c"}}]"""))
        s["other"] = 2
        assertTrue(s.undo()); assertEquals(listOf("a"), s["todos"]); assertEquals(2.0, s["other"])
        assertTrue(s.redo()); assertEquals(listOf("a", "b", "c"), s["todos"]); assertFalse(s.redo())
    }
    @Test fun optimisticRollsBackOnlyItsOwnWrites() = runTest {
        val t = FakeTransport { delay(100); HttpResponse(500) }
        val s = session(doc(""""state":{"likes":10,"liked":false}"""), WeftConfig(transport = t, baseUrl = "https://api.test", clock = { testScheduler.currentTime }))
        val job = s.dispatch(acts("""[{"do":"optimistic","args":{"apply":[{"do":"increment","args":{"path":"likes"}},{"do":"set","args":{"path":"liked","value":true}}],
          "commit":[{"do":"request","args":{"url":"/like","method":"POST"}}]},"catch":[{"do":"toast","args":{"text":"Failed"}}]}]"""))
        runCurrent(); assertEquals(11.0, s["likes"]); assertEquals(true, s["liked"])
        s["likes"] = 15 // a live update arrives while the request is in flight
        job.join(); assertEquals(14.0, s["likes"]); assertEquals(false, s["liked"]); assertEquals("Failed", s.state.value.message?.text)
    }
    @Test fun aStuckUploadGivesUp() = runTest {
        var moves = 0
        val t = object : Transport {
            override suspend fun send(request: HttpRequest) = HttpResponse(200)
            override suspend fun upload(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit): HttpResponse { repeat(moves) { delay(50_000); onProgress((it + 1) / 10f) }; if (moves == 10) return HttpResponse(200, "7"); awaitCancellation() }
        }
        val s = session(doc(""""state":{"p":null}"""), WeftConfig(t, baseUrl = "https://a.test", clock = { testScheduler.currentTime })); val file = PickedFile("a", "b/c", byteArrayOf(1)); fun status() = s.state.value.uploads["p"]!!["status"]
        moves = 3; s.upload("p", file, UploadTarget("/f")); advanceTimeBy(209_000); runCurrent(); assertEquals("uploading", status()); assertEquals(0.3, s.evaluate("uploads.p.progress")); advanceTimeBy(2_000); runCurrent(); assertEquals("error", status()); assertNull(s["p"])
        moves = 10; s.retryUpload("p"); advanceTimeBy(501_000); runCurrent(); assertEquals("done", status(), "slow is fine while it moves"); assertEquals(7.0, s["p"])
        moves = 0; s.upload("p", file, UploadTarget("/f")); advanceTimeBy(590_000); runCurrent(); assertEquals("uploading", status()); advanceTimeBy(11_000); runCurrent(); assertEquals("error", status())
    }
    @Test fun aQueuedFileSurvivesARestart() = runTest {
        var online = false; val got = mutableListOf<PickedFile>(); val storage = MemoryStorage()
        val t = object : Transport {
            override suspend fun send(request: HttpRequest) = HttpResponse(200)
            override suspend fun upload(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit): HttpResponse { if (!online) throw OfflineException(); got += file; return HttpResponse(200, """{"id":1}""") }
        }
        val doc = doc(""""state":{"p":null},"persist":["p"]"""); val file = PickedFile("a.txt", "text/plain", byteArrayOf(1, -2, 3)); val target = UploadTarget("/f", offline = true)
        fun open() = WeftSession(doc, WeftConfig(t, storage, baseUrl = "https://a.test"), backgroundScope).also { it.start(); runCurrent() }
        open().upload("p", file, target); runCurrent(); val second = open(); assertEquals(true, second["p.queued"])
        online = true; assertEquals(1, second.config.queue.flush().sent); assertContentEquals(file.bytes, got.single().bytes); assertEquals("a.txt", got[0].name)
        online = false; second.upload("p", file, target); runCurrent(); val third = open(); assertEquals(true, third["p.queued"]); third.removeUpload("p"); runCurrent(); assertNull(third["p"]); assertEquals(emptyList(), third.config.queue.pending())
    }
    @Test fun offlineQueueReplaysInOrderWithIdempotency() = runTest {
        var online = false; val got = mutableListOf<String?>()
        val t = FakeTransport { if (!online) throw OfflineException(); got += it.body; HttpResponse(200) }
        val storage = MemoryStorage()
        val c = WeftConfig(transport = t, storage = storage, baseUrl = "https://api.test", clock = { 0 })
        val s = session(doc(""""state":{}"""), c)
        for (i in 1..3) s.run(acts("""[{"do":"request","args":{"url":"/a","method":"POST","body":{"i":$i},"offline":"queue"},"then":[{"do":"set","args":{"path":"q","value":"{{result.queued}}"}}]}]"""))
        assertEquals(true, s["q"]); assertEquals(3, c.queue.pending().size)
        val firstKey = t.sent[0].headers[OfflineQueue.IDEMPOTENCY_HEADER]
        online = true
        // A new process with the same storage picks up where the old one stopped.
        assertEquals(FlushResult(3, emptyList(), 0), OfflineQueue(storage, t, { 0 }).flush())
        assertEquals(listOf<String?>("""{"i":1}""", """{"i":2}""", """{"i":3}"""), got)
        assertEquals(firstKey, t.sent[3].headers[OfflineQueue.IDEMPOTENCY_HEADER]); assertNotNull(firstKey)
    }
    @Test fun queueDropsRejectedAndKeepsRetryable() = runTest {
        var status = 422
        val q = OfflineQueue(MemoryStorage(), { HttpResponse(status) }, { 0 })
        q.enqueue(HttpRequest("https://x/1", "POST")); assertEquals(1, q.flush().rejected.size)
        status = 503; q.enqueue(HttpRequest("https://x/2", "POST")); assertEquals(1, q.flush().remaining)
    }
    @Test fun retriesReuseTheIdempotencyKey() = runTest {
        var n = 0
        val t = FakeTransport { if (++n < 3) HttpResponse(503) else HttpResponse(200, """{"ok":true}""") }
        val s = session(doc(""""state":{}"""), WeftConfig(transport = t, baseUrl = "https://api.test"))
        s.run(acts("""[{"do":"request","args":{"url":"/a","method":"POST","retry":3,"into":"r"}}]"""))
        assertEquals(true, s["r.ok"]); assertEquals(1, t.sent.map { it.headers[OfflineQueue.IDEMPOTENCY_HEADER] }.distinct().size)
    }
    @Test fun machineTransitionsGuardsAndTimeouts() = runTest {
        val s = session(doc(""""state":{"ok":false,"log":[]},"machines":{"pay":{"initial":"idle","states":{
          "idle":{"on":{"SUBMIT":[{"target":"sending","if":"ok"},{"target":"blocked"}]},"exit":[{"do":"append","args":{"path":"log","value":"exit"}}]},
          "blocked":{"on":{"RETRY":[{"target":"idle"}]}},
          "sending":{"entry":[{"do":"append","args":{"path":"log","value":"enter"}}],"after":{"ms":1000,"target":"done"}},"done":{"entry":[{"do":"append","args":{"path":"log","value":"done"}}]}}}}"""))
        s.send("pay", "SUBMIT"); runCurrent(); assertEquals("blocked", s.evaluate("machine.pay"))
        s.send("pay", "SUBMIT"); runCurrent(); assertEquals("blocked", s.evaluate("machine.pay"), "events without a transition are ignored")
        s.send("pay", "RETRY"); s["ok"] = true; s.send("pay", "SUBMIT"); s.send("pay", "SUBMIT"); runCurrent(); assertEquals("sending", s.evaluate("machine.pay"))
        advanceTimeBy(1001); assertEquals("done", s.evaluate("machine.pay")); assertEquals(listOf("exit", "exit", "enter", "done"), s["log"])
    }
    @Test fun policyBlocksUntrustedHosts() {
        val p = Policy(allowedHosts = setOf("cdn.test", "*.ok.test")); val base = "https://api.test"
        assertEquals("https://api.test/x", p.resolveRequestUrl("/x", base)); p.resolveRequestUrl("https://cdn.test/a", base); p.resolveRequestUrl("https://a.ok.test/", base)
        listOf("https://evil.test/", "//evil.test/x", "http://cdn.test/", "https://cdn.test@evil.test/", "https://evil.test\\@cdn.test/", "https://cdn.test.evil.test/", "https://evilok.test/",
            "https://ok.test.evil/", "file:///etc/passwd", "javascript:alert(1)", "https://evil.test#cdn.test", "https://api.test:444/", " https://cdn.test/", "https://cdn.test\n.evil.test/").forEach {
            assertFailsWith<PolicyException>(it) { p.resolveRequestUrl(it, base) }
        }
    }
    @Test fun openUrlSchemesAndAllowedActions() = runTest {
        val effects = mutableListOf<Effect>()
        val s = session(doc(""""state":{}"""), WeftConfig(host = { effects += it; null }, policy = Policy(allowedActions = setOf("openUrl"))))
        s.run(acts("""[{"do":"openUrl","args":{"url":"https://a.test"}}]""")); s.run(acts("""[{"do":"openUrl","args":{"url":"javascript:alert(1)"}}]""")); s.run(acts("""[{"do":"copy","args":{"text":"x"}}]"""))
        assertEquals(listOf<Effect>(Effect.OpenUrl("https://a.test")), effects)
    }
    @Test fun sensitiveValuesNeverLeave() = runTest {
        val events = mutableListOf<AnalyticsEvent>(); val rec = Recorder(); val storage = MemoryStorage()
        val t = FakeTransport { throw OfflineException() }
        val s = session(doc(""""state":{"form":{"card":""}},"sensitive":["form.card"],"persist":["form"]"""), WeftConfig(transport = t, storage = storage, baseUrl = "https://api.test", analytics = { events += it }, recorder = rec))
        s.bind("form.card", "4242424242424242"); s["copy"] = "card 4242424242424242"
        s.run(acts("""[{"do":"track","args":{"event":"e","params":{"c":"{{copy}}"}}},{"do":"log","args":{"message":"{{copy}}"}},{"do":"request","args":{"url":"/p","method":"POST","body":{"c":"{{form.card}}"},"offline":"queue"}}]"""))
        runCurrent()
        assertEquals("card •••", events.single().params["c"]); assertTrue(rec.entries.value.none { "4242" in it.label })
        assertTrue(s.config.queue.pending().isEmpty()); assertNull(storage.read("weft.state.t.form"))
    }
    @Test fun persistsAcrossSessions() = runTest {
        val c = WeftConfig(storage = MemoryStorage()); val d = doc(""""state":{"a":{"b":1},"c":1},"persist":["a.b"]""")
        session(d, c).let { it["a.b"] = 7; it["c"] = 7 }; runCurrent()
        val again = session(d, c); assertEquals(7.0, again["a.b"]); assertEquals(1.0, again["c"])
    }
    @Test fun experimentsAreStableAndExposeOnce() = runTest {
        val e = Experiment(mapOf("a" to 50, "b" to 50)); val counts = (0 until 10_000).groupingBy { e.assign("cta", "u$it") }.eachCount()
        assertTrue(counts.getValue("a") in 4_800..5_200, "$counts"); assertEquals(e.assign("cta", "u1"), Experiment(mapOf("b" to 50, "a" to 50)).assign("cta", "u1"))
        assertEquals(0x248bfa47, murmur3("hello".encodeToByteArray()))
        val events = mutableListOf<AnalyticsEvent>()
        val s = session(doc(""""experiments":{"cta":{"variants":{"a":1,"b":1}},"unread":{"variants":{"a":1}}}"""), WeftConfig(experimentOverrides = mapOf("cta" to "b"), analytics = { events += it }))
        assertEquals(true, s.evaluate("exp.cta == 'b'")); s.evaluate("exp.cta"); runCurrent()
        assertEquals(listOf(mapOf<String, Any?>("experiment" to "cta", "variant" to "b")), events.map { it.params })
    }
    @Test fun translationsAndPlurals() = runTest {
        val s = session(doc(""""strings":{"en":{"hi":"Hi {name}","cart.one":"{count} item","cart.other":"{count} items"},"ru":{"cart.one":"{count} товар","cart.few":"{count} товара","cart.many":"{count} товаров"}}"""), WeftConfig(locale = "ru-RU"))
        assertEquals(listOf("1 товар", "3 товара", "11 товаров", "21 товар"), listOf(1, 3, 11, 21).map { s.evaluate("t('cart', {count: $it})") })
        assertEquals("Hi Ada", s.evaluate("t('hi', {name: 'Ada'})")); s.setEnv("locale", "en"); assertEquals("1 item", s.evaluate("t('cart', {count: 1})")); assertEquals("nope", s.evaluate("t('nope')"))
    }
    @Test fun validationIncludesRepeatsAndCrossField() = runTest {
        val s = session(Document.decode("""{"id":"t","state":{"f":{"email":"x","p":"abcdefgh","p2":"zzz"},"rows":[{"q":0},{"q":5}]},"root":{"type":"column","children":[
          {"type":"form","id":"f","children":[{"type":"textField","props":{"bind":"f.email","rules":[{"rule":"required"},{"rule":"email","message":"Bad email"}]}},
            {"type":"textField","props":{"bind":"f.p2","rules":[{"expr":"value == f.p","message":"No match"}]}},
            {"type":"quantity","repeat":{"items":"rows"},"props":{"bind":"rows[{{index}}].q","rules":[{"rule":"min","value":1,"message":"Min 1"}]}},
            {"type":"textField","if":"false","props":{"bind":"hidden","rules":[{"rule":"required"}]}}]},
          {"type":"textField","props":{"bind":"outside","rules":[{"rule":"required"}]}}]}}"""))
        assertFalse(s.validate("f")); assertEquals(mapOf("f.email" to "Bad email", "f.p2" to "No match", "rows.0.q" to "Min 1"), s.state.value.errors)
        s.bind("f.email", "a@b.co"); assertFalse("f.email" in s.state.value.errors)
        s["f.p2"] = "abcdefgh"; s["rows[0].q"] = 1; assertTrue(s.validate("f")); assertFalse(s.validate())
    }
    @Test fun portalWritesAreManualAndNeverAutoRetried() = runTest {
        for (verb in listOf("POST", "PUT", "PATCH", "DELETE")) {
            val transport = FakeTransport { HttpResponse(503, "unavailable") }
            val page = doc(""""sources":{"write":{"method":"$verb","url":"/cart","auto":false,
                "headers":{"X-Region":"west"},"body":{"item":"ink"}}}""")
            val s = session(page, WeftConfig(baseUrl = "https://api.test", transport = transport))
            assertTrue(transport.sent.isEmpty())
            s.loadNow("write")
            val request = transport.sent.single()
            assertEquals(verb, request.method)
            assertEquals("west", request.headers["X-Region"])
            assertEquals("""{"item":"ink"}""", request.body)
            assertNotNull(s.evaluate("source.write.error"))
            transport.handler = { HttpResponse(200, """{"result":{"status":"done"}}""") }
            s.loadNow("write")
            assertEquals("done", s["write.result.status"])
            assertTrue(s.check("source.write.loaded && !source.write.loading && source.write.error == null"))
        }
    }
    @Test fun portalListOnOpenAndReload() = runTest {
        val transport = FakeTransport { HttpResponse(200, """{"products":[{"name":"Canvas","value":"48"},{"name":"Ink","value":"12"}]}""") }
        val page = Document.decode("""{"schema":1,"id":"home","sources":{"dataBlock1":{"url":"/api/home","auto":true}},
            "root":{"type":"column","children":[{"type":"card","id":"dataBlock1","children":[
              {"type":"listItem","if":"source.dataBlock1.loaded","repeat":{"items":"dataBlock1.products","as":"entry"},
               "props":{"title":"{{entry.name}}","subtitle":"{{entry.value}}"}}
            ]}]}}""")
        val s = session(page, WeftConfig(baseUrl = "https://api.test", transport = transport))
        fun titles() = TreeResolver(s).resolve(page.root)!!.children.single().children.map { it.text("title") }
        assertEquals("https://api.test/api/home", transport.sent.single().url)
        assertEquals(listOf("Canvas", "Ink"), titles())
        transport.handler = { HttpResponse(200, """{"products":[{"name":"Olive","value":"18"}]}""") }
        s.run(acts("""[{"do":"load","args":{"source":"dataBlock1"}}]"""))
        runCurrent()
        assertEquals(listOf("Olive"), titles())
    }
    @Test fun sourcesTimersDebounce() = runTest {
        val t = FakeTransport { HttpResponse(200, """[{"id":1}]""") }
        val s = session(doc(""""state":{"n":0,"d":0,"q":"tea"},"sources":{"items":{"url":"/items?q={{q}}"}},"timers":{"tick":{"everyMs":1000,"times":3,"do":[{"do":"set","args":{"path":"n","value":"{{tick}}"}}]}}"""), WeftConfig(transport = t, baseUrl = "https://api.test"))
        assertEquals("https://api.test/items?q=tea", t.sent.single().url); assertEquals(1.0, s["items[0].id"]); assertEquals(true, s.evaluate("source.items.loaded"))
        repeat(5) { s.run(acts("""[{"do":"debounce","args":{"ms":100,"do":[{"do":"increment","args":{"path":"d"}}]}}]""")) }
        advanceTimeBy(10_000); assertEquals(3.0, s["n"]); assertEquals(1.0, s["d"])
    }
    @Test fun timeTravel() = runTest {
        val rec = Recorder(); val s = session(doc(""""state":{"n":0}"""), WeftConfig(recorder = rec))
        s["n"] = 1; s["n"] = 2; s.restore(rec.entries.value.first { it.label == "n = 1" }.state); assertEquals(1.0, s["n"])
    }
    @Test fun livePatchKeepsUserInput() = runTest {
        val a = doc(""""revision":1,"state":{"typed":""}"""); val b = a.copy(revision = 2, root = Node("column", children = listOf(Node("text"))), state = WeftJson.parseToJsonElement("""{"typed":"","new":1}""") as kotlinx.serialization.json.JsonObject)
        val s = session(a); s["typed"] = "hello"; s.apply(Diff.between(a, b))
        assertEquals("hello", s["typed"]); assertEquals(1.0, s["new"]); assertEquals(1, s.document.value.root.children.size)
        assertFailsWith<PatchException> { s.apply(Diff.between(a, b)) }
        s.apply(Patch(revision = 3, ops = listOf(PatchOp.State("typed", "server".toJson())))); assertEquals("server", s["typed"])
    }
    @Test fun templatesSlotsAndUniqueKeys() = runTest {
        val s = session(Document.decode("""{"id":"t","state":{"l":[{"id":"x"},{"id":"x"}]},"templates":{"box":{"type":"card","children":[{"type":"text","props":{"text":"{{title}}"}},{"type":"slot"}]},"loop":{"type":"use","props":{"template":"loop"}}},
          "root":{"type":"column","children":[{"type":"use","repeat":{"items":"l","key":"item.id"},"props":{"template":"box","with":{"title":"T{{index}}"}},"children":[{"type":"text","props":{"text":"{{item.id}}"}}]}]}}"""))
        val r = TreeResolver(s).resolve(s.document.value.root)!!
        assertEquals(listOf("T0", "T1"), r.children.map { it.children[0].text("text") }); assertEquals("x", r.children[0].children[1].text("text")); assertEquals(2, r.children.map { it.key }.toSet().size)
        assertFailsWith<LimitException> { TreeResolver(s).resolve(Node("use", props = WeftJson.parseToJsonElement("""{"template":"loop"}""") as kotlinx.serialization.json.JsonObject)) }
    }
    @Test fun refreshUpdatesWhatTheUserDidNotTouch() = runTest {
        fun doc(rev: Int, state: String) = Document.decode("""{"id":"a","revision":$rev,"state":$state,"root":{"type":"text"}}""")
        val s = WeftSession(doc(1, """{"n":1,"typed":"","cart":{"a":0,"b":0},"list":[1,2]}"""), WeftConfig(), backgroundScope); s.start(); runCurrent()
        s["typed"] = "mine"; s["cart.a"] = 3.0
        s.replace(doc(2, """{"n":2,"typed":"theirs","cart":{"a":1,"b":7,"c":9},"list":[3],"extra":true}"""))
        assertEquals(2.0, s["n"]); assertEquals("mine", s["typed"]); assertEquals(mapOf("a" to 3.0, "b" to 7.0, "c" to 9.0), s["cart"]); assertEquals(listOf(3.0), s["list"]); assertEquals(true, s["extra"])
    }
    @Test fun routerFollowsLiveUpdates() = runTest {
        fun doc(rev: Int) = """{"id":"a","revision":$rev,"state":{"n":$rev},"root":{"type":"text"}}"""
        var served = 1; val asked = mutableListOf<Long>(); val problems = mutableListOf<String>(); val feed = MutableSharedFlow<Patch>()
        val router = Router(DocumentRepository({ _, _ -> doc(served) }, MemoryStorage(), capabilities = Capabilities()), "a", backgroundScope, WeftConfig(onProblem = { problems += it.message }),
            live = { _, _, revision -> flow { asked += revision(); emitAll(feed) } }); runCurrent()
        fun session() = (router.stack.value.last().status.value as ScreenStatus.Ready).session
        fun rev() = session().document.value.revision
        feed.emit(Patch(1, 2, emptyList(), "a")); runCurrent(); assertEquals(2, rev())
        feed.emit(Patch(1, 2, emptyList(), "a")); runCurrent(); assertEquals(2, rev(), "a repeat is ignored"); assertEquals(emptyList(), problems)
        served = 7; feed.emit(Patch(5, 6, emptyList(), "a")); runCurrent(); assertEquals(7, rev(), "a gap reloads the screen")
        advanceTimeBy(1_100); runCurrent(); assertEquals(listOf(1L, 7L), asked, "and reconnects from there")
        feed.emit(Patch(7, 8, listOf(PatchOp.Replace("", Node("hologram"))), "a")); runCurrent(); assertEquals(7, rev(), "unsupported parts are refused"); assertTrue("hologram" in problems.last())
        router.open("b"); runCurrent(); assertEquals(0, feed.subscriptionCount.value - (if (router.stack.value.last().route == "b") 1 else 0), "only the top screen listens"); router.back(); runCurrent(); assertEquals(7L, asked.last(), "catches up on return")
    }
    @Test fun aLiveChangeIsStillThereWithoutANetwork() = runTest {
        val storage = MemoryStorage(); var online = true
        val loader = DocumentLoader { _, _ -> if (online) """{"id":"a","revision":1,"root":{"type":"text","props":{"text":"old"}}}""" else throw OfflineException() }
        fun start(live: LiveSource?) = Router(DocumentRepository(loader, storage), "a", backgroundScope, WeftConfig(), live = live)
        start { _, _, _ -> flowOf(Patch(1, 2, listOf(PatchOp.Replace("", Node("divider"))), "a")) }; runCurrent()
        online = false; val again = start(null); runCurrent()
        val shown = again.stack.value.last().status.value as ScreenStatus.Ready
        assertEquals(Origin.Cache, shown.origin); assertEquals(2, shown.session.document.value.revision); assertEquals("divider", shown.session.document.value.root.type)
    }
    @Test fun everyProblemOfAnOpenScreenNamesItsRevision() = runTest {
        val problems = mutableListOf<Problem>(); val sent = mutableListOf<ProblemReport>(); var reply: () -> String = { throw OfflineException() }; val feed = MutableSharedFlow<Patch>()
        val transport = object : Transport { override suspend fun send(request: HttpRequest) = HttpResponse(204, "").also { sent += ProblemReport.decode(request.body!!) } }
        val reporter = ProblemReporter(transport, "https://a.b/problems", backgroundScope)
        val router = Router(DocumentRepository({ _, _ -> reply() }, MemoryStorage(), capabilities = Capabilities()), "route", backgroundScope, WeftConfig(onProblem = { problems += it; reporter.report(it) }), live = { _, _, _ -> feed }); runCurrent()
        problems.single().let { assertEquals("route", it.screen); assertEquals(0, it.revision); assertTrue(it.loading) }
        reply = { """{"id":"shop","revision":4,"root":{"type":"text"}}""" }; router.reload(); runCurrent(); problems.clear()
        (router.stack.value.last().status.value as ScreenStatus.Ready).session.report("odd", "n1"); runCurrent()
        problems.last().let { assertEquals("shop", it.screen); assertEquals(4, it.revision); assertFalse(it.loading) }; assertEquals(4, sent.last().revision)
        feed.emit(Patch(4, 5, listOf(PatchOp.Replace("", Node("hologram"))), "shop")); runCurrent()
        problems.last().let { assertTrue("Live update" in it.message); assertEquals("shop", it.screen); assertEquals(4, it.revision); assertTrue(it.loading) }; assertEquals(0, sent.last().revision, "a failed update is not the open screen's fault")
        reply = { "nonsense" }; router.reload(); runCurrent()
        problems.last().let { assertTrue("Could not refresh" in it.message, it.message); assertEquals("shop", it.screen); assertEquals(4, it.revision); assertTrue(it.loading) }
    }
    @Test fun theHookFollowsWhatIsShown() {
        val seen = mutableListOf<String?>(); val config = WeftConfig(onScreen = { seen += it?.let { s -> "${s.id}@${s.revision}" } }); val same = config.withHost(HostBridge.None); val a = Any(); val b = Any()
        config.shows(a, ShownScreen("home", 1)); config.shows(a, ShownScreen("home", 1)); config.shows(a, ShownScreen("home", 2)); same.shows(b, ShownScreen("shop", 1)); config.shows(a, null); config.shows(a, null); same.shows(b, null)
        assertEquals(listOf("home@1", "home@2", "shop@1", null), seen)
    }
    @Test fun repositoryServesStaleThenFreshAndSurvivesBadPayloads() = runTest {
        var reply: () -> String = { """{"id":"home","revision":1,"root":{"type":"text"}}""" }
        val repo = DocumentRepository({ _, _ -> reply() }, MemoryStorage(), capabilities = Capabilities(actions = setOf("set")))
        suspend fun load() = buildList { repo.load("home").collect { add(it.origin to it.document.revision) } }
        assertEquals(listOf(Origin.Network to 1L), load())
        reply = { """{"id":"home","revision":2,"root":{"type":"text"}}""" }; assertEquals(listOf(Origin.Cache to 1L, Origin.Network to 2L), load())
        reply = { "<html>captive portal</html>" }; assertEquals(listOf(Origin.Cache to 2L), load())
        reply = { """{"id":"home","revision":3,"root":{"type":"hologram"}}""" }; assertEquals(listOf(Origin.Cache to 2L), load())
        reply = { throw OfflineException() }; assertEquals(listOf(Origin.Cache to 2L), load())
    }
    @Test fun routerStackAndNativeRoutes() = runTest {
        val seen = mutableListOf<Effect>()
        val repo = DocumentRepository({ r, _ -> """{"id":"$r","root":{"type":"text"}}""" })
        val router = Router(repo, "a", backgroundScope, WeftConfig(host = { seen += it; null }), native = { it.route == "native" }); runCurrent()
        (router.stack.value.last().status.value as ScreenStatus.Ready).session.run(acts("""[{"do":"navigate","args":{"route":"b","params":{"id":5}}},{"do":"navigate","args":{"route":"native"}}]""")); runCurrent()
        assertEquals(listOf("a", "b"), router.stack.value.map { it.route }); assertEquals("native", (seen.single() as Effect.Navigate).route)
        assertEquals(5.0, (router.stack.value.last().status.value as ScreenStatus.Ready).session.evaluate("env.params.id")); assertTrue(router.back()); assertFalse(router.back())
    }
}
