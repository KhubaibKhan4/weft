package dev.weft.test

import dev.weft.core.*
import dev.weft.server.*
import sample.screens
import kotlin.test.*

class WeftTestTest {
    private val shop = screens().first { it.id == "shop" }
    private suspend fun failure(block: suspend () -> Unit): String =
        try { block(); null } catch (e: AssertionError) { e.message }.let { assertNotNull(it, "This should have failed") }

    @Test fun tapsAndTalksToTheServer() = weftTest(shop) {
        network.on("POST /like/{id}") { assertEquals("tea", it.params["id"]); HttpResponse(200, """{"ok":true}""") }
        tap("128 likes"); see("129 likes"); dontSee("128 likes")
        assertEquals(1, network.requestsTo("POST /like/{id}").size); assertEquals(0, network.requestsTo("GET /like/{id}").size)
    }
    /** The example in the README. */
    @Test fun likeWorksOffline() = weftTest(shop) {
        network.on("POST /like/{id}", """{"ok":true}""")
        goOffline()
        tap("128 likes")
        see("129 likes")
        goOnline()
        assertEquals(1, network.requestsTo("POST /like/{id}").size)
    }
    @Test fun failedRequestIsUndone() = weftTest(shop) {
        network.on("POST /fail", "", status = 500)
        tap("Like, then fail", index = 0); advance(60_000); see("128 likes")
    }
    @Test fun queuesWhileOffline() = weftTest(shop) {
        network.on("POST /orders", """{"ok":true}""")
        goOffline(); tap("Order for $14.50"); see("Saved. It will be sent when you are online."); assertEquals(0, network.requests.size)
        assertEquals(1, goOnline().sent); assertNotNull(network.requests.single().headers[OfflineQueue.IDEMPOTENCY_HEADER])
    }
    private val photo = PickedFile("cat.png", "image/png", ByteArray(20))
    private fun form(vararg props: Pair<String, Any?>) = document("a") {
        state("photo", null); state("log", "")
        content { form("f") {
            node("filePicker", "url" to "/photos", "bind" to "photo", "text" to "Add a photo", "accept" to "image/*", "maxBytes" to 1000, *props) { prop("rules", listOf(mapOf("rule" to "required", "message" to "Add one"))); on("change") { set("log", "changed {{value.id}}") }; on("error") { set("log", "failed: {{error.message}}") } }
            text("{{uploads.photo.status ?? 'none'}}|{{log}}"); button("Send") { onClick { validate("f") { toast("Sent {{photo.id}}") } } }
        } }
    }
    @Test fun picksAndUploads() = weftTest(form()) {
        network.on("POST /photos") { assertEquals("cat.png", it.file!!.name); HttpResponse(200, """{"id":7}""") }
        tap("Send"); see("Add one"); clearProblems(); pick("Add a photo", null); see("none|"); pick("Add a photo", photo); see("cat.png"); see("done|changed 7"); tap("Send"); see("Sent 7")
        tap("Remove file"); see("Add a photo"); assertNull(this["photo"]); see("none|changed ")
    }
    @Test fun aFailedUploadCanBeRetried() = weftTest(form()) {
        network.on("POST /photos", "", 500); pick("Add a photo", photo); see("Retry"); assertNull(this["photo"]); clearProblems()
        network.on("POST /photos", """{"id":8}"""); tap("Retry"); see("done|changed 8"); val keys = network.requests.map { it.headers[OfflineQueue.IDEMPOTENCY_HEADER] }; assertEquals(1, keys.toSet().size)
    }
    @Test fun refusesTheWrongFile() = weftTest(form()) {
        pick("Add a photo", PickedFile("a.pdf", "application/pdf", ByteArray(1))); see("This kind of file is not accepted"); tap("Remove file")
        pick("Add a photo", PickedFile("a.png", "image/png", ByteArray(1001))); see("The file is larger than 1 kB"); assertEquals(0, network.requests.size)
    }
    @Test fun aFileWaitsForTheNetwork() = weftTest(form("offline" to true)) {
        network.on("POST /photos") { assertEquals(20, it.file!!.size); HttpResponse(200, """{"id":9}""") }
        goOffline(); pick("Add a photo", photo); see("Will be sent when you are online"); assertEquals(true, this["photo.queued"]); assertEquals(1, goOnline().sent); see("done|changed 9"); assertEquals(9.0, this["photo.id"])
        goOffline(); tap("Remove file"); pick("Add a photo", photo); tap("Remove file"); assertEquals(0, goOnline().sent, "a removed file is not sent"); assertEquals(1, network.requests.size)
    }
    @Test fun withoutOfflineItFails() = weftTest(form()) { goOffline(); pick("Add a photo", photo); see("Retry"); see("error|failed: The test is offline") }
    @Test fun sensitiveFilesAreNotStored() = weftTest(document("a") { state("id", null, sensitive = true); content { node("filePicker", "url" to "/x", "bind" to "id", "offline" to true) } }) {
        goOffline(); pick("Choose a file", photo); see("Retry"); assertEquals(emptyList(), config.queue.pending()); clearProblems()
    }
    private val part = typedComponent<Motion>("motion", "Shows a motion.")
    private val registry = dev.weft.compose.RendererRegistry.Default.with(part) { m -> androidx.compose.material3.Text("${m.enter} for ${m.durationMs}") }
    private val pin = TypedComponent(Tracking.serializer(), "pin")
    @Test fun unusablePropsShowTheFallback() = weftTest(document("a") { content { node("pin", "event" to null) { fallback { text("No pin") } } } }, registry = registry.with(pin) { androidx.compose.material3.Text("never") }, strict = false) {
        see("No pin"); dontSee("never"); assertTrue("pin" in problems.single().message, problems.toString()); assertEquals("a", problems.single().screen)
    }
    @Test fun ownComponentsGetTypedProps() = weftTest(document("a") { state("ms", 40); content { column { node(part, Motion(enter = "scale"), part[Motion::durationMs] to "{{ms * 2}}"); node("motion", "durationMs" to "7"); button("Go") { onClick { set("ms", 50) } } } } }, registry = registry, catalog = Catalog.Default + part.spec) {
        see("scale for 80"); see("${Motion().enter} for 7"); tap("Go"); see("scale for 100")
    }
    @Test fun movesBetweenScreens() = weftTest(screens(), "home") {
        assertEquals("home", screen); tap("Shop"); assertEquals("shop", screen); see("Sencha tea")
        assertTrue(back()); assertEquals("home", screen); assertFalse(back())
        assertEquals("shop", assertIs<Effect.Navigate>(effects.single()).route)
    }
    @Test fun recordsRoutesOutsideTheTest() = weftTest(document("a") { content { button("Go") { onClick { navigate("native/settings") } } } }) {
        tap("Go"); assertEquals("a", screen); assertEquals("native/settings", assertIs<Effect.Navigate>(effects.single()).route)
    }
    @Test fun typesIntoFieldsByLabelOrId() = weftTest(document("a") { state("name", "x"); state("city", ""); content { column { textField("name", "Name"); textField("city", "City") { id = "city" }; text("{{name}} in {{city}}") } } }) {
        type("City", "Oslo"); fill("Name", "Ada"); see("Ada in Oslo"); fill("#city", "Bergen"); see("Ada in Bergen"); assertEquals("Bergen", this["city"])
    }
    @Test fun findsRowsFurtherDown() = weftTest(document("a") { state("rows", List(200) { it }); state("hit", ""); content { lazyColumn { button("Row {{item}}") { repeat("rows"); onClick { set("hit", "{{item}}") } } } } }) {
        dontSee("Row 150"); scrollTo("Row 150"); tap("Row 150"); assertEquals(150.0, this["hit"])
    }
    @Test fun clockMovesOnlyWhenTold() = weftTest(document("a") { state("n", 0); timer("tick", 1_000) { increment("n") }; content { text("n{{n}}") } }) {
        see("n0"); advance(3_100); see("n3"); assertTrue(config.clock() >= TEST_START_MS + 3_000)
    }
    @Test fun publishesAChange() = weftTest(shop) {
        publish(screens(sale = 20).first { it.id == "shop" }.copy(revision = 2)); see("20% off everything today")
    }

    // Failures have to say what went wrong.
    @Test fun explainsWhatIsOnTheScreen() = weftTest(document("a") { content { column { text("One"); text("Two"); text("Two"); button("Off") { prop("enabled", false) } } } }) {
        assertContains(failure { see("Three") }, "One | Two"); assertContains(failure { tap("Two") }, "2 nodes match")
        assertContains(failure { tap("Off") }, "disabled"); assertContains(failure { type("One", "x") }, "not a text field"); see("Two", 2)
    }
}
