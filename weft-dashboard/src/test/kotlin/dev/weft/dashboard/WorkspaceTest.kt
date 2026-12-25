package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class WorkspaceTest {
    @Test fun workspacePermissionsAndIsolation() = testApplication {
        val dev = MemoryScreenStore()
        val live = MemoryScreenStore()
        val releases = SavedRollouts(dev, RolloutGuard(0.12, 7))
        releases.publish(document("home") { content { text("Original") } })
        val config = DashboardWorkspace("Dev", generate = { prompt ->
            if (prompt == "invalid") "invalid" else """{"id":"sample","root":{"type":"text","props":{"text":"Hello"}}}"""
        })
        routing {
            route("/dev") { weftDashboard(config, releases, dev) { DashboardUser("Ann", it.request.headers["Editor"] != null) } }
            route("/live") { weftDashboard(SavedRollouts(live), live) { DashboardUser("Reader") } }
        }
        suspend fun send(path: String, body: String, editor: Boolean = true) = client.post("/dev/api/$path") {
            header("Weft-Dashboard", "1")
            if (editor) header("Editor", "yes")
            setBody(body)
        }
        assertTrue(dev.saveDraft(ScreenDraft("home", "{}", "Ann", 1)))
        val note = """{"kind":"comment","text":"Check the headline"}"""
        assertEquals(403, send("screens/home/notes", note, false).status.value)
        assertEquals(409, send("screens/unknown/notes", note).status.value) // comments belong to a draft
        assertEquals(200, send("screens/home/notes", note).status.value)
        val response = client.get("/dev/api/workspace").bodyAsText()
        assertContains(response, "Check the headline")
        assertContains(response, "\"kind\":\"publish\"") // from the store, so a restart does not lose it
        assertEquals(7, Json.parseToJsonElement(response).jsonObject.getValue("guard").jsonObject.getValue("minimum").jsonPrimitive.int)
        assertFalse(client.get("/live/api/workspace").bodyAsText().contains("headline"))
        assertEquals(404, client.get("/live/api/screens/home").status.value)
        assertContains(client.get("/dev/api/screens/home").bodyAsText(), "liveText")
        val prompt = """{"prompt":"welcome"}"""
        assertEquals(403, send("generate", prompt, false).status.value)
        assertEquals(422, send("generate", """{"prompt":"invalid"}""").status.value)
        assertContains(send("generate", prompt).bodyAsText(), "Hello")
        assertNull(dev.draft("sample"))
    }

    @Test fun generatedLayoutsDropBehavior() {
        val store = MemoryScreenStore()
        val api = DashboardApi(SavedRollouts(store), store, Linter(), Limits(), null)
        val input = document("remote") {
            state("secret", 123)
            content { column { text("Title"); button("Continue") { onClick { toast("unexpected") } } } }
        }
        val result = api.generated(input.encode()).getValue("text").jsonPrimitive.content
        assertContains(result, "Continue")
        assertFalse(result.contains("secret"))
        assertFalse(result.contains("unexpected"))
    }

    @Test fun libreTranslateAnswers() = runBlocking<Unit> {
        var asked = ""; var answer = """{"translatedText":["Tee","Hallo {name}"]}"""
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/translate") { x -> asked = x.requestBody.readBytes().decodeToString(); x.sendResponseHeaders(200, 0); x.responseBody.use { it.write(answer.toByteArray()) } }; start()
        }
        try {
            val translate = libreTranslate("http://127.0.0.1:${server.address.port}/", "k")
            assertEquals(listOf("Tee", "Hallo {name}"), translate(listOf("Tea", "Hello {name}"), "en", "de-AT"))
            val sent = Json.parseToJsonElement(asked).jsonObject; assertEquals("de", sent.str("target")); assertEquals("k", sent.str("api_key"))
            answer = """{"translatedText":["only one"]}"""; assertFails { translate(listOf("Tea", "Hello"), "en", "de") }
            answer = "not JSON"; assertFails { translate(listOf("Tea"), "en", "de") }
        } finally { server.stop(0) }
    }

    @Test fun savingWhileTypingIsOneEntry() {
        val workspace = DashboardWorkspace("Dev"); fun count() = workspace.details().getValue("events").jsonArray.size
        repeat(3) { workspace.record("home", "ann", SAVED) }; assertEquals(1, count())
        workspace.record("home", "ben", SAVED); workspace.record("offer", "ben", SAVED); assertEquals(3, count())
    }

    @Test fun boundedActivityAndPrivateSettings() {
        val workspace = DashboardWorkspace("Dev", slackWebhook = "https://hooks.slack.com/services/private")
        repeat(205) { workspace.record("screen", "name", "action", it.toString()) }
        val response = workspace.details()
        assertFalse(response.toString().contains("private"))
        val events = response.getValue("events").jsonArray
        assertEquals(200, events.size)
        assertEquals("204", events.first().jsonObject.getValue("note").jsonPrimitive.content)
        assertFailsWith<IllegalArgumentException> { DashboardWorkspace("Dev", mapOf("Dev" to "//external/")) }
    }
}
