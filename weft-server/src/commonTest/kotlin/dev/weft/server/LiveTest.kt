package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class LiveTest {
    private fun shop(likes: List<Int>, title: String = "Shop") = document("shop") { state("items", likes.map { mapOf("n" to it, "a.b" to it) }); state("query", ""); content { text(title) } }

    @Test fun sendsOnlyWhatChanged() = runTest {
        var now = 1_000L; val live = LiveDocuments(history = 3) { now }
        val first = live.publish(shop(listOf(1, 2)), setOf("items")); assertEquals(1_000, first.revision)
        assertSame(first, live.publish(shop(listOf(1, 2)), setOf("items")), "nothing changed"); assertNull(live.patch("shop", 1_000))
        val second = live.publish(shop(listOf(1, 5)), setOf("items")); assertEquals(1_001, second.revision, "rises even when the clock does not")
        val patch = live.patch("shop", 1_000)!!
        assertEquals(listOf("/items/1/n", "/items/1/a.b"), patch.ops.filterIsInstance<PatchOp.State>().map { it.path }); assertEquals(second, patch.applyTo(first))
        val session = WeftSession(first, WeftConfig(), backgroundScope); session["items.0.n"] = 9.0; session["query"] = "tea"; session.apply(patch)
        assertEquals(9.0, session["items.0.n"], "leaves neighbours alone"); assertEquals(5.0, session.evaluate("items[1]['a.b']")); assertEquals("tea", session["query"])
        repeat(5) { now += 10; live.publish(shop(listOf(it), "v$it"), setOf("items")) }
        val far = live.patch("shop", 1_001)!!; session.apply(far); assertEquals(4.0, session["items.0.n"]); assertEquals("tea", session["query"]); assertEquals(live.current("shop"), session.document.value)
        assertNotNull(live.patch("shop", 42), "an unknown revision still gets everything")
    }
    @Test fun changesCatchUpThenFollow() = runTest {
        val live = LiveDocuments { 1 }; val a = live.publish(shop(listOf(1))); live.publish(shop(listOf(2)))
        val seen = mutableListOf<Patch>(); backgroundScope.launchCollect(live.changes("shop", a.revision), seen); runCurrent(); assertEquals(1, seen.size)
        live.publish(document("other") { content { text("x") } }); runCurrent(); assertEquals(1, seen.size, "other screens are quiet")
        live.publish(shop(listOf(3))); runCurrent(); assertEquals(listOf(1L to 2L, 2L to 3L), seen.map { it.base to it.revision })
    }
    private fun kotlinx.coroutines.CoroutineScope.launchCollect(flow: Flow<Patch>, into: MutableList<Patch>) { flow.onEach { into += it }.launchIn(this) }
}
