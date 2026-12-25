package shop

import dev.weft.core.*
import dev.weft.dashboard.*
import dev.weft.server.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sse.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.util.concurrent.ConcurrentHashMap

const val PORT = 8070
const val HOME = "http://localhost:$PORT"

class Tea(val id: Int, val title: String, val price: Double, val description: String)

val TEAS = listOf(
    Tea(1, "Sencha", 4.5, "Bright and grassy, from the first harvest."),
    Tea(2, "Masala chai", 3.9, "Black tea with cardamom, ginger and cinnamon."),
    Tea(3, "Oolong", 5.2, "Half way between green and black, with a hint of peach."),
)

/** `./gradlew :sample-shop:server`. It forgets everything when it stops; `weft-postgres` would keep it. */
fun main() {
    // Only this computer can reach it. That matters, because the dashboard below lets everyone in.
    val server = embeddedServer(Netty, port = PORT, host = "127.0.0.1") { shop() }.start()
    println("Open $HOME/weft/ to design the app, and run `./gradlew :sample-shop:run` to use it.")
    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    Thread.currentThread().join()
}

fun Application.shop(home: String = HOME) {
    val store = MemoryScreenStore(); val rollouts = SavedRollouts(store); val pictures = ConcurrentHashMap<String, ByteArray>()
    // What the app shows until you release a design of your own.
    runBlocking { rollouts.publish(document("sign-in") { content { column(spacing = 8) { modifier("padding" to 24); text("Nothing here yet", "headlineSmall"); text("Open the dashboard and release a screen. It shows up here.") } } }) }
    install(SSE)
    routing {
        get("/") { call.respondRedirect("/weft/") }

        // The screens, and what changes in them while the app is open.
        get("/ui/{id}") {
            val screen = rollouts.current(call.id(), call.user()) ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respondText(screen.encode(), ContentType.Application.Json)
        }
        sse("/live/{id}") {
            rollouts.changes(call.id(), call.user(), call.request.queryParameters["revision"]?.toLongOrNull() ?: 0).collect { send(it.encode()) }
        }

        // The shop itself: an ordinary API, which knows nothing about screens.
        get("/teas") { call.json(buildJsonArray { TEAS.forEach { add(it.json(home)) } }) }
        get("/teas/{id}") { call.json(TEAS.find { it.id.toString() == call.id() }?.json(home) ?: return@get call.respond(HttpStatusCode.NotFound)) }
        post("/cart") {
            val id = call.body()["id"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            val tea = TEAS.find { it.id.toDouble() == id } ?: return@post call.respond(HttpStatusCode.UnprocessableEntity)
            call.json(buildJsonObject { put("added", tea.title) })
        }
        post("/sign-in") {
            val email = call.body()["email"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (email.endsWith("@example.com")) call.json(JsonObject(emptyMap()))
            else call.json(buildJsonObject { putJsonObject("errors") { put("email", "Use an address that ends in @example.com") } }, HttpStatusCode.UnprocessableEntity)
        }

        // Pictures from the design. A real shop would use its picture server, with https.
        get("/pictures/{id}") { call.respondBytes(pictures[call.id()] ?: return@get call.respond(HttpStatusCode.NotFound), ContentType.Image.Any) }
        val tea = checkNotNull(Tea::class.java.getResourceAsStream("/tea.png")).use { it.readBytes() }
        get("/tea.png") { call.respondBytes(tea, ContentType.Image.PNG) }

        route("/weft") {
            weftDashboard(
                rollouts, store,
                saveImage = { name, bytes -> pictures[name] = bytes; "$home/pictures/$name" },
                loadImage = { url -> if (url == "$home/tea.png") tea else pictures[url.removePrefix("$home/pictures/")] },
            ) { DashboardUser("you", canEdit = true, canRelease = true) } // Your own login goes here
        }
    }
}

private fun Tea.json(home: String) = buildJsonObject { put("id", id); put("title", title); put("price", price); put("description", description); put("image", "$home/tea.png") }
private fun ApplicationCall.id() = parameters["id"].orEmpty()
private fun ApplicationCall.user() = request.headers["User"]
private suspend fun ApplicationCall.body() = runCatching { Json.parseToJsonElement(receiveText()).jsonObject }.getOrDefault(JsonObject(emptyMap()))
private suspend fun ApplicationCall.json(answer: JsonElement, status: HttpStatusCode = HttpStatusCode.OK) = respondText(answer.toString(), ContentType.Application.Json, status)
