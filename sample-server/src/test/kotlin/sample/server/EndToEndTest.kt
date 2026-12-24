package sample.server

import dev.weft.core.*
import dev.weft.ktor.*
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import sample.SAMPLE_KEYS
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

/** The real client against the real server, over real sockets. */
class EndToEndTest {
    private val running = mutableListOf<EmbeddedServer<*, *>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val client = HttpClient()
    private val problems = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val shop = Shop()

    @AfterTest fun stop() { scope.cancel(); client.close(); running.forEach { it.stop(0, 500) } }

    private fun serve(port: Int = 0, module: Application.() -> Unit = { weft(shop, Signer.demo()) }): Pair<EmbeddedServer<*, *>, Int> {
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1", module = module).start(); running += server
        return server to runBlocking { server.engine.resolvedConnectors().first().port }
    }

    private inner class App(port: Int, val storage: Storage = MemoryStorage(), route: String = "shop", transport: Transport = KtorTransport(client)) {
        val url = "http://127.0.0.1:$port"
        val config = WeftConfig(transport, storage, baseUrl = url, onProblem = { problems += it.message })
        private val verifier = DocumentVerifier(SAMPLE_KEYS, storage)
        private val capabilities = Capabilities(actions = config.capabilities.actions, functions = config.capabilities.functions)
        val router = Router(
            DocumentRepository(KtorDocumentLoader(client, "$url/ui", capabilities), storage, verifier, capabilities), route, scope, config,
            live = KtorLiveSource(client, "$url/live", verifier, maxDelayMs = 200, onError = { problems += "live: ${it.message}" }),
        )
        suspend fun session() = router.stack.value.last().status.filterIsInstance<ScreenStatus.Ready>().first().session
        suspend fun like(id: String = "tea") = session().run(listOf(Action("request", mapOf("url" to "/like/$id", "method" to "POST", "offline" to "queue").toJson() as kotlinx.serialization.json.JsonObject)))
    }

    private fun WeftSession.likes(i: Int = 0) = evaluate("items[$i].likes")
    private suspend fun until(what: String, test: suspend () -> Boolean) { withTimeoutOrNull(15_000) { while (!test()) delay(20) } ?: fail("Timed out waiting until $what. Problems: $problems") }
    private suspend fun post(app: App, path: String) = client.post(app.url + path)
    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(50_000) { block() } }

    @Test fun aPhotoArrivesNowOrLater() = test {
        val app = App(serve().second, route = "gallery"); val s = app.session(); val target = UploadTarget("/photos", offline = true)
        val seen = java.util.Collections.synchronizedList(mutableListOf<Double>()); val watch = scope.launch { s.state.collect { st -> (st.uploads["photo"]?.get("progress") as? Double)?.let(seen::add) } }
        withContext(scope.coroutineContext) { s.upload("photo", PickedFile("a \"b\".png", "image/png", ByteArray(3_000_000) { it.toByte() }), target) }
        until("it is uploaded") { s["photo.size"] == 3_000_000.0 }; assertEquals("a b.png", s["photo.name"]); assertTrue(seen.any { it > 0 && it < 1 }, "progress: $seen"); watch.cancel()
        // The same, with a server that is not there yet.
        val port = java.net.ServerSocket(0).use { it.localPort }; val storage = MemoryStorage()
        val config = WeftConfig(KtorTransport(client), storage, baseUrl = "http://127.0.0.1:$port"); val late = WeftSession(s.document.value, config, scope)
        withContext(scope.coroutineContext) { late.upload("photo", PickedFile("b.png", "image/png", byteArrayOf(1, 2)), target) }
        until("it is queued") { late["photo.queued"] == true }; val id = late["photo.id"]
        serve(port); assertEquals(1, config.queue.flush().sent); until("the answer replaces the note") { late["photo.name"] == "b.png" }; assertEquals(id, late["photo.id"], "the server knows it by the same id")
        withContext(scope.coroutineContext) { s.upload("photo", PickedFile("big.png", "image/png", ByteArray(6_000_000)), target.copy(offline = false)) }; until("the server refuses it") { s.state.value.uploads["photo"]?.get("status") == "error" }
        assertNull(s["photo"])
    }

    @Test fun signedScreenLoadsAndFollowsTheServer() = test {
        val app = App(serve().second); val other = App(serve().second); val s = app.session(); val t = other.session()
        s.run(listOf(Action("set", mapOf("path" to "query", "value" to "cup").toJson() as kotlinx.serialization.json.JsonObject)))
        app.like(); until("both see the like") { s.likes() == 129.0 && t.likes() == 129.0 }
        post(app, "/admin/sale/50"); until("the sale arrives") { s.evaluate("items[1].price") == 16.0 && "50% off" in s.document.value.encode() }
        assertEquals("cup", s.evaluate("query"), "keeps what the user typed"); assertEquals(emptyList(), problems.toList())
    }

    @Test fun losesTheConnectionAndCatchesUp() = test {
        val (first, port) = serve(); val app = App(port); val s = app.session()
        shop.like("tea", null); until("live") { s.likes() == 129.0 }
        first.stop(0, 200)
        app.like(); assertEquals(1, app.config.queue.pending().size)
        shop.startSale(10); shop.like("pot", null)
        app.config.queue.autoFlush(scope, PollingConnectivity { true }, retryMs = 100, maxRetryMs = 300)
        delay(500); assertEquals(1, app.config.queue.pending().size, "nothing is lost while the server is down"); assertEquals(129.0, s.likes())
        serve(port)
        until("everything missed arrives") { s.likes() == 130.0 && s.likes(2) == 302.0 && s.evaluate("items[1].price") == 28.8 }
        until("the queue is empty") { app.config.queue.pending().isEmpty() }
        assertEquals(130, shop.stock.first().likes)
    }

    @Test fun survivesAServerThatForgotEverything() = test {
        val (first, port) = serve(); val storage = MemoryStorage(); val app = App(port, storage); val s = app.session()
        shop.like("tea", null); until("live") { s.likes() == 129.0 }
        first.stop(0, 200)
        val fresh = Shop(); fresh.like("cup", null); serve(port) { weft(fresh, Signer.demo()) }
        until("the new server's data arrives") { s.likes() == 128.0 && s.likes(1) == 65.0 }
        val reopened = App(port, storage); until("a new launch accepts it") { reopened.session().likes(1) == 65.0 }
    }

    @Test fun aLostReplyIsNotCountedTwice() = test {
        var drop = true; val real = KtorTransport(client)
        val app = App(serve().second, transport = { r -> real.send(r).also { if (drop) { drop = false; throw OfflineException("reply lost") } } })
        app.like(); assertEquals(1, app.config.queue.pending().size); assertEquals(1, app.config.queue.flush().sent)
        assertEquals(129, shop.stock.first().likes)
    }

    @Test fun rejectsScreensAndPatchesThatWereChanged() = test {
        val stranger = App(serve { weft(Shop(), Signer.demo("someone else")) }.second)
        until("the forged screen is refused") { (stranger.router.stack.value.last().status.value as? ScreenStatus.Failed)?.message?.contains("does not match") == true }
        problems.clear()

        val good = Signer.demo(); val shown = shop.live.current("shop")!!; val home = shop.live.current("home")!!
        fun patch(id: String?, base: Long? = shown.revision, text: String) = Patch(base, shown.revision + 1, listOf(PatchOp.State("/query", text.toJson())), id).encode()
        val hostile = listOf(patch("shop", text = "unsigned"), good.sign(patch("shop", text = "ok")).replace("ok", "no"), good.sign(patch("home", home.revision, "moved")), good.sign(patch(null, text = "unnamed")), good.sign(patch("shop", null, "no base")), Signer.demo("someone else").sign(patch("shop", text = "forged")))
        val connection = AtomicInteger()
        val app = App(serve { routing {
            get("/ui/shop") { call.respondText(good.sign(shown.encode())) }
            get("/live/shop") { call.respondTextWriter(ContentType.Text.EventStream) { write("data: ${hostile[connection.getAndIncrement() % hostile.size]}\n\n"); flush() } }
        } }.second)
        until("every hostile patch was tried") { connection.get() > hostile.size }
        assertEquals("", app.session().evaluate("query")); assertEquals(shown.revision, app.session().document.value.revision)
        assertTrue(problems.count { it.startsWith("live:") } >= hostile.size, problems.toString())
    }

    @Test fun refusesAnOlderScreen() = test {
        val storage = MemoryStorage(); val old = shop.live.current("shop")!!; shop.startSale(20); val good = Signer.demo()
        App(serve().second, storage).session()
        val replay = App(serve { routing { get("/ui/shop") { call.respondText(good.sign(old.encode())) } } }.second, storage)
        until("the old copy is refused") { problems.any { "older" in it } }
        assertEquals(shop.live.current("shop")!!.revision, replay.session().document.value.revision)
    }

    @Test fun quietStreamStaysOpen() = test {
        val connections = AtomicInteger(); val quiet = Shop()
        val app = App(serve { intercept(ApplicationCallPipeline.Plugins) { if (call.request.local.uri.startsWith("/live")) connections.incrementAndGet() }; weft(quiet, Signer.demo()) }.second)
        val s = app.session(); until("connected") { connections.get() == 1 }
        delay(17_000) // Longer than the usual client timeouts and one heartbeat.
        quiet.like("tea", null); until("still live") { s.likes() == 129.0 }; assertEquals(1, connections.get())
    }

    @Test fun serverChecksWhatItReceives() = test {
        val app = App(serve().second)
        suspend fun order(cart: String, key: String = "k") = client.post(app.url + "/orders") { header("Idempotency-Key", key); setBody("""{"cart":$cart}""") }.let { it.status.value to it.bodyAsText() }
        assertEquals(200 to """{"id":1,"total":61.0}""", order("""{"tea":2.0,"cup":1.0,"pot":0.0}""")); assertEquals(1 to 200, order("""{"tea":2}""").let { shop.orders.size to it.first })
        listOf("{}", """{"tea":-1}""", """{"tea":99}""", """{"car":1}""", "7").forEach { assertEquals(422, order(it, "x$it").first, it) }
        assertEquals(HttpStatusCode.NotFound, client.get(app.url + "/ui/nope").status); assertEquals(HttpStatusCode.NotFound, client.get(app.url + "/live/nope").status)
        assertEquals(HttpStatusCode.UpgradeRequired, client.get(app.url + "/ui/shop") { header("Weft-Capabilities", Capabilities(components = setOf("text")).encode()) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.post(app.url + "/admin/sale/90") { header("Origin", "https://evil.example") }.status)
        assertEquals(HttpStatusCode.OK, client.get(app.url + "/ui/shop") { header("Weft-Capabilities", app.config.capabilities.encode()) }.status)
    }
}
