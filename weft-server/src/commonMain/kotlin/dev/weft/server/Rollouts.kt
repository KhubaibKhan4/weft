package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.flow.*
import kotlin.math.roundToInt

/** When a new version is taken back by itself: enough people have it, and too many of them report a problem. */
public data class RolloutGuard(
    /** The share of people with the new version who reported a problem, from 0 to 1. */
    val maxFailing: Double = 0.05,
    /** Fewer failing people than this never stop a rollout, so one broken phone does not. */
    val minFailing: Int = 5,
)

/**
 * How a rollout is doing. [served] and [failing] count people, not requests, and stop counting at [Rollouts.SAMPLE] people, or at
 * [Rollouts.TEST_SAMPLE] for each version in a test.
 */
public data class RolloutStatus(val candidate: Document, val percent: Double, val served: Int, val failing: Int, /** Null unless the rollout has a goal. */ val test: TestResult? = null, /** Null if it is for everyone. */ val audience: Audience? = null)

/** How many people did what a test is about: [reached] of the [people] with the new version, and [oldReached] of the [oldPeople] with the old one. */
public data class TestResult(val goal: String, val people: Int, val reached: Int, val oldPeople: Int, val oldReached: Int) {
    /** From 0 to 1. */
    val share: Double get() = if (people == 0) 0.0 else reached.toDouble() / people
    /** From 0 to 1. */
    val oldShare: Double get() = if (oldPeople == 0) 0.0 else oldReached.toDouble() / oldPeople

    /** Strict on purpose: people look at a running test many times, and each look is another chance to be fooled by luck. */
    val verdict: Verdict get() {
        if (minOf(people, oldPeople) < 100 || reached + oldReached < 20) return Verdict.TooEarly
        val both = (reached + oldReached).toDouble() / (people + oldPeople)
        val spread = kotlin.math.sqrt(both * (1 - both) * (1.0 / people + 1.0 / oldPeople))
        return when { spread == 0.0 -> Verdict.NoClearDifference; (share - oldShare) / spread > SURE -> Verdict.Better; (share - oldShare) / spread < -SURE -> Verdict.Worse; else -> Verdict.NoClearDifference }
    }

    /** What to keep once the numbers are gone. */
    internal fun summary(): String = "$goal: ${text(share)} of $people people, ${text(oldShare)} of $oldPeople with the old version"
    private fun text(share: Double) = "${(share * 1_000).roundToInt() / 10}.${(share * 1_000).roundToInt() % 10}%"
    private companion object { /** Luck alone gives such a difference in 1 of 100 looks. */ const val SURE = 2.576 }
}

/** What a test says about the new version so far. */
public enum class Verdict { TooEarly, NoClearDifference, Better, Worse }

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
    private class Track(val name: String, val percent: Double, val push: Set<String>, val token: Any, val goal: String?, val audience: Audience?)
    /** [people] is split into parts, because adding someone copies the part they are in. [changed] is what the store does not know yet. */
    private class Count(val token: Any, val people: Map<Int, Map<String, Participant>> = emptyMap(), val total: RolloutCount = RolloutCount(0, 0), val changed: Map<String, Participant> = emptyMap()) {
        operator fun get(userId: String) = people[part(userId)]?.get(userId)
        fun with(userId: String, now: Participant, tell: Boolean): Count {
            val part = part(userId); val old = this[userId]
            return Count(token, people + (part to people[part].orEmpty() + (userId to now)), total - old + now, if (tell) changed + (userId to now) else changed)
        }
        fun sent(what: Map<String, Participant>) = Count(token, people, total, changed.filter { (who, p) -> what[who] != p })
        private fun part(userId: String) = userId.hashCode() and 255
    }
    /** Set when a store does the counting for several servers. */
    internal var tellsStore: Boolean = false

    private val tracks = MutableStateFlow<Map<String, Track>>(emptyMap())
    private val counts = MutableStateFlow<Map<String, Count>>(emptyMap())

    /** Makes [document] the version for everyone who is not in a rollout. See [LiveDocuments.publish]. */
    public fun publish(document: Document, push: Set<String> = emptySet()): Document {
        return live.publish(document, push, document.id, after = revision(candidate(document.id)))
    }

    /**
     * Shows [document] to [percent] of users in place of the published version. Calling it again replaces the new version and starts the
     * counts over. The same [name] picks the same users first, so give one to let others go first next time.
     *
     * With a [goal] it is a test: [reached] counts who did what the test is about, for both versions, and [status] compares them. A test
     * keeps its percentage, because people who change versions would blur the result, and by default it picks its users anew.
     *
     * With an [audience], [percent] is a share of those people, and nobody else sees or counts for the new version.
     */
    public fun start(document: Document, percent: Number, name: String? = null, push: Set<String> = emptySet(), goal: String? = null, audience: Audience? = null) {
        val id = document.id
        checkGoal(goal, percent)
        checkNotNull(live.current(id)) { "Publish a version of '$id' before rolling out the next one" }
        live.publish(document, push, candidate(id), after = revision(id))
        val token = Any()
        counts.update { it + (id to Count(token)) }
        tracks.update { it + (id to Track(name ?: startName(goal), checked(percent), push, token, goal, audience)) }
    }

    /** Changes how many users have the new version. Returns false if no rollout is running. A test does not allow it. */
    public fun percent(id: String, percent: Number): Boolean {
        val track = tracks.value[id] ?: return false
        check(track.goal == null) { FIXED }
        // Clients refuse a revision that is not newer, so whichever version users move to has to be the newest first.
        if (percent.toDouble() > track.percent) lift(candidate(id), id) else lift(id, candidate(id))
        var done = false
        tracks.update { all -> all[id]?.takeIf { it.token === track.token }.let { done = it != null; if (it == null) all else all + (id to Track(it.name, checked(percent), it.push, it.token, null, it.audience)) } }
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
            tracks.update { it + (id to Track(next.name, next.percent, next.push, token, next.goal, next.audience)) }
        } else {
            tracks.update { it - id }
            live.remove(candidate(id))
        }
    }

    /** What this server knows of someone in the rollout [token]. */
    internal fun person(id: String, token: String, userId: String): Participant? = counts.value[id]?.takeIf { it.token == token }?.get(userId)
    /** The people the store does not know yet, or not all about. */
    internal fun changed(id: String, token: String): Map<String, Participant> = counts.value[id]?.takeIf { it.token == token }?.changed.orEmpty()
    internal fun sent(id: String, token: String, what: Map<String, Participant>) = counts.update { all -> all[id]?.takeIf { it.token == token && what.isNotEmpty() }?.let { all + (id to it.sent(what)) } ?: all }

    /** The rollout for a screen, or null if none is running. */
    public fun status(id: String): RolloutStatus? {
        val track = tracks.value[id] ?: return null; val document = live.current(candidate(id)) ?: return null
        return (counts.value[id]?.takeIf { it.token === track.token }?.total ?: RolloutCount(0, 0)).status(document, track.percent, track.goal, track.audience)
    }

    /** Whether [userId] has the new version. People without an id never do, since they would change versions on every visit. */
    public fun included(id: String, userId: String?, facts: Map<String, String> = emptyMap()): Boolean = tracks.value[id]?.includes(id, userId, facts) == true

    /** The version for [userId]. [facts] are what you know about them, for rollouts with an [Audience], such as `country` to `PK`. */
    public fun current(id: String, userId: String?, facts: Map<String, String> = emptyMap()): Document? {
        if (MARK in id) return null
        val track = tracks.value[id]
        if (track != null && track.includes(id, userId, facts)) live.current(candidate(id))?.let { served(id, track, userId!!); return it }
        if (userId != null && track?.goal != null && track.isFor(facts)) servedOld(id, track, userId)
        return live.current(id)
    }

    /**
     * What a client at [revision] has missed, then every later change, including a move between versions. Give the same [facts] as to
     * [current]. They hold until the client connects again.
     */
    public fun changes(id: String, userId: String?, revision: Long, facts: Map<String, String> = emptyMap()): Flow<Patch> = if (MARK in id) emptyFlow() else flow {
        var seen = revision
        combine(tracks.map { it[id] }.distinctUntilChanged(), live.updates) { track, _ -> track }.collect { track ->
            val new = track != null && track.includes(id, userId, facts)
            // In a test, someone whose open screen stays the same counts as much as someone whose screen changes.
            if (userId != null && track?.goal != null && track.isFor(facts)) { if (new) served(id, track, userId) else servedOld(id, track, userId) }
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
        // The revision also tells that they are in the audience, since nobody else gets it.
        if (!track.picks(id, userId) || !live.has(candidate(id), report.revision)) return false
        served(id, track, userId)
        count(id, track) { all -> all[userId]?.takeIf { !it.failing }?.let { all.with(userId, it.copy(failing = true), tellsStore) } ?: all }
        val rule = guard ?: return false; val now = counts.value[id]?.takeIf { it.token === track.token }?.total ?: return false
        if (now.failing < rule.minFailing || now.failing < now.served * rule.maxFailing || !rollback(id, track)) return false
        onRollback(id, "${now.failing} of ${now.served} people had a problem. The last one: ${report.message}")
        return true
    }

    /**
     * Says that [userId] did what tests with this [goal] are about, such as signing up. Call it where your server sees it happen, with the
     * user id you serve screens to. It counts once per person, and only for people who have opened the screen.
     */
    public fun reached(goal: String, userId: String) { reach(goal, userId) }

    /** Returns the tests in which this server has not seen [userId], as screens and tokens. */
    internal fun reach(goal: String, userId: String): List<Pair<String, Any>> = tracks.value.filter { it.value.goal == goal }.mapNotNull { (id, track) ->
        count(id, track) { all -> all[userId]?.takeIf { !it.reached }?.let { all.with(userId, it.copy(reached = true), tellsStore) } ?: all }
        if (counts.value[id]?.takeIf { it.token === track.token }?.get(userId) == null) id to track.token else null
    }

    private fun served(id: String, track: Track, userId: String) = count(id, track) { if (it[userId] != null || it.total.served >= track.sample) it else it.with(userId, Participant(), tellsStore) }
    private fun servedOld(id: String, track: Track, userId: String) = count(id, track) { if (it[userId] != null || it.total.old >= track.sample) it else it.with(userId, Participant(old = true), tellsStore) }
    private val Track.sample get() = if (goal == null) SAMPLE else TEST_SAMPLE
    private fun count(id: String, track: Track, change: (Count) -> Count) = counts.update { all -> all[id]?.takeIf { it.token === track.token }?.let { old -> change(old).let { if (it === old) all else all + (id to it) } } ?: all }

    private fun Track.isFor(facts: Map<String, String>) = audience?.matches(facts) != false
    private fun Track.includes(id: String, userId: String?, facts: Map<String, String>) = isFor(facts) && picks(id, userId)
    private fun Track.picks(id: String, userId: String?): Boolean {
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
        /** How many people are counted for each version in a test, where small differences matter. */
        public const val TEST_SAMPLE: Int = 50_000
        private const val MARK = "\u0000next"
    }
}

internal const val FIXED = "A test keeps its percentage. End it first, or start another."
internal fun startName(goal: String?): String = if (goal == null) "next" else "test-${kotlin.random.Random.nextLong().toULong().toString(36)}"
internal fun checkGoal(goal: String?, percent: Number) { if (goal != null) { require(goal.isNotBlank()) { "A goal needs a name" }; require(percent.toDouble() > 0 && percent.toDouble() < 100) { "A test needs people with both versions" } } }

private operator fun RolloutCount.minus(p: Participant?) = if (p == null) this else plus(p, -1)
private operator fun RolloutCount.plus(p: Participant) = plus(p, 1)
internal fun RolloutCount.plus(p: Participant, n: Int): RolloutCount = if (p.old) copy(old = old + n, oldReached = oldReached + if (p.reached) n else 0) else copy(served = served + n, failing = failing + if (p.failing) n else 0, reached = reached + if (p.reached) n else 0)
internal fun RolloutCount.status(document: Document, percent: Double, goal: String?, audience: Audience?) = RolloutStatus(document, percent, served, failing, goal?.let { TestResult(it, served, reached, old, oldReached) }, audience)
