package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.flow.*

/** When a new version is taken back by itself: enough people have it, and too many of them report a problem. */
public data class RolloutGuard(
    /** The share of people with the new version who reported a problem, from 0 to 1. */
    val maxFailing: Double = 0.05,
    /** Fewer failing people than this never stop a rollout, so one broken phone does not. */
    val minFailing: Int = 5,
)

/** How a rollout is doing. [served] and [failing] count people, not requests, and stop counting at [Rollouts.SAMPLE] people. */
public data class RolloutStatus(val candidate: Document, val percent: Double, val served: Int, val failing: Int)

/**
 * Shows a new version of a screen to some users first. The same user always gets the same answer, and raising the percentage only adds
 * users. Open screens follow along through [changes]: they receive the new version when their user is added, and the old one after a
 * rollback, and keep what the user typed.
 *
 * It holds everything in memory. After a restart, or with several servers, make the same calls again on each one. Counts are per server.
 */
public class Rollouts(
    /** Holds the versions. Use its other functions for screens that never have a rollout. */
    private val live: LiveDocuments = LiveDocuments(),
    private val guard: RolloutGuard? = RolloutGuard(),
    /** Called with the screen and the reason after an automatic rollback. */
    private val onRollback: (String, String) -> Unit = { _, _ -> },
) {
    private class Track(val name: String, val percent: Double, val push: Set<String>, val token: Any)
    private data class Count(val token: Any, val served: Set<String> = emptySet(), val failing: Set<String> = emptySet())

    private val tracks = MutableStateFlow<Map<String, Track>>(emptyMap())
    private val counts = MutableStateFlow<Map<String, Count>>(emptyMap())

    /** Makes [document] the version for everyone who is not in a rollout. See [LiveDocuments.publish]. */
    public fun publish(document: Document, push: Set<String> = emptySet()): Document {
        return live.publish(document, push, document.id, after = revision(candidate(document.id)))
    }

    /**
     * Shows [document] to [percent] of users in place of the published version. Calling it again replaces the new version and starts the
     * counts over. The same [name] picks the same users first, so change it to let others go first next time.
     */
    public fun start(document: Document, percent: Number, name: String = "next", push: Set<String> = emptySet()) {
        val id = document.id
        checkNotNull(live.current(id)) { "Publish a version of '$id' before rolling out the next one" }
        live.publish(document, push, candidate(id), after = revision(id))
        val token = Any()
        counts.update { it + (id to Count(token)) }
        tracks.update { it + (id to Track(name, checked(percent), push, token)) }
    }

    /** Changes how many users have the new version. Returns false if no rollout is running. */
    public fun percent(id: String, percent: Number): Boolean {
        val track = tracks.value[id] ?: return false
        // Clients refuse a revision that is not newer, so whichever version users move to has to be the newest first.
        if (percent.toDouble() > track.percent) lift(candidate(id), id) else lift(id, candidate(id))
        var done = false
        tracks.update { all -> all[id]?.takeIf { it.token === track.token }.let { done = it != null; if (it == null) all else all + (id to Track(it.name, checked(percent), it.push, it.token)) } }
        return done
    }

    /** Gives everyone the new version and ends the rollout. */
    public fun finish(id: String): Boolean {
        val track = tracks.value[id] ?: return false; val document = live.current(candidate(id)) ?: return false
        publish(document, track.push)
        return end(id, track)
    }

    /** Gives everyone the published version again and ends the rollout. */
    public fun rollback(id: String): Boolean = rollback(id, tracks.value[id])

    private fun rollback(id: String, track: Track?): Boolean {
        if (track == null) return false
        lift(id, candidate(id))
        return end(id, track)
    }

    private fun end(id: String, track: Track): Boolean {
        var done = false
        tracks.update { all -> done = all[id]?.token === track.token; if (done) all - id else all }
        if (done) live.remove(candidate(id))
        return done
    }

    /** Takes over what another server, or this one before a restart, has decided. */
    internal fun restore(screen: SavedScreen) {
        val id = screen.id; val next = screen.next; val old = tracks.value[id]
        // Same order as the calls above: first the versions, then who sees which.
        live.restore(screen.published, screen.push, id)
        if (next != null) {
            live.restore(next.document, next.push, candidate(id))
            val token = old?.token?.takeIf { it == next.token } ?: next.token
            counts.update { all -> if (all[id]?.token === token) all else all + (id to Count(token)) }
            tracks.update { it + (id to Track(next.name, next.percent, next.push, token)) }
        } else {
            tracks.update { it - id }
            live.remove(candidate(id))
        }
    }

    /** The people counted here for the rollout [token]: everyone who has it, and those with a problem. */
    internal fun people(id: String, token: String): Pair<Set<String>, Set<String>> =
        counts.value[id]?.takeIf { it.token == token }.let { it?.served.orEmpty() to it?.failing.orEmpty() }

    /** The rollout for a screen, or null if none is running. */
    public fun status(id: String): RolloutStatus? {
        val track = tracks.value[id] ?: return null; val document = live.current(candidate(id)) ?: return null
        val count = counts.value[id]?.takeIf { it.token === track.token }
        return RolloutStatus(document, track.percent, count?.served.orEmpty().size, count?.failing.orEmpty().size)
    }

    /** Whether [userId] has the new version. People without an id never do, since they would change versions on every visit. */
    public fun included(id: String, userId: String?): Boolean = tracks.value[id]?.includes(id, userId) == true

    /** The version for [userId]. */
    public fun current(id: String, userId: String?): Document? {
        if (MARK in id) return null
        val track = tracks.value[id]
        if (track != null && track.includes(id, userId)) live.current(candidate(id))?.let { served(id, track, userId!!); return it }
        return live.current(id)
    }

    /** What a client at [revision] has missed, then every later change, including a move between versions. */
    public fun changes(id: String, userId: String?, revision: Long): Flow<Patch> = if (MARK in id) emptyFlow() else flow {
        var seen = revision
        combine(tracks.map { it[id] }.distinctUntilChanged(), live.updates) { track, _ -> track }.collect { track ->
            val new = track != null && track.includes(id, userId)
            val patch = (if (new) live.patch(candidate(id), seen) else null) ?: if (new && live.current(candidate(id)) != null) null else live.patch(id, seen)
            if (patch == null || patch.revision <= seen) return@collect
            if (new) served(id, track, userId!!)
            seen = patch.revision
            emit(patch)
        }
    }

    /**
     * Counts a problem that an app sent with [ProblemReporter], and rolls back if there are too many. Take [userId] from your own login, not
     * from the report. Otherwise anyone could stop a rollout. Returns true if this report caused a rollback.
     */
    public fun problem(report: ProblemReport, userId: String): Boolean {
        val id = report.screen; val track = tracks.value[id] ?: return false
        // Problems with the published version, or with a version that has been replaced, say nothing about this one.
        if (!track.includes(id, userId) || !live.has(candidate(id), report.revision)) return false
        served(id, track, userId)
        count(id, track) { if (userId in it.served) it.copy(failing = it.failing + userId) else it }
        val rule = guard ?: return false; val now = counts.value[id]?.takeIf { it.token === track.token } ?: return false
        if (now.failing.size < rule.minFailing || now.failing.size < now.served.size * rule.maxFailing || !rollback(id, track)) return false
        onRollback(id, "${now.failing.size} of ${now.served.size} people had a problem. The last one: ${report.message}")
        return true
    }

    private fun served(id: String, track: Track, userId: String) = count(id, track) { if (userId in it.served || it.served.size >= SAMPLE) it else it.copy(served = it.served + userId) }
    private fun count(id: String, track: Track, change: (Count) -> Count) = counts.update { all -> all[id]?.takeIf { it.token === track.token }?.let { old -> change(old).let { if (it === old) all else all + (id to it) } } ?: all }

    private fun Track.includes(id: String, userId: String?): Boolean {
        if (userId == null) return false
        val share = (percent * 100).toInt()
        return Experiment(mapOf("new" to share, "old" to 10_000 - share), salt = "rollout:$name").assign(id, userId) == "new"
    }

    private fun checked(percent: Number) = percent.toDouble().also { require(it in 0.0..100.0) { "A percentage is between 0 and 100" } }
    private fun revision(key: String) = live.current(key)?.revision ?: 0
    private fun lift(key: String, over: String) { live.lift(key, revision(over)) }
    // Kept next to the published version, under a name that nobody may ask for.
    private fun candidate(id: String) = "$id$MARK"

    public companion object {
        /** How many people are counted per rollout. A share of this many says enough. */
        public const val SAMPLE: Int = 2_000
        private const val MARK = "\u0000next"
    }
}
