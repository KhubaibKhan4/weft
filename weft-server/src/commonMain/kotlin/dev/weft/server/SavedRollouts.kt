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
    private val local = Rollouts(LiveDocuments(clock = clock), guard = null)
    private val seen = MutableStateFlow<Map<String, SavedScreen>>(emptyMap())
    private val sent = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    private val showing = Mutex()

    /** The screens this server knows. */
    public val screens: List<SavedScreen> get() = seen.value.values.toList()

    /** See [Rollouts.current]. */
    public fun current(id: String, userId: String?): Document? = local.current(id, userId)
    /** See [Rollouts.changes]. */
    public fun changes(id: String, userId: String?, revision: Long): Flow<Patch> = local.changes(id, userId, revision)
    /** See [Rollouts.included]. */
    public fun included(id: String, userId: String?): Boolean = local.included(id, userId)

    /** Loads what changed, and adds the people this server has counted. */
    public suspend fun sync() {
        store.versions().forEach { (id, version) -> if ((seen.value[id]?.version ?: 0) < version) store.load(id)?.let { show(it) } }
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
            else SavedScreen(document.copy(revision = above(old)), push, old?.next, old?.version ?: 0)
        }).published

    /**
     * Publishes [document] only if the store has no such screen yet, and returns what is published. Use it at startup for screens that people
     * change in the dashboard, where [publish] would replace their work.
     */
    public suspend fun publishFirst(document: Document, push: Set<String> = emptySet(), by: String = "server"): Document =
        checkNotNull(edit(document.id, "publish", by, about = { it.published }) { old -> old ?: SavedScreen(document.copy(revision = above(null)), push, version = 0) }).published

    /** See [Rollouts.start]. */
    public suspend fun start(document: Document, percent: Number, name: String = "next", push: Set<String> = emptySet(), by: String = "server") {
        val share = checked(percent)
        val token = "${clock()}-${kotlin.random.Random.nextLong().toULong().toString(36)}"
        checkNotNull(edit(document.id, "start", by, percentText(share), { it.next?.document }) { old ->
            old?.copy(next = SavedRollout(document.copy(revision = above(old)), share, name, push, token))
        }) { "Publish a version of '${document.id}' before rolling out the next one" }
    }

    /** See [Rollouts.percent]. */
    public suspend fun percent(id: String, percent: Number, by: String = "server"): Boolean {
        val share = checked(percent)
        return edit(id, "percent", by, percentText(share)) { old ->
            val next = old?.next ?: return@edit null
            // Clients refuse a revision that is not newer, so whichever version users move to has to be the newest first.
            if (share > next.percent) old.copy(next = next.copy(document = next.document.copy(revision = above(old)), percent = share))
            else old.copy(published = old.published.copy(revision = above(old)), next = next.copy(percent = share))
        } != null
    }

    /** See [Rollouts.finish]. */
    public suspend fun finish(id: String, by: String = "server"): Boolean = edit(id, "finish", by, about = { it.published }) { old ->
        old?.next?.let { old.copy(published = it.document.copy(revision = above(old)), push = it.push, next = null) }
    } != null

    /** See [Rollouts.rollback]. */
    public suspend fun rollback(id: String, by: String = "server", reason: String = ""): Boolean = rollback(id, null, by, reason)

    private suspend fun rollback(id: String, token: String?, by: String, reason: String) = edit(id, "rollback", by, reason) { old ->
        old?.takeIf { it.next != null && (token == null || it.next.token == token) }?.let { it.copy(published = it.published.copy(revision = above(it)), next = null) }
    } != null

    /** Who changed the screen, the newest first. */
    public suspend fun history(id: String, limit: Int = 50): List<ScreenEvent> = store.history(id, limit)

    /** The rollout for a screen with the counts of all servers, or null if none is running. */
    public suspend fun status(id: String): RolloutStatus? {
        val next = seen.value[id]?.next ?: return null; val count = count(id, next.token)
        return RolloutStatus(next.document, next.percent, count.served, count.failing)
    }

    /** See [Rollouts.problem]. */
    public suspend fun problem(report: ProblemReport, userId: String): Boolean {
        val id = report.screen; val next = seen.value[id]?.next ?: return false
        local.problem(report, userId)
        if (userId !in local.people(id, next.token).second) return false
        val now = count(id, next.token); val rule = guard ?: return false
        if (now.failing < rule.minFailing || now.failing < now.served * rule.maxFailing) return false
        val why = "${now.failing} of ${now.served} people had a problem. The last one: ${report.message}"
        if (!rollback(id, next.token, "weft", why)) return false
        onRollback(id, why)
        return true
    }

    private suspend fun count(id: String, token: String): RolloutCount {
        val (served, failing) = local.people(id, token)
        // A person who fails after being counted is sent again, under another name in this set.
        val marks = served + failing.map { "!$it" }; val new = marks - sent.value[token].orEmpty()
        val result = store.count(id, token, served.filterTo(mutableSetOf()) { it in new }, failing.filterTo(mutableSetOf()) { "!$it" in new })
        sent.update(token, marks)
        return result
    }

    private fun MutableStateFlow<Map<String, Set<String>>>.update(token: String, marks: Set<String>) {
        while (true) { val old = value; val running = seen.value.values.mapNotNullTo(mutableSetOf()) { it.next?.token }; if (compareAndSet(old, old.filterKeys { it in running } + (token to old[token].orEmpty() + marks))) return }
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

    private fun above(old: SavedScreen?) = maxOf(clock(), (old?.published?.revision ?: 0) + 1, (old?.next?.document?.revision ?: 0) + 1)
    // JavaScript writes 30 where the others write 30.0.
    private fun percentText(share: Double) = "${share.toString().removeSuffix(".0")}%"
    private fun checked(percent: Number) = percent.toDouble().also { require(it in 0.0..100.0) { "A percentage is between 0 and 100" } }
}
