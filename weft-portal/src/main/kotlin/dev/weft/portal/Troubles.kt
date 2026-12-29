package dev.weft.portal

import dev.weft.core.ProblemReport
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/** One thing that went wrong on a [screen], however often. [revision] is the newest version it happened with, or 0 if the screen did not load. */
@Serializable
internal data class Trouble(
    val key: String, val screen: String, val message: String, val node: String? = null, val revision: Long = 0, val count: Long = 1, val first: Long, val last: Long,
    /** The apps it happened in, from the facts they send. */
    val versions: Set<String> = emptySet(), val platforms: Set<String> = emptySet(),
) {
    fun plus(o: Trouble) = copy(revision = maxOf(revision, o.revision), count = count + o.count, first = minOf(first, o.first), last = maxOf(last, o.last), versions = (o.versions + versions).take(8).toSet(), platforms = (o.platforms + platforms).take(8).toSet())
}

/** Why screens failed. The key of an app is public, so anyone can send reports: each app keeps a limited number of different ones. */
internal class Troubles(private val store: PortalStore, private val clock: () -> Long) {
    private val waiting = ConcurrentHashMap<Pair<String, String>, Trouble>()

    fun add(app: String, report: ProblemReport, facts: Map<String, String>) {
        if (!Portal.SCREEN.matches(report.screen) || waiting.size >= MOST_WAITING) return
        val message = report.message.take(500); val node = report.nodeId?.take(200); val now = clock(); val key = Accounts.digest("${report.screen}\n$node\n$message").take(24)
        val one = Trouble(key, report.screen, message, node, report.revision.coerceAtLeast(0), 1, now, now, setOfNotNull(facts["app_version"]?.take(40)), setOfNotNull(facts["platform"]?.take(40)))
        waiting.merge(app to key, one, Trouble::plus)
    }
    suspend fun save() {
        val now = waiting.keys.mapNotNull { k -> waiting.remove(k)?.let { k.first to it } }
        now.groupBy({ it.first }, { it.second }).forEach { (app, new) ->
            try { change(app) { old -> (old.associateBy { it.key }.toMutableMap().also { all -> new.forEach { all.merge(it.key, it, Trouble::plus) } }).values.toList() } }
            catch (e: Exception) { new.forEach { waiting.merge(app to it.key, it, Trouble::plus) }; throw e }
        }
    }
    /** The latest first. */
    suspend fun of(app: String): List<Trouble> { save(); return read(app).first }
    /** If it happens again, it comes back. */
    suspend fun solved(app: String, key: String) { save(); change(app) { old -> old.filter { it.key != key } } }

    private suspend fun read(app: String): Pair<List<Trouble>, Long> = store.get("problems", app)?.let { Json.decodeFromString<List<Trouble>>(it.data) to it.version } ?: (emptyList<Trouble>() to 0L)
    private suspend fun change(app: String, work: (List<Trouble>) -> List<Trouble>) {
        repeat(8) {
            val (old, version) = read(app); val next = work(old).filter { clock() - it.last < KEEP }.sortedByDescending { it.last }.take(MOST)
            if (store.put("problems", app, version, Json.encodeToString(next))) return
        }
        error("The problems of $app could not be saved")
    }
    private companion object { const val MOST = 200; const val MOST_WAITING = 5_000; const val KEEP = 30 * 86_400_000L }
}
