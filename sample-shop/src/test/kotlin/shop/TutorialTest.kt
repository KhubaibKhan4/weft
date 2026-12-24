package shop

import dev.weft.core.*
import dev.weft.ktor.*
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.*

/** Follows docs/tutorial.md with the real server and the real client, without the pictures on the screen. */
class TutorialTest {
    private val problems = java.util.Collections.synchronizedList(mutableListOf<String>())

    @Test fun fromAFigmaDesignToARunningApp() = runBlocking {
        val port = java.net.ServerSocket(0).use { it.localPort }; val home = "http://localhost:$port"
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") { shop(home) }.start(); val client = HttpClient(); val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
        suspend fun dashboard(path: String, body: JsonObject? = null, method: HttpMethod = if (body == null) HttpMethod.Get else HttpMethod.Post): JsonObject {
            val r = client.request("$home/weft/api/$path") { this.method = method; header("Weft-Dashboard", "1"); body?.let { setBody(it.toString()) } }
            assertEquals(200, r.status.value, "$path: ${r.bodyAsText()}"); return Json.parseToJsonElement(r.bodyAsText()).jsonObject
        }
        fun step(json: String) = Json.parseToJsonElement(json).jsonObject
        /** What the Connect panel does, and then saving and releasing. */
        suspend fun connect(id: String, vararg steps: (JsonObject) -> JsonObject) {
            val draft = dashboard("screens/$id").getValue("draft").jsonObject; var text = draft.getValue("text").jsonPrimitive.content
            for (s in steps) { val now = text; val parts = dashboard("wiring", buildJsonObject { put("text", now) }); text = dashboard("wiring", buildJsonObject { put("text", now); put("step", s(parts)) }).getValue("text").jsonPrimitive.content }
            val saved = dashboard("screens/$id/draft", buildJsonObject { put("text", text); put("version", draft.getValue("version")) }, HttpMethod.Put)
            dashboard("screens/$id/release", buildJsonObject { put("text", text); put("percent", 100); put("version", dashboard("screens/$id").getValue("version")); saved["version"]?.let { put("draft", it) } })
        }
        try {
            val config = WeftConfig(KtorTransport(client), baseUrl = home, onProblem = { problems += "${it.screen}: ${it.message}" }); val router = screens(client, home, scope, config)
            suspend fun session(id: String) = withTimeoutOrNull(10_000) { router.stack.flatMapLatest { it.last().status }.filterIsInstance<ScreenStatus.Ready>().first { it.session.document.value.id == id }.session } ?: fail("$id did not open: $problems")
            fun all(n: ResolvedNode): List<ResolvedNode> = listOf(n) + (n.children + n.slots.values).flatMap { all(it) }
            fun has(n: ResolvedNode, text: String): Boolean = n.props["text"] == text || n.children.any { has(it, text) }
            fun WeftSession.nodes() = TreeResolver(this).resolve(document.value.root)?.let { all(it) }.orEmpty()
            fun WeftSession.texts() = nodes().mapNotNull { it.props["text"] as? String }
            suspend fun WeftSession.sees(what: String) { withTimeoutOrNull(10_000) { while (what !in texts()) delay(20) } ?: fail("No \"$what\" in ${texts()}, $problems") }
            fun WeftSession.tap(text: String) { val n = nodes().last { "click" in it.source.on && has(it, text) }; dispatch(n.source.on.getValue("click"), n.locals) }

            session("sign-in").sees("Nothing here yet")
            val imported = dashboard("import", Json.parseToJsonElement(File("../figma-plugin/example.weft.json").readText()).jsonObject); assertEquals(3, imported.getValue("screens").jsonArray.size)
            connect("green-tea-details",
                { p -> buildJsonObject { put("do", "item"); put("url", "/teas/{id}"); putJsonArray("shows") { p.getValue("item").jsonObject.getValue("shows").jsonArray.forEach { add(it.jsonObject.getValue("name")) } } } },
                { p -> val b = p.getValue("buttons").jsonArray.single().jsonObject; JsonObject(step("""{"do":"tap","does":"send","url":"/cart","values":[{"from":"env.params.id","name":"id"}],"message":"In your cart"}""") + ("at" to b.getValue("at"))) })
            connect("home", { p -> val l = p.getValue("lists").jsonArray.single().jsonObject; JsonObject(step("""{"do":"list","url":"/teas","id":"id","shows":["image","title","price"],"answer":"[{\"id\":1,\"title\":\"Sencha\",\"price\":4.5,\"image\":\"https://x.test/a.png\"}]"}""") + mapOf("at" to l.getValue("at"), "from" to l.getValue("from"))) })
            connect("sign-in", { p -> val b = p.getValue("buttons").jsonArray.single().jsonObject; JsonObject(step("""{"do":"tap","does":"send","url":"/sign-in","values":[{"from":"form.email","name":"email"}],"then":"open","route":"home"}""") + ("at" to b.getValue("at"))) })

            // The app was open all along, and shows the new screen by itself.
            val door = session("sign-in"); door.sees("Sign in"); door["form.email"] = "ada@test.org"; door.tap("Sign in")
            withTimeout(10_000) { while (door.state.value.errors["form.email"] == null) delay(20) }; assertTrue("@example.com" in door.state.value.errors.getValue("form.email"))
            door["form.email"] = "ada@example.com"; door.tap("Sign in")
            val list = session("home"); list.sees("Oolong"); list.sees("$5.20"); assertFalse("Green tea" in list.texts(), "the drawn examples are gone"); list.tap("Oolong")
            val tea = session("green-tea-details"); tea.sees("Half way between green and black, with a hint of peach."); assertEquals("3", tea.evaluate("env.params.id").asText()); tea.tap("Add to cart")
            withTimeout(10_000) { while (tea.state.value.message == null) delay(20) }; assertEquals("In your cart", tea.state.value.message?.text)
            val picture = client.get(TEAS[0].let { "$home/tea.png" }); assertEquals(200, picture.status.value); assertEquals(emptyList(), problems.filter { "email" !in it })
        } finally { scope.cancel(); client.close(); server.stop(0, 500) }
    }
}
