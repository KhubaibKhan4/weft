package dev.weft.postgres

import dev.weft.core.*
import dev.weft.server.*
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.*
import kotlin.test.*

class PostgresScreenStoreTest {
    private companion object { val db: EmbeddedPostgres by lazy { EmbeddedPostgres.builder().start().also { Runtime.getRuntime().addShutdownHook(Thread(it::close)) } } }
    private val id = "shop-${System.nanoTime()}"
    private fun shop(title: String) = document(id) { state("price", 12.5); content { text(title) } }
    private fun server(stopped: (String) -> Unit = {}) = SavedRollouts(PostgresScreenStore(db.postgresDatabase)) { _, why -> stopped(why) }
    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(60_000) { List(4) { async { PostgresScreenStore(db.postgresDatabase).createTables() } }.awaitAll(); block() } }
    private fun people() = db.postgresDatabase.connection.use { c -> c.createStatement().use { s -> s.executeQuery("SELECT person FROM weft_people WHERE screen = '$id'").use { r -> buildList { while (r.next()) add(r.getString(1)) } } } }

    @Test fun aRestartChangesNothing() = test {
        val a = server(); val first = a.publish(shop("old"), setOf("price"), by = "ann"); assertEquals(first, a.publish(shop("old"), setOf("price")), "nothing changed")
        a.start(shop("it's 'new' \u00e9 \ud83c\udf75"), 40); val users = (1..200).map { "u$it" }
        val b = server(); b.sync(); assertEquals(users.map { a.current(id, it) }, users.map { b.current(id, it) }); assertEquals(first, b.current(id, null))
        assertEquals(listOf("start", "publish"), b.history(id).map { it.action }); assertEquals("ann", b.history(id).last().by); assertEquals(1, b.history(id, 1).size)
    }
    @Test fun draftsAreNeverOverwrittenByAccident() = test {
        val store = PostgresScreenStore(db.postgresDatabase); val first = ScreenDraft(id, "{ not json", "ann", 5); assertNull(store.draft(id)); assertFalse(store.saveDraft(first.copy(version = 2)))
        assertEquals(1, List(5) { async { store.saveDraft(first.copy(by = "p$it")) } }.awaitAll().count { it }); val mine = store.draft(id)!!.copy(text = "{}", version = 2); assertTrue(store.saveDraft(mine)); assertFalse(store.saveDraft(mine))
        assertEquals(mine, store.drafts().single { it.screen == id }); assertFalse(store.deleteDraft(id, 1)); assertTrue(store.deleteDraft(id, 2)); assertNull(store.draft(id))
    }
    @Test fun everyChangeIsKept() = test {
        val servers = List(6) { server() }; servers[0].publish(shop("old")); servers.mapIndexed { i, s -> async(Dispatchers.IO) { repeat(3) { n -> s.publish(shop("v$i.$n")) } } }.awaitAll()
        servers.forEach { it.sync() }; assertEquals(1, servers.map { it.current(id, null) }.distinct().size); assertEquals(19, servers[0].history(id).size)
        val revisions = servers[0].history(id).map { it.document!!.revision }; assertEquals(revisions.sortedDescending().distinct(), revisions)
    }
    @Test fun serversCountTogether() = test {
        val stopped = java.util.Collections.synchronizedList(mutableListOf<String>()); val servers = List(3) { server(stopped::add) }
        servers[0].publish(shop("old")); servers[0].start(shop("new"), 100); servers.forEach { it.sync() }; val revision = servers[0].current(id, "x")!!.revision
        val users = (0 until 90).map { "ann$it" }; users.forEachIndexed { i, u -> servers[i % 3].current(id, u) }; servers.map { s -> async(Dispatchers.IO) { s.sync() } }.awaitAll()
        assertEquals(91 to 0, servers[1].status(id)!!.let { it.served to it.failing }); assertEquals(91, people().size); assertTrue(people().none { "ann" in it }, "names are not stored")
        val results = users.take(12).mapIndexed { i, u -> async(Dispatchers.IO) { servers[i % 3].problem(ProblemReport(id, revision, "boom"), u) } }.awaitAll()
        assertEquals(1, results.count { it }, "one server takes it back"); assertEquals(1, stopped.size); servers.forEach { it.sync(); assertNull(it.status(id)) }; assertEquals(emptyList(), people(), "forgotten when the rollout ends")
    }
    @Test fun aTestCountsBothVersions() = test {
        val servers = List(3) { server() }; servers[0].publish(shop("old")); servers[0].start(shop("new"), 50, goal = "ordered"); servers.forEach { it.sync() }
        val (new, old) = (0 until 300).map { "ann$it" }.partition { servers[0].included(id, it) }; (new + old).forEachIndexed { i, u -> servers[i % 3].current(id, u) }; servers.map { s -> async(Dispatchers.IO) { s.sync() } }.awaitAll()
        // Often another server than the one that showed the screen.
        (new.take(40) + old.take(9) + "stranger").forEachIndexed { i, u -> servers[(i + 1) % 3].reached("ordered", u) }; servers.map { s -> async(Dispatchers.IO) { s.sync() } }.awaitAll()
        assertEquals(TestResult("ordered", new.size, 40, old.size, 9), servers[2].status(id)!!.test); assertEquals(300, people().size); assertTrue(servers[1].rollback(id)); assertTrue("ordered: " in servers[0].history(id)[0].detail); assertEquals(emptyList(), people())
    }
    @Test fun oneServerBeginsAPlan() = test {
        var now = 1_000L; val servers = List(5) { SavedRollouts(PostgresScreenStore(db.postgresDatabase), clock = { now }) }; servers[0].publish(shop("old")); servers[0].schedule(shop("sale"), 2_000, 3_000)
        suspend fun all() = servers.map { s -> async(Dispatchers.IO) { s.sync() } }.awaitAll()
        all(); now = 2_000; all(); all(); assertEquals(1, servers.map { it.current(id, null) }.distinct().size); now = 3_000; all()
        assertEquals(listOf("end", "begin", "plan", "publish"), servers[0].history(id).map { it.action })
    }
    @Test fun notesAndAudiencesAreKept() = test {
        val store = PostgresScreenStore(db.postgresDatabase); val note = DraftNote(id, "ann", 5, DraftNote.Kind.Approve, "it's \u00e9 \ud83c\udf75", "abc"); assertFalse(store.addNote(note)); store.saveDraft(ScreenDraft(id, "{}", "ann", 5, authors = setOf("ann", "ed")))
        assertTrue(store.addNote(note)); assertTrue(store.addNote(note.copy(by = "bob"))); assertEquals(listOf("ann", "bob"), store.notes(id).map { it.by }); assertEquals(note, store.notes().first { it.screen == id }); assertEquals(setOf("ann", "ed"), store.draft(id)!!.authors)
        assertFalse(store.deleteDraft(id, 9)); assertEquals(2, store.notes(id).size); assertTrue(store.deleteDraft(id, 1)); assertEquals(emptyList(), store.notes(id))
        val a = server(); a.publish(shop("old")); a.start(shop("new"), 100, audience = Audience(Rule("country", Compare.Is, "PK"))); val b = server(); b.sync(); assertNotEquals(b.current(id, "u", mapOf("country" to "PK")), b.current(id, "u", mapOf("country" to "DE")))
    }
}
