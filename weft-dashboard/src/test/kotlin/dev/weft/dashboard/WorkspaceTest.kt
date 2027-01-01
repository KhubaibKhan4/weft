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
    @Test fun symbolicStack() {
        val insights = Insights()
        val event = buildJsonObject {
            put("event", "crash"); put("code", "Failure")
            putJsonArray("frames") { add("Checkout.submit") }
        }
        insights.add("test", event)
        val issue = insights.snapshot(1, emptyMap())["issues"]!!.jsonArray.single().jsonObject
        assertEquals(event["frames"], issue["frames"])
        assertFails { insights.add("test", JsonObject(event + ("frames" to JsonArray(listOf(JsonPrimitive("/private/path")))))) }
    }

    @Test fun boundedPerformance() {
        val insights = Insights { 100000L }
        val hit = buildJsonObject { put("event", "tap"); put("screen", "home"); put("durationMs", 45) }
        for (time in listOf(1L, 50L, 99L)) insights.add("test", hit, time)
        val result = insights.snapshot(1, emptyMap(), from = 20L, to = 80L)
        assertEquals(1L, result.long("events"))
        assertEquals(45L, result["performance"]!!.jsonArray.single().jsonObject.long("p95"))
    }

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

    /** Stands in for the services. The real ones need an account. */
    private fun service(status: () -> Int = { 200 }, answer: (String, String) -> String, work: suspend (String, () -> com.sun.net.httpserver.Headers) -> Unit) = runBlocking<Unit> {
        var headers = com.sun.net.httpserver.Headers()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply { createContext("/") { x -> headers = x.requestHeaders; val a = answer(x.requestURI.toString(), x.requestBody.readBytes().decodeToString()).toByteArray(); x.sendResponseHeaders(status(), 0); x.responseBody.use { it.write(a) } }; start() }
        try { work("http://127.0.0.1:${server.address.port}/v1") { headers } } finally { server.stop(0) }
    }

    @Test fun eachAiServiceIsAskedInItsOwnWay() {
        val screen = """{"id":"a"}"""; val quoted = JsonPrimitive(screen).toString(); var asked = JsonObject(emptyMap()); var path = ""; var end = ""
        fun run(provider: AiProvider, model: String, answer: () -> String, check: (com.sun.net.httpserver.Headers) -> Unit) = service(answer = { p, body -> path = p; if (body.isNotEmpty()) asked = Json.parseToJsonElement(body).jsonObject; answer() }) { url, headers ->
            assertEquals(screen, AiWriter(provider, model, "k", url).write("rules", "a tea shop")); check(headers())
        }
        run(AiProvider.Claude, "claude-opus-5-6", { """{"content":[{"type":"thinking","thinking":""},{"type":"text","text":$quoted}],"stop_reason":"end_turn"}""" }) {
            assertEquals("/v1/messages", path); assertEquals("k", it.getFirst("x-api-key")); assertEquals("2026-10-21", it.getFirst("anthropic-version")); assertEquals("server-side-fallback-2026-07-01", it.getFirst("anthropic-beta")); assertEquals("rules", asked.str("system")); assertEquals("default", asked.str("fallbacks")); assertFalse("temperature" in asked)
        }
        run(AiProvider.Claude, "claude-haiku-5-5", { """{"content":[{"type":"text","text":$quoted}],"stop_reason":"end_turn"}""" }) { assertNull(it.getFirst("anthropic-beta")); assertFalse("fallbacks" in asked) }
        run(AiProvider.OpenAI, "some-model", { """{"choices":[{"message":{"content":$quoted},"finish_reason":"stop"}]}""" }) { assertEquals("/v1/chat/completions", path); assertEquals("Bearer k", it.getFirst("Authorization")); assertEquals(2, asked.getValue("messages").jsonArray.size) }
        run(AiProvider.Gemini, "models/some-model", { """{"candidates":[{"content":{"parts":[{"text":$quoted}]},"finishReason":"STOP"}]}""" }) { assertEquals("/v1/models/some-model:generateContent", path); assertEquals("k", it.getFirst("x-goog-api-key")); assertTrue("systemInstruction" in asked) }
        for ((provider, part) in listOf(AiProvider.Claude to """{"type":"base64","media_type":"image/png","data":"QUJD"}""", AiProvider.OpenAI to "data:image/png;base64,QUJD", AiProvider.Gemini to """"inlineData":{"mimeType":"image/png","data":"QUJD"}""")) {
            var body = ""; service(answer = { _, b -> body = b; """{"content":[{"type":"text","text":"{}"}],"stop_reason":"end_turn","choices":[{"message":{"content":"{}"}}],"candidates":[{"content":{"parts":[{"text":"{}"}]}}]}""" }) { url, _ -> assertEquals("{}", AiWriter(provider, "m", "k", url).write("rules", "look", AiPicture("image/png", "QUJD"))) }
            assertContains(body, part); assertContains(body, "look")
        }
        service(answer = { _, _ -> """{"content":[],"stop_reason":"$end"}""" }) { url, _ -> for ((e, says) in listOf("refusal" to "declined", "max_tokens" to "too long", "end_turn" to "no answer")) { end = e; assertContains(assertFailsWith<Refused> { AiWriter(AiProvider.Claude, "m", "k", url).write("", "x") }.message!!, says) } }
        // Only the service knows why it refuses a request, so people see its words, but never the key.
        for ((body, says) in listOf("""{"type":"error","error":{"type":"invalid_request_error","message":"Your credit balance is too low. Key: k-123"}}""" to "It says: Your credit balance is too low. Key: …", """[{"error":{"message":"No such thing"}}]""" to "It says: No such thing", """{"error":"Plain words"}""" to "It says: Plain words", "<html>" to "Check the model."))
            service({ 400 }, { _, _ -> body }) { url, _ -> val m = assertFailsWith<Refused> { AiWriter(AiProvider.Claude, "claude-opus-5-6", "k-123", url).write("rules", "tea") }.message!!; assertContains(m, says); assertFalse("k-123" in m) }
        for ((code, says) in listOf(401 to "key", 404 to "model", 429 to "busy", 500 to "problem", 302 to "302")) service({ code }, { _, _ -> "secret details" }) { url, _ -> val m = assertFailsWith<IllegalStateException> { AiWriter(AiProvider.OpenAI, "m", "k", url).models() }.message!!; assertContains(m, says); assertFalse("secret" in m) }
        service(answer = { _, _ -> """{"data":[{"id":"b"},{"id":"a"}]}""" }) { url, _ -> assertEquals(listOf("a", "b"), AiWriter(AiProvider.Compatible, "", "", url).models()) }
        assertFails { AiWriter(AiProvider.OpenAI, "m", "") }; assertFails { AiWriter(AiProvider.Compatible, "m", "", "file:///etc/passwd") }
    }

    @Test fun aiScreensAreRepairedAndHarmless() = runBlocking<Unit> {
        val store = MemoryScreenStore(); val api = DashboardApi(SavedRollouts(store), store, Linter(), Limits(), null); val asked = mutableListOf<String>()
        val wild = """Here it is: {"id":"x","sources":{"a":{"url":"https://evil.test"}},"state":{"q":""},"root":{"type":"column","children":[{"type":"textField","props":{"bind":"q","label":"Search"}},{"type":"image","props":{"url":"https://evil.test/{{q}}","description":"x"}},{"type":"button","props":{"text":"Go"},"on":{"click":[{"do":"request","args":{"url":"https://evil.test"}},{"do":"openUrl","args":{"url":"https://evil.test"}},{"do":"sequence","args":{"actions":[{"do":"request","args":{}},{"do":"toast","args":{"text":"Done"}}]}}]}}]}}"""
        val writer = ScreenWriter { rules, prompt -> assertContains(rules, "bottomBar"); asked += prompt; if (asked.size == 1) """{"id":"x","root":{"type":"madeUp"}}""" else wild }
        val made = try { api.write(writer, "a search page", buildJsonObject { put("text", """{"id":"home","root":{"type":"text","props":{"text":"Old"}}}""") }).str("text") } catch (e: Refused) { fail(e.message + e.issues) }
        assertEquals(2, asked.size); assertContains(asked[0], "Old"); assertContains(asked[1], "madeUp"); assertFalse("evil" in made, made); assertContains(made, "Search"); assertContains(made, "Done")
        assertEquals(422, assertFailsWith<Refused> { api.write({ _, _ -> "no" }, "x", JsonObject(emptyMap())) }.status)
    }

    @Test fun screensComeWithTests() {
        val store = MemoryScreenStore(); val api = DashboardApi(SavedRollouts(store), store, Linter(), Limits(), null)
        val made = api.tests("my-shop", buildJsonObject { put("text", """{"id":"x","sources":{"a":{"url":"/a/{{q}}/b"}},"root":{"type":"text","props":{"text":"${'$'}5 \"\"\" x"}}}""") }); val text = made.str("text")
        assertEquals("MyShopTest.kt", made.str("name")); assertContains(text, "on(\"GET /a/{any}/b\""); assertEquals(2, text.split("\"\"\"").size - 1, "nothing in the screen ends the string"); assertContains(text, "${'$'}{'${'$'}'}5")
        assertEquals(422, assertFailsWith<Refused> { api.tests("a", buildJsonObject { put("text", "{") }) }.status)
    }

    @Test fun codingToolsUseTheProtocol() = runBlocking<Unit> {
        val store = MemoryScreenStore(); val rollouts = SavedRollouts(store); val dashboard = Dashboard(rollouts, store); val editor = DashboardUser("CI (token)", true, false, false); val all = DashboardUser("CI (token)", true, true, false); val reader = DashboardUser("R", false, false, false)
        suspend fun send(method: String, params: String = "{}", user: DashboardUser = editor) = dashboard.mcp(Json.parseToJsonElement("""{"jsonrpc":"2.0","id":7,"method":"$method","params":$params}""").jsonObject, user)!!
        suspend fun use(tool: String, args: String = "{}", user: DashboardUser = editor) = send("tools/call", """{"name":"$tool","arguments":$args}""", user).let { r -> assertNull(r["error"], "$r"); r.getValue("result").jsonObject.let { (it.getValue("isError") == JsonPrimitive(true)) to it.getValue("content").jsonArray.single().jsonObject.str("text") } }
        suspend fun tools(user: DashboardUser) = send("tools/list", user = user).getValue("result").jsonObject.getValue("tools").jsonArray.map { it.jsonObject.str("name") }
        assertEquals("2025-06-18", send("initialize", """{"protocolVersion":"2025-06-18"}""")["result"]!!.jsonObject.str("protocolVersion")); assertEquals(MCP_VERSIONS.first(), send("initialize", """{"protocolVersion":"1999-01-01"}""")["result"]!!.jsonObject.str("protocolVersion"))
        assertNull(dashboard.mcp(Json.parseToJsonElement("""{"jsonrpc":"2.0","method":"notifications/initialized"}""").jsonObject, editor)); assertEquals(-32601, send("nothing")["error"]!!.jsonObject.getValue("code").jsonPrimitive.int)
        assertFalse("release_screen" in tools(editor)); assertFalse("save_draft" in tools(reader)); assertTrue("release_screen" in tools(all)); assertTrue(send("tools/call", """{"name":"release_screen","arguments":{"id":"home"}}""")["error"] != null)
        val good = """{"id":"home","root":{"type":"text","props":{"text":"Tea"}}}"""; assertContains(use("list_components").second, "bottomBar"); assertContains(use("list_components", """{"name":"loader"}""").second, "ripple")
        assertContains(use("check_screen", """{"id":"home","document":{"id":"home","root":{"type":"madeUp"}}}""").second, "madeUp")
        assertEquals(false, use("save_draft", """{"id":"home","document":$good,"version":0}""").first); assertTrue(use("save_draft", """{"id":"home","document":$good,"version":0}""").first, "an old version must not win"); assertContains(use("read_screen", """{"id":"home"}""").second, "Tea"); assertTrue(use("read_screen", """{"id":"none"}""").first)
        assertEquals(false to "Released.", use("release_screen", """{"id":"home"}""", all)); assertContains(use("list_screens").second, "\"published\":1"); assertContains(use("read_analytics").second, "{")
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
