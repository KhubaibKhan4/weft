package dev.weft.ktor

import dev.weft.core.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Install WebSockets on this client. The app supplies the trusted address, never a document. */
public fun HttpClient.socketEvents(address: String): Flow<String> = channelFlow {
    require(address.startsWith("wss://"))
    val output = this
    webSocket(urlString = address) {
        for (frame in incoming) if (frame is Frame.Text) {
            require(frame.fin && frame.data.size <= 1_048_576) { "Expected a single text message under 1 MiB" }
            output.send(frame.readText())
        }
    }
}

/** One instance per signed-in user. The host decides which feeds are safe for every screen in this app. */
public class StudioTransport(
    private val delegate: Transport,
    private val channels: Map<String, () -> Flow<String>>,
) : LiveTransport, Transport by delegate {
    override fun events(channel: String): Flow<String> =
        channels[channel]?.invoke() ?: throw IllegalArgumentException("Unregistered channel")
}

/**
 * Only attach a host token to the nominated HTTPS origin. Disable redirects on the underlying client.
 * [refresh] must atomically save the new token in the host's secure store. A rejected read is tried once.
 * Writes are never replayed here. Uploads stay with the underlying transport.
 */
public class RefreshingTransport(
    private val delegate: Transport,
    private val origin: String,
    private val accessToken: suspend () -> String?,
    private val refresh: suspend () -> Unit,
) : Transport by delegate {
    private val lock = Mutex()
    init {
        require(Regex("https://[A-Za-z0-9.-]+(:[0-9]+)?").matches(origin))
    }

    override suspend fun send(request: HttpRequest): HttpResponse {
        if (!request.url.startsWith("$origin/") && request.url != origin) return delegate.send(request)
        fun authorized(token: String) = request.copy(headers =
            request.headers.filterKeys { !it.equals("Authorization", true) } + ("Authorization" to "Bearer $token"))
        val token = accessToken() ?: return delegate.send(request)
        val response = delegate.send(authorized(token))
        if (response.status != 401) return response
        val renewed = lock.withLock {
            if (accessToken() == token) refresh()
            accessToken()
        }
        if (renewed == null || renewed == token || request.method !in setOf("GET", "HEAD")) return response
        return delegate.send(authorized(renewed))
    }
}
