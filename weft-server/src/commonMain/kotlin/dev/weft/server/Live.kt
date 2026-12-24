package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.flow.*

/**
 * The current version of each screen, and the patches that bring clients up to date. It knows nothing about HTTP:
 * serve [current] for a screen, and send [changes] over server-sent events or a socket.
 *
 * It holds documents in memory. With several servers, publish the same document on each of them.
 */
public class LiveDocuments(
    /** Old versions to keep per screen. A client further behind receives the whole screen as one patch. */
    private val history: Int = 20,
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    private data class Entry(val versions: List<Document>, val push: Set<String>)

    private val entries = MutableStateFlow<Map<String, Entry>>(emptyMap())

    public fun current(key: String): Document? = entries.value[key]?.versions?.last()

    /**
     * Makes [document] the current version and returns it with its new revision, or returns the existing version if
     * nothing changed. Revisions come from the clock, so they keep rising after a restart, which signed clients require.
     *
     * New values in `state` reach only users who have not changed them. List the paths the server owns, such as a like
     * count, in [push] to overwrite what the client has. Give screens that differ per user their own [key].
     */
    public fun publish(document: Document, push: Set<String> = emptySet(), key: String = document.id): Document = publish(document, push, key, after = 0)

    /** The new revision is also higher than [after]. */
    internal fun publish(document: Document, push: Set<String>, key: String, after: Long): Document {
        lateinit var result: Document
        entries.update { all ->
            val old = all[key]; val last = old?.versions?.last()
            if (last != null && last == document.copy(revision = last.revision) && old.push == push) { result = last; return@update all }
            result = document.copy(revision = maxOf(clock(), (last?.revision ?: 0) + 1, after + 1))
            all + (key to Entry((old?.versions.orEmpty() + result).takeLast(history.coerceAtLeast(1)), push))
        }
        return result
    }

    /** Gives the current version a revision above [after], for clients that come from another version of the screen. */
    internal fun lift(key: String, after: Long) = entries.update { all ->
        val old = all[key]; val last = old?.versions?.last()
        if (last == null || last.revision > after) all else all + (key to old.copy(versions = (old.versions + last.copy(revision = maxOf(clock(), after + 1))).takeLast(history.coerceAtLeast(1))))
    }

    /** Shows [document] with the revision it already has. An older one than the current is ignored. */
    internal fun restore(document: Document, push: Set<String>, key: String) = entries.update { all ->
        val old = all[key]; val last = old?.versions?.last()
        if (last != null && last.revision >= document.revision) all else all + (key to Entry((old?.versions.orEmpty() + document).takeLast(history.coerceAtLeast(1)), push))
    }

    /** Whether [revision] is one that clients of [key] may still have. */
    internal fun has(key: String, revision: Long): Boolean = entries.value[key]?.versions.orEmpty().any { it.revision == revision }

    /** Emits now and after every change. */
    internal val updates: Flow<Any?> get() = entries

    public fun remove(key: String) { entries.update { it - key } }

    /** What a client at [revision] is missing, or null if it is up to date. */
    public fun patch(key: String, revision: Long): Patch? = entries.value[key]?.patch(revision)

    /** Everything a client at [revision] has missed, then every later change. */
    public fun changes(key: String, revision: Long): Flow<Patch> = flow {
        var seen = revision
        entries.map { it[key] }.distinctUntilChanged().collect { entry ->
            entry?.patch(seen)?.let { emit(it) }
            entry?.let { seen = it.versions.last().revision }
        }
    }

    private fun Entry.patch(revision: Long): Patch? {
        val new = versions.last()
        if (new.revision == revision) return null
        val old = versions.find { it.revision == revision }
        val patch = if (old != null) Diff.between(old, new) else Diff.full(revision, new)
        val values = push.flatMap { p ->
            val path = StatePath.parse(p)
            val after = new.state.toValue().getPath(path)
            if (old == null) listOf(op(path, after)) else changed(path, old.state.toValue().getPath(path), after)
        }
        return patch.copy(ops = patch.ops + values)
    }

    /** The smallest set of writes, so a push does not undo what the user is doing next to it. */
    private fun changed(at: StatePath, a: Any?, b: Any?): List<PatchOp> = when {
        a == b -> emptyList()
        a is Map<*, *> && b is Map<*, *> && a.keys == b.keys -> b.flatMap { (k, v) -> changed(at + StatePath(listOf(k.toString())), a[k], v) }
        a is List<*> && b is List<*> && a.size == b.size -> b.flatMapIndexed { i, v -> changed(at + StatePath(listOf("$i")), a[i], v) }
        else -> listOf(op(at, b))
    }

    // Pointer form, because a key may contain a dot.
    private fun op(at: StatePath, value: Any?) =
        PatchOp.State(at.segments.joinToString("") { "/" + it.replace("~", "~0").replace("/", "~1") }, value.toJson())
}
