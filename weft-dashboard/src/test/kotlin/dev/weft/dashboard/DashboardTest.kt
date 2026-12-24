package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import kotlin.test.*

class DashboardTest {
    private val store = MemoryScreenStore(); private val rollouts = SavedRollouts(store)
    private val images = mutableMapOf<String, ByteArray>()
    private fun shop(title: String, id: String = "shop") = document(id) { state("n", 1); content { text(title) } }
    private val people = mapOf("vera" to DashboardUser("vera"), "ed" to DashboardUser("ed", canEdit = true), "rita" to DashboardUser("rita", canEdit = true, canRelease = true))

    private class Page(val test: ApplicationTestBuilder, val as_: String?) {
        suspend fun send(method: HttpMethod, path: String, body: String? = null, header: Boolean = true, site: String? = null): Pair<Int, JsonObject> {
            val r = test.client.request("/weft/api/screens$path") { this.method = method; as_?.let { header("User", it) }; if (header) header("Weft-Dashboard", "1"); site?.let { header("Sec-Fetch-Site", it) }; body?.let { setBody(it) } }
            return r.status.value to (runCatching { Json.parseToJsonElement(r.bodyAsText()).jsonObject }.getOrNull() ?: JsonObject(emptyMap()))
        }
        suspend fun get(path: String = "") = send(HttpMethod.Get, path); suspend fun post(path: String, body: String) = send(HttpMethod.Post, path, body)
        suspend fun save(id: String, text: String, version: Int) = send(HttpMethod.Put, "/$id/draft", buildJsonObject { put("text", text); put("version", version) }.toString())
    }
    private val Pair<Int, JsonObject>.error get() = second["error"]?.jsonPrimitive?.content.orEmpty()
    private fun test(block: suspend ApplicationTestBuilder.(vera: Page, ed: Page, rita: Page) -> Unit) = testApplication {
        routing { route("/weft") { weftDashboard(rollouts, store, goals = listOf("signed_up"), saveImage = { name, bytes -> images[name] = bytes; "https://cdn.test/$name" }) { call -> val name = call.request.headers["User"]; if (name == "login") call.respondRedirect("/login"); people[name] } } }
        block(Page(this, "vera"), Page(this, "ed"), Page(this, "rita"))
    }
    private fun title(user: String? = null) = rollouts.current("shop", user)!!.root.props["text"]!!.jsonPrimitive.content

    @Test fun aChosenPictureIsKeptAndGetsAnAddress() = testApplication {
        val store = MemoryScreenStore(); val rollouts = SavedRollouts(store); val kept = mutableMapOf<String, ByteArray>()
        val people = mapOf("ed" to DashboardUser("ed", canEdit = true), "vera" to DashboardUser("vera"))
        routing {
            route("/weft") { weftDashboard(rollouts, store, saveImage = { name, bytes -> kept[name] = bytes; "https://cdn.test/$name" }) { people[it.request.headers["User"]] } }
            route("/none") { weftDashboard(rollouts, store) { people["ed"] } }
        }
        val png = "\u0089PNG\r\n\u001A\n tea".toByteArray(Charsets.ISO_8859_1); fun data(b: ByteArray) = """{"data":"${java.util.Base64.getEncoder().encodeToString(b)}"}"""
        suspend fun send(who: String, body: String, at: String = "/weft", header: Boolean = true) = client.post("$at/api/picture") { header("User", who); if (header) header("Weft-Dashboard", "1"); setBody(body) }.let { it.status.value to it.bodyAsText() }
        val (status, answer) = send("ed", data(png)); assertEquals(200, status); val name = kept.keys.single(); assertTrue(name.endsWith(".png")); assertTrue("https://cdn.test/$name" in answer); send("ed", data(png)); assertEquals(1, kept.size, "the same picture once")
        assertEquals(403, send("vera", data(png)).first); assertEquals(403, send("ed", data(png), header = false).first); assertEquals(422, send("ed", data("<svg onload='x'/>".toByteArray())).first); assertEquals(400, send("ed", """{"data":"%%"}""").first); assertEquals(404, send("ed", data(png), "/none").first)
        assertEquals(413, send("ed", data(png + ByteArray(MAX_PICTURE))).first); assertEquals(1, kept.size)
    }
    @Test fun aChangeGoesFromDraftToEveryone() = test { _, ed, rita ->
        rollouts.publish(shop("one"), push = setOf("n")); val (_, screen) = ed.get("/shop"); val text = screen["text"]!!.jsonPrimitive.content; assertFalse("revision" in text); assertEquals(1, screen["version"]!!.jsonPrimitive.int)
        assertEquals(200, ed.save("shop", text.replace("one", "two"), 0).first); assertEquals("one", title()); assertEquals("ed", rita.get().second["screens"]!!.jsonArray[0].jsonObject["draft"]!!.jsonObject["by"]!!.jsonPrimitive.content)
        assertEquals(200, rita.post("/shop/release", """{"percent":50,"draft":1,"version":1}""").first); val users = (1..200).map { "u$it" }; assertEquals(setOf("one", "two"), users.map { title(it) }.toSet()); assertNull(store.draft("shop"))
        val status = rita.get("/shop").second; assertEquals(200, status["rollout"]!!.jsonObject.let { it["served"]!!.jsonPrimitive.int + users.count { u -> title(u) == "one" } }); assertTrue("two" in status["text"]!!.jsonPrimitive.content)
        assertEquals(200, rita.post("/shop/percent", """{"percent":100,"version":2}""").first); assertEquals("one", title()); assertEquals(200, rita.post("/shop/finish", """{"version":3}""").first); assertEquals("two", title()); assertEquals(setOf("n"), store.load("shop")!!.push)
        val history = rita.get("/shop").second["history"]!!.jsonArray.map { it.jsonObject }; assertEquals(listOf("finish" to "rita", "percent" to "rita", "start" to "rita", "publish" to "server"), history.map { it["action"]!!.jsonPrimitive.content to it["by"]!!.jsonPrimitive.content })
        assertTrue("one" in ed.get("/shop/versions/${history.last()["revision"]}").second["text"]!!.jsonPrimitive.content); assertEquals(404, ed.get("/shop/versions/7").first)
    }
    @Test fun aTestIsStartedAndRead() = test { vera, ed, rita ->
        rollouts.publish(shop("one")); ed.save("shop", shop("two").encode(), 0); val start = """{"percent":50,"goal":"signed_up","draft":1,"version":1}"""
        assertEquals(400, rita.post("/shop/release", start.replace("signed_up", "typo")).first); assertEquals(400, rita.post("/shop/release", start.replace("50", "100")).first); assertEquals(200, rita.post("/shop/release", start).first)
        val users = (1..300).map { "u$it" }; users.forEach { rollouts.current("shop", it) }; users.take(90).forEach { rollouts.reached("signed_up", it) }; val t = vera.get("/shop").second["rollout"]!!.jsonObject["test"]!!.jsonObject; fun n(name: String) = t[name]!!.jsonPrimitive.int
        assertEquals(300 to 90, n("people") + n("oldPeople") to n("reached") + n("oldReached")); assertEquals("signed_up", t["goal"]!!.jsonPrimitive.content); assertTrue("keeps its percentage" in rita.post("/shop/percent", """{"percent":60,"version":2}""").error)
        ed.save("shop", shop("three").encode(), 0); assertTrue("End it first" in rita.post("/shop/release", """{"percent":50,"draft":1,"version":2}""").error); assertEquals(200, rita.post("/shop/finish", """{"version":2}""").first); assertTrue("signed_up: " in rita.get("/shop").second["history"]!!.jsonArray[0].jsonObject["detail"]!!.jsonPrimitive.content)
    }
    @Test fun aDraftGoesOutLater() = test { vera, ed, rita ->
        val now = System.currentTimeMillis(); fun plan(at: Long, until: Long? = null, draft: Int = 1, version: Int = 1) = """{"at":$at,"until":$until,"draft":$draft,"version":$version}"""
        assertEquals(200, ed.save("shop", shop("sale").encode(), 0).first); assertTrue("new" in rita.post("/shop/plan", plan(now + 9_000, version = 0)).error); rollouts.publish(shop("one"))
        assertEquals(403, ed.post("/shop/plan", plan(now + 9_000)).first); assertEquals(422, rita.post("/shop/plan", plan(now - 90_000)).first); assertEquals(422, rita.post("/shop/plan", plan(now + 9_000, now + 8_000)).first); assertEquals(200, rita.post("/shop/plan", plan(now + 600_000, now + 900_000)).first)
        val seen = vera.get("/shop").second; assertEquals("false", seen["plan"]!!.jsonObject["running"]!!.jsonPrimitive.content); assertTrue("sale" in seen["text"]!!.jsonPrimitive.content, "the next change starts from the planned version"); assertNull(seen["draft"]); assertEquals("one", title())
        ed.save("shop", shop("other").encode(), 0); assertEquals(409, rita.post("/shop/release", """{"percent":5,"draft":1,"version":2}""").first); assertEquals(409, rita.post("/shop/plan/end", """{"version":2}""").first); assertEquals(200, rita.post("/shop/plan", plan(now - 1_000, now + 900_000, version = 2)).first); assertEquals("other", title())
        assertNotNull(vera.get().second["screens"]!!.jsonArray[0].jsonObject["plan"]); val planned = vera.get("/shop").second["history"]!!.jsonArray.map { it.jsonObject }.last { it["action"]!!.jsonPrimitive.content == "plan" }; assertTrue("sale" in ed.get("/shop/versions/${planned["revision"]}").second["text"]!!.jsonPrimitive.content)
        val version = store.load("shop")!!.version; assertEquals(200, rita.post("/shop/plan/end", """{"version":$version}""").first); assertEquals("one", title()); assertEquals(409, rita.post("/shop/plan/cancel", """{"version":${version + 1}}""").first)
    }
    @Test fun everyoneHasTheirLimits() = test { vera, ed, rita ->
        rollouts.publish(shop("one")); assertEquals(200, vera.get("/shop").first); assertEquals(403, vera.save("shop", "{}", 0).first); assertEquals(200, ed.save("shop", shop("two").encode(), 0).first)
        for (path in listOf("release", "percent", "finish", "rollback")) { assertEquals(403, ed.post("/shop/$path", """{"percent":5,"draft":1,"version":1}""").first, path); assertEquals(401, Page(this, null).post("/shop/$path", "{}").first, path) }
        assertEquals(403, vera.send(HttpMethod.Delete, "/shop/draft", """{"version":1}""").first); assertEquals(401, Page(this, null).get().first); assertEquals("one", title())
        val body = """{"percent":100,"draft":1,"version":1}"""; assertEquals(403, rita.send(HttpMethod.Post, "/shop/release", body, header = false).first); assertEquals(403, rita.send(HttpMethod.Post, "/shop/release", body, site = "cross-site").first); assertEquals("one", title())
        val client = createClient { followRedirects = false }; val login = client.get("/weft/") { header("User", "login") }; assertEquals("/login", login.headers["Location"])
    }
    @Test fun nobodyReleasesWhatTheyHaveNotSeen() = test { _, ed, rita ->
        rollouts.publish(shop("one")); assertEquals(200, ed.save("shop", shop("two").encode(), 0).first); assertEquals("ed saved a newer draft. Reload to see it.", rita.save("shop", "x", 0).error); assertEquals(200, ed.save("shop", shop("three").encode(), 1).first)
        assertEquals(409, rita.post("/shop/release", """{"percent":100,"draft":1,"version":1}""").first); rollouts.publish(shop("code")); val late = rita.post("/shop/release", """{"percent":100,"draft":2,"version":1}"""); assertEquals(409, late.first); assertTrue("Someone else" in late.error); assertEquals("code", title())
        assertEquals(200, rita.post("/shop/release", """{"percent":10,"draft":2,"version":2}""").first); ed.save("shop", shop("four").encode(), 0); assertTrue("take it back" in rita.post("/shop/release", """{"percent":100,"draft":1,"version":3}""").error)
        assertEquals(200, rita.post("/shop/rollback", """{"version":1}""").first, "taking back never waits"); assertEquals("This rollout has already ended.", rita.post("/shop/rollback", "{}").error)
        assertEquals(409, ed.send(HttpMethod.Delete, "/shop/draft", """{"version":9}""").first); assertEquals(200, ed.send(HttpMethod.Delete, "/shop/draft", """{"version":1}""").first)
    }
    @Test fun aBrokenDraftIsKeptButNotReleased() = test { _, ed, rita ->
        suspend fun release(text: String, version: Int, percent: Int = 100) = ed.save("new", text, version - 1).let { assertEquals(200, it.first); rita.post("/new/release", """{"percent":$percent,"draft":$version,"version":0}""") }
        assertTrue("cannot be read" in release("{ oops", 1).error); assertEquals("{ oops", ed.get("/new").second["draft"]!!.jsonObject["text"]!!.jsonPrimitive.content); assertTrue("is named \"new\"" in release(shop("x").encode(), 2).error)
        val bad = release("""{"id":"new","root":{"type":"text","props":{"text":"{{1 +}}"}}}""", 3); assertEquals(422, bad.first); assertTrue(bad.second["issues"]!!.jsonArray.isNotEmpty())
        assertTrue("to everyone" in release(shop("x", "new").encode(), 4, 5).error); assertEquals(200, rita.post("/new/release", """{"percent":100,"draft":4,"version":0}""").first); assertNotNull(rollouts.current("new", null))
        assertEquals(400, rita.post("/new/percent", """{"percent":101,"version":1}""").first); assertEquals(400, rita.post("/new/percent", "[1]").first); assertEquals(400, ed.save("a%20b", "{}", 0).first); assertEquals(404, ed.get("/none").first)
    }
    @Test fun connectingNeedsPermissionAndExamplesStayHere() = test { vera, ed, rita ->
        suspend fun Page.wire(body: String) = test.client.post("/weft/api/wiring") { header("User", as_); header("Weft-Dashboard", "1"); setBody(body) }.let { it.status.value to Json.parseToJsonElement(it.bodyAsText()).jsonObject }
        assertEquals(403, vera.wire("{}").first); assertEquals(400, ed.wire("{}").first); assertEquals(422, ed.wire("""{"text":"{"}""").first); assertEquals(200, ed.wire(buildJsonObject { put("text", shop("x").encode()) }.toString()).first)
        val text = shop("x", "new").copy(meta = buildJsonObject { put("team", "tea"); putJsonObject("replies") { put("GET /people", "a real name") } }).encode(); ed.save("new", text, 0)
        assertEquals(200, rita.post("/new/release", """{"percent":100,"draft":1,"version":0}""").first); assertEquals(setOf("team"), rollouts.current("new", null)!!.meta.keys)
    }
    @Test fun theBuilderLearnsYourComponentsAndPictures() = testApplication {
        rollouts.publish(shop("one")); val png = byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10); val asked = mutableListOf<String>()
        routing { route("/weft") { weftDashboard(rollouts, store, Linter(Catalog.Default + StoreMap), loadImage = { asked += it; if ("svg" in it) "<svg onload='x'/>".toByteArray() else if ("none" in it) null else png }) { c -> people[c.request.headers["User"]] } } }
        val screen = Page(this, "vera").get("/shop").second; val map = screen["components"]!!.jsonArray.single().jsonObject; assertEquals("storeMap", map["name"]!!.jsonPrimitive.content); assertTrue(screen["pictures"]!!.jsonPrimitive.boolean)
        assertEquals(listOf("lat" to true, "lng" to true, "zoom" to false, "style" to false), map["props"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content to it.jsonObject["required"]!!.jsonPrimitive.boolean })
        suspend fun image(url: String, user: String? = "vera", header: Boolean = true) = client.get("/weft/api/image") { parameter("url", url); user?.let { header("User", it) }; if (header) header("Weft-Dashboard", "1") }
        val good = image("https://cdn.test/a.png?w=1&h=2"); assertEquals(200, good.status.value); assertEquals(ContentType.Image.PNG, good.contentType()); assertContentEquals(png, good.readRawBytes()); assertEquals(listOf("https://cdn.test/a.png?w=1&h=2"), asked)
        assertEquals(404, image("https://cdn.test/x.svg").status.value); assertEquals(404, image("https://cdn.test/none").status.value); asked.clear()
        assertEquals(401, image("https://cdn.test/a.png", null).status.value); assertEquals(403, image("https://cdn.test/a.png", header = false).status.value); assertEquals(404, image("http://localhost/a.png").status.value); assertEquals(404, image("file:///etc/hosts").status.value); assertEquals(emptyList(), asked)
    }
    private val figma = java.io.File("../figma-plugin/example.weft.json").readText()
    private suspend fun Page.import(body: String): Pair<Int, JsonObject> = test.client.post("/weft/api/import") { header("User", as_); header("Weft-Dashboard", "1"); setBody(body) }.let { it.status.value to Json.parseToJsonElement(it.bodyAsText()).jsonObject }
    @Test fun aFigmaDesignBecomesDraftsThatCanBeReleased() = test { vera, ed, rita ->
        assertEquals(403, vera.import(figma).first); val done = ed.import(figma); assertEquals(200, done.first); assertEquals(listOf("sign-in", "home", "green-tea-details"), done.second["screens"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals(1, images.size); val (name, bytes) = images.entries.single(); assertTrue(name.endsWith(".png")); assertEquals(0x89.toByte(), bytes[0]); val home = store.draft("home")!!; assertEquals("ed", home.by); assertTrue("https://cdn.test/$name" in home.text); assertFalse("figma:" in home.text)
        for (id in listOf("sign-in", "home", "green-tea-details")) { val found = Linter().lint(Document.decode(store.draft(id)!!.text)); assertEquals(emptyList(), found.filter { it.severity == Severity.Error || "contrast" !in it.rule }.map { "$id: ${it.message}" }); assertEquals(200, rita.post("/$id/release", """{"percent":100,"draft":1,"version":0}""").first, id) }
    }
    @Test fun importingNeverReplacesADraftUnasked() = test { _, ed, rita ->
        ed.save("home", "{ mine", 0); val asked = rita.import(figma); assertEquals("ed", asked.second["taken"]!!.jsonArray.single().jsonObject["by"]!!.jsonPrimitive.content); assertEquals("{ mine", store.draft("home")!!.text); assertNull(store.draft("sign-in"), "all or nothing"); assertTrue(images.isEmpty())
        assertEquals(200, rita.import(figma.replaceFirst("{", "{\"replace\":true,")).first); assertEquals("rita" to 2L, store.draft("home")!!.let { it.by to it.version })
    }
    @Test fun aDamagedOrUnsafeImportIsRefused() = test { _, ed, _ ->
        val picture = Json.parseToJsonElement(figma).jsonObject["images"]!!.jsonArray[0].jsonObject["data"]!!.jsonPrimitive.content; fun encoded(text: String) = java.util.Base64.getEncoder().encodeToString(text.toByteArray())
        for ((what, body) in mapOf("empty" to "{}", "other" to """{"weft":"figma","version":2,"screens":[]}""", "none" to """{"weft":"figma","version":1,"screens":[]}""", "shape" to """{"weft":"figma","version":1,"screens":[1]}""", "name" to figma.replace("\"id\": \"home\"", "\"id\": \"../home\""), "svg" to figma.replace(picture, encoded("<svg onload='x'/>")), "base64" to figma.replace(picture, "***")))
            assertTrue(ed.import(body).first in listOf(400, 422), what)
        assertTrue(store.drafts().isEmpty()); assertTrue(images.isEmpty())
    }
    @Test fun servesOnlyItsOwnFiles() = test { _, _, _ ->
        suspend fun get(path: String) = createClient { followRedirects = false }.get(path) { header("User", "vera") }
        assertEquals("/weft/", get("/weft").headers["Location"]); val page = get("/weft/"); assertEquals(200, page.status.value); assertTrue("frame-ancestors 'none'" in page.headers["Content-Security-Policy"]!!); assertEquals("nosniff", page.headers["X-Content-Type-Options"])
        assertEquals(ContentType.Text.JavaScript, get("/weft/dashboard.js").contentType()!!.withoutParameters())
        for (path in listOf("../dev/weft/dashboard/Dashboard.class", "%2e%2e/dev/weft/dashboard/DashboardUser.class", "..%2f..%2fMETA-INF/MANIFEST.MF", ".hidden", "builder", "none.js")) assertEquals(404, get("/weft/$path").status.value, path)
        assertEquals(401, client.get("/weft/dashboard.js").status.value)
    }
}
