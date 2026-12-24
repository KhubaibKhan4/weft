package dev.weft.server

import com.sun.net.httpserver.*
import kotlinx.coroutines.*
import java.io.IOException
import java.net.*
import java.util.concurrent.Executors

/**
 * Serves [live] to an app on this computer, a simulator or the Android emulator: `/ui/<screen>` for a screen and `/live/<screen>` for its
 * changes. It has no login and listens only on this computer. Use your own server for anything else.
 */
public class DevServer(private val live: LiveDocuments, port: Int = 8787, /** Wraps each answer, for an app that checks signatures. */ private val sign: (String) -> String = { it }) : AutoCloseable {
    private val threads = Executors.newCachedThreadPool { Thread(it, "weft-dev-server").apply { isDaemon = true } }
    private val scope = CoroutineScope(SupervisorJob())
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0).apply {
        executor = threads
        createContext("/ui/") { it.answer { id ->
            val document = live.current(id)
            if (document == null) text(404, "No screen named '$id'") else text(200, sign(document.encode()), "application/json")
        } }
        createContext("/live/") { it.answer { id -> if (live.current(id) == null) text(404, "No screen named '$id'") else stream(id) } }
        createContext("/") { it.answer { text(404, "Try /ui/<screen>") } }
        start()
    }

    /** The port in use, which the system picks when you ask for 0. */
    public val port: Int get() = server.address.port

    private fun HttpExchange.answer(work: HttpExchange.(String) -> Unit) {
        // A web app on another local port may read this. Other sites may not.
        requestHeaders.getFirst("Origin")?.takeIf { runCatching { URI(it).host }.getOrNull() in LOCAL }?.let { responseHeaders["Access-Control-Allow-Origin"] = it; responseHeaders["Vary"] = "Origin"; responseHeaders["Access-Control-Allow-Headers"] = "*" }
        try {
            when (requestMethod) {
                "OPTIONS" -> sendResponseHeaders(204, -1)
                "GET" -> work(requestURI.path.substringAfter('/').substringAfter('/'))
                else -> text(405, "Only GET")
            }
        } catch (_: IOException) { /* The app went away. */ } finally { this@answer.close() } // Not `use`: on Java 11 that would close the whole server.
    }

    private operator fun Headers.set(name: String, value: String) = set(name, listOf(value)).let { }

    private fun HttpExchange.text(status: Int, body: String, type: String = "text/plain") {
        val bytes = body.encodeToByteArray(); responseHeaders["Content-Type"] = "$type; charset=utf-8"
        sendResponseHeaders(status, bytes.size.toLong()); responseBody.write(bytes)
    }

    private fun HttpExchange.stream(id: String) {
        val revision = requestURI.query.orEmpty().split('&').firstOrNull { it.startsWith("revision=") }?.substringAfter('=')?.toLongOrNull() ?: 0
        responseHeaders["Content-Type"] = "text/event-stream"; responseHeaders["Cache-Control"] = "no-cache"
        sendResponseHeaders(200, 0)
        val out = responseBody
        fun send(text: String) = synchronized(out) { out.write(text.encodeToByteArray()); out.flush() }
        // Writing is how a closed connection shows up, so quiet streams need a line now and then.
        runBlocking(scope.coroutineContext.job) {
            launch(Dispatchers.IO) { while (true) { send(": still here\n\n"); delay(10_000) } }
            launch(Dispatchers.IO) { live.changes(id, revision).collect { patch -> send(sign(patch.encode()).lines().joinToString("") { "data: $it\n" } + "\n") } }
        }
    }

    override fun close() { scope.cancel(); server.stop(0); threads.shutdownNow() }

    private companion object { val LOCAL = setOf("localhost", "127.0.0.1", "[::1]") }
}
