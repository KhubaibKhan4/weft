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
