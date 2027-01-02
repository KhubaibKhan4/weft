package dev.weft.ktor

import dev.weft.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class StudioTest {
    @Test fun refreshOnceAndKeepCredentialsAtHome() = runTest {
        var token = "first"
        val sent = mutableListOf<HttpRequest>()
        var refreshes = 0
        val transport = RefreshingTransport(Transport { req ->
            sent.add(req)
            yield()
            HttpResponse(if (req.headers["Authorization"] == "Bearer second") 200 else 401)
        }, "https://example.test", { token }, { refreshes++; token = "second" })
        val read = HttpRequest("https://example.test/account")
        List(2) { async { transport.send(read) } }.awaitAll().forEach { assertEquals(200, it.status) }
        assertEquals(1, refreshes)
        transport.send(HttpRequest("https://example.test.other/site"))
        assertTrue(sent.last().headers.isEmpty())
        token = "expired"
        assertEquals(401, transport.send(read.copy(method = "POST")).status)
        assertEquals(1, sent.count { it.method == "POST" })
    }

    @Test fun followsNamedFeedsUntilScreenCloses() = runTest {
        var closed = false
        val transport = StudioTransport(Transport.None, mapOf("prices" to {
            flow { try { emit("""{"value":42}"""); awaitCancellation() } finally { closed = true } }
        }))
        val doc = Document.decode("""{"id":"feed","meta":{"feeds":{"quote":"prices"}},"root":{"type":"text","props":{"text":"{{quote.value}}"}}}""")
        val session = WeftSession(doc, WeftConfig(transport), backgroundScope)
        session.start()
        runCurrent()
        assertEquals(42.0, session["quote.value"])
        session.close()
        runCurrent()
        assertTrue(closed)
    }
}
