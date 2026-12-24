package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class SavedRolloutsTest {
    private fun shop(title: String) = document("shop") { state("query", ""); content { text(title) } }
    private val Document.title get() = root.props["text"].toString().trim('"')
    private val users = (1..600).map { "user$it" }
    private val stopped = mutableListOf<String>()
    private val store = MemoryScreenStore()
    // The clock stands still, which is the hard case for revisions.
    private fun server(store: ScreenStore = this.store) = SavedRollouts(store, clock = { 1_000 }) { id, why -> stopped += "$id: $why" }
    private fun SavedRollouts.titles() = users.map { current("shop", it)?.title }

    @Test fun aRestartChangesNothing() = runTest {
        val a = server(); assertNull(a.current("shop", null)); assertFailsWith<IllegalStateException> { a.start(shop("new"), 5) }; assertFalse(a.percent("shop", 5)); assertFalse(a.finish("shop")); assertFalse(a.rollback("shop"))
        val first = a.publish(shop("old"), setOf("query")); assertEquals(first, a.publish(shop("old"), setOf("query"))); a.start(shop("new"), 30, by = "ann")
        val b = server(); b.sync(); assertEquals(a.titles(), b.titles()); assertEquals(setOf("old", "new"), b.titles().toSet()); assertEquals(a.current("shop", null), b.current("shop", null))
        assertTrue(b.finish("shop")); a.sync(); assertEquals(setOf("new"), a.titles().toSet()); assertNull(a.status("shop"))
        assertEquals(listOf("finish", "start", "publish"), a.history("shop").map { it.action }); assertEquals("ann" to "30%", a.history("shop")[1].let { it.by to it.detail }); assertEquals("new", a.history("shop", 1).single().document!!.title)
        assertFailsWith<IllegalArgumentException> { a.percent("shop", 101) }
    }
    @Test fun startingAServerKeepsWhatPeopleReleased() = runTest {
        val a = server(); assertEquals("code", a.publishFirst(shop("code")).title); a.publish(shop("dashboard"), by = "ann")
        val b = server(); assertEquals("dashboard", b.publishFirst(shop("code 2")).title); assertEquals("dashboard", b.current("shop", null)!!.title); assertEquals(2, store.history("shop").size)
    }
    @Test fun draftsAreNeverOverwrittenByAccident() = runTest {
        val first = ScreenDraft("shop", "{", "ann", 5); assertFalse(store.saveDraft(first.copy(version = 2))); assertTrue(store.saveDraft(first)); assertFalse(store.saveDraft(first)); assertTrue(store.saveDraft(first.copy(version = 2)))
        assertEquals(listOf(2L), store.drafts().map { it.version }); assertFalse(store.deleteDraft("shop", 1)); assertTrue(store.deleteDraft("shop", 2)); assertNull(store.draft("shop"))
    }
    @Test fun openScreensMoveBetweenServers() = runTest {
        val a = server(); val b = server(); a.publish(shop("old")); a.start(shop("new"), 0); b.sync(); val from = listOf(a, b)
        val session = WeftSession(b.current("shop", "ann")!!, WeftConfig(), backgroundScope); session["query"] = "tea"; val revisions = mutableListOf(session.document.value.revision)
        // The app loses its connection each time and reaches the other server.
        suspend fun shows(title: String, server: Int) {
            from.forEach { it.sync() }
            val job = backgroundScope.launch { from[server].changes("shop", "ann", session.document.value.revision).collect { session.apply(it); revisions += it.revision } }
            runCurrent(); job.cancel(); runCurrent(); assertEquals(title, session.document.value.title); assertEquals("tea", session["query"])
        }
        shows("old", 0); b.percent("shop", 100); shows("new", 0); a.publish(shop("old fixed")); shows("new", 1); a.percent("shop", 0); shows("old fixed", 1); b.percent("shop", 100); shows("new", 0)
        assertTrue(a.rollback("shop")); shows("old fixed", 1); b.start(shop("final"), 100); shows("final", 0); b.finish("shop"); shows("final", 0); assertEquals(revisions.sorted().distinct(), revisions)
    }
    @Test fun serversCountTogether() = runTest {
        val a = server(); val b = server(); a.publish(shop("old")); a.start(shop("new"), 100); b.sync(); val revision = a.current("shop", "x")!!.revision
        users.take(100).forEachIndexed { i, u -> (if (i % 2 == 0) a else b).current("shop", u) }; a.current("shop", users[1]); a.sync(); b.sync()
        assertEquals(101 to 0, a.status("shop")!!.let { it.served to it.failing })
        fun report(r: Long = revision) = ProblemReport("shop", r, "boom")
        users.take(5).forEachIndexed { i, u -> assertFalse((if (i % 2 == 0) a else b).problem(report(), u), "$i") }; assertFalse(b.problem(report(), users[0]), "one person counts once"); assertFalse(a.problem(report(5), users[9]))
        assertEquals(5, b.status("shop")!!.failing); assertTrue(b.problem(report(), users[5])); assertEquals(listOf("shop: 6 of 101 people had a problem. The last one: boom"), stopped)
        a.sync(); assertEquals("old", a.current("shop", "x")!!.title); assertFalse(a.problem(report(), users[6])); assertEquals("rollback" to "weft", a.history("shop")[0].let { it.action to it.by })
    }
    @Test fun changesAtTheSameTimeAreAllKept() = runTest {
        val slow = object : ScreenStore by store { override suspend fun load(id: String) = store.load(id).also { delay(10) } }
        val servers = List(5) { server(slow) }; servers[0].publish(shop("old")); servers.forEachIndexed { i, s -> launch { s.publish(shop("v$i")) } }; advanceUntilIdle()
        servers.forEach { it.sync() }; assertEquals(1, servers.map { it.current("shop", null) }.distinct().size); assertEquals(6, store.history("shop").size); assertEquals(6, store.load("shop")!!.version)
    }
    @Test fun keepsServingWithoutTheStore() = runTest {
        var down = false; val errors = mutableListOf<Exception>()
        val flaky = object : ScreenStore by store { override suspend fun versions() = if (down) error("no database") else store.versions() }
        val a = server(flaky); a.publish(shop("old")); down = true; a.follow(backgroundScope) { errors += it }; advanceTimeBy(2_500); runCurrent()
        assertEquals(3, errors.size); assertEquals("old", a.current("shop", null)!!.title); server().publish(shop("new")); down = false; advanceTimeBy(1_000); runCurrent(); assertEquals("new", a.current("shop", null)!!.title)
    }
    @Test fun aTestComparesBothVersions() = runTest {
        val a = server(); val b = server(); a.publish(shop("old")); assertFailsWith<IllegalArgumentException> { a.start(shop("new"), 100, goal = "ordered") }; a.start(shop("new"), 50, goal = "ordered", by = "ann"); b.sync()
        assertFailsWith<IllegalStateException> { a.percent("shop", 80) }; val (new, old) = users.partition { a.included("shop", it) }; assertTrue(new.size in 240..360, "${new.size}")
        // One server shows the screen, and the order goes to the other one.
        users.forEach { a.current("shop", it) }; a.current("shop", null); (new.take(60) + old.take(20)).forEach { b.reached("ordered", it) }; b.reached("ordered", "stranger"); b.reached("other", new.last()); repeat(3) { a.reached("ordered", new[0]) }
        b.sync(); a.sync(); b.sync(); val test = b.status("shop")!!.test!!; assertEquals(TestResult("ordered", new.size, 60, old.size, 20), test); assertEquals(Verdict.Better, test.verdict); assertEquals(0, a.status("shop")!!.failing)
        assertTrue(a.finish("shop", "ann")); val (end, start) = a.history("shop"); assertEquals("test" to "50%, ordered", start.action to start.detail); assertTrue(end.detail.startsWith("ordered: ") && "of ${old.size} with the old version" in end.detail, end.detail); b.sync(); b.reached("ordered", old[50]); assertNull(b.status("shop"))
    }
    @Test fun openScreensCountInATest() = runTest {
        val a = server(); a.publish(shop("old")); val open = a.current("shop", null)!!.revision; users.take(40).forEach { u -> backgroundScope.launch { a.changes("shop", u, open).collect {} } }; runCurrent()
        a.start(shop("new"), 50, goal = "x"); runCurrent(); val s = a.status("shop")!!; assertEquals(40, s.served + s.test!!.oldPeople, "also those whose screen stays the same"); assertTrue(s.test.oldPeople > 5)
    }
    @Test fun aVerdictNeedsEnoughPeople() {
        fun of(n: Int, a: Int, m: Int, b: Int) = TestResult("x", n, a, m, b).verdict
        assertEquals(Verdict.TooEarly, of(0, 0, 0, 0)); assertEquals(Verdict.TooEarly, of(99, 90, 5000, 9)); assertEquals(Verdict.TooEarly, of(500, 12, 500, 2)); assertEquals(Verdict.NoClearDifference, of(1000, 110, 1000, 100)); assertEquals(Verdict.NoClearDifference, of(200, 200, 200, 200))
        assertEquals(Verdict.Better, of(1000, 150, 1000, 100)); assertEquals(Verdict.Worse, of(1000, 100, 1000, 150)); assertEquals("x: 12.5% of 8 people, 0.0% of 0 with the old version", TestResult("x", 8, 1, 0, 0).summary())
    }
    @Test fun aPlanBeginsAndEndsByItself() = runTest {
        var now = 1_000L; val servers = List(3) { SavedRollouts(store, clock = { now }) }; val (a, b, c) = servers
        suspend fun all() = servers.forEach { it.sync() }
        fun titles() = servers.map { it.current("shop", null)!!.title }.distinct()
        assertFailsWith<IllegalStateException> { a.schedule(shop("sale"), 5_000) }; a.publish(shop("old"), setOf("query")); assertFailsWith<IllegalArgumentException> { a.schedule(shop("sale"), 5_000, 5_000) }
        a.schedule(shop("sale"), 5_000, 9_000, "ann"); all(); assertEquals(listOf("old"), titles()); assertFailsWith<IllegalStateException> { b.start(shop("new"), 5) }; assertFalse(b.endSchedule("shop"))
        now = 5_000; all(); all(); assertEquals(listOf("sale"), titles()); assertFailsWith<IllegalStateException> { b.schedule(shop("x"), 6_000) }; c.publish(shop("sale fixed"), setOf("query")); all()
        now = 9_000; all(); all(); assertEquals(listOf("old"), titles()); assertEquals(setOf("query"), store.load("shop")!!.push); assertNull(store.load("shop")!!.plan)
        assertEquals(listOf("end" to "ann", "publish" to "server", "begin" to "ann", "plan" to "ann", "publish" to "server"), a.history("shop").map { it.action to it.by }); assertEquals("1970-01-01T00:00:05Z – 1970-01-01T00:00:09Z", a.history("shop")[3].detail)
        val revisions = a.history("shop").filter { it.action != "plan" }.map { it.document!!.revision }; assertEquals(revisions.sortedDescending().distinct(), revisions)
    }
    @Test fun aPlanCanBeCancelledKeptOrMissed() = runTest {
        var now = 1_000L; val a = SavedRollouts(store, clock = { now })
        suspend fun at(time: Long) { now = time; a.sync() }
        fun title() = a.current("shop", null)!!.title
        a.publish(shop("old")); a.schedule(shop("x"), 2_000); a.schedule(shop("y"), 3_000); at(2_500); assertEquals("old", title()); assertTrue(a.cancelSchedule("shop")); assertFalse(a.cancelSchedule("shop")); at(3_500); assertEquals("old", title())
        a.schedule(shop("sale"), 3_000, 9_000); assertEquals("sale", title(), "at once"); assertTrue(a.endSchedule("shop")); assertEquals("old", title()); a.schedule(shop("kept"), 4_000, 9_000); at(4_000); assertTrue(a.cancelSchedule("shop")); at(9_500); assertEquals("kept", title())
        a.schedule(shop("late"), 10_000, 11_000); at(20_000); assertEquals("kept", title(), "nobody was there"); assertEquals("miss", a.history("shop")[0].action); a.schedule(shop("for good"), 21_000); at(21_000); assertEquals("for good", title()); a.start(shop("new"), 5); assertFailsWith<IllegalStateException> { a.schedule(shop("z"), 1) }
    }
}
