package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What everyone sees of a screen, and the version some users see first. [version] rises by one with every save. */
@Serializable
public data class SavedScreen(
    val published: Document,
    val push: Set<String> = emptySet(),
    val next: SavedRollout? = null,
    val version: Long = 1,
    val plan: SavedPlan? = null,
    /** Nobody gets it. See [SavedRollouts.takeOffline]. */
    val offline: Boolean = false,
) {
    val id: String get() = published.id
}

/**
 * A version that everyone, or an [audience], gets at the time [at], in epoch milliseconds. If there is an [until], the version from before
 * returns then. [back] is that version, once the plan has begun.
 */
@Serializable
public data class SavedPlan(val document: Document, val at: Long, val until: Long? = null, val by: String = "server", val back: Document? = null, val push: Set<String> = emptySet(), val audience: Audience? = null)

/** A rollout in progress. [token] tells it apart from earlier ones for the same screen. */
@Serializable
public data class SavedRollout(val document: Document, val percent: Double, val name: String, val push: Set<String> = emptySet(), val token: String, /** What a test is about. See [Rollouts.start]. */ val goal: String? = null, val audience: Audience? = null)

/** Who did what to a screen. [document] is the version the change was about, when there is one. */
@Serializable
public data class ScreenEvent(val screen: String, val action: String, val by: String, val at: Long, val detail: String = "", val document: Document? = null)

/** A change that nobody sees yet. [text] is the screen as JSON, and may be broken while someone works on it. */
@Serializable
public data class ScreenDraft(val screen: String, val text: String, val by: String, val at: Long, /** Rises by one with every save. */ val version: Long = 1, /** Everyone who changed it. */ val authors: Set<String> = emptySet())

/** What someone said about a draft. It is deleted together with the draft. */
@Serializable
public data class DraftNote(val screen: String, val by: String, val at: Long, val kind: Kind, val text: String = "", /** A fingerprint of the draft that was approved. */ val approves: String? = null) {
    @Serializable
    public enum class Kind { @SerialName("comment") Comment, @SerialName("ask") AskForReview, @SerialName("approve") Approve, @SerialName("changes") AskForChanges }
}

/** How many people have the new version, reported a problem with it, or [reached] the goal of a test. In a test, [old] people have the old version. */
public data class RolloutCount(val served: Int, val failing: Int, val reached: Int = 0, val old: Int = 0, val oldReached: Int = 0)

/** What is known of one person in a rollout. It only grows: a store never takes back that someone had a problem or reached a goal. */
public data class Participant(
    /** Has the published version. Only tests count these people. */
    val old: Boolean = false,
    val failing: Boolean = false,
    val reached: Boolean = false,
    /** False if this server did not show them the screen. The store then adds to a person it already has, and leaves out anyone else. */
    val seen: Boolean = true,
)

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

    /** The newest changes of all screens whose name begins with [prefix], the newest first. */
    public suspend fun recent(limit: Int = 100, prefix: String = ""): List<ScreenEvent>

    /** Adds [people], by their user id, to the count of the rollout [token], each once, and returns the totals over all servers. */
    public suspend fun count(id: String, token: String, people: Map<String, Participant>): RolloutCount

    /** All drafts, by the name of their screen. */
    public suspend fun drafts(): List<ScreenDraft>
    public suspend fun draft(id: String): ScreenDraft?

    /** Saves [draft] if the stored version is still the one before [ScreenDraft.version]. Returns false if someone else saved in between. */
    public suspend fun saveDraft(draft: ScreenDraft): Boolean

    /** Deletes the draft, and the notes about it, if it still has this [version]. */
    public suspend fun deleteDraft(id: String, version: Long): Boolean

    /** What was said about the draft of [screen], or about all drafts, the oldest first. */
    public suspend fun notes(screen: String? = null): List<DraftNote>

    /** Returns false if the screen has no draft. */
    public suspend fun addNote(note: DraftNote): Boolean
}

/** A store for tests, and for trying things out. It forgets everything when the process ends. */
public class MemoryScreenStore : ScreenStore {
    private val lock = Mutex()
    private val screens = mutableMapOf<String, SavedScreen>()
    private val events = mutableListOf<ScreenEvent>()
    private val drafts = mutableMapOf<String, ScreenDraft>()
    private val notes = mutableListOf<DraftNote>()
    private val people = mutableMapOf<String, MutableMap<String, Participant>>()

    override suspend fun versions(): Map<String, Long> = lock.withLock { screens.mapValues { it.value.version } }
    override suspend fun load(id: String): SavedScreen? = lock.withLock { screens[id] }
    override suspend fun save(screen: SavedScreen, event: ScreenEvent): Boolean = lock.withLock {
        val old = screens[screen.id]
        if ((old?.version ?: 0) != screen.version - 1) return@withLock false
        if (old?.next?.token != screen.next?.token) old?.next?.let { people -= it.token }
        screens[screen.id] = screen; events += event; true
    }
    override suspend fun history(id: String, limit: Int): List<ScreenEvent> = lock.withLock { events.filter { it.screen == id }.takeLast(limit).reversed() }
    override suspend fun recent(limit: Int, prefix: String): List<ScreenEvent> = lock.withLock { events.filter { it.screen.startsWith(prefix) }.takeLast(limit).reversed() }
    override suspend fun count(id: String, token: String, people: Map<String, Participant>): RolloutCount = lock.withLock {
        if (screens[id]?.next?.token != token) return@withLock RolloutCount(0, 0)
        val all = this.people.getOrPut(token) { mutableMapOf() }
        people.forEach { (who, p) -> val old = all[who]; if (old != null) all[who] = old.copy(failing = old.failing || p.failing, reached = old.reached || p.reached) else if (p.seen) all[who] = p }
        all.values.fold(RolloutCount(0, 0)) { sum, p -> sum.plus(p, 1) }
    }
    override suspend fun drafts(): List<ScreenDraft> = lock.withLock { drafts.values.sortedBy { it.screen } }
    override suspend fun draft(id: String): ScreenDraft? = lock.withLock { drafts[id] }
    override suspend fun saveDraft(draft: ScreenDraft): Boolean = lock.withLock { ((drafts[draft.screen]?.version ?: 0) == draft.version - 1).also { if (it) drafts[draft.screen] = draft } }
    override suspend fun deleteDraft(id: String, version: Long): Boolean = lock.withLock { (drafts[id]?.version == version).also { if (it) { drafts -= id; notes.removeAll { n -> n.screen == id } } } }
    override suspend fun notes(screen: String?): List<DraftNote> = lock.withLock { notes.filter { screen == null || it.screen == screen } }
    override suspend fun addNote(note: DraftNote): Boolean = lock.withLock { (note.screen in drafts).also { if (it) notes += note } }
}
