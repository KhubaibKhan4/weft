package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class AudienceTest {
    private fun shop(title: String) = document("shop") { content { text(title) } }
    private val Document?.title get() = this!!.root.props["text"].toString().trim('"')
    private val pk = mapOf("country" to "PK"); private val de = mapOf("country" to "DE"); private val inPk = Audience(Rule("country", Compare.Is, "PK", "IN"))
    private var now = 1_000L; private val store = MemoryScreenStore()
    private fun server() = SavedRollouts(store, clock = { now })

    @Test fun rulesCompareWhatIsKnown() {
        fun fits(compare: Compare, wanted: String, has: String?) = Rule("x", compare, wanted).matches(if (has == null) emptyMap() else mapOf("x" to has))
        assertTrue(inPk.matches(mapOf("country" to " in "))); assertFalse(inPk.matches(de)); assertFalse(inPk.matches(emptyMap()))
        assertTrue(fits(Compare.IsNot, "PK", "DE")); assertFalse(fits(Compare.IsNot, "PK", "pk")); assertFalse(fits(Compare.IsNot, "PK", null), "unknown is not the same as not"); assertFalse(fits(Compare.IsNot, "PK", " "))
        assertTrue(fits(Compare.AtLeast, "2.9", "2.10")); assertTrue(fits(Compare.AtLeast, "2.4", "2.4.0")); assertFalse(fits(Compare.AtLeast, "2.4.1", "2.4")); assertTrue(fits(Compare.Below, "18", "17")); assertFalse(fits(Compare.Below, "18", "18"))
        assertFalse(fits(Compare.AtLeast, "2", "new")); assertFalse(fits(Compare.Below, "2", "new")); assertTrue(fits(Compare.AtLeast, "2.4", "2.4.1-beta"))
        assertFailsWith<IllegalArgumentException> { Rule("x", Compare.AtLeast, "new") }; assertFailsWith<IllegalArgumentException> { Rule("x", Compare.Is) }; assertFailsWith<IllegalArgumentException> { Audience() }
        val both = Audience(Rule("country", Compare.Is, "PK", "IN"), Rule("app_version", Compare.AtLeast, "2.4")); assertEquals("country is PK or IN, app_version is at least 2.4", both.toString())
        assertFalse(both.matches(pk)); assertTrue(both.matches(pk + ("app_version" to "3"))); assertEquals(both, WeftJson.decodeFromString(Audience.serializer(), WeftJson.encodeToString(Audience.serializer(), both)))
    }
    @Test fun onlyTheAudienceSeesAndCounts() = runTest {
        val a = server(); a.publish(shop("old")); a.start(shop("new"), 50, goal = "ordered", audience = inPk, by = "ann"); val b = server(); b.sync(); val users = (1..400).map { "u$it" }
        assertEquals(setOf("old"), users.map { b.current("shop", it, de).title }.toSet()); assertEquals(setOf("old"), users.map { b.current("shop", it).title }.toSet()); assertEquals(0, b.status("shop")!!.test!!.let { it.people + it.oldPeople }, "others are not part of the test")
        assertEquals(setOf("old", "new"), users.map { b.current("shop", it, pk).title }.toSet()); assertEquals(400, b.status("shop")!!.test!!.let { it.people + it.oldPeople }); assertEquals(inPk, b.status("shop")!!.audience)
        assertEquals("50%, ordered, country is PK or IN", a.history("shop")[0].detail); assertTrue(users.any { b.included("shop", it, pk) }); assertTrue(users.none { b.included("shop", it, de) })
    }
    @Test fun openScreensFollowTheirAudience() = runTest {
        val a = server(); a.publish(shop("old")); val seen = mutableMapOf<String, MutableList<Long>>()
        fun open(name: String, facts: Map<String, String>) = backgroundScope.launch { a.changes("shop", name, a.current("shop", name, facts)!!.revision, facts).collect { seen.getOrPut(name) { mutableListOf<Long>() }.add(it.revision) } }
        open("ann", pk); open("bob", de); runCurrent(); a.start(shop("new"), 100, audience = inPk); runCurrent(); assertEquals(setOf("ann"), seen.keys)
        a.percent("shop", 0); runCurrent(); a.percent("shop", 100); runCurrent(); assertEquals("new", a.current("shop", "ann", pk).title); assertEquals("old", a.current("shop", "bob", de).title); assertEquals(inPk, a.status("shop")!!.audience, "kept when the share changes")
        a.finish("shop"); runCurrent(); assertEquals("new", a.current("shop", "bob", de).title); val ann = seen["ann"]!!.toList(); assertEquals(ann.sorted().distinct(), ann); assertEquals(1, seen["bob"]!!.count { it == a.current("shop", null)!!.revision })
    }
    @Test fun problemsCountWithoutFacts() = runTest {
        val a = server(); a.publish(shop("old")); a.start(shop("new"), 100, audience = inPk); val revision = a.current("shop", "u0", pk)!!.revision; val old = a.current("shop", "u0", de)!!.revision
        repeat(20) { assertFalse(a.problem(ProblemReport("shop", old, "x"), "u$it"), "that is the version from before") }
        assertEquals(listOf(4), (0..9).filter { a.problem(ProblemReport("shop", revision, "x"), "u$it") }); assertEquals("old", a.current("shop", "u0", pk).title)
    }
    @Test fun aPlanCanBeForSome() = runTest {
        val a = server(); a.publish(shop("old"), push = setOf("n")); a.schedule(shop("eid"), 2_000, 3_000, audience = inPk, push = setOf("n")); fun titles() = a.current("shop", "u", pk).title to a.current("shop", "u", de).title
        a.sync(); assertEquals("old" to "old", titles()); now = 2_000; a.sync(); assertEquals("eid" to "old", titles()); assertEquals(setOf("n"), store.load("shop")!!.next!!.push)
        assertFailsWith<IllegalStateException> { a.start(shop("x"), 5) }; a.publish(shop("fixed")); assertEquals("eid" to "fixed", titles()); now = 3_000; a.sync(); assertEquals("fixed" to "fixed", titles()); assertNull(store.load("shop")!!.let { it.next ?: it.plan })
        val revisions = a.history("shop").mapNotNull { it.document?.revision }; assertEquals(revisions.sortedDescending(), revisions)
        // Each way to end it early also ends the plan.
        val ways: List<Pair<suspend () -> Boolean, Pair<String, String>>> = listOf(
            suspend { a.rollback("shop") } to ("fixed" to "fixed"), suspend { a.endSchedule("shop") } to ("fixed" to "fixed"), suspend { a.cancelSchedule("shop") } to ("eid" to "fixed"),
        )
        for ((end, after) in ways) {
            now += 1_000; a.schedule(shop("eid"), now, now + 500, audience = inPk); assertEquals("eid" to "fixed", titles()); assertTrue(end()); now += 600; a.sync(); assertEquals(after, titles()); assertNull(store.load("shop")!!.plan)
        }
        assertTrue(a.finish("shop")); assertEquals("eid" to "eid", titles()); a.schedule(shop("later"), now, audience = inPk); assertEquals("later" to "eid", titles()); assertNull(store.load("shop")!!.plan); assertEquals(100.0, a.status("shop")!!.percent)
    }
    @Test fun notesLiveAsLongAsTheDraft() = runTest {
        val note = DraftNote("shop", "ann", 5, DraftNote.Kind.Comment, "Nice"); assertFalse(store.addNote(note)); store.saveDraft(ScreenDraft("shop", "{}", "ann", 5)); store.saveDraft(ScreenDraft("home", "{}", "ann", 5))
        assertTrue(store.addNote(note)); assertTrue(store.addNote(note.copy(screen = "home"))); assertEquals(listOf(note), store.notes("shop")); assertEquals(2, store.notes().size); assertFalse(store.deleteDraft("shop", 2)); assertEquals(2, store.notes().size); assertTrue(store.deleteDraft("shop", 1)); assertEquals(listOf("home"), store.notes().map { it.screen })
    }
}
