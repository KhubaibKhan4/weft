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
