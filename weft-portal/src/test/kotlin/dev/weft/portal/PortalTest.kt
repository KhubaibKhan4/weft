package dev.weft.portal

import dev.weft.core.Document
import dev.weft.core.ProblemReport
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
    private fun with(store: PortalStore = MemoryPortalStore(), open: Boolean = false, google: GoogleSignIn? = null, test: suspend ApplicationTestBuilder.(Portal, () -> Person) -> Unit) = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val portal = Portal(store, "http://localhost", scope, "CODE", open, clock = { now }, hashRounds = 1_000, google = google)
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

    @Test fun anyoneCanSignUpWhenThePortalIsOpen() = with(open = true) { _, new ->
        new().post("sign-up", """{"name":"Eve","email":"eve@b.co","password":"a long password"}""", 409) // not before it is set up
        val ann = new().first(); val app = ann.app(); val eve = new(); assertTrue(eve.get("me")["signUp"]!!.jsonPrimitive.boolean)
        eve.post("sign-up", """{"name":"Eve","email":"eve@b.co","password":"a long password"}""")
        // An account of their own, and nothing of anyone else's.
        assertEquals(0, eve.get("apps")["apps"]!!.jsonArray.size); eve.get("apps/$app", 404); eve.get("accounts", 403)
        assertEquals("book-club", eve.app("Book club")); ann.get("apps/book-club", 404)
        repeat(49) { new().post("sign-up", """{"name":"Bot","email":"bot$it@b.co","password":"a long password"}""") }
        new().post("sign-up", """{"name":"Bot","email":"more@b.co","password":"a long password"}""", 429)
        new().join(ann, app, "Viewer", "vic").get("apps/$app") // invitations still work
        now += 16 * 60_000; new().post("sign-up", """{"name":"Bot","email":"more@b.co","password":"a long password"}""")
    }

    /** What Google says about someone. */
    private class Said(var sub: String = "g1", var email: String = "gul@example.com", var verified: Boolean = true, var aud: String = "id", var iss: String = "https://accounts.google.com", var nonce: String? = null, var exp: Long = 1_800_000_600)
    private fun google(said: Said) = GoogleSignIn("id", "secret", "https://google.test/auth") { fields ->
        assertEquals("secret", fields["client_secret"]); assertEquals("http://localhost/auth/google/callback", fields["redirect_uri"]); assertTrue(fields.getValue("code_verifier").length >= 43)
        val claims = buildJsonObject { put("iss", said.iss); put("aud", said.aud); put("sub", said.sub); put("email", said.email); put("email_verified", said.verified); put("name", "Gul"); put("nonce", said.nonce ?: fields.getValue("code")); put("exp", said.exp) }
        """{"id_token":"x.${java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toString().toByteArray())}.x"}"""
    }
    /** Goes to Google and back, and returns where the portal sends the browser. */
    private suspend fun Person.google(query: String = "", state: String? = null): String {
        val first = http.get("/auth/google$query") { cookie?.let { header(HttpHeaders.Cookie, "weft_portal=$it") } }; val to = Url(first.headers["Location"]!!)
        assertEquals("google.test", to.host); assertEquals("S256", to.parameters["code_challenge_method"])
        val attempt = first.headers["Set-Cookie"]!!; assertTrue("HttpOnly" in attempt && "SameSite=Lax" in attempt)
        // The stand-in gives the nonce back as the code.
        val r = http.get("/auth/google/callback?code=${to.parameters["nonce"]}&state=${state ?: to.parameters["state"]}") { header(HttpHeaders.Cookie, attempt.substringBefore(';') + (cookie?.let { "; weft_portal=$it" } ?: "")) }
        r.headers.getAll(HttpHeaders.SetCookie)?.find { it.startsWith("weft_portal=") }?.let { cookie = it.substringAfter('=').substringBefore(';') }
        return r.headers["Location"]!!.substringAfter("#/")
    }

    @Test fun signingInWithGoogle() { val said = Said(); with(open = true, google = google(said)) { _, new ->
        val ann = new().first(); val gul = new(); assertEquals("welcome", gul.google()); val me = gul.get("me")["me"]!!.jsonObject
        assertEquals("gul@example.com", me["email"]!!.jsonPrimitive.content); assertFalse(me["password"]!!.jsonPrimitive.boolean)
        assertEquals("", new().apply { assertEquals("", google()) }.google()) // the second time it is the same account
        // The id counts, not the address, which can change.
        said.email = "new@example.com"; val again = new(); again.google(); assertEquals("gul@example.com", again.get("me")["me"]!!.jsonObject["email"]!!.jsonPrimitive.content)
        // An account someone made with a password does not open because of its address.
        said.sub = "g2"; said.email = "ann@example.com"; val eve = new(); assertEquals("google/exists", eve.google()); eve.get("apps", 401)
        // Its owner can connect the two, and then it does.
        assertEquals("account", ann.google("?connect=true")); assertEquals("", new().google()); assertEquals("google/taken", gul.google("?connect=true"))
        ann.post("google/disconnect"); assertEquals("google/exists", new().google())
        // Without a password there would be no other way in.
        gul.post("google/disconnect", status = 409); gul.post("password", """{"new":"a password at last"}"""); gul.post("google/disconnect")
        new().post("sign-in", """{"email":"gul@example.com","password":"a password at last"}""")
    } }

    @Test fun onlyWhatGoogleVouchesForCounts() {
        for (wrong in listOf(Said(verified = false), Said(aud = "another app"), Said(iss = "https://evil.example"), Said(nonce = "from before"), Said(exp = 1_700_000_000))) with(open = true, google = google(wrong)) { _, new -> new().first(); val p = new(); assertEquals("google/failed", p.google()); p.get("apps", 401) }
        with(open = true, google = google(Said())) { _, new ->
            new().first(); val p = new(); assertEquals("google/again", p.google(state = "made up")); p.get("apps", 401)
            assertEquals("google/again", p.http.get("/auth/google/callback?code=x&state=y").headers["Location"]!!.substringAfter("#/")) // not begun in this browser
        }
        with { _, new -> assertEquals(404, new().raw(HttpMethod.Get, "auth/google").status.value) }
    }

    @Test fun googleNeedsAnInvitationToo() = with(google = google(Said())) { _, new ->
        val ann = new().first(); val app = ann.app(); val gul = new(); assertEquals("google/invitation", gul.google()); gul.get("apps", 401)
        val link = ann.post("apps/$app/invites", """{"role":"Editor"}""")["link"]!!.jsonPrimitive.content.substringAfterLast('/')
        assertEquals("apps/$app", gul.google("?invite=$link")); assertEquals("Editor", gul.get("apps/$app")["role"]!!.jsonPrimitive.content)
        // Deleting the account also forgets who it was at Google.
        gul.post("accounts/delete", """{"email":"gul@example.com"}"""); assertEquals("google/invitation", new().google())
    }

    /** Its answers take unevenly long, so requests that come in together overtake each other. */
    private class Uneven(private val store: PortalStore = MemoryPortalStore()) : PortalStore by store {
        private val asked = java.util.concurrent.atomic.AtomicInteger()
        override suspend fun get(kind: String, id: String) = store.get(kind, id).also { delay(listOf(0L, 7, 2, 12, 4)[asked.getAndIncrement() % 5]) }
    }
    @Test fun comingBackFromGoogleTwiceAtOnce() { val said = Said(); with(Uneven(), open = true, google = google(said)) { _, new ->
        new().first()
        repeat(5) { n ->
            said.sub = "twice$n"; said.email = "twice$n@example.com"; val people = List(4) { new() }
            val ways = coroutineScope { people.map { async(Dispatchers.Default) { it.google() } }.awaitAll() }; assertTrue(ways.all { it == "welcome" || it == "" }, "$ways")
            people.forEach { assertEquals("twice$n@example.com", it.get("me")["me"]!!.jsonObject["email"]!!.jsonPrimitive.content) }
        }
    } }

    @Test fun googleSaysWhyItDidNotWork() { val said = Said(); with(open = true, google = google(said)) { _, new ->
        new().first(); assertEquals("google/link", new().google("?invite=made-up"))
        val ways = (1..51).map { said.sub = "s$it"; said.email = "p$it@example.com"; new().google() }; assertEquals(50, ways.count { it == "welcome" }); assertEquals("google/busy", ways.last())
        said.sub = "s1"; assertEquals("", new().google()) // who has an account still comes in
    } }

    @Test fun problemsSayWhy() = with { portal, new ->
        val ann = new().first(); val app = ann.app(); val key = ann.get("apps/$app")["key"]!!.jsonPrimitive.content; val http = createClient { }
        suspend fun report(message: String, version: String, revision: Int) = http.post("/v1/$app/problems") { header("Weft-Key", key); header("Weft-Facts", """{"app_version":"$version","platform":"ios"}"""); setBody("""{"screen":"home","revision":$revision,"message":"$message","nodeId":"root/0"}""") }.status.value
        assertEquals(204, report("Unknown component map", "2.3", 7)); assertEquals(204, report("Unknown component map", "2.4", 9)); now += 1_000; report("Took too long", "2.4", 0)
        val all = ann.get("apps/$app/problems")["problems"]!!.jsonArray.map { it.jsonObject }; assertEquals(listOf("Took too long", "Unknown component map"), all.map { it["message"]!!.jsonPrimitive.content })
        assertEquals(2, all[1]["count"]!!.jsonPrimitive.int); assertEquals(9, all[1]["revision"]!!.jsonPrimitive.int); assertEquals(setOf("2.3", "2.4"), all[1]["versions"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
        val vera = new().join(ann, app, "Viewer", "vera"); vera.get("apps/$app/problems"); val solve = """{"key":"${all[1]["key"]!!.jsonPrimitive.content}"}"""; vera.post("apps/$app/problems/solved", solve, 403)
        ann.post("apps/$app/problems/solved", solve); assertEquals(1, ann.get("apps/$app/problems")["problems"]!!.jsonArray.size); report("Unknown component map", "2.4", 9); assertEquals(2, ann.get("apps/$app/problems")["problems"]!!.jsonArray.size)
        // Someone who sends nonsense cannot fill the database, and after a month nobody needs them.
        repeat(230) { portal.troubles.add(app, ProblemReport("home", 1, "Made up $it"), emptyMap()) }; assertEquals(200, ann.get("apps/$app/problems")["problems"]!!.jsonArray.size)
        now += 31 * 86_400_000L; report("New", "3", 1); ann.post("sign-in", """{"email":"ann@example.com","password":"a long password"}"""); assertEquals(1, ann.get("apps/$app/problems")["problems"]!!.jsonArray.size)
        new().join(ann, ann.app("Other"), "Owner", "eve").get("apps/$app/problems", 404)
    }

    @Test fun scriptsComeInWithAToken() = with { _, new ->
        val ann = new().first(); val app = ann.app(); val other = ann.app("Other"); val http = createClient { }
        suspend fun token(role: String, name: String = role) = ann.post("apps/$app/tokens", """{"name":"$name","role":"$role"}""")["token"]!!.jsonPrimitive.content
        suspend fun push(token: String, more: String = "", text: String = "Hello", to: String = app, id: String = "home") = http.put("/apps/$to/screens/api/screens/$id") { header("Authorization", "Bearer $token"); header("Weft-Dashboard", "1"); setBody("""{$more"document":${screen("home", """{"type":"text","props":{"text":"$text"}}""")}}""") }
        val look = token("Viewer"); val edit = token("Editor"); val ci = token("Releaser", "CI")
        assertEquals(403, push(look).status.value); assertEquals(200, push(edit).status.value); assertEquals(403, push(edit, "\"release\":true,").status.value)
        // Somebody else's draft stays, unless the script says otherwise.
        assertEquals(409, push(ci, "\"release\":true,").status.value); assertEquals(200, push(ci, "\"release\":true,\"replace\":true,").status.value)
        assertTrue("\"changed\":false" in push(ci, "\"release\":true,").bodyAsText()); assertTrue("\"changed\":true" in push(ci, "\"release\":true,", "Bye").bodyAsText())
        val key = ann.get("apps/$app")["key"]!!.jsonPrimitive.content; assertTrue("Bye" in http.get("/v1/$app/screens/home") { header("Weft-Key", key) }.bodyAsText())
        assertTrue("CI (token)" in ann.dash(app, HttpMethod.Get, "activity").toString()); assertEquals(422, push(ci, id = "help").status.value)
        // One app only, nothing but its screens, and not after it was taken back.
        assertEquals(401, push(ci, to = other).status.value); assertEquals(401, push("weft_made-up-made-up-made-up").status.value); assertEquals(401, http.get("/api/apps") { header("Authorization", "Bearer $ci") }.status.value)
        ann.post("apps/$app/tokens", """{"name":"x","role":"Owner"}""", 400); val list = ann.get("apps/$app/tokens"); assertFalse(ci in list.toString())
        ann.post("apps/$other/tokens/revoke", """{"id":"${list["tokens"]!!.jsonArray.last().jsonObject["id"]!!.jsonPrimitive.content}"}""", 404)
        // Where drafts need an approval, a script needs one too.
        ann.ask(200, HttpMethod.Put, "apps/$app/settings", """{"name":"Tea shop","facts":{},"needsApproval":true}"""); assertEquals(409, push(ci, "\"release\":true,", "Sneaky").status.value)
        new().join(ann, app, "Releaser", "rita").get("apps/$app/tokens", 403)
        list["tokens"]!!.jsonArray.forEach { ann.post("apps/$app/tokens/revoke", """{"id":"${it.jsonObject["id"]!!.jsonPrimitive.content}"}""") }; assertEquals(401, push(edit).status.value)
    }

    @Test fun aProjectCanBeCopied() = with { _, new ->
        val ann = new().first(); val app = ann.app(); ann.release(app, "home", screen("home", """{"type":"text","props":{"text":"Hello"}}""")); ann.post("apps/$app/goals", """{"name":"ordered","on":true}""")
        ann.dash(app, HttpMethod.Put, "screens/new/draft", buildJsonObject { put("text", "not finished"); put("version", 0) }.toString())
        val vera = new().join(ann, app, "Viewer", "vera"); vera.post("apps/$app/copy", """{"name":"Mine"}""", 403)
        val copy = ann.post("apps/$app/copy", """{"name":"Tea shop staging"}""")["id"]!!.jsonPrimitive.content; val made = ann.get("apps/$copy"); val old = ann.get("apps/$app")
        assertNotEquals(old["key"], made["key"]); assertEquals(1, made["members"]!!.jsonArray.size); assertEquals(old["goals"], made["goals"])
        val screens = ann.get("apps/$copy/flow")["screens"]!!.jsonArray.map { it.jsonObject }; assertEquals(listOf("home", "new"), screens.map { it["id"]!!.jsonPrimitive.content }); assertTrue(screens.all { it["draft"]!!.jsonPrimitive.boolean && !it["released"]!!.jsonPrimitive.boolean })
        assertTrue("Hello" in ann.dash(copy, HttpMethod.Get, "screens/home").toString()); assertTrue(ann.get("apps/$app/flow")["screens"]!!.jsonArray.first().jsonObject["released"]!!.jsonPrimitive.boolean)
    }

    @Test fun signingOutEverywhere() = with { _, new ->
        val here = new().first(); val phone = new().apply { post("sign-in", """{"email":"ann@example.com","password":"a long password"}""") }; phone.get("apps")
        here.post("sign-out-everywhere"); here.get("apps"); phone.get("apps", 401); phone.post("sign-in", """{"email":"ann@example.com","password":"a long password"}""")
    }

    @Test fun everyComponentHasPictures() = with { _, _ ->
        val http = createClient { }
        suspend fun get(name: String) = http.get("/pictures/$name")
        val index = Json.parseToJsonElement(get("index.json").bodyAsText()).jsonObject
        assertEquals(dev.weft.core.Catalog.Default.components.keys.sorted(), index.keys.sorted(), "Run ./gradlew :playground:componentPictures")
        for ((name, about) in index) for (look in listOf("", "-dark")) { val names = listOfNotNull("$name$look.webp", "$name$look.gif".takeIf { "film" in about.jsonObject }); names.forEach { assertEquals(200, get(it).status.value, it) } }
        assertEquals("image/gif", get("toggle.gif").headers["Content-Type"]); listOf("../portal.js", "%2e%2e%2fportal.js", "nothing.webp", "index.html").forEach { assertEquals(404, get(it).status.value, it) }
    }

    @Test fun everyTemplateAndPlatformHasPictures() = with { _, _ ->
        val http = createClient { }
        val page = http.get("/templates.js").bodyAsText(); val templates = Regex("""\{ id: "([a-z-]+)", name:""").findAll(page).map { it.groupValues[1] }.toList()
        assertEquals(9, templates.size)
        val names = templates.flatMap { t -> listOf("t-$t.webp", "t-$t-dark.webp", "t-$t.gif", "t-$t-dark.gif") } + listOf("android", "ios", "desktop", "web").flatMap { listOf("p-$it.webp", "p-$it.gif", "p-$it-charts.webp") }
        for (name in names) assertEquals(200, http.get("/pictures/$name").status.value, name)
    }

    @Test fun theDocumentationIsServed() = with { _, new ->
        assertTrue("# Guide" in new().raw(HttpMethod.Get, "docs/guide").bodyAsText()); assertTrue("0.2.0" in new().raw(HttpMethod.Get, "docs/changelog").bodyAsText())
        assertEquals(404, new().raw(HttpMethod.Get, "docs/releasing").status.value); assertEquals(404, new().raw(HttpMethod.Get, "docs/..%2Findex").status.value)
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
