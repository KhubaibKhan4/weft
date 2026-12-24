package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * [Rollouts] that are kept in a [ScreenStore]. They survive a restart, and every server with the same store shows the same thing.
 *
 * Call [sync] once before serving, and [follow] to pick up what other servers do. Reading a screen never waits for the store: if it is
 * down, this server keeps serving what it has.
 */
public class SavedRollouts(
    private val store: ScreenStore,
    private val guard: RolloutGuard? = RolloutGuard(),
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    /** Called on the server that took a new version back, with the screen and the reason. */
    private val onRollback: (String, String) -> Unit = { _, _ -> },
) {
    // The store counts for all servers, so this one never decides alone.
    private val local = Rollouts(LiveDocuments(clock = clock), guard = null).also { it.tellsStore = true }
    private val seen = MutableStateFlow<Map<String, SavedScreen>>(emptyMap())
    /** By token: people who reached a goal, but were shown the screen by another server, and when. */
    private val elsewhere = MutableStateFlow<Map<String, Map<String, Long>>>(emptyMap())

    private val showing = Mutex()

    /** The screens this server knows. */
    public val screens: List<SavedScreen> get() = seen.value.values.toList()

    /** See [Rollouts.current]. */
    public fun current(id: String, userId: String?): Document? = local.current(id, userId)
    /** See [Rollouts.changes]. */
    public fun changes(id: String, userId: String?, revision: Long): Flow<Patch> = local.changes(id, userId, revision)
    /** See [Rollouts.included]. */
    public fun included(id: String, userId: String?): Boolean = local.included(id, userId)

    /** Loads what changed, begins and ends what is [scheduled][schedule], and adds the people this server has counted. */
    public suspend fun sync() {
        store.versions().forEach { (id, version) -> if ((seen.value[id]?.version ?: 0) < version) store.load(id)?.let { show(it) } }
        seen.value.values.forEach { screen -> screen.plan?.let { turn(screen.id, it) } }
        seen.value.values.forEach { screen -> screen.next?.let { count(screen.id, it.token) } }
    }

    /** Calls [sync] until [scope] ends. [onError] receives what went wrong; the next round tries again. */
    public fun follow(scope: CoroutineScope, every: Duration = 1.seconds, onError: (Exception) -> Unit = {}): Job = scope.launch {
        while (true) {
            try { sync() } catch (e: CancellationException) { throw e } catch (e: Exception) { onError(e) }
            delay(every)
        }
    }

    /** See [Rollouts.publish]. [by] goes into the [history]. */
    public suspend fun publish(document: Document, push: Set<String> = emptySet(), by: String = "server"): Document =
        checkNotNull(edit(document.id, "publish", by, about = { it.published }) { old ->
            if (old != null && old.push == push && old.published == document.copy(revision = old.published.revision)) old
            else old?.copy(published = document.copy(revision = above(old)), push = push) ?: SavedScreen(document.copy(revision = above(null)), push, version = 0)
        }).published

    /**
     * Publishes [document] only if the store has no such screen yet, and returns what is published. Use it at startup for screens that people
     * change in the dashboard, where [publish] would replace their work.
     */
    public suspend fun publishFirst(document: Document, push: Set<String> = emptySet(), by: String = "server"): Document =
        checkNotNull(edit(document.id, "publish", by, about = { it.published }) { old -> old ?: SavedScreen(document.copy(revision = above(null)), push, version = 0) }).published

    /** See [Rollouts.start]. A screen cannot have a rollout and a [schedule] at the same time. */
    public suspend fun start(document: Document, percent: Number, name: String? = null, push: Set<String> = emptySet(), by: String = "server", goal: String? = null) {
        val share = checked(percent); checkGoal(goal, percent)
        val token = "${clock()}-${kotlin.random.Random.nextLong().toULong().toString(36)}"
        checkNotNull(edit(document.id, if (goal == null) "start" else "test", by, percentText(share) + goal?.let { ", $it" }.orEmpty(), { it.next?.document }) { old ->
            check(old?.plan == null) { "'${document.id}' has a planned version. Cancel it before starting a rollout" }
            old?.copy(next = SavedRollout(document.copy(revision = above(old)), share, name ?: startName(goal), push, token, goal))
        }) { "Publish a version of '${document.id}' before rolling out the next one" }
    }

    /** See [Rollouts.percent]. */
    public suspend fun percent(id: String, percent: Number, by: String = "server"): Boolean {
        val share = checked(percent)
        return edit(id, "percent", by, percentText(share)) { old ->
            val next = old?.next ?: return@edit null
            check(next.goal == null) { FIXED }
            // Clients refuse a revision that is not newer, so whichever version users move to has to be the newest first.
            if (share > next.percent) old.copy(next = next.copy(document = next.document.copy(revision = above(old)), percent = share))
            else old.copy(published = old.published.copy(revision = above(old)), next = next.copy(percent = share))
        } != null
    }

    /** See [Rollouts.finish]. */
    public suspend fun finish(id: String, by: String = "server"): Boolean = edit(id, "finish", by, result(id), { it.published }) { old ->
        old?.next?.let { old.copy(published = it.document.copy(revision = above(old)), push = it.push, next = null) }
    } != null

    /** See [Rollouts.rollback]. */
    public suspend fun rollback(id: String, by: String = "server", reason: String = ""): Boolean = rollback(id, null, by, reason)

    private suspend fun rollback(id: String, token: String?, by: String, reason: String) = edit(id, "rollback", by, listOf(reason, result(id)).filter { it.isNotEmpty() }.joinToString(" ")) { old ->
        old?.takeIf { it.next != null && (token == null || it.next.token == token) }?.let { it.copy(published = it.published.copy(revision = above(it)), next = null) }
    } != null

    /** The people of a test are forgotten when it ends, so the history keeps what came out. */
    private suspend fun result(id: String) = status(id)?.test?.summary().orEmpty()

    /** See [Rollouts.reached]. The count follows with the next [sync]. */
    public fun reached(goal: String, userId: String) {
        val now = clock()
        local.reach(goal, userId).forEach { (_, token) -> elsewhere.update { all -> val old = all[token as String].orEmpty(); if (old.size >= Rollouts.SAMPLE) all else all + (token to old + (userId to now)) } }
    }

    /**
     * Gives everyone [document] at the time [at], in epoch milliseconds. With [until], the version from before returns then. It replaces an
     * earlier plan for this screen that has not begun.
     *
     * Any server that calls [sync] begins and ends it. If none was running at that time, the first one to start does. A version that is
     * published while a plan runs replaces the planned one, and still ends when planned.
     */
    public suspend fun schedule(document: Document, at: Long, until: Long? = null, by: String = "server") {
        require(until == null || until > maxOf(at, clock())) { "A plan has to end after it begins, and in the future" }
        val saved = checkNotNull(edit(document.id, "plan", by, time(at) + until?.let { " – ${time(it)}" }.orEmpty(), { it.plan?.document }) { old ->
            check(old?.next == null) { "'${document.id}' has a rollout. End it before planning a version" }
            check(old?.plan?.back == null) { "Another planned version is showing now. End it first" }
            old?.copy(plan = SavedPlan(document.copy(revision = above(old)), at, until, by))
        }) { "Publish a version of '${document.id}' before planning the next one" }
        saved.plan?.let { turn(document.id, it) }
    }

    /** Drops a plan. If it has begun, the version that shows now stays for good. Returns false if there is none. */
    public suspend fun cancelSchedule(id: String, by: String = "server"): Boolean = edit(id, "unplan", by) { old -> old?.takeIf { it.plan != null }?.copy(plan = null) } != null

    /** Ends a plan that has begun, and brings the version from before back now. Returns false if none has. */
    public suspend fun endSchedule(id: String, by: String = "server"): Boolean = end(id, by, null)

    private suspend fun end(id: String, by: String, plan: SavedPlan?) = edit(id, "end", by, about = { it.published }) { old ->
        old?.plan?.takeIf { plan == null || it == plan }?.back?.let { old.copy(published = it.copy(revision = above(old)), plan = null) }
    } != null

    /** Does what is due. Every server tries, and the store lets one of them. */
    private suspend fun turn(id: String, plan: SavedPlan) {
        val now = clock(); val over = plan.until != null && now >= plan.until
        when {
            plan.back != null -> if (over) end(id, plan.by, plan)
            over -> edit(id, "miss", plan.by) { old -> old?.takeIf { it.plan == plan }?.copy(plan = null) }
            now >= plan.at -> edit(id, "begin", plan.by, about = { it.published }) { old ->
                old?.takeIf { it.plan == plan }?.copy(published = plan.document.copy(revision = above(old)), plan = if (plan.until == null) null else plan.copy(back = old.published))
            }
        }
    }

    /** Who changed the screen, the newest first. */
    public suspend fun history(id: String, limit: Int = 50): List<ScreenEvent> = store.history(id, limit)

    /** The rollout for a screen with the counts of all servers, or null if none is running. */
    public suspend fun status(id: String): RolloutStatus? {
        val next = seen.value[id]?.next ?: return null; val count = count(id, next.token)
        return count.status(next.document, next.percent, next.goal)
    }

    /** See [Rollouts.problem]. */
    public suspend fun problem(report: ProblemReport, userId: String): Boolean {
        val id = report.screen; val next = seen.value[id]?.next ?: return false
        local.problem(report, userId)
        if (local.person(id, next.token, userId)?.failing != true) return false
        val now = count(id, next.token); val rule = guard ?: return false
        if (now.failing < rule.minFailing || now.failing < now.served * rule.maxFailing) return false
        val why = "${now.failing} of ${now.served} people had a problem. The last one: ${report.message}"
        if (!rollback(id, next.token, "weft", why)) return false
        onRollback(id, why)
        return true
    }

    private suspend fun count(id: String, token: String): RolloutCount {
        val mine = local.changed(id, token); val others = elsewhere.value[token].orEmpty(); val now = clock()
        val result = store.count(id, token, others.mapValues { Participant(reached = true, seen = false) } + mine)
        local.sent(id, token, mine)
        // The server that showed them the screen may not have said so yet, so these are sent for a few seconds.
        if (elsewhere.value.isNotEmpty()) elsewhere.update { all ->
            val running = seen.value.values.mapNotNullTo(mutableSetOf()) { it.next?.token }
            all.filterKeys { it in running }.mapValues { (t, who) -> if (t == token) who.filter { (user, at) -> others[user] != at || now - at < 10_000 } else who }.filterValues { it.isNotEmpty() }
        }
        return result
    }

    /** Repeats [change] on the newest version until no other server was faster. A null result means there is nothing to change. */
    private suspend fun edit(id: String, action: String, by: String, detail: String = "", about: (SavedScreen) -> Document? = { null }, change: (SavedScreen?) -> SavedScreen?): SavedScreen? {
        repeat(20) {
            val old = store.load(id); val new = change(old) ?: return null.also { old?.let { show(it) } }
            if (new === old) return old.also { show(it) }
            val saved = new.copy(version = (old?.version ?: 0) + 1)
            if (store.save(saved, ScreenEvent(id, action, by, clock(), detail, about(saved)))) return saved.also { show(it) }
        }
        error("'$id' kept changing on other servers")
    }

    // One at a time, so an older version that arrives late cannot replace a newer one.
    private suspend fun show(screen: SavedScreen): Unit = showing.withLock {
        if ((seen.value[screen.id]?.version ?: 0) >= screen.version) return@withLock
        local.restore(screen)
        seen.value += screen.id to screen
    }

    private fun above(old: SavedScreen?) = maxOf(clock(), (old?.published?.revision ?: 0) + 1, (old?.next?.document?.revision ?: 0) + 1, (old?.plan?.document?.revision ?: 0) + 1)
    // JavaScript writes 30 where the others write 30.0.
    private fun percentText(share: Double) = "${share.toString().removeSuffix(".0")}%"
    private fun time(at: Long) = kotlin.time.Instant.fromEpochMilliseconds(at).toString()
    private fun checked(percent: Number) = percent.toDouble().also { require(it in 0.0..100.0) { "A percentage is between 0 and 100" } }
}
