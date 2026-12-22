package dev.weft.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class PlatformTest {
    private fun matches(p: String, t: String) = SafePattern(p).containsMatchIn(t)

    @Test fun patterns() {
        assertTrue(matches("^[A-Z]{2}\\d{3,4}$", "AB1234")); assertFalse(matches("^[A-Z]{2}\\d{3,4}$", "AB12")); assertFalse(matches("^[A-Z]{2}\\d{3,4}$", "AB12345"))
        assertTrue(matches("^(cat|dog)s?$", "dogs")); assertTrue(matches("b+", "aabbcc")); assertFalse(matches("^b+$", "aabb")); assertTrue(matches("^$", "")); assertTrue(matches("^a.c$", "a-c"))
        assertTrue(matches("\\bfoo\\b", "a foo b")); assertFalse(matches("\\bfoo\\b", "food")); assertTrue(matches("^[^0-9]+$", "abc")); assertTrue(matches("^[\\w.+-]+@\\w+\\.\\w{2,}$", "a.b+c@site.com"))
        assertTrue(matches("^(?:ab){2}$", "abab")); assertTrue(matches("^\\u0041$", "A")); assertTrue(matches("^(a*)*$", "aaa")); assertTrue(matches("^[]a]$", "]")); assertTrue(matches("^a{0}b$", "b"))
        listOf("(", ")", "[a", "a{2", "a{3,1}", "*a", "a**", "(?=a)", "(a)\\1", "a{99999}", "((a{100}){100}){100}", "\\", "[b-a]", "(".repeat(60)).forEach { p -> assertFailsWith<WeftException>(p) { SafePattern(p) } }
    }
    @Test fun evilPatternsFinish() {
        val started = kotlin.time.TimeSource.Monotonic.markNow()
        listOf("^(a+)+$", "^(a|a)*$", "^(a|aa)+$", "(.*a){12}$").forEach { assertFalse(matches(it, "a".repeat(2_000) + "!")) }
        assertTrue(started.elapsedNow().inWholeSeconds < 8)
    }
    @Test fun deepLinks() {
        val links = DeepLinks(mapOf("https://shop.example/item/{id}" to "item", "shop://cart" to "cart", "https://shop.example" to "home"))
        assertEquals("item" to mapOf<String, Any?>("id" to "a b", "ref" to "mail"), links.match("https://shop.example/item/a%20b?ref=mail&id=evil#x"))
        assertEquals("cart", links.match("shop://cart/")?.first); assertEquals("home", links.match("https://SHOP.example/")?.first)
        assertNull(links.match("https://evil.example/item/1")); assertNull(links.match("https://shop.example/item/1/2")); assertNull(links.match("nonsense")); assertNull(links.match("http://shop.example/item/1"))
    }
    @Test fun queueFlushesOnReconnectAndBacksOff() = runTest {
        var up = false; var tries = 0
        val transport = object : Transport { override suspend fun send(request: HttpRequest): HttpResponse { tries++; return HttpResponse(if (up) 200 else 503) } }
        val storage = MemoryStorage(); val queue = OfflineQueue(storage, transport, { 0 }, 1_000)
        queue.enqueue(HttpRequest("https://x.test/a", "POST")); val online = MutableStateFlow(false); val results = mutableListOf<FlushResult>()
        val job = queue.autoFlush(backgroundScope, object : Connectivity { override val online = online }, retryMs = 1_000) { results += it }
        advanceTimeBy(60_000); assertEquals(0, tries, "nothing is sent while offline")
        online.value = true; runCurrent(); assertEquals(1, tries); advanceTimeBy(7_500); assertTrue(tries in 2..3, "backs off, tried $tries times")
        up = true; advanceTimeBy(60_000); assertEquals(1, results.sumOf { it.sent }); assertTrue(queue.pending().isEmpty()); job.cancel()
    }
    @Test fun pollingReportsChangesOnly() = runTest {
        var up = true; val c = PollingConnectivity(1_000) { up }; val seen = mutableListOf<Boolean>()
        backgroundScope.launch { c.online.toList(seen) }; advanceTimeBy(3_500); up = false; advanceTimeBy(2_000); assertEquals(listOf(true, false), seen)
    }

    @Test fun qrCodes() {
        fun hash(q: QrCode): Int { val s = StringBuilder(); for (y in 0 until q.size) for (x in 0 until q.size) s.append(if (q[x, y]) '1' else '0'); return murmur3(s.toString().encodeToByteArray()) }
        // Hashes of output that a real scanner has read back correctly for every version from 1 to 40.
        assertEquals(listOf(25 to -1304410118, 21 to 278575850, 41 to 527517903), listOf("https://weft.dev", "abc", "x".repeat(100)).map { QrCode.of(it)!!.let { q -> q.size to hash(q) } })
        assertEquals(177, QrCode.of("a".repeat(2_331))!!.size); assertNull(QrCode.of("a".repeat(2_332)))
    }

    private fun e(source: String, vararg v: Pair<String, Any?>) = MapScope(v.toMap() + ("env" to mapOf("locale" to "en"))).eval(source)
    @Test fun newFunctions() {
        assertEquals(true, e("matches('AB12', '^[A-Z]+[0-9]+\$')")); assertEquals("hello-world-2", e("slug(' Hello, World 2 ')")); assertEquals("a%20b%26%C3%A9", e("urlEncode('a b&é')"))
        assertEquals("1 item", e("plural(1, {one: '# item', other: '# items'})")); assertEquals("none", e("plural(0, {zero: 'none', other: '#'})")); assertEquals("3 items", e("plural(3, {one: '# item', other: '# items'})"))
        assertEquals(2.5, e("median([1, 4, 2, 3])")); assertEquals(listOf(2.0, 3.0), e("slice([1, 2, 3, 4], 1, 3)")); assertEquals(listOf(1.0, 2.0), e("without([1, 2, 3], 3)"))
        assertEquals("5 minutes ago", e("relativeTime(0, 300000)")); assertEquals("in 2 days", e("relativeTime('2026-05-03', '2026-05-01')")); assertEquals("just now", e("relativeTime(0, 100)"))
        assertEquals(3.0, e("daysBetween('2026-02-27', '2026-03-02')")); assertEquals("1 Mar 2026", e("formatDate(addDays('2026-02-28', 1), 'd MMM yyyy')"))
        assertEquals("Friday, 1 May 2026 at 9:05 PM", e("formatDate('2026-05-01T21:05:00Z', \"EEEE, d MMMM yyyy 'at' h:mm a\")"))
        assertEquals(343.0, kotlin.math.floor(e("distance(51.5074, -0.1278, 48.8566, 2.3522)") as Double)); assertEquals("1234.5", e("formatNumber(1234.5, null, false)")); assertEquals("$1,235", e("currency(1234.6, 'USD', 0)"))
    }

    private fun doc(json: String) = Document.decode("""{"id":"t","root":{"type":"column"},$json}""")
    private fun acts(json: String) = WeftJson.parseToJsonElement(json).decodeActions()
    @Test fun confirmRunsOneBranch() = runTest {
        val s = WeftSession(doc(""""state":{}"""), WeftConfig(clock = { 0 }), backgroundScope).also { it.start() }; runCurrent()
        val ask = acts("""[{"do":"confirm","args":{"title":"Delete {{'{{'}}x?","do":[{"do":"set","args":{"path":"r","value":"yes"}}],"else":[{"do":"set","args":{"path":"r","value":"no"}}]}}]""")
        s.dispatch(ask); runCurrent(); assertEquals("dialog", s.state.value.overlay?.kind); s.dispatch(listOf(Action("answer", mapOf("value" to true).toJson() as kotlinx.serialization.json.JsonObject))); runCurrent()
        assertEquals("yes", s["r"]); assertNull(s.state.value.overlay)
        s.dispatch(ask); runCurrent(); s.show(null); runCurrent(); assertEquals("no", s["r"])
    }
    @Test fun retryStopsAfterSuccessAndServerErrorsShow() = runTest {
        val s = WeftSession(doc(""""state":{"n":0}"""), WeftConfig(clock = { 0 }), backgroundScope).also { it.start() }; runCurrent()
        s.run(acts("""[{"do":"retry","args":{"times":5,"delayMs":10,"do":[{"do":"increment","args":{"path":"n"}},{"do":"when","args":{"test":"n < 3","do":[{"do":"fail"}]}}]}},{"do":"set","args":{"path":"done","value":true}}]"""))
        assertEquals(3.0, s["n"]); assertEquals(true, s["done"])
        s.run(acts("""[{"do":"setErrors","args":{"errors":{"/user/email":"Taken"}}}]""")); assertEquals("Taken", s.state.value.errors["user.email"]); s.clearErrors(); assertTrue(s.state.value.errors.isEmpty())
    }
    @Test fun themeAndLocaleAreSharedAndRemembered() = runTest {
        val storage = MemoryStorage(); val config = WeftConfig(clock = { 0 }, storage = storage)
        val s = WeftSession(doc(""""strings":{"en":{"hi":"Hello"},"ur":{"hi":"Salam"}}"""), config, backgroundScope).also { it.start() }; runCurrent()
        assertEquals("Hello", s.evaluate("t('hi')")); s.run(acts("""[{"do":"setLocale","args":{"locale":"ur"}},{"do":"setTheme","args":{"mode":"dark"}}]""")); runCurrent(); assertEquals("Salam", s.evaluate("t('hi')"))
        val later = WeftConfig(clock = { 0 }, storage = storage); WeftSession(doc(""""state":{}"""), later, backgroundScope).start(); runCurrent(); assertEquals("dark", later.theme.value); assertEquals("ur", later.currentLocale.value)
    }
}
