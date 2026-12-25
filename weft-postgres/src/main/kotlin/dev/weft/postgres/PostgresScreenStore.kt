package dev.weft.postgres

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.*
import java.security.MessageDigest
import java.sql.*
import javax.sql.DataSource

/**
 * Keeps screens and rollouts in PostgreSQL. [source] should be a connection pool, such as HikariCP. Call [createTables] once, or run
 * [SCHEMA] with your own migration tool.
 *
 * User ids are stored as hashes, only while a rollout or test runs, and only to count each person once. Whoever can guess an id can check for
 * it, so this is not anonymous data.
 */
public class PostgresScreenStore(private val source: DataSource, private val dispatcher: CoroutineDispatcher = Dispatchers.IO) : ScreenStore {
    /** Creates what is missing and leaves the rest alone. */
    public suspend fun createTables(): Unit = transaction {
        // Two servers that start together would otherwise both try to create the same table.
        createStatement().use { it.execute("SELECT pg_advisory_xact_lock(${"weft".hashCode()})"); it.execute(SCHEMA) }
    }

    override suspend fun versions(): Map<String, Long> = query("SELECT id, version FROM weft_screens") { getString(1) to getLong(2) }.toMap()

    override suspend fun load(id: String): SavedScreen? = query("SELECT data FROM weft_screens WHERE id = ?", id) { decode(SavedScreen.serializer(), getString(1)) }.singleOrNull()

    override suspend fun save(screen: SavedScreen, event: ScreenEvent): Boolean = transaction {
        val data = WeftJson.encodeToString(SavedScreen.serializer(), screen)
        val changed =
            if (screen.version == 1L) update("INSERT INTO weft_screens (id, version, data) VALUES (?, 1, ?) ON CONFLICT (id) DO NOTHING", screen.id, data)
            else update("UPDATE weft_screens SET version = ?, data = ? WHERE id = ? AND version = ?", screen.version, data, screen.id, screen.version - 1)
        if (changed != 1) return@transaction false
        update("INSERT INTO weft_events (screen, at, data) VALUES (?, ?, ?)", event.screen, event.at, WeftJson.encodeToString(ScreenEvent.serializer(), event))
        update("DELETE FROM weft_people WHERE screen = ? AND rollout <> ?", screen.id, screen.next?.token.orEmpty())
        true
    }

    override suspend fun history(id: String, limit: Int): List<ScreenEvent> =
        query("SELECT data FROM weft_events WHERE screen = ? ORDER BY number DESC LIMIT ?", id, limit) { decode(ScreenEvent.serializer(), getString(1)) }

    override suspend fun recent(limit: Int, prefix: String): List<ScreenEvent> =
        query("SELECT data FROM weft_events WHERE starts_with(screen, ?) ORDER BY number DESC LIMIT ?", prefix, limit) { decode(ScreenEvent.serializer(), getString(1)) }

    override suspend fun count(id: String, token: String, people: Map<String, Participant>): RolloutCount = transaction {
        if (people.isNotEmpty()) {
            // Locks the row, so nobody is added to a rollout that ends at the same moment.
            val screen = select("SELECT data FROM weft_screens WHERE id = ? FOR SHARE", id) { decode(SavedScreen.serializer(), getString(1)) }.singleOrNull()
            if (screen?.next?.token != token) return@transaction RolloutCount(0, 0)
            val (seen, others) = people.map { (person, p) -> hash(token, person) to p }.partition { it.second.seen }
            // Always in the same order, or two servers could wait for each other.
            if (seen.isNotEmpty()) prepareStatement("INSERT INTO weft_people AS p (screen, rollout, person, old, failing, reached) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (screen, rollout, person) DO UPDATE SET failing = p.failing OR excluded.failing, reached = p.reached OR excluded.reached WHERE excluded.failing AND NOT p.failing OR excluded.reached AND NOT p.reached").use { s ->
                seen.sortedBy { it.first }.forEach { (person, p) -> s.fill(id, token, person, p.old, p.failing, p.reached); s.addBatch() }
                s.executeBatch()
            }
            if (others.isNotEmpty()) prepareStatement("UPDATE weft_people SET failing = failing OR ?, reached = reached OR ? WHERE screen = ? AND rollout = ? AND person = ?").use { s ->
                others.sortedBy { it.first }.forEach { (person, p) -> s.fill(p.failing, p.reached, id, token, person); s.addBatch() }
                s.executeBatch()
            }
        }
        select("SELECT count(*) FILTER (WHERE NOT old), count(*) FILTER (WHERE failing AND NOT old), count(*) FILTER (WHERE reached AND NOT old), count(*) FILTER (WHERE old), count(*) FILTER (WHERE reached AND old) FROM weft_people WHERE screen = ? AND rollout = ?", id, token) { RolloutCount(getInt(1), getInt(2), getInt(3), getInt(4), getInt(5)) }.single()
    }

    override suspend fun drafts(): List<ScreenDraft> = query("SELECT data FROM weft_drafts ORDER BY id") { decode(ScreenDraft.serializer(), getString(1)) }

    override suspend fun draft(id: String): ScreenDraft? = query("SELECT data FROM weft_drafts WHERE id = ?", id) { decode(ScreenDraft.serializer(), getString(1)) }.singleOrNull()

    override suspend fun saveDraft(draft: ScreenDraft): Boolean = transaction {
        val data = WeftJson.encodeToString(ScreenDraft.serializer(), draft)
        1 == if (draft.version == 1L) update("INSERT INTO weft_drafts (id, version, data) VALUES (?, 1, ?) ON CONFLICT (id) DO NOTHING", draft.screen, data)
        else update("UPDATE weft_drafts SET version = ?, data = ? WHERE id = ? AND version = ?", draft.version, data, draft.screen, draft.version - 1)
    }

    override suspend fun deleteDraft(id: String, version: Long): Boolean = transaction {
        (update("DELETE FROM weft_drafts WHERE id = ? AND version = ?", id, version) == 1).also { if (it) update("DELETE FROM weft_notes WHERE screen = ?", id) }
    }

    override suspend fun notes(screen: String?): List<DraftNote> =
        if (screen == null) query("SELECT data FROM weft_notes ORDER BY number") { decode(DraftNote.serializer(), getString(1)) }
        else query("SELECT data FROM weft_notes WHERE screen = ? ORDER BY number", screen) { decode(DraftNote.serializer(), getString(1)) }

    override suspend fun addNote(note: DraftNote): Boolean = transaction {
        // Locks the draft, so a note cannot outlive a draft that is deleted at the same moment.
        if (select("SELECT 1 FROM weft_drafts WHERE id = ? FOR SHARE", note.screen) { true }.isEmpty()) return@transaction false
        update("INSERT INTO weft_notes (screen, data) VALUES (?, ?)", note.screen, WeftJson.encodeToString(DraftNote.serializer(), note)) == 1
    }

    private fun hash(token: String, person: String) = MessageDigest.getInstance("SHA-256").digest("$token\u0000$person".encodeToByteArray()).toHexString()

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T = WeftJson.decodeFromString(serializer, text)

    private suspend fun <T> query(sql: String, vararg values: Any, row: ResultSet.() -> T): List<T> = transaction { select(sql, *values, row = row) }

    private suspend fun <T> transaction(work: Connection.() -> T): T = withContext(dispatcher) {
        source.connection.use { c ->
            val before = c.autoCommit
            c.autoCommit = false
            try { c.work().also { c.commit() } } catch (e: Throwable) { runCatching { c.rollback() }.onFailure(e::addSuppressed); throw e } finally { runCatching { c.autoCommit = before } }
        }
    }

    private fun <T> Connection.select(sql: String, vararg values: Any, row: ResultSet.() -> T): List<T> =
        prepareStatement(sql).use { s -> s.fill(*values); s.executeQuery().use { r -> buildList { while (r.next()) add(r.row()) } } }

    private fun Connection.update(sql: String, vararg values: Any): Int = prepareStatement(sql).use { it.fill(*values); it.executeUpdate() }

    private fun PreparedStatement.fill(vararg values: Any) = values.forEachIndexed { i, v -> setObject(i + 1, v) }

    public companion object {
        /** The tables, for your own migration tool. */
        public const val SCHEMA: String = """
CREATE TABLE IF NOT EXISTS weft_screens (id text PRIMARY KEY, version bigint NOT NULL, data text NOT NULL);
CREATE TABLE IF NOT EXISTS weft_events (number bigserial PRIMARY KEY, screen text NOT NULL, at bigint NOT NULL, data text NOT NULL);
CREATE INDEX IF NOT EXISTS weft_events_screen ON weft_events (screen, number DESC);
CREATE TABLE IF NOT EXISTS weft_drafts (id text PRIMARY KEY, version bigint NOT NULL, data text NOT NULL);
CREATE TABLE IF NOT EXISTS weft_notes (number bigserial PRIMARY KEY, screen text NOT NULL, data text NOT NULL);
CREATE INDEX IF NOT EXISTS weft_notes_screen ON weft_notes (screen, number);
CREATE TABLE IF NOT EXISTS weft_people (screen text, rollout text, person text, old boolean NOT NULL, failing boolean NOT NULL, reached boolean NOT NULL, PRIMARY KEY (screen, rollout, person));
"""
    }
}
