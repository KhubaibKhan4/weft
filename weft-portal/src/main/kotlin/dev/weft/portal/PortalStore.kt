package dev.weft.portal

import dev.weft.dashboard.WorkspaceStore
import dev.weft.postgres.PostgresScreenStore
import dev.weft.server.*
import kotlinx.coroutines.*
import java.sql.*
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

/** How often [name] happened on [screen] on [day], which is a date such as `2026-12-24` in UTC. [screen] is empty if there was none. */
public data class EventCount(val day: String, val name: String, val screen: String, val count: Long)

/** Where the portal keeps accounts, apps, events and pictures. Screens are in [screens], for all apps together. */
public interface PortalStore {
    public val screens: ScreenStore

    /** A saved record and its version, which starts at 1. */
    public class Record(public val id: String, public val version: Long, public val data: String)

    public suspend fun get(kind: String, id: String): Record?
    public suspend fun all(kind: String): List<Record>
    /** Saves [data] if the stored version is still [before], which is 0 for a new record. */
    public suspend fun put(kind: String, id: String, before: Long, data: String): Boolean
    /** Returns false if there was nothing to delete, so of two that try at once only one succeeds. */
    public suspend fun delete(kind: String, id: String): Boolean

    public suspend fun addCounts(app: String, counts: List<EventCount>)
    /** From the day [since] on. */
    public suspend fun counts(app: String, since: String): List<EventCount>

    /** Adds [events] analytics events of [app], and deletes what is older than a day or more than [WorkspaceStore.KEEP] events back. */
    public suspend fun addEntry(app: String, source: String, at: Long, events: Int, data: String)
    public suspend fun entries(app: String, after: Long, since: Long): List<WorkspaceStore.Entry>

    public suspend fun savePicture(app: String, name: String, bytes: ByteArray)
    public suspend fun picture(app: String, name: String): ByteArray?
    /** The names of all pictures of [app], newest first. */
    public suspend fun pictures(app: String): List<String>
}

/** Forgets everything when the server stops. */
public class MemoryPortalStore : PortalStore {
    override val screens: ScreenStore = MemoryScreenStore()
    private val records = ConcurrentHashMap<Pair<String, String>, PortalStore.Record>()
    private val counts = ConcurrentHashMap<List<String>, Long>()
    private val pictures = Collections.synchronizedMap(LinkedHashMap<Pair<String, String>, ByteArray>())

    override suspend fun get(kind: String, id: String): PortalStore.Record? = records[kind to id]
    override suspend fun all(kind: String): List<PortalStore.Record> = records.filterKeys { it.first == kind }.values.sortedBy { it.id }
    override suspend fun put(kind: String, id: String, before: Long, data: String): Boolean {
        val next = PortalStore.Record(id, before + 1, data)
        return records.compute(kind to id) { _, old -> if ((old?.version ?: 0) == before) next else old } === next
    }
    override suspend fun delete(kind: String, id: String): Boolean = records.remove(kind to id) != null
    override suspend fun addCounts(app: String, counts: List<EventCount>): Unit = counts.forEach { c -> this.counts.merge(listOf(app, c.day, c.name, c.screen), c.count, Long::plus) }
    override suspend fun counts(app: String, since: String): List<EventCount> = counts.filterKeys { it[0] == app && it[1] >= since }.map { (k, n) -> EventCount(k[1], k[2], k[3], n) }
    private class Added(val entry: WorkspaceStore.Entry, val at: Long, val events: Int)
    private val added = HashMap<String, List<Added>>(); private var lastId = 0L
    override suspend fun addEntry(app: String, source: String, at: Long, events: Int, data: String): Unit = synchronized(added) {
        var total = 0
        added[app] = (added[app].orEmpty() + Added(WorkspaceStore.Entry(++lastId, source, data), at, events)).filter { it.at >= at - DAY }.takeLastWhile { val fits = total < WorkspaceStore.KEEP; total += it.events; fits }
    }
    override suspend fun entries(app: String, after: Long, since: Long): List<WorkspaceStore.Entry> = synchronized(added) { added[app].orEmpty().filter { it.entry.id > after && it.at >= since }.map { it.entry } }
    override suspend fun savePicture(app: String, name: String, bytes: ByteArray) { pictures[app to name] = bytes }
    override suspend fun picture(app: String, name: String): ByteArray? = pictures[app to name]
    override suspend fun pictures(app: String): List<String> = synchronized(pictures) { pictures.keys.filter { it.first == app }.map { it.second } }.asReversed()
}

/** Keeps everything in PostgreSQL. [source] should be a connection pool. Call [createTables] once, or run [SCHEMA] with your own migration tool. */
public class PostgresPortalStore(private val source: DataSource, private val dispatcher: CoroutineDispatcher = Dispatchers.IO) : PortalStore {
    private val postgres = PostgresScreenStore(source, dispatcher)
    override val screens: ScreenStore get() = postgres

    public suspend fun createTables() {
        postgres.createTables()
        run { createStatement().use { it.execute("SELECT pg_advisory_xact_lock(${"weft-portal".hashCode()})"); it.execute(SCHEMA) } }
    }

    override suspend fun get(kind: String, id: String): PortalStore.Record? = run { select("SELECT id, version, data FROM weft_portal WHERE kind = ? AND id = ?", kind, id) { record() }.singleOrNull() }
    override suspend fun all(kind: String): List<PortalStore.Record> = run { select("SELECT id, version, data FROM weft_portal WHERE kind = ? ORDER BY id", kind) { record() } }
    override suspend fun put(kind: String, id: String, before: Long, data: String): Boolean = run {
        1 == if (before == 0L) update("INSERT INTO weft_portal (kind, id, version, data) VALUES (?, ?, 1, ?) ON CONFLICT DO NOTHING", kind, id, data)
        else update("UPDATE weft_portal SET version = version + 1, data = ? WHERE kind = ? AND id = ? AND version = ?", data, kind, id, before)
    }
    override suspend fun delete(kind: String, id: String): Boolean = run { update("DELETE FROM weft_portal WHERE kind = ? AND id = ?", kind, id) == 1 }

    override suspend fun addCounts(app: String, counts: List<EventCount>): Unit = run {
        prepareStatement("INSERT INTO weft_counts AS c (app, day, name, screen, count) VALUES (?, ?, ?, ?, ?) ON CONFLICT (app, day, name, screen) DO UPDATE SET count = c.count + excluded.count").use { s ->
            // Always in the same order, or two servers could wait for each other.
            counts.sortedWith(compareBy({ it.day }, { it.name }, { it.screen })).forEach { s.fill(app, it.day, it.name, it.screen, it.count); s.addBatch() }
            s.executeBatch()
        }
    }
    override suspend fun counts(app: String, since: String): List<EventCount> = run { select("SELECT day, name, screen, count FROM weft_counts WHERE app = ? AND day >= ?", app, since) { EventCount(getString(1), getString(2), getString(3), getLong(4)) } }
    override suspend fun addEntry(app: String, source: String, at: Long, events: Int, data: String): Unit = run {
        // One at a time per app. Otherwise a lower id could appear after a higher one, and other servers would miss it.
        prepareStatement("SELECT pg_advisory_xact_lock(hashtext(?))").use { it.fill("weft_entries/$app"); it.execute() }
        update("INSERT INTO weft_entries (app, source, at, events, data) VALUES (?, ?, ?, ?, ?)", app, source, at, events, data)
        update("DELETE FROM weft_entries WHERE app = ? AND (at < ? OR id IN (SELECT id FROM (SELECT id, sum(events) OVER (ORDER BY id DESC) - events AS newer FROM weft_entries WHERE app = ?) e WHERE newer >= ?))", app, at - DAY, app, WorkspaceStore.KEEP)
    }
    override suspend fun entries(app: String, after: Long, since: Long): List<WorkspaceStore.Entry> =
        run { select("SELECT id, source, data FROM weft_entries WHERE app = ? AND id > ? AND at >= ? ORDER BY id", app, after, since) { WorkspaceStore.Entry(getLong(1), getString(2), getString(3)) } }
    override suspend fun savePicture(app: String, name: String, bytes: ByteArray) { run { update("INSERT INTO weft_pictures (app, name, bytes, at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", app, name, bytes, System.currentTimeMillis()) } }
    override suspend fun picture(app: String, name: String): ByteArray? = run { select("SELECT bytes FROM weft_pictures WHERE app = ? AND name = ?", app, name) { getBytes(1) }.singleOrNull() }
    override suspend fun pictures(app: String): List<String> = run { select("SELECT name FROM weft_pictures WHERE app = ? ORDER BY at DESC, name", app) { getString(1) } }

    internal suspend fun putProject(id: String, version: Long, data: String, limits: Map<String,Int>): Boolean = run {
        // Serialize ownership increases across portal instances, including concurrent copies and reopens.
        for ((email,limit) in limits.toSortedMap()) {
            prepareStatement("SELECT pg_advisory_xact_lock(?, ?)").use { it.fill(173942,email.hashCode()); it.execute() }
            val count = select("SELECT count(*) FROM weft_portal WHERE kind = 'app' AND (data::jsonb->'members'->>CAST(? AS text)) = 'Owner' AND COALESCE(data::jsonb->>'closed','false') = 'false'",email) { getInt(1) }.single()
            if (count >= limit) projectLimit(limit)
        }
        1 == if (version == 0L) update("INSERT INTO weft_portal (kind,id,version,data) VALUES ('app',?,1,?) ON CONFLICT DO NOTHING",id,data)
        else update("UPDATE weft_portal SET version=version+1,data=? WHERE kind='app' AND id=? AND version=?",data,id,version)
    }

    private fun ResultSet.record() = PortalStore.Record(getString(1), getLong(2), getString(3))
    private suspend fun <T> run(work: Connection.() -> T): T = withContext(dispatcher) {
        source.connection.use { c ->
            val before = c.autoCommit
            c.autoCommit = false
            try { c.work().also { c.commit() } } catch (e: Throwable) { runCatching { c.rollback() }.onFailure(e::addSuppressed); throw e } finally { runCatching { c.autoCommit = before } }
        }
    }
    private fun <T> Connection.select(sql: String, vararg values: Any, row: ResultSet.() -> T): List<T> = prepareStatement(sql).use { s -> s.fill(*values); s.executeQuery().use { r -> buildList { while (r.next()) add(r.row()) } } }
    private fun Connection.update(sql: String, vararg values: Any): Int = prepareStatement(sql).use { it.fill(*values); it.executeUpdate() }
    private fun PreparedStatement.fill(vararg values: Any) = values.forEachIndexed { i, v -> setObject(i + 1, v) }

    public companion object {
        /** The portal's own tables. [PostgresScreenStore.SCHEMA] has the ones for screens. */
        public const val SCHEMA: String = """
CREATE TABLE IF NOT EXISTS weft_portal (kind text, id text, version bigint NOT NULL, data text NOT NULL, PRIMARY KEY (kind, id));
CREATE TABLE IF NOT EXISTS weft_counts (app text, day text, name text, screen text, count bigint NOT NULL, PRIMARY KEY (app, day, name, screen));
CREATE TABLE IF NOT EXISTS weft_entries (id bigserial PRIMARY KEY, app text NOT NULL, source text NOT NULL, at bigint NOT NULL, events integer NOT NULL, data text NOT NULL);
CREATE INDEX IF NOT EXISTS weft_entries_app ON weft_entries (app, id);
CREATE TABLE IF NOT EXISTS weft_pictures (app text, name text, bytes bytea NOT NULL, PRIMARY KEY (app, name));
ALTER TABLE weft_pictures ADD COLUMN IF NOT EXISTS at bigint NOT NULL DEFAULT 0;
"""
    }
}

/** The screens of one app in a store that holds those of all. Their names there start with the app's, and a slash that no name can have. */
internal class AppScreens(private val all: ScreenStore, app: String) : ScreenStore {
    private val prefix = "$app/"
    private fun out(id: String) = prefix + id
    private fun mine(id: String) = id.startsWith(prefix)
    private fun back(id: String) = id.removePrefix(prefix)
    private fun named(s: SavedScreen, id: String) = s.copy(published = s.published.copy(id = id))

    override suspend fun versions(): Map<String, Long> = all.versions().filterKeys(::mine).mapKeys { back(it.key) }
    override suspend fun load(id: String): SavedScreen? = all.load(out(id))?.let { named(it, id) }
    override suspend fun save(screen: SavedScreen, event: ScreenEvent): Boolean = all.save(named(screen, out(screen.id)), event.copy(screen = out(event.screen)))
    override suspend fun history(id: String, limit: Int): List<ScreenEvent> = all.history(out(id), limit).map { it.copy(screen = id) }
    override suspend fun recent(limit: Int, prefix: String): List<ScreenEvent> = all.recent(limit, out(prefix)).map { it.copy(screen = back(it.screen)) }
    override suspend fun count(id: String, token: String, people: Map<String, Participant>): RolloutCount = all.count(out(id), token, people)
    override suspend fun drafts(): List<ScreenDraft> = all.drafts().filter { mine(it.screen) }.map { it.copy(screen = back(it.screen)) }
    override suspend fun draft(id: String): ScreenDraft? = all.draft(out(id))?.copy(screen = id)
    override suspend fun saveDraft(draft: ScreenDraft): Boolean = all.saveDraft(draft.copy(screen = out(draft.screen)))
    override suspend fun deleteDraft(id: String, version: Long): Boolean = all.deleteDraft(out(id), version)
    override suspend fun notes(screen: String?): List<DraftNote> = if (screen != null) all.notes(out(screen)).map { it.copy(screen = screen) } else all.notes().filter { mine(it.screen) }.map { it.copy(screen = back(it.screen)) }
    override suspend fun addNote(note: DraftNote): Boolean = all.addNote(note.copy(screen = out(note.screen)))
}

private const val DAY = 86_400_000L

/** What the dashboard of one app knows besides its screens: settings, activity and analytics. */
internal class AppWorkspace(private val all: PortalStore, private val app: String) : WorkspaceStore {
    override suspend fun load(part: String): WorkspaceStore.Saved? = all.get("workspace", "$app/$part")?.let { WorkspaceStore.Saved(it.version, it.data) }
    override suspend fun save(part: String, before: Long, data: String): Boolean = all.put("workspace", "$app/$part", before, data)
    override suspend fun append(source: String, at: Long, events: Int, data: String): Unit = all.addEntry(app, source, at, events, data)
    override suspend fun entries(after: Long, since: Long): List<WorkspaceStore.Entry> = all.entries(app, after, since)
}
