package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable

/** What everyone sees of a screen, and the version some users see first. [version] rises by one with every save. */
@Serializable
public data class SavedScreen(
    val published: Document,
    val push: Set<String> = emptySet(),
    val next: SavedRollout? = null,
    val version: Long = 1,
) {
    val id: String get() = published.id
}

/** A rollout in progress. [token] tells it apart from earlier ones for the same screen. */
@Serializable
public data class SavedRollout(val document: Document, val percent: Double, val name: String, val push: Set<String> = emptySet(), val token: String)

/** Who did what to a screen. [document] is the version the change was about, when there is one. */
@Serializable
public data class ScreenEvent(val screen: String, val action: String, val by: String, val at: Long, val detail: String = "", val document: Document? = null)

/** How many people have the new version, and how many of them reported a problem. */
public data class RolloutCount(val served: Int, val failing: Int)

/** Keeps screens and rollouts outside the server, so they survive a restart and several servers agree. See [SavedRollouts]. */
public interface ScreenStore {
    /** The saved version number of every screen. Servers call this often, so keep it cheap. */
    public suspend fun versions(): Map<String, Long>
    public suspend fun load(id: String): SavedScreen?

    /**
     * Saves [screen] and [event] together, if the stored version is still the one before [SavedScreen.version]. Returns false if another
     * server was first. Nothing is saved then.
     */
    public suspend fun save(screen: SavedScreen, event: ScreenEvent): Boolean

    /** The newest changes first. */
    public suspend fun history(id: String, limit: Int = 50): List<ScreenEvent>

    /** Adds people to the count of the rollout [token], each once, and returns the totals over all servers. Everyone in [failing] is served too. */
    public suspend fun count(id: String, token: String, served: Set<String>, failing: Set<String>): RolloutCount
}

/** A store for tests, and for trying things out. It forgets everything when the process ends. */
public class MemoryScreenStore : ScreenStore {
    private val lock = Mutex()
    private val screens = mutableMapOf<String, SavedScreen>()
    private val events = mutableListOf<ScreenEvent>()
    private val people = mutableMapOf<String, MutableMap<String, Boolean>>()

    override suspend fun versions(): Map<String, Long> = lock.withLock { screens.mapValues { it.value.version } }
    override suspend fun load(id: String): SavedScreen? = lock.withLock { screens[id] }
    override suspend fun save(screen: SavedScreen, event: ScreenEvent): Boolean = lock.withLock {
        val old = screens[screen.id]
        if ((old?.version ?: 0) != screen.version - 1) return@withLock false
        if (old?.next?.token != screen.next?.token) old?.next?.let { people -= it.token }
        screens[screen.id] = screen; events += event; true
    }
    override suspend fun history(id: String, limit: Int): List<ScreenEvent> = lock.withLock { events.filter { it.screen == id }.takeLast(limit).reversed() }
    override suspend fun count(id: String, token: String, served: Set<String>, failing: Set<String>): RolloutCount = lock.withLock {
        if (screens[id]?.next?.token != token) return@withLock RolloutCount(0, 0)
        val all = people.getOrPut(token) { mutableMapOf() }
        served.forEach { if (it !in all) all[it] = false }; failing.forEach { all[it] = true }
        RolloutCount(all.size, all.count { it.value })
    }
}
