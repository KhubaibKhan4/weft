package dev.weft.ktor

import dev.weft.core.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.onUpload
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import io.ktor.utils.io.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Sends `request` actions and data sources through your [client], so its engine, auth and logging apply.
 * [headers] is called per request; use it for short-lived tokens. Those headers are never written to the offline queue.
 *
 * Turn off redirects in the client (`followRedirects = false`) if an allowed host might redirect to one you do not trust:
 * the policy only checks the first URL.
 */
public class KtorTransport(private val client: HttpClient, private val headers: suspend (dev.weft.core.HttpRequest) -> Map<String, String> = { emptyMap() }) : Transport {
    override suspend fun send(request: dev.weft.core.HttpRequest): dev.weft.core.HttpResponse = unreachable {
        val extra = headers(request)
        val response = client.request(request.url) {
            expectSuccess = false
            method = HttpMethod.parse(request.method)
            val all = request.headers + extra
            all.filterKeys { !it.equals(HttpHeaders.ContentType, ignoreCase = true) }.forEach { (k, v) -> header(k, v) }
            request.body?.let { body ->
                val type = all.entries.firstOrNull { it.key.equals(HttpHeaders.ContentType, ignoreCase = true) }?.value ?: "application/json"
                setBody(TextContent(body, ContentType.parse(type)))
            }
        }
        response.plain()
    }

    override suspend fun upload(request: dev.weft.core.HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit): dev.weft.core.HttpResponse = unreachable {
        val extra = headers(request)
        client.request(request.url) {
            expectSuccess = false
            method = HttpMethod.parse(request.method)
            // The form sets its own type, with the boundary in it.
            (request.headers + extra).filterKeys { !it.equals(HttpHeaders.ContentType, ignoreCase = true) }.forEach { (k, v) -> header(k, v) }
            setBody(MultiPartFormDataContent(formData {
                append(field, file.bytes, Headers.build {
                    append(HttpHeaders.ContentType, runCatching { ContentType.parse(file.type) }.getOrDefault(ContentType.Application.OctetStream).toString())
                    append(HttpHeaders.ContentDisposition, "filename=\"" + file.name.filter { it >= ' ' && it != '"' && it != '\\' }.ifEmpty { "file" } + "\"")
                })
            }))
            onUpload { sent, total -> if (total != null && total > 0) onProgress(sent.toFloat() / total) }
        }.plain()
    }

    private suspend fun io.ktor.client.statement.HttpResponse.plain() = dev.weft.core.HttpResponse(this.status.value, this.bodyAsText(), this.headers.entries().associate { it.key to it.value.joinToString(",") })
}

/** Engines report connection failures with different types per platform, so anything thrown before a reply counts as offline. */
private suspend fun <T> unreachable(block: suspend () -> T): T = try { block() }
catch (e: CancellationException) { throw e }
catch (e: WeftException) { throw e }
catch (e: Throwable) { throw OfflineException(e.message ?: "The network is unavailable", e) }

/**
 * Loads documents from `<baseUrl>/<route>` with params as the query. Sends the client's [Capabilities] in the
 * `Weft-Capabilities` header, so the server can choose what to return.
 */
public class KtorDocumentLoader(
    private val client: HttpClient,
    private val baseUrl: String,
    private val capabilities: Capabilities? = null,
    private val headers: suspend () -> Map<String, String> = { emptyMap() },
) : DocumentLoader {
    private val capabilityHeader = capabilities?.encode()

    override suspend fun load(route: String, params: Map<String, Any?>): String {
        val screen = screenUrl(baseUrl, route, params)
        val response = unreachable {
            val extra = headers()
            client.get(screen) {
                expectSuccess = false
                capabilityHeader?.let { header("Weft-Capabilities", it) }
                extra.forEach { (k, v) -> header(k, v) }
            }.let { it.status to it.bodyAsText() }
        }
        if (!response.first.isSuccess()) throw HttpException(response.first.value, response.second)
        return response.second
    }
}

private fun screenUrl(baseUrl: String, route: String, params: Map<String, Any?>): String {
    val segments = route.split('/').filter { it.isNotEmpty() }
    // Routes can come from payloads. They must not climb out of the base path.
    if (segments.isEmpty() || segments.any { it == ".." || it == "." }) throw WeftException("Invalid route '$route'")
    return URLBuilder(baseUrl).apply { appendPathSegments(segments, encodeSlash = true); params.forEach { (k, v) -> parameters.append(k, v.asText()) } }.buildString()
}

/**
 * The `data` of each Server-Sent Event from [url]. Ends when the server closes the stream, or when nothing, not even a
 * `:` comment, arrives for [idleMs]. The client's own request timeout does not apply, because a stream has no end.
 */
public fun HttpClient.serverEvents(url: String, idleMs: Long = 60_000, configure: HttpRequestBuilder.() -> Unit = {}): Flow<String> = channelFlow {
    // channelFlow, because on native targets Ktor runs this block on its own dispatcher.
    prepareGet(url) { header(HttpHeaders.Accept, "text/event-stream"); timeout { requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS; socketTimeoutMillis = idleMs }; configure() }.execute { response ->
        if (!response.status.isSuccess()) throw HttpException(response.status.value, "")
        val channel = response.bodyAsChannel()
        val data = mutableListOf<String>()
        while (true) {
            val line = channel.readLine() ?: break
            if (line.isEmpty()) { if (data.isNotEmpty()) send(data.joinToString("\n")); data.clear() }
            else if (line.startsWith("data:")) data += line.substring(5).removePrefix(" ")
        }
    }
}

/**
 * Live patches from [url], reconnecting with backoff. [configure] runs for every connection, so use it to send the
 * revision the client has. Ends when the server answers 404 or 410. A patch that [decode] rejects is reported to
 * [onError] and the connection starts again, except for a [PatchException], which reaches the collector.
 */
public fun HttpClient.livePatches(
    url: String,
    maxDelayMs: Long = 30_000,
    decode: suspend (String) -> Patch = { Patch.decode(it) },
    onError: (Throwable) -> Unit = {},
    configure: HttpRequestBuilder.() -> Unit = {},
): Flow<Patch> = flow {
    var wait = 1_000L.coerceAtMost(maxDelayMs); var gone = false
    while (!gone && currentCoroutineContext().isActive) {
        // emitAll keeps a downstream failure apart from a lost connection.
        emitAll(serverEvents(url, configure = configure).map { decode(it) }.onEach { wait = 1_000L.coerceAtMost(maxDelayMs) }.catch {
            when {
                it is PatchException -> throw it
                it is HttpException && (it.status == 404 || it.status == 410) -> gone = true
                else -> onError(it)
            }
        })
        if (gone) break
        delay(wait)
        wait = (wait * 2).coerceAtMost(maxDelayMs)
    }
}

/**
 * Live updates for a [Router], from `<baseUrl>/<route>?revision=<what the client has>`. Pass the same [verifier] as the
 * [DocumentRepository] when documents are signed; otherwise a patch could change a signed screen.
 */
public class KtorLiveSource(
    private val client: HttpClient,
    private val baseUrl: String,
    private val verifier: DocumentVerifier? = null,
    private val maxDelayMs: Long = 30_000,
    private val onError: (Throwable) -> Unit = {},
    private val headers: () -> Map<String, String> = { emptyMap() },
) : LiveSource {
    override fun patches(route: String, params: Map<String, Any?>, revision: () -> Long): Flow<Patch> =
        client.livePatches(screenUrl(baseUrl, route, params), maxDelayMs, { verifier?.openPatch(it, route) ?: Patch.decode(it) }, onError) {
            parameter("revision", revision())
            headers().forEach { (k, v) -> header(k, v) }
        }
}

/**
 * Connects an app to a Weft portal at [url]: its screens, live changes, events and problem reports. [app] and [key] are on the app's
 * Settings page there. The key is no secret.
 *
 * ```
 * val portal = PortalClient(client, "https://weft.example.com", "tea-shop", key, scope, user = { installId })
 * val config = WeftConfig(KtorTransport(client), analytics = portal::track, onProblem = portal::report)
 * val router = Router(DocumentRepository(portal.screens, storage), "home", scope, config, live = portal.live)
 * ```
 */
public class PortalClient(
    private val client: HttpClient,
    url: String,
    app: String,
    private val key: String,
    private val scope: kotlinx.coroutines.CoroutineScope,
    /** What the portal can aim releases at, such as `country` to `PK`. Do not send what the portal's owner should not know. */
    private val facts: () -> Map<String, String> = { emptyMap() },
    capabilities: Capabilities? = null,
    /** An id that stays the same on this device, preferably one that says nothing about the person. Without it, they get no rollouts or tests. */
    private val user: () -> String? = { null },
) {
    private val base = url.trimEnd('/') + "/v1/" + app
    private fun headers(): Map<String, String> = buildMap {
        put("Weft-Key", key); user()?.let { put("Weft-User", it) }
        // Headers only carry plain letters, so others are written as JSON writes them.
        facts().takeIf { it.isNotEmpty() }?.let { f -> put("Weft-Facts", kotlinx.serialization.json.JsonObject(f.mapValues { kotlinx.serialization.json.JsonPrimitive(it.value) }).toString().map { c -> if (c in ' '..'~') c.toString() else "\\u" + c.code.toString(16).padStart(4, '0') }.joinToString("")) }
    }

    public val screens: DocumentLoader = KtorDocumentLoader(client, "$base/screens", capabilities, ::headers)
    public val live: LiveSource = KtorLiveSource(client, "$base/live", headers = {
        if (capabilities == null) headers() else headers() + ("Weft-Capabilities" to capabilities.encode())
    })

    private val waiting = MutableStateFlow<List<AnalyticsEvent>>(emptyList())
    private val problems by lazy { ProblemReporter(KtorTransport(client) { headers() }, "$base/problems", scope) }

    /** Counts [event] in the portal. Only its name and screen are sent, a few seconds later and together with others. Without a network they are dropped. */
    public fun track(event: AnalyticsEvent) {
        if (waiting.getAndUpdate { (it + event).takeLast(200) }.isEmpty()) scope.launch { delay(3_000); send() }
    }
    /** For something that happens outside a Weft screen. */
    public fun track(name: String): Unit = track(AnalyticsEvent(name, emptyMap(), "", 0))
    public fun report(problem: Problem): Unit = problems.report(problem)

    /**
     * Analytics, crash reports and the settings from the portal's **Remote config** and **In-app updates**. [platform] is `Android`, `iOS`,
     * `Desktop` or `Web`. Make one each time the app starts, and only send events if the person agreed to it.
     */
    public fun services(
        platform: String, build: Int, device: String = "Unknown", os: String = "Unknown",
        source: String = "Unknown", campaign: String = "Unknown", country: String = "Unknown", network: String = "Unknown",
    ): WeftAppClient = WeftAppClient(client, base, platform, build, device, os, source, campaign, country, network, ::headers)

    /** What the project sells, from the portal's **Payments** page. Null without a network, so keep the last answer if your shop has to work then. */
    public suspend fun payments(): PaymentSettings? {
        val r = try { KtorTransport(client) { headers() }.send(dev.weft.core.HttpRequest("$base/payments")) } catch (_: OfflineException) { return null }
        return if (r.isSuccess) try { WeftJson.decodeFromString(PaymentSettings.serializer(), r.body) } catch (_: IllegalArgumentException) { null } else null
    }

    /** Sends what [track] collected now, for example when the app goes to the background. */
    public suspend fun send() {
        val events = waiting.getAndUpdate { emptyList() }; if (events.isEmpty()) return
        val body = kotlinx.serialization.json.buildJsonObject { put("events", kotlinx.serialization.json.JsonArray(events.map { e -> kotlinx.serialization.json.buildJsonObject { put("name", kotlinx.serialization.json.JsonPrimitive(e.name)); put("screen", kotlinx.serialization.json.JsonPrimitive(e.screen)) } })) }
        try { client.post("$base/events") { expectSuccess = false; headers().forEach { (k, v) -> header(k, v) }; setBody(TextContent(body.toString(), ContentType.Application.Json)) } }
        catch (e: CancellationException) { throw e } catch (_: Exception) { /* Counting must not get in the way of the app. */ }
    }
}
