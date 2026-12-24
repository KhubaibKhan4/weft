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
}
