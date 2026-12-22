package sample.server

import dev.weft.core.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sse.*
import io.ktor.sse.*
import kotlinx.serialization.json.*
import sample.SAMPLE_PORT
import kotlin.time.Duration.Companion.seconds

fun main() {
    // Reachable from this computer only, which includes simulators and the Android emulator.
    embeddedServer(Netty, port = SAMPLE_PORT, host = "127.0.0.1") { weft(Shop(), Signer.fromEnvironment()) }.start(wait = true)
}

fun Application.weft(shop: Shop, signer: Signer) {
    install(SSE)
    install(CORS) {
        // Where the web sample is served from during development.
        listOf(8080, 8081, 8098, 8099).forEach { allowHost("localhost:$it") }
        allowHeader(HttpHeaders.ContentType); allowHeader("Weft-Capabilities"); allowHeader(OfflineQueue.IDEMPOTENCY_HEADER)
        allowNonSimpleContentTypes = true
    }
    routing {
        get("/ui/{id}") {
            val document = shop.live.current(call.parameters["id"].orEmpty()) ?: return@get call.respond(HttpStatusCode.NotFound)
            val client = call.request.headers["Weft-Capabilities"]?.let { runCatching { Capabilities.decode(it) }.getOrNull() }
            // A real server would send an older layout here instead.
            val missing = client?.missing(document).orEmpty()
            if (missing.isNotEmpty()) return@get call.respondText("Please update the app: ${missing.joinToString()}", status = HttpStatusCode.UpgradeRequired)
            val expires = System.currentTimeMillis() + 24 * 60 * 60 * 1000L
            call.respondText(signer.sign(document.copy(expiresAt = expires).encode()), ContentType.Application.Json)
        }
        route("/live/{id}") {
            // Checked before the stream opens, so clients of a screen that does not exist stop asking.
            intercept(ApplicationCallPipeline.Plugins) { if (shop.live.current(call.parameters["id"].orEmpty()) == null) { call.respond(HttpStatusCode.NotFound); finish() } }
            sse {
                heartbeat { period = 15.seconds; event = ServerSentEvent(comments = "still here") }
                val id = call.parameters["id"].orEmpty()
                shop.live.changes(id, call.request.queryParameters["revision"]?.toLongOrNull() ?: 0).collect { send(data = signer.sign(it.encode())) }
            }
        }
        post("/like/{id}") {
            val likes = shop.like(call.parameters["id"].orEmpty(), call.request.headers[OfflineQueue.IDEMPOTENCY_HEADER]) ?: return@post call.respond(HttpStatusCode.NotFound)
            call.json { put("likes", likes) }
        }
        post("/orders") {
            val body = runCatching { Json.parseToJsonElement(call.receiveText()).jsonObject.getValue("cart").jsonObject.mapValues { it.value.jsonPrimitive.double.toInt() } }.getOrNull()
            val order = body?.let { shop.order(it, call.request.headers[OfflineQueue.IDEMPOTENCY_HEADER]) } ?: return@post call.respond(HttpStatusCode.UnprocessableEntity)
            call.json { put("id", order.id); put("total", order.total) }
        }
        post("/signup") { call.receiveText(); call.json { put("ok", true) } }
        post("/fail") { call.respond(HttpStatusCode.InternalServerError) }
        // Changes the shop while the app is open. A real one would need a login.
        post("/admin/sale/{percent}") {
            shop.startSale(call.parameters["percent"]?.toIntOrNull() ?: return@post call.respond(HttpStatusCode.BadRequest))
            call.json { put("ok", true) }
        }
    }
}

private suspend fun ApplicationCall.json(build: JsonObjectBuilder.() -> Unit) = respondText(buildJsonObject(build).toString(), ContentType.Application.Json)
