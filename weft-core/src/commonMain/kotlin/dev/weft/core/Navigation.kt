package dev.weft.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject

public fun interface DocumentLoader {
    /** Returns the raw payload: a document, or a [SignedEnvelope] when the repository has a verifier. */
    public suspend fun load(route: String, params: Map<String, Any?>): String
}

/** Where a loaded document came from, so the UI can say it is stale. */
public enum class Origin { Network, Cache, Bundled }
public data class Loaded(val document: Document, val origin: Origin)

/**
 * Stale-while-revalidate documents. The last good copy shows at once, the network refreshes it, and a payload
 * that is broken, unsigned or unsupported never replaces one that works.
 */
public class DocumentRepository(
    private val loader: DocumentLoader,
    private val storage: Storage = MemoryStorage(),
    private val verifier: DocumentVerifier? = null,
    private val capabilities: Capabilities? = null,
    /** Shipped with the app for the first launch without a connection. */
    private val bundled: Map<String, Document> = emptyMap(),
    /** Skips the network while a cached copy is younger than this. */
    private val freshMs: Long = 0,
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    @Serializable private data class Cached(val at: Long, val payload: String)

    private fun key(route: String, params: Map<String, Any?>) = "weft.doc.$route" + if (params.isEmpty()) "" else "?" + params.toList().sortedBy { it.first }.toMap().toJson()

    private suspend fun open(route: String, payload: String, cached: Boolean): Document {
        val document = verifier?.check(payload, route, allowExpired = cached) ?: Document.decode(payload)
        capabilities?.missing(document)?.takeIf { it.isNotEmpty() }?.let { throw WeftException("This app version does not support: ${it.joinToString()}") }
        // Only now, or a screen this build refuses would make the saved copy look out of date.
        verifier?.accept(document)
        return document
    }

    /** Emits the cached copy when there is one, then the fresh copy. Throws only if there is nothing to show. */
    public fun load(route: String, params: Map<String, Any?> = emptyMap(), onError: (Exception) -> Unit = {}): Flow<Loaded> = flow {
        val key = key(route, params)
        val stored = storage.read(key)?.let { runCatching { WeftJson.decodeFromString(Cached.serializer(), it) }.getOrNull() }
        val old = stored?.let { s -> try { open(route, s.payload, cached = true) } catch (_: WeftException) { storage.write(key, null); null } }
        val shown = old?.let { Loaded(it, Origin.Cache) } ?: bundled[route]?.let { Loaded(it, Origin.Bundled) }
        shown?.let { emit(it) }
        if (old != null && clock() - stored.at < freshMs) return@flow
        val fresh = try {
            val payload = loader.load(route, params)
            open(route, payload, cached = false).also { storage.write(key, WeftJson.encodeToString(Cached.serializer(), Cached(clock(), payload))) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (shown == null) throw e
            onError(e)
            null
        }
        if (fresh != null) emit(Loaded(fresh, Origin.Network))
    }

    /** Keeps what a live change made of a screen, for the next start without a network. A signed screen cannot be kept: its signature is for the old one. */
    internal suspend fun keep(route: String, params: Map<String, Any?>, document: Document) {
        if (verifier != null) return
        try { storage.write(key(route, params), WeftJson.encodeToString(Cached.serializer(), Cached(clock(), document.encode()))) }
        catch (e: CancellationException) { throw e } catch (_: Exception) { /* The change shows, and the older copy still works. */ }
    }

    /** What this app version cannot render in [document]. */
    internal fun missing(document: Document): List<String> = capabilities?.missing(document).orEmpty()

    /** Warms the cache for a screen the user is likely to open. */
    public suspend fun prefetch(route: String, params: Map<String, Any?> = emptyMap()) { load(route, params).catch { }.collect { } }
}

public sealed interface ScreenStatus {
    public data object Loading : ScreenStatus
    public data class Ready(val session: WeftSession, val origin: Origin) : ScreenStatus
    public data class Failed(val message: String) : ScreenStatus
}

public class Screen internal constructor(public val key: Int, public val route: String, public val params: Map<String, Any?>) {
    internal val mutable = MutableStateFlow<ScreenStatus>(ScreenStatus.Loading)
    internal var job: Job? = null
    public val status: StateFlow<ScreenStatus> get() = mutable
}

/** Live updates for the screen the user is looking at. */
public fun interface LiveSource {
    /**
     * Patches for a screen. Call [revision] on every connection and send it, so the server can answer with whatever
     * the client missed. Completing the flow means this screen has no live updates.
     */
    public fun patches(route: String, params: Map<String, Any?>, revision: () -> Long): Flow<Patch>
}

/** Back stack of server-driven screens. Handles `navigate` and `back`; other effects go to your [HostBridge]. */
public class Router(
    private val repository: DocumentRepository,
    start: String,
    private val scope: CoroutineScope,
    config: WeftConfig,
    startParams: Map<String, Any?> = emptyMap(),
    /** Return true for routes that belong to native screens. */
    private val native: (Effect.Navigate) -> Boolean = { false },
    /** A value from [save], to reopen the screens the user had before the system closed the app. */
    restored: String? = null,
    /** Keeps the top screen up to date. Screens below it catch up when the user returns. */
    private val live: LiveSource? = null,
) {
    private var nextKey = 0
    private val outer = config.host
    private val config = config.withHost { effect ->
        when (effect) {
            is Effect.Navigate -> if (native(effect)) outer.handle(effect) else { open(effect.route, effect.params, effect.replace); null }
            is Effect.PopTo -> if (popTo(effect.route)) null else outer.handle(effect)
            Effect.Reload -> { reload(); null }
            is Effect.Prefetch -> { scope.launch { repository.prefetch(effect.route, effect.params) }; null }
            Effect.Back -> if (back()) null else outer.handle(effect)
            else -> outer.handle(effect)
        }
    }
    private val stackFlow = MutableStateFlow<List<Screen>>(emptyList())
    public val stack: StateFlow<List<Screen>> get() = stackFlow
    public val canGoBack: Boolean get() = stackFlow.value.size > 1

    init {
        val saved = restored?.let { runCatching { WeftJson.decodeFromString(ListSerializer(SavedScreen.serializer()), it) }.getOrNull() }.orEmpty().takeLast(MAX_SAVED)
        if (saved.isEmpty()) open(start, startParams) else {
            stackFlow.value = saved.map { Screen(nextKey++, it.route, it.params.toValue().asMap()) }
            load(stackFlow.value.last())
        }
        if (live != null) scope.launch { stackFlow.map { it.last() }.distinctUntilChanged().collectLatest { follow(it, live) } }
    }

    private suspend fun follow(screen: Screen, live: LiveSource) {
        val session = screen.status.filterIsInstance<ScreenStatus.Ready>().first().session
        fun problem(e: Exception) = config.onProblem(session.document.value.let { Problem("Live update failed on '${screen.route}': ${e.message}", cause = e, screen = it.id, revision = it.revision, loading = true) })
        var wait = 1_000L
        while (true) {
            try {
                live.patches(screen.route, screen.params) { session.document.value.revision }.collect { patch ->
                    val current = session.document.value
                    // A refresh can overtake a patch that was already on its way.
                    if (patch.revision <= current.revision) return@collect
                    val missing = repository.missing(patch.applyTo(current))
                    if (missing.isNotEmpty()) throw WeftException("This app version does not support: ${missing.joinToString()}")
                    session.apply(patch)
                    repository.keep(screen.route, screen.params, session.document.value)
                    wait = 1_000L
                }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem(e)
                if (e is PatchException) reload(screen)
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(60_000)
        }
    }

    @Serializable private data class SavedScreen(val route: String, val params: JsonObject = JsonObject(emptyMap()))

    /** The back stack as text. Routes and parameters only; screen state belongs in `persist`. */
    public fun save(): String = WeftJson.encodeToString(ListSerializer(SavedScreen.serializer()), stackFlow.value.takeLast(MAX_SAVED).map { SavedScreen(it.route, it.params.toJson() as JsonObject) })

    /** Opens the screen [links] maps [url] to. Returns false when no pattern matches. */
    public fun openLink(url: String, links: DeepLinks): Boolean {
        val (route, params) = links.match(url) ?: return false
        open(route, params)
        return true
    }

    public fun popTo(route: String): Boolean {
        val at = stackFlow.value.indexOfLast { it.route == route }
        if (at < 0) return false
        stackFlow.value.drop(at + 1).forEach { it.close() }
        stackFlow.value = stackFlow.value.take(at + 1)
        ensureLoaded()
        return true
    }

    // Restored screens below the top load when the user returns to them.
    private fun ensureLoaded() { stackFlow.value.last().let { if (it.job == null) load(it) } }

    public fun open(route: String, params: Map<String, Any?> = emptyMap(), replace: Boolean = false) {
        val screen = Screen(nextKey++, route, params)
        val base = if (replace) stackFlow.value.dropLast(1).also { stackFlow.value.lastOrNull()?.close() } else stackFlow.value
        stackFlow.value = base + screen
        load(screen)
    }

    public fun back(): Boolean {
        if (!canGoBack) return false
        stackFlow.value.last().close()
        stackFlow.value = stackFlow.value.dropLast(1)
        ensureLoaded()
        return true
    }

    public fun reload(screen: Screen = stackFlow.value.last()) { screen.job?.cancel(); load(screen) }

    private fun load(screen: Screen) {
        screen.job = scope.launch {
            try {
                repository.load(screen.route, screen.params, onError = {
                    val open = (screen.mutable.value as? ScreenStatus.Ready)?.session?.document?.value
                    config.onProblem(Problem("Could not refresh '${screen.route}': ${it.message}", cause = it, screen = open?.id ?: screen.route, revision = open?.revision ?: 0, loading = true))
                }).collect { loaded ->
                    val current = screen.mutable.value
                    if (current is ScreenStatus.Ready) {
                        // On a reload the cached copy is no newer than what is showing.
                        if (loaded.origin != Origin.Network) return@collect
                        current.session.replace(loaded.document)
                        screen.mutable.value = current.copy(origin = loaded.origin)
                    } else {
                        val session = WeftSession(loaded.document, config, scope)
                        session.setEnv("params", screen.params)
                        session.start()
                        screen.mutable.value = ScreenStatus.Ready(session, loaded.origin)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                config.onProblem(Problem("Could not load '${screen.route}': ${e.message}", cause = e, screen = screen.route, loading = true))
                screen.mutable.value = ScreenStatus.Failed(e.message ?: "Could not load this screen")
            }
        }
    }

    private companion object { const val MAX_SAVED = 50 }

    private fun Screen.close() { job?.cancel(); (mutable.value as? ScreenStatus.Ready)?.session?.close() }
}

/**
 * Maps links to routes. `https://shop.example/item/{id}` to `item` opens `item` with `id` and any query parameters.
 * Everything in a link is chosen by whoever made it, so the server must still check access.
 */
public class DeepLinks(private val patterns: Map<String, String>) {
    public fun match(url: String): Pair<String, Map<String, Any?>>? {
        val target = split(url) ?: return null
        val query = url.substringBefore('#').substringAfter('?', "").split('&').filter { '=' in it }.take(50).associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=')) }
        for ((pattern, route) in patterns) {
            val parts = split(pattern) ?: continue
            if (parts.size != target.size) continue
            val params = mutableMapOf<String, Any?>()
            val fits = parts.indices.all { i ->
                val p = parts[i]
                if (i > 1 && p.startsWith("{") && p.endsWith("}")) { params[p.substring(1, p.length - 1)] = decode(target[i]); target[i].isNotEmpty() } else p.equals(target[i], ignoreCase = i < 2)
            }
            // Path parameters win, so a query cannot override them.
            if (fits) return route to query + params
        }
        return null
    }

    private fun split(url: String): List<String>? {
        val scheme = url.substringBefore("://", ""); if (scheme.isEmpty()) return null
        val rest = url.substringAfter("://").substringBefore('#').substringBefore('?').trimEnd('/').split('/')
        return listOf(scheme) + rest
    }

    private fun decode(s: String): String {
        if ('%' !in s && '+' !in s) return s
        val out = ArrayList<Byte>(); var i = 0
        while (i < s.length) {
            val code = if (s[i] == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (code != null) { out += code.toByte(); i += 3 } else { (if (s[i] == '+') " " else s[i].toString()).encodeToByteArray().forEach { out += it }; i++ }
        }
        return out.toByteArray().decodeToString()
    }
}
