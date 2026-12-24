package dev.weft.ktor

import dev.weft.core.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class KtorTest {
    @Test fun sendsAndMapsResponses() = runTest {
        val engine = MockEngine { r -> respond("""{"m":"${r.method.value}","a":"${r.headers["Authorization"]}","b":${(r.body as TextContent).text}}""", HttpStatusCode.Created) }
        val r = KtorTransport(HttpClient(engine)) { mapOf("Authorization" to "Bearer x") }.send(dev.weft.core.HttpRequest("https://a.test/x", "POST", mapOf("Content-Type" to "application/json"), """{"n":1}"""))
        assertEquals(201, r.status); assertEquals("""{"m":"POST","a":"Bearer x","b":{"n":1}}""", r.body)
        assertEquals(500, KtorTransport(HttpClient(MockEngine { respondError(HttpStatusCode.InternalServerError) })).send(dev.weft.core.HttpRequest("https://a.test/")).status)
    }
    @Test fun uploadsAsAForm() = runTest {
        var type = ""; var body = ""; var auth: String? = null; val progress = mutableListOf<Float>()
        val engine = MockEngine { r -> type = r.body.contentType.toString(); auth = r.headers["Authorization"]; body = r.body.toByteArray().decodeToString(); respond("""{"id":1}""") }
        val file = PickedFile("a\"\r\nX: y.txt", "text/plain", "hello".encodeToByteArray())
        val r = KtorTransport(HttpClient(engine)) { mapOf("Authorization" to "Bearer x", "Content-Type" to "application/json") }.upload(dev.weft.core.HttpRequest("https://a.test/x", "POST"), file, "photo") { progress += it }
        assertEquals("""{"id":1}""", r.body); assertTrue(type.startsWith("multipart/form-data; boundary="), type); assertEquals("Bearer x", auth)
        assertTrue("hello" in body && "name=photo" in body.replace("\"", "") && "filename=\"aX: y.txt\"" in body && "text/plain" in body, body); assertFalse("\nX: y" in body, "a name cannot add a header")
    }
    @Test fun failuresBecomeOffline() = runTest {
        assertFailsWith<OfflineException> { KtorTransport(HttpClient(MockEngine { throw IllegalStateException("no route") })).send(dev.weft.core.HttpRequest("https://a.test/")) }
    }
    @Test fun loaderBuildsSafeUrls() = runTest {
        var seen = ""; var caps: String? = null
        val loader = KtorDocumentLoader(HttpClient(MockEngine { seen = it.url.toString(); caps = it.headers["Weft-Capabilities"]; respond("{}") }), "https://a.test/ui", Capabilities())
        loader.load("shop/item", mapOf("id" to 5.0, "q" to "a&b=c")); assertEquals("https://a.test/ui/shop/item?id=5&q=a%26b%3Dc", seen); assertNotNull(caps)
        assertFailsWith<WeftException> { loader.load("../admin", emptyMap()) }
        loader.load("a?x=1#y", emptyMap()); assertEquals("https://a.test/ui/a%3Fx=1%23y", seen)
    }
    @Test fun readsServerSentEvents() = runTest {
        val patch = Patch(1, 2, listOf(PatchOp.State("n", 1.0.toJson()))).encode()
        val client = HttpClient(MockEngine { respond(": hi\n\nevent: x\ndata: one\ndata: two\n\ndata: $patch\n\n", headers = headersOf("Content-Type", "text/event-stream")) })
        assertEquals(listOf("one\ntwo", patch), client.serverEvents("https://a.test/s").toList())
        val only = HttpClient(MockEngine { respond("data: $patch\n\n") }); assertEquals(listOf(2L, 2L), only.livePatches("https://a.test/s").take(2).map { it.revision }.toList(), "reconnects")
    }
}
