package dev.weft.dashboard

/**
 * Keeps a [DashboardWorkspace] outside this server, so a restart loses nothing and several servers agree. See [DashboardWorkspace.connect].
 * The portal has one for each app.
 */
public interface WorkspaceStore {
    /** Saved text and its version, which starts at 1. */
    public class Saved(public val version: Long, public val data: String)
    /** Analytics that the server [source] added. [id] grows with every entry. */
    public class Entry(public val id: Long, public val source: String, public val data: String)

    public suspend fun load(part: String): Saved?
    /** Saves [data] if the stored version is still [before], which is 0 for a new part. */
    public suspend fun save(part: String, before: Long, data: String): Boolean

    /** Adds [events] analytics events, written as [data]. Whatever is older than a day, or more than [KEEP] events back, may be deleted. */
    public suspend fun append(source: String, at: Long, events: Int, data: String)
    /** Entries with an id above [after] that are not older than [since], the oldest first. */
    public suspend fun entries(after: Long, since: Long): List<Entry>

    public companion object { public const val KEEP: Int = 20_000 }
}
