package dev.weft.portal

import dev.weft.core.Document
import dev.weft.ktor.PortalClient
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import kotlin.test.*

class PortalTest {
    private companion object { val db: EmbeddedPostgres by lazy { EmbeddedPostgres.builder().start().also { Runtime.getRuntime().addShutdownHook(Thread(it::close)) } } }
    private var now = 1_800_000_000_000L

    /** One browser: it keeps its cookie. */
    private inner class Person(val http: HttpClient) {
        var cookie: String? = null
        suspend fun raw(method: HttpMethod, path: String, body: String? = null, header: String? = "Weft-Portal"): HttpResponse = http.request("/$path") {
            this.method = method; header?.let { header(it, "1") }; cookie?.let { header(HttpHeaders.Cookie, "weft_portal=$it") }; body?.let { setBody(it) }
        }.also { r -> r.headers.getAll(HttpHeaders.SetCookie)?.forEach { c -> cookie = c.substringAfter("weft_portal=").substringBefore(';').ifEmpty { null } } }
        suspend fun ask(status: Int, method: HttpMethod, path: String, body: String? = null): JsonObject { val r = raw(method, "api/$path", body); val text = r.bodyAsText(); assertEquals(status, r.status.value, "$path: $text"); return Json.parseToJsonElement(text).jsonObject }
        suspend fun get(path: String, status: Int = 200) = ask(status, HttpMethod.Get, path)
        suspend fun post(path: String, body: String = "{}", status: Int = 200) = ask(status, HttpMethod.Post, path, body)
        suspend fun dash(app: String, method: HttpMethod, path: String, body: String? = null, status: Int = 200): JsonObject { val r = raw(method, "apps/$app/screens/api/$path", body, "Weft-Dashboard"); val text = r.bodyAsText(); assertEquals(status, r.status.value, "$path: $text"); return Json.parseToJsonElement(text).jsonObject }
        /** Writes [text] as a draft and releases it. */
        suspend fun release(app: String, id: String, text: String, more: String = "\"percent\":100") {
            val draft = dash(app, HttpMethod.Put, "screens/$id/draft", buildJsonObject { put("text", text); put("version", 0) }.toString())["version"]
            dash(app, HttpMethod.Post, "screens/$id/release", """{$more,"draft":$draft,"version":${version(app, id)}}""")
        }
        suspend fun version(app: String, id: String) = dash(app, HttpMethod.Get, "screens/$id")["version"]
    }
    private fun with(store: PortalStore = MemoryPortalStore(), open: Boolean = false, test: suspend ApplicationTestBuilder.(Portal, () -> Person) -> Unit) = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val portal = Portal(store, "http://localhost", scope, "CODE", open, clock = { now }, hashRounds = 1_000)
        routing { weftPortal(portal) }
        try { test(portal) { Person(createClient { followRedirects = false }) } } finally { scope.cancel() }
    }
    private suspend fun Person.first() = apply { post("setup", """{"code":"code","name":"Ann","email":"Ann@Example.com","password":"a long password"}""") }
    private suspend fun Person.app(name: String = "Tea shop") = post("apps", """{"name":"$name"}""")["id"]!!.jsonPrimitive.content
    private suspend fun Person.join(owner: Person, app: String, role: String, name: String) = apply {
        val link = owner.post("apps/$app/invites", """{"role":"$role"}""")["link"]!!.jsonPrimitive.content.substringAfterLast('/')
        post("sign-up", """{"invite":"$link","name":"$name","email":"$name@example.com","password":"another password"}""")
    }
    private fun screen(id: String, root: String) = """{"schema":1,"id":"$id","root":$root}"""
    private fun button(text: String, to: String) = """{"type":"button","props":{"text":"$text"},"on":{"click":[{"do":"navigate","args":{"route":"$to"}}]}}"""

    @Test fun anEmptyPortalCanBePrepared() = with { portal, new ->
        val home = Document.decode(screen("home", """{"type":"text","props":{"text":"Hello"}}"""))
        assertTrue(portal.prepare("Ann@example.com", "a long password", "My app", "a-known-key", listOf(home)))
        // Only the first time, so nothing that people changed is lost.
        assertFalse(portal.prepare("eve@example.com", "a long password", "Other", "another-key", emptyList()))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val http = createClient { }
        assertTrue("Hello" in PortalClient(http, "http://localhost", "my-app", "a-known-key", scope).screens.load("home", emptyMap()))
        assertFails { PortalClient(http, "http://localhost", "my-app", "wrong-key", scope).screens.load("home", emptyMap()) }
        new().apply { post("sign-in", """{"email":"ann@example.com","password":"a long password"}"""); assertEquals(1, get("apps")["apps"]!!.jsonArray.size) }
        new().post("sign-in", """{"email":"eve@example.com","password":"a long password"}""", 401)
        scope.cancel()
    }

    @Test fun onlyTheCodeMakesTheFirstAccount() = with { _, new ->
        val ann = new(); assertTrue(ann.get("me")["setup"]!!.jsonPrimitive.boolean)
        ann.post("setup", """{"code":"nope","name":"Ann","email":"a@b.co","password":"a long password"}""", 403)
        ann.post("setup", """{"code":"CODE","name":"Ann","email":"a@b.co","password":"short"}""", 422)
        ann.first(); assertEquals("ann@example.com", ann.get("me")["me"]!!.jsonObject["email"]!!.jsonPrimitive.content)
        new().post("setup", """{"code":"CODE","name":"Eve","email":"eve@b.co","password":"a long password"}""", 409)
        new().post("sign-up", """{"name":"Eve","email":"eve@b.co","password":"a long password"}""", 403)
        new().get("apps", 401)
    }

    @Test fun signingInAndOut() = with { portal, new ->
        val ann = new().first(); val stolen = ann.cookie
        assertTrue(portal.store.all("session").none { stolen!! in it.id + it.data }); assertTrue(portal.store.all("account").none { "a long password" in it.data })
        val other = new(); other.post("sign-in", """{"email":"ann@example.com","password":"wrong"}""", 401); other.post("sign-in", """{"email":"nobody@example.com","password":"wrong"}""", 401)
        other.post("sign-in", """{"email":" ANN@example.com","password":"a long password"}""")
        // A new password ends the sessions elsewhere.
        other.post("password", """{"old":"a long password","new":"a longer password"}"""); other.get("apps"); ann.get("apps", 401)
        other.post("sign-out"); other.get("apps", 401)
        val guess = new(); repeat(10) { guess.post("sign-in", """{"email":"ann@example.com","password":"guess$it"}""", 401) }
        guess.post("sign-in", """{"email":"ann@example.com","password":"a longer password"}""", 429)
        now += 16 * 60_000; guess.post("sign-in", """{"email":"ann@example.com","password":"a longer password"}""")
        now += 31 * 86_400_000L; guess.get("apps", 401)
    }

    @Test fun anotherSiteCannotAct() = with { _, new ->
        val ann = new().first()
        assertEquals(403, ann.raw(HttpMethod.Post, "api/apps", """{"name":"x"}""", header = null).status.value)
        val page = ann.raw(HttpMethod.Get, ""); assertEquals(200, page.status.value); assertTrue("frame-ancestors 'none'" in page.headers["Content-Security-Policy"]!!)
        val set = new().raw(HttpMethod.Post, "api/sign-in", """{"email":"ann@example.com","password":"a long password"}""").headers["Set-Cookie"]!!
        assertTrue("HttpOnly" in set && "SameSite=Lax" in set, set)
    }

    @Test fun rolesAndInvitations() = with { _, new ->
        val ann = new().first(); val app = ann.app(); assertEquals("tea-shop", app); assertEquals("tea-shop-2", ann.app()); assertEquals("cafe-ole", ann.app("Café Olé")); assertEquals("app", ann.app("چائے"))
        val vic = new().join(ann, app, "Viewer", "vic"); val eddy = new().join(ann, app, "Editor", "eddy")
        assertEquals(1, vic.get("apps")["apps"]!!.jsonArray.size); vic.get("apps/tea-shop-2", 404); vic.get("apps/$app")
        vic.dash(app, HttpMethod.Put, "screens/home/draft", """{"text":"{}","version":0}""", 403); vic.post("apps/$app/invites", """{"role":"Owner"}""", 403); vic.post("apps/$app/goals", """{"name":"x","on":true}""", 403)
        eddy.dash(app, HttpMethod.Put, "screens/home/draft", buildJsonObject { put("text", screen("home", button("Go", "tea"))); put("version", 0) }.toString())
        eddy.dash(app, HttpMethod.Post, "screens/home/release", """{"percent":100,"draft":1,"version":0}""", 403)
        // A link works once, and never takes rights away.
        val link = ann.post("apps/$app/invites", """{"role":"Viewer"}""")["link"]!!.jsonPrimitive.content.substringAfterLast('/')
        eddy.post("links/$link"); assertEquals("Editor", eddy.get("apps/$app")["role"]!!.jsonPrimitive.content); vic.post("links/$link", status = 404)
        ann.post("apps/$app/members", """{"email":"ann@example.com","role":"Viewer"}""", 409)
        ann.post("apps/$app/members", """{"email":"eddy@example.com"}"""); eddy.get("apps/$app", 404); vic.post("apps/$app/members", """{"email":"vic@example.com"}"""); vic.get("apps/$app", 404)
        // Only who set the portal up can help with a forgotten password.
        vic.post("accounts/reset", """{"email":"ann@example.com"}""", 403); val reset = ann.post("accounts/reset", """{"email":"vic@example.com"}""")["link"]!!.jsonPrimitive.content.substringAfterLast('/')
        new().post("links/$reset", """{"password":"short"}""", 422); new().apply { post("links/$reset", """{"password":"a new password"}"""); get("apps") }; vic.get("apps", 401); new().post("links/$reset", """{"password":"a new password"}""", 404)
    }

    @Test fun everyAppHasItsOwnScreens() = with { _, new -> apart(new) }
    @Test fun everyAppHasItsOwnScreensInPostgres() {
        val store = PostgresPortalStore(db.postgresDatabase); runBlocking { store.createTables(); store.createTables() }
        with(store) { _, new -> apart(new) }
        // Another server with the same database.
        with(store) { _, new -> new().apply { post("sign-in", """{"email":"ann@example.com","password":"a long password"}"""); assertEquals(2, get("apps")["apps"]!!.jsonArray.size); assertEquals(1L, events("tea-shop", "ordered")) } }
    }
    private suspend fun Person.events(app: String, name: String) = get("apps/$app/events")["events"]!!.jsonArray.map { it.jsonObject }.find { it["name"]!!.jsonPrimitive.content == name }?.get("counts")?.jsonArray?.sumOf { it.jsonPrimitive.long } ?: 0L
    private suspend fun ApplicationTestBuilder.apart(new: () -> Person) {
        val ann = new().first(); val tea = ann.app(); val book = ann.app("Books")
        ann.release(tea, "home", screen("home", """{"type":"text","props":{"text":"Tea"}}""")); ann.release(book, "home", screen("home", """{"type":"text","props":{"text":"Books"}}"""))
        val key = ann.get("apps/$tea")["key"]!!.jsonPrimitive.content
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val http = createClient { install(io.ktor.client.plugins.HttpTimeout) }
        val app = PortalClient(http, "http://localhost", tea, key, scope, facts = { mapOf("country" to "PK", "language" to "اردو") }) { "u1" }
        val document = Document.decode(app.screens.load("home", emptyMap())); assertEquals("home", document.id); assertTrue("Tea" in document.encode()); assertFalse("Books" in document.encode())
        assertFails { app.screens.load("missing", emptyMap()) }; assertFails { PortalClient(http, "http://localhost", book, key, scope).screens.load("home", emptyMap()) }
        app.track("ordered"); app.track("not a name!"); app.send()
        assertEquals(1L, ann.events(tea, "ordered")); assertEquals(0L, ann.events(book, "ordered")); assertEquals(1L, ann.events(tea, "screen_opened")); assertEquals(0L, ann.events(tea, "not a name!"))
        // A change reaches the open app.
        val patch = scope.async { app.live.patches("home", emptyMap()) { document.revision }.first() }
        ann.release(tea, "home", screen("home", """{"type":"text","props":{"text":"Green tea"}}""")); withTimeout(20_000) { assertTrue("Green tea" in patch.await().encode()) }
        // Closed means closed.
        ann.post("apps/$tea/closed", """{"closed":true}"""); now(); assertFails { app.screens.load("home", emptyMap()) }; ann.dash(tea, HttpMethod.Put, "screens/new/draft", """{"text":"{}","version":0}""", 403)
        scope.cancel()
    }
    private fun now() { now += 5_000 }

    @Test fun appsSendAnalyticsAndGetSettings() = with { portal, new -> services(portal, new) }
    @Test fun analyticsAndSettingsSurviveInPostgres() {
        val store = PostgresPortalStore(EmbeddedPostgres.builder().start().also { Runtime.getRuntime().addShutdownHook(Thread(it::close)) }.postgresDatabase); runBlocking { store.createTables() }
        with(store) { portal, new ->
            services(portal, new)
            // A second server with the same database, while the first one still runs.
            with(store) { _, other ->
                val ann = other().apply { post("sign-in", """{"email":"ann@example.com","password":"a long password"}""") }
                assertEquals(2, ann.insights("tea-shop")); val delivery = ann.dash("tea-shop", HttpMethod.Get, "delivery")["versions"]!!.jsonArray; assertEquals(2, delivery.size)
                assertTrue("Published app configuration v1" in ann.dash("tea-shop", HttpMethod.Get, "workspace").toString())
                ann.dash("tea-shop", HttpMethod.Post, "delivery", """{"version":0,"entries":[]}""", 409)
            }
        }
    }
    private suspend fun Person.insights(app: String) = dash(app, HttpMethod.Get, "insights?minutes=1440")["events"]!!.jsonPrimitive.int
    private suspend fun ApplicationTestBuilder.services(portal: Portal, new: () -> Person) {
        val ann = new().first(); val tea = ann.app(); val book = ann.app("Books"); val key = ann.get("apps/$tea")["key"]!!.jsonPrimitive.content; ann.post("apps/$tea/goals", """{"name":"purchase","on":true}""")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val http = createClient { }
        val app = PortalClient(http, "http://localhost", tea, key, scope) { "u1" }.services("Android", 7); val nobody = PortalClient(http, "http://localhost", tea, key, scope).services("Android", 7)
        assertTrue(app.track("purchase", "basket", revenueCents = 450, token = "one")); assertFalse(app.track("purchase", "basket", revenueCents = 450, token = "one")) // a retry counts once
        assertTrue(app.report(IllegalStateException("private"), true, "basket"))
        assertEquals(2, ann.insights(tea)); assertEquals(0, ann.insights(book)); assertEquals(1L, ann.events(tea, "purchase")); assertFalse("private" in ann.dash(tea, HttpMethod.Get, "insights?minutes=1440").toString())
        assertFails { PortalClient(http, "http://localhost", book, key, scope).services("Android", 7).configuration() }

        val entries = """[{"key":"new_basket","kind":"flag","platform":"All","percent":100,"value":"true"},{"key":"few","kind":"flag","platform":"All","percent":99,"value":"true"},
            {"key":"update.Android","kind":"update","platform":"Android","percent":100,"latest":9,"minimum":8,"value":"Please update","url":"https://play.google.com/store/apps/details?id=a"}]"""
        ann.dash(tea, HttpMethod.Post, "delivery", """{"version":0,"entries":$entries}"""); ann.dash(tea, HttpMethod.Post, "delivery", """{"version":0,"entries":[]}""", 409)
        val config = app.configuration(); assertTrue(config["values"]!!.jsonObject["new_basket"]!!.jsonPrimitive.boolean); assertTrue(config["update"]!!.jsonObject["required"]!!.jsonPrimitive.boolean)
        assertEquals(setOf("new_basket"), nobody.configuration()["values"]!!.jsonObject.keys) // without an id nobody can be in a share of the users
        val ed = new().join(ann, tea, "Editor", "ed"); ed.dash(tea, HttpMethod.Post, "delivery", """{"version":1,"entries":[]}""", 403)
        portal.flush(); scope.cancel()
    }

    @Test fun slackStaysOnTheServer() = with { _, new ->
        val ann = new().first(); val tea = ann.app(); val hook = "https://hooks.slack.com/services/made/up"
        fun settings(more: String) = """{"name":"Tea shop","facts":{},"start":"","needsApproval":false$more}"""
        ann.ask(422, HttpMethod.Put, "apps/$tea/settings", settings(",\"slack\":\"https://example.com/hook\"")); ann.ask(200, HttpMethod.Put, "apps/$tea/settings", settings(",\"slack\":\"$hook\""))
        val shown = ann.get("apps/$tea"); assertTrue(shown["slack"]!!.jsonPrimitive.boolean); assertFalse(hook in shown.toString()); assertFalse(hook in ann.dash(tea, HttpMethod.Get, "workspace").toString())
        ann.ask(200, HttpMethod.Put, "apps/$tea/settings", settings("")); assertTrue(ann.get("apps/$tea")["slack"]!!.jsonPrimitive.boolean)
        ann.ask(200, HttpMethod.Put, "apps/$tea/settings", settings(",\"slack\":\"\"")); assertFalse(ann.get("apps/$tea")["slack"]!!.jsonPrimitive.boolean)
    }

    @Test fun flowsShowWhereScreensLead() = with { _, new ->
        val ann = new().first(); val app = ann.app()
        ann.release(app, "home", screen("home", """{"type":"column","children":[${button("See teas", "teas")},${button("Old", "gone")}]}"""))
        ann.release(app, "teas", screen("teas", """{"type":"card","on":{"click":[{"do":"track","args":{"event":"tapped"},"then":[{"do":"navigate","args":{"route":"home"}}]}]},"children":[{"type":"text","props":{"text":"Sencha"}}]}"""))
        ann.dash(app, HttpMethod.Put, "screens/island/draft", buildJsonObject { put("text", screen("island", """{"type":"spacer"}""")); put("version", 0) }.toString())
        val flow = ann.get("apps/$app/flow"); assertEquals("home", flow["start"]!!.jsonPrimitive.content)
        val links = flow["links"]!!.jsonArray.map { it.jsonObject }.map { l -> listOf("from", "to", "by", "known").joinToString(" ") { l[it]!!.jsonPrimitive.content } }
        assertEquals(listOf("home teas See teas true", "home gone Old false", "teas home Sencha true"), links)
        assertEquals(listOf("home", "island", "teas"), flow["screens"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
    }

    @Test fun aTestCountsGoalsFromEvents() = with { _, new ->
        val ann = new().first(); val app = ann.app(); val key = ann.get("apps/$app")["key"]!!.jsonPrimitive.content
        ann.post("apps/$app/goals", """{"name":"screen_opened","on":true}""", 422); ann.post("apps/$app/goals", """{"name":"ordered","on":true}""")
        ann.release(app, "home", screen("home", """{"type":"text","props":{"text":"A"}}"""))
        ann.release(app, "home", screen("home", """{"type":"text","props":{"text":"B"}}"""), "\"percent\":50,\"goal\":\"ordered\"")
        val http = createClient { }; suspend fun send(user: String, method: HttpMethod, path: String, body: String? = null) = http.request("/v1/$app/$path") { this.method = method; header("Weft-Key", key); header("Weft-User", user); body?.let { setBody(it) } }
        now()
        repeat(40) { send("u$it", HttpMethod.Get, "screens/home"); assertEquals("""{"taken":1}""", send("u$it", HttpMethod.Post, "events", """{"events":[{"name":"ordered","screen":"home"},{"name":"problem"}]}""").bodyAsText()) }
        val t = ann.get("apps/$app/tests")["running"]!!.jsonArray.single().jsonObject; fun n(k: String) = t[k]!!.jsonPrimitive.int
        assertEquals(40, n("people") + n("oldPeople")); assertEquals(40, n("reached") + n("oldReached")); assertTrue(n("people") in 8..32)
        ann.dash(app, HttpMethod.Post, "screens/home/finish", """{"version":${ann.version(app, "home")}}"""); assertEquals(1, ann.get("apps/$app/tests")["ended"]!!.jsonArray.size)
        assertEquals(400, send("u1", HttpMethod.Post, "problems", "{}").status.value); assertEquals(401, http.get("/v1/$app/screens/home").status.value)
    }

    @Test fun testersSeeDrafts() = with { _, new ->
        val ann = new().first(); val app = ann.app(); val key = ann.get("apps/$app")["key"]!!.jsonPrimitive.content; fun text(s: String) = screen("home", """{"type":"text","props":{"text":"$s"}}""")
        ann.release(app, "home", text("Old")); ann.dash(app, HttpMethod.Put, "screens/home/draft", buildJsonObject { put("text", text("Draft")); put("version", 0) }.toString())
        ann.post("apps/$app/testers", """{"name":"Phone","id":"abc"}""", 422); ann.post("apps/$app/testers", """{"name":"Phone","id":"phone-123"}"""); now()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val http = createClient { install(io.ktor.client.plugins.HttpTimeout) }; fun phone(id: String) = PortalClient(http, "http://localhost", app, key, scope) { id }
        assertTrue("Old" in phone("phone-124").screens.load("home", emptyMap())); val seen = Document.decode(phone("phone-123").screens.load("home", emptyMap())); assertTrue("Draft" in seen.encode())
        // An open screen follows the draft, and goes back when the draft is gone. A broken draft changes nothing.
        val patches = mutableListOf<String>(); val job = scope.launch { phone("phone-123").live.patches("home", emptyMap()) { seen.revision }.collect { synchronized(patches) { patches += it.encode() } } }
        suspend fun wait(word: String) = withTimeout(15_000) { while (synchronized(patches) { patches.none { word in it } }) delay(50) }
        ann.dash(app, HttpMethod.Put, "screens/home/draft", buildJsonObject { put("text", text("Newer")); put("version", 1) }.toString()); wait("Newer")
        ann.dash(app, HttpMethod.Delete, "screens/home/draft", """{"version":2}"""); wait("Old"); job.cancel(); scope.cancel()
        ann.post("apps/$app/testers", """{"name":"Phone"}"""); assertEquals(0, ann.get("apps/$app")["testers"]!!.jsonArray.size)
    }

    @Test fun anAccountCanBeDeleted() = with { _, new ->
        val ann = new().first(); val app = ann.app(); val bo = new().join(ann, app, "Owner", "bo"); val own = bo.app("Mine")
        ann.post("accounts/delete", """{"email":"ann@example.com","password":"a long password"}""", 409); bo.post("accounts/delete", """{"email":"ann@example.com"}""", 403)
        bo.post("accounts/delete", """{"email":"bo@example.com","password":"wrong"}""", 401); bo.post("accounts/delete", """{"email":"bo@example.com","password":"another password"}""", 409)
        ann.apply { val link = bo.post("apps/$own/invites", """{"role":"Owner"}""")["link"]!!.jsonPrimitive.content.substringAfterLast('/'); post("links/$link") }
        val other = bo.cookie; bo.post("accounts/delete", """{"email":"bo@example.com","password":"another password"}"""); bo.cookie = other; bo.get("apps", 401); assertEquals(1, ann.get("apps/$app")["members"]!!.jsonArray.size)
    }

    @Test fun aKeyCannotFillTheDatabase() = with { portal, new ->
        val app = new().first().app(); assertEquals(500, (1..600).count { portal.count(app, "e$it", "") }); assertTrue(portal.count(app, "e1", "")); portal.flush(); assertEquals(501L, portal.events(app, 1).second.sumOf { it.count })
    }
}
