package dev.weft.core

import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement

@Serializable
public data class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

public data class HttpResponse(val status: Int, val body: String = "", val headers: Map<String, String> = emptyMap()) {
    val isSuccess: Boolean get() = status in 200..299
}

/** Thrown by a [Transport] when the server could not be reached, as opposed to answering with an error. */
public class OfflineException(message: String = "The network is unavailable", cause: Throwable? = null) : WeftException(message, cause)

public fun interface Transport {
    public suspend fun send(request: HttpRequest): HttpResponse

    /** Sends [file] as the form field [field], and calls [onProgress] with a value from 0 to 1 when the platform knows it. */
    public suspend fun upload(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit = {}): HttpResponse =
        throw WeftException("This transport cannot upload files")

    public companion object {
        public val None: Transport = Transport { throw OfflineException("No transport is configured") }
    }
}

/** Small key-value store. Back it with DataStore, NSUserDefaults, localStorage or a file. */
public interface Storage {
    public suspend fun read(key: String): String?
    public suspend fun write(key: String, value: String?)
}

public class MemoryStorage : Storage {
    private val values = mutableMapOf<String, String>()
    override suspend fun read(key: String): String? = values[key]
    override suspend fun write(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
}

/** Everything the UI asks the app to do. Return values become `result` in the action chain. */
public fun interface HostBridge {
    public suspend fun handle(effect: Effect): Any?

    public companion object {
        public val None: HostBridge = HostBridge { null }
    }
}

public sealed interface Effect {
    public data class Navigate(val route: String, val params: Map<String, Any?>, val replace: Boolean) : Effect
    public data object Back : Effect
    /** Go back until [route] is on top. */
    public data class PopTo(val route: String) : Effect
    /** Fetch the current screen again. */
    public data object Reload : Effect
    /** Warm the cache for a screen the user is likely to open. */
    public data class Prefetch(val route: String, val params: Map<String, Any?>) : Effect
    public data class OpenUrl(val url: String) : Effect
    public data class Copy(val text: String) : Effect
    public data class Share(val text: String) : Effect
    public data class Haptic(val kind: String) : Effect
    public data class Emit(val name: String, val payload: Map<String, Any?>) : Effect
}

/** One-off requests to the renderer. They are dropped when no renderer is listening. */
public sealed interface UiCommand {
    public data class ScrollTo(val id: String) : UiCommand
    public data class Focus(val id: String) : UiCommand
    /** Spoken by screen readers. */
    public data class Announce(val text: String) : UiCommand
}

public data class AnalyticsEvent(val name: String, val params: Map<String, Any?>, val screen: String, val revision: Long)

/** What server-sent UI may do on this device. Deny by default for hosts, schemes and custom effects you did not list. */
public data class Policy(
    /** Hosts `request` and `sources` may call, besides the configured base URL. `*.example.com` matches subdomains. */
    val allowedHosts: Set<String> = emptySet(),
    val openUrlSchemes: Set<String> = setOf("https", "mailto", "tel"),
    /** Null allows every registered action. */
    val allowedActions: Set<String>? = null,
    val minTimerMs: Long = 100,
    val maxRetries: Int = 5,
    /** The largest file a screen may ask for. A file is held in memory while it is sent. */
    val maxUploadBytes: Long = 20_000_000,
)

public class PolicyException(message: String) : WeftException(message)

public data class ParsedUrl(val scheme: String, val host: String, val port: Int?) {
    public companion object {
        /** Deliberately strict: rejects the ambiguous forms that make two URL parsers disagree on the host. */
        public fun parse(url: String): ParsedUrl? {
            if (url.any { it <= ' ' || it == '\\' || it == '\u007f' }) return null
            val scheme = url.substringBefore("://", "").lowercase()
            if (scheme.isEmpty() || !scheme.all { it.isLetterOrDigit() || it in "+-." }) return null
            val authority = url.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
            if ('@' in authority || '%' in authority || '[' in authority) return null
            val host = authority.substringBefore(':').lowercase().removeSuffix(".")
            val portText = authority.substringAfter(':', "")
            val port = if (portText.isEmpty()) null else portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            if (host.isEmpty() || !host.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' }) return null
            return ParsedUrl(scheme, host, port)
        }
    }
}

/** Resolves [url] against [baseUrl] and enforces the host allowlist. */
public fun Policy.resolveRequestUrl(url: String, baseUrl: String?): String {
    val base = baseUrl?.let { ParsedUrl.parse(it) ?: throw PolicyException("Invalid base URL") }
    if (url.startsWith("/") && !url.startsWith("//")) {
        if (base == null) throw PolicyException("Relative URL \"$url\" needs a base URL")
        if ('\\' in url) throw PolicyException("Invalid URL")
        return baseUrl.trimEnd('/') + url
    }
    val parsed = ParsedUrl.parse(url) ?: throw PolicyException("Invalid URL \"$url\"")
    if (base != null && parsed == base) return url
    if (parsed.scheme != "https") throw PolicyException("Only https requests are allowed outside the base URL")
    val allowed = allowedHosts.any { if (it.startsWith("*.")) parsed.host.endsWith(it.drop(1)) else parsed.host == it }
    if (!allowed) throw PolicyException("Host \"${parsed.host}\" is not allowed")
    return url
}

@Serializable
public data class PendingRequest(val id: String, val request: HttpRequest, val createdAt: Long, val attempts: Int = 0, val file: PendingFile? = null)

public data class FlushResult(val sent: Int, val rejected: List<PendingRequest>, val remaining: Int)

/**
 * Mutations made offline. They survive restarts, replay in order, and carry an `Idempotency-Key`
 * so the server can discard a duplicate when a reply was lost.
 */
public class OfflineQueue(
    private val storage: Storage,
    private val transport: Transport,
    private val clock: () -> Long,
    private val maxAttempts: Int = 8,
) {
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val flushing = kotlinx.coroutines.sync.Mutex()

    public suspend fun pending(): List<PendingRequest> =
        storage.read(KEY)?.let { runCatching { WeftJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()

    private val settledFlow = MutableSharedFlow<Settled>(extraBufferCapacity = 64)
    /** Each request that leaves the queue, as it happens. */
    public val settled: SharedFlow<Settled> get() = settledFlow

    public suspend fun enqueue(request: HttpRequest): PendingRequest = enqueue(request, null, "")

    /** Queues a request that carries [file] as the form field [field]. */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    public suspend fun enqueue(request: HttpRequest, file: PickedFile?, field: String): PendingRequest = locked {
        val id = request.headers[IDEMPOTENCY_HEADER] ?: randomId()
        val item = PendingRequest(id, request.copy(headers = request.headers + (IDEMPOTENCY_HEADER to id)), clock(), file = file?.let { PendingFile(it.name, it.type, field) })
        // The bytes come first, so the queue never names a file that is not there.
        if (file != null) storage.write(FILE + id, kotlin.io.encoding.Base64.encode(file.bytes))
        try { save(pending() + item) } catch (e: Exception) { if (file != null) storage.write(FILE + id, null); throw e }
        item
    }

    /** Takes a request out of the queue. One that is being sent right now may still arrive. */
    public suspend fun remove(id: String): Unit = locked { drop(id) }

    private suspend fun drop(id: String) {
        val all = pending(); val item = all.find { it.id == id } ?: return
        save(all - item)
        if (item.file != null) storage.write(FILE + id, null)
    }

    /** Null when the file is gone, which no later attempt can fix. */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private suspend fun deliver(item: PendingRequest): HttpResponse? {
        val file = item.file ?: return transport.send(item.request)
        val bytes = storage.read(FILE + item.id)?.let { runCatching { kotlin.io.encoding.Base64.decode(it) }.getOrNull() } ?: return null
        return transport.upload(item.request, PickedFile(file.name, file.type, bytes), file.field)
    }

    /** Sends in order. Stops at the first request that cannot reach the server, so ordering holds. */
    public suspend fun flush(): FlushResult {
        if (!flushing.tryLock()) return FlushResult(0, emptyList(), pending().size)
        try {
            var sent = 0
            val rejected = mutableListOf<PendingRequest>()
            while (true) {
                val next = pending().firstOrNull() ?: break
                val response = try { deliver(next) } catch (_: OfflineException) { break }
                if (response == null) {
                    rejected += next
                    locked { drop(next.id) }; settledFlow.tryEmit(Settled(next.id, null))
                } else if (response.isSuccess) {
                    sent++
                    locked { drop(next.id) }; settledFlow.tryEmit(Settled(next.id, response))
                } else if ((response.status in 400..499 && response.status !in RETRYABLE) || next.attempts + 1 >= maxAttempts) {
                    rejected += next
                    locked { drop(next.id) }; settledFlow.tryEmit(Settled(next.id, response))
                } else {
                    locked { save(pending().map { if (it.id == next.id) it.copy(attempts = it.attempts + 1) else it }) }
                    break
                }
            }
            return FlushResult(sent, rejected, pending().size)
        } finally {
            flushing.unlock()
        }
    }

    private suspend fun save(items: List<PendingRequest>) =
        storage.write(KEY, if (items.isEmpty()) null else WeftJson.encodeToString(SERIALIZER, items))

    private suspend fun <T> locked(block: suspend () -> T): T {
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }

    public companion object {
        public const val IDEMPOTENCY_HEADER: String = "Idempotency-Key"
        internal val RETRYABLE = setOf(408, 425, 429)
        private const val KEY = "weft.queue"
        private const val FILE = "weft.upload."
        private val SERIALIZER = ListSerializer(PendingRequest.serializer())
    }
}

internal fun randomId(): String {
    val bytes = kotlin.random.Random.nextBytes(16)
    return bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}

/** Deterministic assignment: the same user always gets the same variant, on every platform. */
public fun Experiment.assign(name: String, userId: String): String? {
    val ordered = variants.filterValues { it > 0 }.toList().sortedBy { it.first }
    val total = ordered.sumOf { it.second }
    if (total == 0) return null
    var bucket = (murmur3("$salt:$name:$userId".encodeToByteArray()).toLong() and 0xffffffffL) % total
    for ((variant, weight) in ordered) { if (bucket < weight) return variant; bucket -= weight }
    return ordered.last().first
}

internal fun murmur3(data: ByteArray): Int {
    val c1 = 0xcc9e2d51.toInt(); val c2 = 0x1b873593
    var h = 0
    val blocks = data.size / 4
    for (i in 0 until blocks) {
        var k = 0
        for (b in 3 downTo 0) k = (k shl 8) or (data[i * 4 + b].toInt() and 0xff)
        h = h xor ((k * c1).rotateLeft(15) * c2)
        h = h.rotateLeft(13) * 5 + 0xe6546b64.toInt()
    }
    var k = 0
    for (b in data.size - 1 downTo blocks * 4) k = (k shl 8) or (data[b].toInt() and 0xff)
    h = h xor ((k * c1).rotateLeft(15) * c2)
    h = h xor data.size
    h = (h xor (h ushr 16)) * 0x85ebca6b.toInt()
    h = (h xor (h ushr 13)) * 0xc2b2ae35.toInt()
    return h xor (h ushr 16)
}

/** Looks strings up by locale (`ur-PK`, then `ur`, then `en`, then the first language there is) and picks the CLDR plural form for `count`. */
public class Translator(private val strings: Map<String, Map<String, String>>, private val locale: String) {
    private val chain = listOfNotNull(locale, locale.substringBefore('-'), "en", strings.keys.firstOrNull()).distinct()

    public fun translate(key: String, args: Map<String, Any?> = emptyMap()): String {
        val count = args["count"].asNumber()
        for (candidate in chain) {
            val table = strings[candidate] ?: continue
            val text = count?.let { table["$key.${pluralCategory(candidate, it)}"] ?: table["$key.other"] } ?: table[key] ?: continue
            return Regex("\\{(\\w+)\\}").replace(text) { m -> if (m.groupValues[1] in args) args[m.groupValues[1]].asText() else m.value }
        }
        return key
    }
}

internal fun pluralCategory(locale: String, n: Double): String {
    val whole = n == kotlin.math.floor(n)
    val i = kotlin.math.abs(n).toLong()
    val mod10 = i % 10; val mod100 = i % 100
    return when (locale.substringBefore('-')) {
        "ja", "ko", "zh", "vi", "th", "id", "ms" -> "other"
        "fr", "pt" -> if (i <= 1) "one" else "other"
        "hi", "bn", "fa" -> if (i == 0L || n == 1.0) "one" else "other"
        "ru", "uk", "be" -> when {
            !whole -> "other"
            mod10 == 1L && mod100 != 11L -> "one"
            mod10 in 2..4 && mod100 !in 12..14 -> "few"
            else -> "many"
        }
        "pl" -> when {
            !whole -> "other"
            i == 1L -> "one"
            mod10 in 2..4 && mod100 !in 12..14 -> "few"
            else -> "many"
        }
        "cs", "sk" -> when { !whole -> "many"; i == 1L -> "one"; i in 2..4 -> "few"; else -> "other" }
        "ar" -> when {
            !whole -> "other"
            i == 0L -> "zero"; i == 1L -> "one"; i == 2L -> "two"
            mod100 in 3..10 -> "few"; mod100 in 11..99 -> "many"
            else -> "other"
        }
        else -> if (n == 1.0) "one" else "other"
    }
}

/** One step in the session's history, with the state right after it. */
public data class TraceEntry(val index: Int, val at: Long, val kind: String, val label: String, val state: SessionState)

/** Bounded history behind the inspector and time travel. Labels are already redacted. */
public class Recorder(private val capacity: Int = 300) {
    private val flow = kotlinx.coroutines.flow.MutableStateFlow<List<TraceEntry>>(emptyList())
    public val entries: kotlinx.coroutines.flow.StateFlow<List<TraceEntry>> get() = flow
    private var next = 0
    internal fun record(at: Long, kind: String, label: String, state: SessionState) {
        flow.value = (flow.value + TraceEntry(next++, at, kind, label, state)).takeLast(capacity)
    }
}

/** Something that went wrong on [screen]. The message never contains sensitive values. */
public data class Problem(
    val message: String, val nodeId: String? = null, val cause: Throwable? = null, val screen: String? = null,
    /** The revision the user has open, or 0 when the screen did not open. */
    val revision: Long = 0,
    /** True when getting a screen, or a newer version of it, failed. The [revision] the user has is not to blame. */
    val loading: Boolean = false,
)

/** The screen a user is looking at. With both values, your server can find exactly what they saw. */
public data class ShownScreen(val id: String, val revision: Long)

/** A [Problem] as an app sends it to your server. */
@Serializable
public data class ProblemReport(val screen: String, val revision: Long, val message: String, val nodeId: String? = null) {
    public fun encode(): String = WeftJson.encodeToString(serializer(), this)
    public companion object {
        /** Throws [WeftException] for anything else, since this comes from outside. */
        public fun decode(text: String): ProblemReport = try { WeftJson.decodeFromString(serializer(), text) } catch (e: IllegalArgumentException) { throw WeftException("Not a problem report", e) }
    }
}

/**
 * Sends problems to your server, for example to stop a rollout that goes wrong: `WeftConfig(onProblem = reporter::report)`. Each problem is
 * sent once per version of a screen, and a missing network is not a problem. A report that cannot be sent is dropped.
 */
public class ProblemReporter(
    private val transport: Transport,
    /** The full address to post to. */
    private val url: String,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val headers: Map<String, String> = emptyMap(),
    /** The most reports to send until the app restarts. */
    private val limit: Int = 50,
) {
    private val sent = mutableSetOf<ProblemReport>()

    public fun report(problem: Problem) {
        val screen = problem.screen ?: return
        if (generateSequence(problem.cause) { it.cause }.take(10).any { it is OfflineException }) return
        // Without a revision it does not count against a rollout.
        val report = ProblemReport(screen, if (problem.loading) 0 else problem.revision, problem.message.take(500), problem.nodeId)
        if (sent.size >= limit || !sent.add(report)) return
        scope.launch {
            try { transport.send(HttpRequest(url, "POST", mapOf("Content-Type" to "application/json") + headers, report.encode())) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { /* Reporting must not cause problems of its own. */ }
        }
    }
}

internal fun JsonElement?.decodeActions(): List<Action> = when (this) {
    null -> emptyList()
    is kotlinx.serialization.json.JsonArray -> map { WeftJson.decodeFromJsonElement(Action.serializer(), it) }
    else -> listOf(WeftJson.decodeFromJsonElement(Action.serializer(), this))
}

/** A document can subscribe only to feeds explicitly registered by its host. */
public interface LiveTransport : Transport {
    public fun events(channel: String): Flow<String>
}
