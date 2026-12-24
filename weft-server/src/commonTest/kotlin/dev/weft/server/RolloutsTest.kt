package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class RolloutsTest {
    private fun shop(title: String) = document("shop") { state("query", ""); content { text(title) } }
    private val Document.title get() = root.props["text"].toString().trim('"')
    private val users = (1..4000).map { "user$it" }
    private var stopped = mutableListOf<String>()
    // The clock stands still, which is the hard case for revisions.
    private val rollouts = Rollouts(LiveDocuments { 1_000 }) { id, why -> stopped += "$id: $why" }.apply { publish(shop("old")) }
    private fun newUsers() = users.filter { rollouts.included("shop", it) }.toSet()

    @Test fun raisingThePercentageOnlyAddsUsers() {
        assertEquals("old", rollouts.current("shop", "user1")!!.title); assertNull(rollouts.status("shop")); assertNull(rollouts.current("other", "user1"))
        assertFailsWith<IllegalStateException> { rollouts.start(document("other") { content { text("x") } }, 5) }
        rollouts.start(shop("new"), 5); val five = newUsers(); assertTrue(five.size in 140..260, "${five.size}")
        assertNull(rollouts.current("shop\u0000next", "user1"), "a new version cannot be asked for by name")
        rollouts.percent("shop", 40); val forty = newUsers(); assertTrue(forty.containsAll(five)); assertTrue(forty.size in 1450..1750, "${forty.size}")
        rollouts.percent("shop", 0.5); assertTrue(newUsers().size in 5..40); assertTrue(five.containsAll(newUsers()))
        rollouts.percent("shop", 0); assertEquals(emptySet(), newUsers()); rollouts.percent("shop", 100); assertEquals(4000, newUsers().size); assertFalse(rollouts.included("shop", null)); assertEquals("old", rollouts.current("shop", null)!!.title)
        rollouts.start(shop("new"), 5, name = "summer"); assertTrue((newUsers() intersect five).size < 60, "another name starts with others"); assertFailsWith<IllegalArgumentException> { rollouts.percent("shop", 101) }
    }
    @Test fun openScreensFollowAlong() = runTest {
        rollouts.start(shop("new"), 0); val user = "ann"
        val session = WeftSession(rollouts.current("shop", user)!!, WeftConfig(), backgroundScope); session["query"] = "tea"
        val revisions = mutableListOf(session.document.value.revision)
        backgroundScope.launch { rollouts.changes("shop", user, revisions[0]).collect { p -> assertTrue(p.revision > session.document.value.revision); session.apply(p); revisions += p.revision } }
        fun shows(title: String) { runCurrent(); assertEquals(title, session.document.value.title); assertEquals("tea", session["query"]) }
        shows("old"); rollouts.percent("shop", 100); shows("new"); rollouts.publish(shop("old fixed")); shows("new")
        rollouts.start(shop("newer"), 100); shows("newer"); rollouts.percent("shop", 0); shows("old fixed"); rollouts.percent("shop", 100); shows("newer")
        assertTrue(rollouts.rollback("shop")); shows("old fixed"); assertFalse(rollouts.rollback("shop")); assertFalse(rollouts.percent("shop", 5)); assertFalse(rollouts.finish("shop"))
        rollouts.start(shop("final"), 100); shows("final"); assertTrue(rollouts.finish("shop")); shows("final"); assertEquals("final", rollouts.current("shop", null)!!.title); assertNull(rollouts.status("shop"))
        assertEquals(revisions.sorted().distinct(), revisions)
    }
    @Test fun stopsWhenTooManyFail() {
        rollouts.start(shop("new"), 50); val new = newUsers().toList(); val old = users - new.toSet()
        users.take(400).forEach { rollouts.current("shop", it) }; val served = new.filter { it in users.take(400) }
        assertEquals(served.size, rollouts.status("shop")!!.served); val revision = rollouts.current("shop", new[0])!!.revision
        fun fail(user: String, r: Long = revision, screen: String = "shop") = rollouts.problem(ProblemReport(screen, r, "boom"), user)
        old.take(50).forEach { assertFalse(fail(it)) }; served.take(50).forEach { assertFalse(fail(it, r = 1_000)); assertFalse(fail(it, screen = "other")) }; repeat(50) { assertFalse(fail(served[0])) }
        assertEquals(1, rollouts.status("shop")!!.failing, "one person counts once")
        val needed = kotlin.math.ceil(served.size * 0.05).toInt(); assertTrue(needed > 5); (1 until needed - 1).forEach { assertFalse(fail(served[it])) }
        assertTrue(fail(served[needed - 1])); assertNull(rollouts.status("shop")); assertEquals("old", rollouts.current("shop", new[0])!!.title); assertTrue(rollouts.current("shop", new[0])!!.revision > revision)
        assertEquals(listOf("shop: $needed of ${served.size} people had a problem. The last one: boom"), stopped); assertFalse(fail(served[needed]))
    }
    @Test fun fewReportsNeverStopIt() {
        rollouts.start(shop("new"), 100); val r = rollouts.current("shop", "a")!!.revision; listOf("a", "b", "c", "d").forEach { assertFalse(rollouts.problem(ProblemReport("shop", r, "x"), it)) }
        assertTrue(rollouts.problem(ProblemReport("shop", r, "x"), "e"))
    }
    @Test fun appsReportEachProblemOnce() = runTest {
        val sent = mutableListOf<HttpRequest>(); val reporter = ProblemReporter({ sent += it; HttpResponse(500) }, "https://a.b/problems", backgroundScope)
        val session = WeftSession(shop("x").copy(revision = 7), WeftConfig(onProblem = reporter::report), backgroundScope)
        session.report("Broken", "n"); session.report("Broken", "n"); session.report("Slow", cause = WeftException("x", OfflineException())); runCurrent()
        assertEquals(ProblemReport("shop", 7, "Broken", "n"), ProblemReport.decode(sent.single().body!!)); assertFailsWith<WeftException> { ProblemReport.decode("[]") }
    }
}
