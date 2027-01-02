package dev.weft.portal

import dev.weft.core.Capabilities
import dev.weft.core.PaymentSettings
import dev.weft.core.WeftJson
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
    @Test fun tokenLifetime() = runBlocking {
        val accounts = Accounts(MemoryPortalStore(), { now }, 1000)
        val token = accounts.token(Access("shop", "test", Role.Viewer, "a", now, expires = now + 10))
        assertEquals(1L, accounts.access(token)?.uses)
        now += 10
        assertNull(accounts.access(token))
        assertEquals(1L, accounts.tokens("shop").single().second.uses)
    }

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
    private fun with(store: PortalStore = MemoryPortalStore(), open: Boolean = false, google: GoogleSignIn? = null, secret: String? = null, url: String = "http://localhost", mail: PortalMail? = null, test: suspend ApplicationTestBuilder.(Portal, () -> Person) -> Unit) = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val portal = Portal(store, url, scope, "CODE", open, clock = { now }, hashRounds = 1_000, google = google, secret = secret, mail = mail)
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

    @Test fun aLinkShowsOneDraftOnAPhone() = with { portal, new ->
        val ann = new().first(); val app = ann.app(); val phone = createClient { followRedirects = false }
        fun text(words: String) = screen("home", """{"type":"column","children":[{"type":"text","props":{"text":"$words"}},{"type":"image","props":{"url":"http://localhost/pictures/$app/a.png","alt":"A cup"}}]}""")
        suspend fun save(words: String, version: Long) = ann.dash(app, HttpMethod.Put, "screens/home/draft", buildJsonObject { put("text", words); put("version", version) }.toString())["version"]!!.jsonPrimitive.long
        suspend fun look(secret: String, after: String = "") = phone.get("/preview/api/draft?after=$after") { header("Weft-Preview", secret); header("Weft-Phone", "p1") }
        var version = save(text("One"), 0)
        ann.dash(app, HttpMethod.Post, "screens/home/phone", "{}", 403)
        portal.exampleOwners = setOf("ann@example.com")
        assertTrue(ann.dash(app, HttpMethod.Get, "screens/home")["phone"]!!.jsonPrimitive.boolean)
        val made = ann.dash(app, HttpMethod.Post, "screens/home/phone", "{}"); val secret = made["link"]!!.jsonPrimitive.content.substringAfter("http://localhost/preview/#")
        assertTrue(made["code"]!!.jsonArray.let { rows -> rows.size > 20 && rows.all { it.jsonPrimitive.content.length == rows.size } })
        // Without signing in, and with pictures the phone can load.
        val first = Json.parseToJsonElement(look(secret).bodyAsText()).jsonObject; assertTrue("One" in first["text"]!!.jsonPrimitive.content); assertTrue("http://localhost/preview/pictures/$app/a.png" in first["text"]!!.jsonPrimitive.content)
        assertEquals(1, ann.dash(app, HttpMethod.Get, "screens/home/phone")["watching"]!!.jsonPrimitive.int)
        // The next answer comes with the change.
        coroutineScope { val next = async { look(secret, first["mark"]!!.jsonPrimitive.content).bodyAsText() }; delay(300); version = save(text("Two"), version); assertTrue("Two" in withTimeout(5_000) { next.await() }) }
        for (wrong in listOf("", "nope", secret.dropLast(1) + "!")) assertEquals(404, look(wrong).status.value)
        // Viewers cannot make links, and nobody else can.
        new().join(ann, app, "Viewer", "vic").dash(app, HttpMethod.Post, "screens/home/phone", "{}", 403); assertEquals(401, new().raw(HttpMethod.Post, "apps/$app/screens/api/screens/home/phone", "{}", "Weft-Dashboard").status.value)
        // A link ends with the membership of who made it, when someone stops it, and after a day.
        val ed = new().join(ann, app, "Editor", "ed"); suspend fun link(p: Person) = p.dash(app, HttpMethod.Post, "screens/home/phone", "{}")["link"]!!.jsonPrimitive.content.substringAfter('#')
        val his = link(ed); assertEquals(200, look(his).status.value); ann.post("apps/$app/members", """{"email":"ed@example.com","role":null}"""); now += 3_000; assertEquals(404, look(his).status.value); assertEquals(200, look(secret).status.value)
        ann.dash(app, HttpMethod.Delete, "screens/home/phone"); assertEquals(404, look(secret).status.value)
        val late = link(ann); assertEquals(200, look(late).status.value); now += 86_400_001; assertEquals(404, look(late).status.value)
    }

    @Test fun phonesOnlyReachThePreviews() = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val portal = Portal(MemoryPortalStore(), "http://localhost:1", scope, "CODE", clock = { now }, hashRounds = 1_000, previews = "http://192.168.1.20:2/")
        routing { weftPreviews(portal) }; val http = createClient { followRedirects = false }
        try {
            assertEquals("http://192.168.1.20:2", portal.links.address); val page = http.get("/preview/"); assertEquals(200, page.status.value); assertTrue("frame-ancestors 'none'" in page.headers["Content-Security-Policy"]!!)
            for (path in listOf("", "api/me", "api/apps", "portal.js", "apps/x/screens/", "v1/x/screens/home", "mcp", "preview/player/../../portal.js", "preview/player/%2e%2e/index.html", "preview/api/image?url=http://localhost:1/pictures/a/b.png")) assertEquals(404, http.get("/$path").status.value, path)
        } finally { scope.cancel() }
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

    @Test fun githubRequiresExplicitLinkAndState() = with { portal, new ->
        var calls = 0
        portal.github = GitHubSignIn("client","secret") { req ->
            calls++
            if (req.method() == "POST") buildJsonObject { put("access_token","example") }
            else { assertEquals("Bearer example",req.headers().firstValue("Authorization").get()); buildJsonObject { put("id",123) } }
        }
        val owner = new().first()
        suspend fun oauth(connect: Boolean, wrong: Boolean = false): HttpResponse {
            val http = createClient { followRedirects = false }
            val cookie = if (connect) "weft_portal=${owner.cookie}" else ""
            val start = http.get("/auth/github?connect=$connect") { if (connect) header(HttpHeaders.Cookie,cookie) }
            val state = if (wrong) "x" else Url(start.headers["Location"]!!).parameters["state"]
            val attempt = start.headers[HttpHeaders.SetCookie]!!.substringBefore(';')
            return http.get("/auth/github/callback?code=sample&state=$state") {
                header(HttpHeaders.Cookie,if (connect) "$attempt; $cookie" else attempt)
            }
        }
        assertTrue(oauth(true,true).headers["Location"]!!.endsWith("#/github")); assertEquals(0,calls)
        assertTrue(oauth(false).headers["Location"]!!.endsWith("#/github"))
        assertTrue(oauth(true).headers["Location"]!!.endsWith("#/account/security"))
        assertTrue(oauth(false).headers["Location"]!!.endsWith("#/"))
        owner.post("github/disconnect")
        assertTrue(oauth(false).headers["Location"]!!.endsWith("#/github"))
    }

    @Test fun olderClientsKeepTheirLastScreen() = with { _, new ->
        val owner = new().first(); val app = owner.app(); val key = owner.get("apps/$app")["key"]!!.jsonPrimitive.content
        owner.release(app,"home",screen("home","""{"type":"text","props":{"text":"Hello"}}"""))
        for (path in listOf("screens","live")) {
            val response = client.get("/v1/$app/$path/home") {
                header("Weft-Key",key); header("Weft-Capabilities",dev.weft.core.Capabilities(components = emptySet()).encode())
            }
            assertEquals(406,response.status.value)
        }
    }

    @Test fun animationStorage() = with { _, new ->
        val owner = new().first(); val app = owner.app()
        val data = """{"animation":{"fr":24,"w":100,"h":100,"layers":[{"ty":4}]}}"""
        new().join(owner,app,"Viewer","reader").post("apps/$app/animations",data,403)
        owner.post("apps/$app/animations","{}",422)
        val url = owner.post("apps/$app/animations",data)["url"]!!.jsonPrimitive.content
        assertTrue("layers" in client.get(url).bodyAsText())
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
        assertEquals("account/security", ann.google("?connect=true")); assertEquals("", new().google()); assertEquals("google/taken", gul.google("?connect=true"))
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

    @Test fun freeQuotaAndBilling() = with { portal, new ->
        val ann = new().first()
        assertEquals("Free",ann.get("billing").text("plan"))
        ann.post("billing/checkout","""{"plan":"Pro"}""",503)
        val first = ann.app()
        ann.post("apps","""{"name":"Second"}""",409)
        ann.post("apps/$first/copy","""{"name":"Copy"}""",409)
        ann.post("apps/$first/closed","""{"closed":true}""")
        ann.app("Second")
        ann.post("apps/$first/closed","""{"closed":false}""",409)
        val editor = new().join(ann,first,"Editor","editor")
        editor.app("Third")
        ann.post("apps/$first/members","""{"email":"editor@example.com","role":"Owner"}""")
        ann.post("apps/$first/closed","""{"closed":false}""",409)
        assertEquals("1",ann.get("billing").text("used"))
        new().post("billing/checkout","{}",401)
        assertEquals(10,planLimit("Pro")); assertEquals(50,planLimit("Team"))
    }

    @Test fun stripeControlsPaidAccess() = with { portal,new ->
        var status = "none"; var price = "price_pro"; var sessions = 0
        portal.billing = StripeBilling(mapOf("Pro" to "price_pro","Team" to "price_team")) { path,form,key ->
            when {
                path == "customers" -> { assertNotNull(key); buildJsonObject { put("id","cus_1") } }
                path == "prices/price_pro" -> buildJsonObject {
                    put("active",true); put("currency","usd"); put("unit_amount",1900)
                    putJsonObject("recurring") { put("interval","month"); put("interval_count",1); put("usage_type","licensed") }
                }
                path.startsWith("subscriptions?customer=cus_1&") -> buildJsonObject {
                    putJsonArray("data") { if (status != "none") addJsonObject {
                        put("status",status)
                        putJsonObject("items") { putJsonArray("data") { addJsonObject { putJsonObject("price") { put("id",price) } } } }
                    } }
                }
                path == "checkout/sessions" -> {
                    assertNotNull(key); sessions++
                    assertEquals("price_pro",form["line_items[0][price]"])
                    assertEquals("cus_1",form["customer"])
                    buildJsonObject { put("id","cs_1") }
                }
                path == "checkout/sessions/cs_1" -> buildJsonObject { put("id","cs_1"); put("status","open"); put("url","https://checkout.stripe.com/example") }
                path == "billing_portal/sessions" -> buildJsonObject { put("url","https://billing.stripe.com/example") }
                else -> error(path)
            }
        }
        val ann = new().first(); ann.app()
        ann.post("billing/checkout","""{"plan":"Owner"}""",400)
        repeat(2) {
            val result = ann.post("billing/checkout","""{"plan":"Pro","price":"free","customer":"cus_wrong"}""")
            assertEquals("https://checkout.stripe.com/example",result.text("url"))
        }
        assertEquals(1,sessions)
        suspend fun plan() = ann.get("billing?refresh=1").text("plan")
        assertEquals("Free",plan())
        status = "active"; assertEquals("Pro",plan())
        repeat(9) { ann.app("Product") }
        ann.post("apps","""{"name":"Over"}""",409)
        ann.post("billing/checkout","""{"plan":"Pro"}""",409)
        assertTrue(ann.post("billing/manage").text("url").startsWith("https://billing.stripe.com/"))
        price = "price_team"; assertEquals("Team",plan()); ann.app("Team project")
        status = "canceled"; assertEquals("Free",plan())
        assertEquals(11,ann.get("apps")["apps"]!!.jsonArray.size)
        ann.post("apps","""{"name":"Another"}""",409)
    }

    @Test fun problemsSayWhy() = with { portal, new ->
        portal.exampleOwners = setOf("ann@example.com","bo@example.com")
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

    @Test fun scriptsComeInWithAToken() = with { portal, new ->
        portal.exampleOwners = setOf("ann@example.com","bo@example.com")
        val ann = new().first(); val app = ann.app(); val other = ann.app("Other"); val http = createClient { }
        suspend fun token(role: String, name: String = role) = ann.post("apps/$app/tokens", """{"name":"$name","role":"$role"}""")["token"]!!.jsonPrimitive.content
        suspend fun push(token: String, more: String = "", text: String = "Hello", to: String = app, id: String = "home") = http.put("/apps/$to/screens/api/screens/$id") { header("Authorization", "Bearer $token"); header("Weft-Dashboard", "1"); setBody("""{$more"document":${screen("home", """{"type":"text","props":{"text":"$text"}}""")}}""") }
        val look = token("Viewer"); val edit = token("Editor"); val ci = token("Releaser", "CI")
        assertEquals(403, push(look).status.value); assertEquals(200, push(edit).status.value); assertEquals(403, push(edit, "\"release\":true,").status.value)
        suspend fun compatibility(project: String, capabilities: String, token: String = look) =
            http.post("/apps/$project/screens/api/compatibility") {
                header("Authorization", "Bearer $token")
                header("Weft-Dashboard", "1")
                setBody(capabilities)
            }
        val complete = Capabilities(components = setOf("text")).encode()
        val compatible = compatibility(app, complete)
        assertEquals(200, compatible.status.value)
        assertEquals(true, Json.parseToJsonElement(compatible.bodyAsText()).jsonObject["compatible"]!!.jsonPrimitive.boolean)
        val missing = compatibility(app, Capabilities(components = emptySet()).encode())
        assertEquals(200, missing.status.value)
        assertTrue("component text" in missing.bodyAsText())
        assertEquals(400, compatibility(app, "{}").status.value)
        assertEquals(401, compatibility(other, complete).status.value)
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

    @Test fun aProjectCanBeCopied() = with { portal, new ->
        portal.exampleOwners = setOf("ann@example.com","bo@example.com")
        val ann = new().first(); val app = ann.app(); ann.release(app, "home", screen("home", """{"type":"text","props":{"text":"Hello"}}""")); ann.post("apps/$app/goals", """{"name":"ordered","on":true}""")
        ann.dash(app, HttpMethod.Put, "screens/new/draft", buildJsonObject { put("text", "not finished"); put("version", 0) }.toString())
        val vera = new().join(ann, app, "Viewer", "vera"); vera.post("apps/$app/copy", """{"name":"Mine"}""", 403)
        val copy = ann.post("apps/$app/copy", """{"name":"Tea shop staging","environment":"Staging"}""")["id"]!!.jsonPrimitive.content; val made = ann.get("apps/$copy"); assertEquals("Staging", made["environment"]!!.jsonPrimitive.content); val old = ann.get("apps/$app")
        assertNotEquals(old["key"], made["key"]); assertEquals(1, made["members"]!!.jsonArray.size); assertEquals(old["goals"], made["goals"])
        val screens = ann.get("apps/$copy/flow")["screens"]!!.jsonArray.map { it.jsonObject }; assertEquals(listOf("home", "new"), screens.map { it["id"]!!.jsonPrimitive.content }); assertTrue(screens.all { it["draft"]!!.jsonPrimitive.boolean && !it["released"]!!.jsonPrimitive.boolean })
        assertTrue("Hello" in ann.dash(copy, HttpMethod.Get, "screens/home").toString()); assertTrue(ann.get("apps/$app/flow")["screens"]!!.jsonArray.first().jsonObject["released"]!!.jsonPrimitive.boolean)
    }

    @Test fun signingOutEverywhere() = with { _, new ->
        val here = new().first(); val phone = new().apply { post("sign-in", """{"email":"ann@example.com","password":"a long password"}""") }; phone.get("apps")
        here.post("sign-out-everywhere"); here.get("apps"); phone.get("apps", 401); phone.post("sign-in", """{"email":"ann@example.com","password":"a long password"}""")
    }

    @Test fun picturesAreListedByProjectNewestFirst() = kotlinx.coroutines.runBlocking {
        val store = MemoryPortalStore(); store.savePicture("tea", "a.png", byteArrayOf(1)); store.savePicture("books", "c.png", byteArrayOf(3)); store.savePicture("tea", "b.png", byteArrayOf(2))
        assertEquals(listOf("b.png", "a.png"), store.pictures("tea")); assertEquals(listOf("c.png"), store.pictures("books")); assertEquals(emptyList(), store.pictures("none"))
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
        assertEquals(15, templates.size)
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

    @Test fun rolesAndInvitations() = with { portal, new ->
        portal.exampleOwners = setOf("ann@example.com","bo@example.com")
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

    @Test fun everyAppHasItsOwnScreens() = with { portal, new -> portal.exampleOwners = setOf("ann@example.com"); apart(new) }
    @Test fun everyAppHasItsOwnScreensInPostgres() {
        val store = PostgresPortalStore(db.postgresDatabase); runBlocking { store.createTables(); store.createTables() }
        with(store) { portal, new -> portal.exampleOwners = setOf("ann@example.com"); apart(new) }
        // Another server with the same database.
        with(store) { _, new -> new().apply { post("sign-in", """{"email":"ann@example.com","password":"a long password"}"""); assertEquals(2, get("apps")["apps"]!!.jsonArray.size); assertEquals(1L, events("tea-shop", "ordered")); post("apps","""{"name":"Over quota"}""",409) } }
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
        portal.exampleOwners = setOf("ann@example.com")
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

    @Test fun teamControls() = with { portal, new ->
        val ann = new().first(); val app = ann.app()
        val guest = new().join(ann, app, "Viewer", "guest")
        guest.get("admin/overview", 403)
        val inventory = ann.get("admin/overview")
        assertTrue(inventory["projects"]!!.jsonArray.any { it.jsonObject["id"]?.jsonPrimitive?.content == app })
        guest.post("admin/projects/$app", """{"name":"Denied"}""", 403)
        guest.post("admin/subscriptions/inspect", """{"email":"ann@example.com"}""", 403)
        ann.post("admin/projects/$app", """{"name":"Operations demo","closed":true}""")
        assertTrue(ann.get("apps/$app")["closed"]!!.jsonPrimitive.boolean)
        ann.post("admin/projects/$app", """{"closed":false}""")
        assertEquals("Operations demo", ann.get("apps/$app")["name"]!!.jsonPrimitive.content)
        assertEquals("Free", ann.post("admin/subscriptions/inspect", """{"email":"ann@example.com","refresh":true}""")["plan"]!!.jsonPrimitive.content)
        val role = """{"name":"Author","level":"Editor","approve":false}"""
        guest.post("apps/$app/roles", role, 403)
        ann.post("apps/$app/roles", role, 403)
        portal.exampleOwners = setOf("ann@example.com")
        ann.post("apps/$app/roles", role)
        ann.post("apps/$app/members", """{"email":"guest@example.com","custom":"Author"}""")
        assertEquals("Editor", guest.get("apps/$app")["role"]!!.jsonPrimitive.content)
        ann.post("apps/$app/roles", """{"name":"Author","remove":true}""", 409)
        ann.post("apps/$app/invites", """{"role":"Viewer"}""")
        val invite = ann.get("apps/$app/invites")["pending"]!!.jsonArray.single().jsonObject
        ann.post("apps/$app/invites/revoke", invite.toString())
        assertTrue(ann.get("apps/$app/invites")["pending"]!!.jsonArray.isEmpty())
    }

    @Test fun aTestCountsGoalsFromEvents() = with { portal, new ->
        portal.exampleOwners = setOf("ann@example.com")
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

    @Test fun aDesignSystemReachesScreensAsDrafts() = with { _, new ->
        val ann = new().first(); val app = ann.app(); val eve = new().join(ann, app, "Viewer", "eve"); val theme = """{"light":{"primary":"#0B6E4F"},"dark":{"primary":"#7FDBB6"},"radius":{"medium":14},"dynamic":true}"""
        suspend fun save(json: String, status: Int = 200, who: Person = ann) = who.ask(status, HttpMethod.Put, "apps/$app/design", """{"name":"Fern","theme":$json}""")
        assertNull(ann.get("apps/$app/design")["design"]); ann.post("apps/$app/design/apply", """{"screens":["home"]}""", 409); save(theme, 403, eve); save(theme); assertEquals("Fern", eve.get("apps/$app/design")["design"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        for (bad in listOf("""{"light":{"primary":"red"}}""", """{"light":{"a b":"#000000"}}""", """{"radius":{"medium":900}}""", """{"fontScale":9}""", """{"light":7}""", "7")) save(bad, 422)
        ann.release(app, "home", """{"schema":1,"id":"home","theme":{"light":{"primary":"#FF0000","brandTeal":"#008080"}},"root":{"type":"text","props":{"text":"Hi","color":"brandTeal"}}}""")
        val done = ann.post("apps/$app/design/apply", """{"screens":["home","none"]}"""); assertEquals(listOf("home"), done["changed"]!!.jsonArray.map { it.jsonPrimitive.content })
        val s = ann.dash(app, HttpMethod.Get, "screens/home"); assertFalse("0B6E4F" in s["liveText"]!!.jsonPrimitive.content, "people see it only after a release")
        val t = Document.decode(s["draft"]!!.jsonObject["text"]!!.jsonPrimitive.content).theme!!; assertEquals("#0B6E4F", t.light["primary"]); assertEquals("#008080", t.light["brandTeal"]); assertTrue(t.dynamic)
        assertEquals(0, ann.post("apps/$app/design/apply", """{"screens":["home"]}""")["changed"]!!.jsonArray.size); eve.post("apps/$app/design/apply", """{"screens":["home"]}""", 403)
    }

    @Test fun keysOfAiServicesStaySecret() {
        val store = MemoryPortalStore(); val secret = "s".repeat(40); val body = """{"provider":"Claude","model":"claude-opus-5-6","key":"my-very-secret-key"}"""
        with(store, secret = secret) { portal, new ->
            val ann = new().first(); val app = ann.app(); val bo = new().join(ann, app, "Releaser", "bo"); bo.ask(403, HttpMethod.Put, "apps/$app/ai", body); ann.ask(422, HttpMethod.Put, "apps/$app/ai", """{"provider":"Claude","model":"m"}"""); ann.ask(200, HttpMethod.Put, "apps/$app/ai", body)
            assertFalse("very-secret" in store.get("ai", app)!!.data); assertFalse("very-secret" in ann.get("apps/$app/ai").toString()); assertEquals("true", ann.get("apps/$app/ai")["works"].toString()); assertNotNull(portal.writer(app)); assertContains(ann.dash(app, HttpMethod.Get, "workspace").toString(), "\"aiChanges\":true")
            // The saved key belongs to one service. It must not be sent to an address someone types later.
            ann.ask(200, HttpMethod.Put, "apps/$app/ai", body); assertEquals("", portal.aiFrom(portal.app(app)!!, Json.parseToJsonElement("""{"provider":"Compatible","model":"m","address":"http://localhost:1/v1"}""").jsonObject, portal.accounts.find("ann@example.com")!!).second)
            assertNull(Vault("t".repeat(40)).open(Json.parseToJsonElement(store.get("ai", app)!!.data).jsonObject["key"]!!.jsonPrimitive.content, "ai/$app")); assertNull(Vault(secret).open(Json.parseToJsonElement(store.get("ai", app)!!.data).jsonObject["key"]!!.jsonPrimitive.content, "ai/other"))
            ann.ask(200, HttpMethod.Delete, "apps/$app/ai"); assertNull(portal.writer(app))
        }
        with { _, new -> val ann = new().first(); ann.ask(409, HttpMethod.Put, "apps/${ann.app()}/ai", body) }
        with(url = "https://weft.test", secret = secret) { portal, _ -> for (a in listOf("http://openrouter.ai/v1", "https://localhost/v1", "https://127.0.0.1/v1", "https://10.0.0.1/v1", "https://169.254.169.254/latest", "https://[::1]/v1", "https://[fd00::1]/v1", "https://user@example.com/", "nonsense")) assertFailsWith<Refused>(a) { portal.reachable(a) } }
    }

    @Test fun aProjectIsSketchedFromWhatPeopleSee() {
        val d = Document.decode("""{"id":"home","state":{"name":"Ann"},"root":{"type":"column","children":[
            {"type":"text","props":{"text":"Hello {{name}}","style":"headlineSmall"}},{"type":"text","props":{"text":"{{upper(name)}}"}},{"type":"text","if":"name == 'x'","props":{"text":"Secret"}},
            {"type":"card","children":[{"type":"listItem","repeat":{"items":"all"},"props":{"title":"{{item.t}}"}}]},{"type":"bottomBar","props":{"bind":"tab","items":[{"label":"A"},{"label":"B"}]}}]}}""")
        assertEquals("""[{"k":"title","t":"Hello Ann"},{"k":"text"},{"k":"card","c":[{"k":"item"},{"k":"item"}]},{"k":"tabs","c":[{"k":"tab"},{"k":"tab"}]}]""", Sketch(d).draw().toString())
        val many = Document.decode("""{"id":"home","root":{"type":"column","children":[${List(200) { """{"type":"text","props":{"text":"$it"}}""" }.joinToString()}]}}"""); assertTrue(Sketch(many).draw().size <= 28)
    }

    @Test fun paymentSettingsReachTheAppAndHoldNoSecrets() = with { _, new ->
        val ann = new().first(); val app = ann.post("apps", """{"name":"Shop","platforms":["web","android"]}""")["id"]!!.jsonPrimitive.content; val bo = new().join(ann, app, "Releaser", "bo")
        assertEquals("""["android","web"]""", ann.get("apps/$app")["platforms"].toString()); ann.post("apps", """{"name":"X","platforms":["fridge"]}""", 422)
        suspend fun save(json: String, status: Int = 422, who: Person = ann) = who.ask(status, HttpMethod.Put, "apps/$app/payments", json)
        val link = """{"product":{"id":"plus","title":"Plus","price":"5"},"url":"https://buy.stripe.com/a"}"""; val good = """{"use":{"android":"RevenueCat","web":"Stripe"},"products":["plus"],"revenueCat":{"android":"goog_abc"},"stripe":[$link]}"""
        ann.post("apps/$app/payments/sandbox", good, 422)
        ann.post("apps/$app/payments/sandbox", good.replace("goog_abc", "test_abc").replace("stripe.com/a", "stripe.com/test_a"))
        assertFalse("test_abc" in ann.get("apps/$app/payments").toString())
        save(good, 403, bo); save(good, 200); assertEquals("goog_abc", bo.get("apps/$app/payments")["revenueCat"]!!.jsonObject["android"]!!.jsonPrimitive.content)
        for (bad in listOf("""{"revenueCat":{"android":"sk_live"}}""", """{"products":["sk_test_1"]}""", """{"use":{"ios":"GooglePlay"}}""", """{"use":{"android":"RevenueCat"}}""", """{"use":{"web":"Stripe"}}""", """{"use":{"web":"Cash"}}""", """{"revenueCat":{"ios":"goog_a"}}""", """{"stripe":[$link,$link]}""", """{"stripe":[${link.replace("https", "http")}]}""", """{"stripe":7}""", """{"products":["a b"]}""")) save(bad)
        val key = ann.get("apps/$app")["key"]!!.jsonPrimitive.content; assertEquals(401, client.get("/v1/$app/payments").status.value)
        val got = WeftJson.decodeFromString(PaymentSettings.serializer(), client.get("/v1/$app/payments") { header("Weft-Key", key) }.bodyAsText()); assertEquals("https://buy.stripe.com/a", got.stripe.single().url); assertEquals("Stripe", got.use["web"])
    }

    @Test fun peopleHaveAProfileAndSeeTheirDevices() = with { _, new ->
        val ann = new().first(); val app = ann.app(); val bo = new().join(ann, app, "Viewer", "bo"); bo.ask(200, HttpMethod.Put, "me", """{"name":"Bo B","title":"Designer"}"""); bo.ask(422, HttpMethod.Put, "me", """{"name":" "}""")
        fun b64(b: ByteArray): String = java.util.Base64.getEncoder().encodeToString(b)
        val png = byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10, 0, 0)
        for (bad in listOf("<svg onload=alert(1)>".toByteArray(), ByteArray(0))) bo.ask(422, HttpMethod.Put, "me/photo", """{"data":"${b64(bad)}"}"""); bo.ask(413, HttpMethod.Put, "me/photo", """{"data":"${b64(png + ByteArray(100_001))}"}"""); bo.ask(200, HttpMethod.Put, "me/photo", """{"data":"${b64(png)}"}""")
        val seen = ann.get("apps/$app")["members"]!!.jsonArray.map { it.jsonObject }.first { it["name"]!!.jsonPrimitive.content == "Bo B" }; assertEquals("Designer", seen["title"]!!.jsonPrimitive.content); val photo = seen["photo"]!!.jsonPrimitive.content
        assertEquals(404, client.get("/$photo").status.value, "not without signing in"); bo.ask(200, HttpMethod.Delete, "me/photo"); assertNull(bo.get("me")["me"]!!.jsonObject["photo"])
        val mine = ann.get("me/devices")["devices"]!!.jsonArray; assertEquals(1, mine.size); assertEquals("true", mine[0].jsonObject["here"].toString()); val id = bo.get("me/devices")["devices"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content
        ann.post("me/devices/end", """{"id":"$id"}""", 404); bo.get("me/devices"); bo.post("me/devices/end", """{"id":"$id"}"""); bo.ask(401, HttpMethod.Get, "me/devices")
    }

    @Test fun codingToolsNeedAToken() = with { _, new ->
        val ann = new().first(); val app = ann.app(); val token = ann.post("apps/$app/tokens", """{"name":"Codex","role":"Editor"}""")["token"]!!.jsonPrimitive.content
        suspend fun mcp(body: String, vararg headers: Pair<String, String>) = client.post("/mcp") { headers.forEach { (k, v) -> header(k, v) }; setBody(body) }
        val auth = HttpHeaders.Authorization to "Bearer $token"; val list = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
        assertEquals(401, mcp(list).status.value); assertEquals(401, mcp(list, HttpHeaders.Authorization to "Bearer nothing").status.value); assertEquals(403, mcp(list, auth, HttpHeaders.Origin to "https://evil.test").status.value); assertEquals(400, mcp(list, auth, "MCP-Protocol-Version" to "1").status.value); assertEquals(400, mcp("[]", auth).status.value)
        assertEquals(405, client.get("/mcp").status.value); assertEquals(202, mcp("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", auth).status.value)
        val answer = mcp(list, auth, HttpHeaders.Origin to "http://localhost"); assertEquals(200, answer.status.value); answer.bodyAsText().let { assertContains(it, "save_draft"); assertFalse("release_screen" in it) }
    }

    @Test fun anAccountCanBeDeleted() = with { portal, new ->
        portal.exampleOwners = setOf("ann@example.com","bo@example.com")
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
