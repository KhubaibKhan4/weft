package dev.weft.portal

import dev.weft.core.*
import dev.weft.dashboard.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.io.readByteArray
import kotlinx.serialization.json.*
import kotlin.time.Duration.Companion.seconds

private const val COOKIE = "weft_portal"; private const val DAY = 86_400_000L

/**
 * The portal's pages, the dashboard of each app, and the addresses apps load their screens from. [portal]'s `url` has to be the address of
 * this route.
 */
public fun Route.weftPortal(portal: Portal) {
    val accounts = portal.accounts; val https = portal.url.startsWith("https://"); val path = Url(portal.url).encodedPath.ifEmpty { "/" }

    fun ApplicationCall.secret() = request.cookies[COOKIE]
    fun ApplicationCall.remember(secret: String?) = response.cookies.append(Cookie(COOKIE, secret.orEmpty(), maxAge = if (secret == null) 0 else 30 * 86_400, path = path, secure = https, httpOnly = true, extensions = mapOf("SameSite" to "Lax")))
    suspend fun ApplicationCall.person() = accounts.of(secret()) ?: refuse(401, "Sign in first.")
    /** An app this person belongs to. Others look the same as ones that do not exist. */
    suspend fun ApplicationCall.app(person: Account, least: Role = Role.Viewer): App {
        val app = portal.app(parameters["app"].orEmpty()); val role = app?.members?.get(person.email) ?: refuse(404, "There is no such app.")
        if (role < least) refuse(403, "You do not have permission to do this.")
        return app
    }
    fun read(at: String, work: suspend (ApplicationCall) -> JsonObject) = get("/api/$at") { call.answer { work(call) } }
    fun write(at: String, method: HttpMethod = HttpMethod.Post, work: suspend (ApplicationCall, JsonObject) -> JsonObject) = route("/api/$at", method) {
        handle {
            call.answer {
                // Another site can send a form with this person's cookies, but not this header.
                if (call.request.headers["Weft-Portal"] == null || call.request.headers["Sec-Fetch-Site"].let { it != null && it != "same-origin" }) refuse(403, "This request did not come from the portal.")
                work(call, call.body(200_000))
            }
        }
    }
    suspend fun joined(ticket: Ticket, account: Account): App {
        val app = portal.edit(ticket.app ?: refuse(400, "This link is not an invitation.")) { a ->
            // An old link must not take rights away.
            a.copy(members = a.members + (account.email to maxOf(a.members[account.email] ?: Role.Viewer, ticket.role ?: Role.Viewer)))
        }
        return app
    }

    // ---- Accounts ----
    read("me") { call ->
        val me = accounts.of(call.secret())
        buildJsonObject {
            put("setup", me == null && portal.needsSetup()); put("signUp", portal.openSignUp)
            if (me != null) putJsonObject("me") { put("name", me.name); put("email", me.email); put("admin", me.admin) }
        }
    }
    write("setup") { call, body ->
        if (!portal.needsSetup()) refuse(409, "The portal is already set up. Sign in instead.")
        delay(300) // the code is long, and this makes guessing it hopeless
        if (!java.security.MessageDigest.isEqual(body.text("code").trim().uppercase().toByteArray(), portal.setupCode.uppercase().toByteArray())) refuse(403, "This is not the code. The server printed it when it started.")
        call.remember(accounts.begin(accounts.create(body.text("email"), body.text("name"), body.text("password"), first = true))); DONE
    }
    write("sign-in") { call, body -> val account = accounts.signIn(body.text("email"), body.text("password")); accounts.end(call.secret()); call.remember(accounts.begin(account)); DONE }
    write("sign-out") { call, _ -> accounts.end(call.secret()); call.remember(null); DONE }
    write("sign-up") { call, body ->
        val token = body.text("invite").ifEmpty { null }; if (portal.needsSetup()) refuse(409, "The portal is not set up yet.")
        if (token == null && !portal.openSignUp) refuse(403, "You need an invitation. Ask someone who has an account.")
        val ticket = token?.let { accounts.look(it).also { t -> if (t.app == null) refuse(400, "This link is not an invitation.") } }
        val account = accounts.create(body.text("email"), body.text("name"), body.text("password"))
        if (ticket != null) { accounts.use(token); joined(ticket, account) }
        call.remember(accounts.begin(account)); DONE
    }
    write("password") { call, body ->
        val me = call.person(); accounts.signIn(me.email, body.text("old")); accounts.end(call.secret())
        call.remember(accounts.begin(accounts.setPassword(me.email, body.text("new")))); DONE
    }
    read("links/{token}") { call ->
        val ticket = accounts.look(call.parameters["token"].orEmpty())
        buildJsonObject { put("by", ticket.by); ticket.email?.let { put("email", it) }; ticket.app?.let { put("app", portal.app(it)?.name ?: refuse(404, "This app no longer exists.")); put("role", ticket.role?.name) } }
    }
    write("links/{token}") { call, body ->
        val token = call.parameters["token"].orEmpty(); val ticket = accounts.look(token)
        if (ticket.email != null) {
            if (body.text("password").length < 10) refuse(422, "Use at least 10 characters. A few words are fine.")
            accounts.use(token); call.remember(accounts.begin(accounts.setPassword(ticket.email, body.text("password")))); DONE
        } else { val me = call.person(); accounts.use(token); buildJsonObject { put("app", joined(ticket, me).id) } }
    }
    read("accounts") { call ->
        if (!call.person().admin) refuse(403, "You do not have permission to do this.")
        buildJsonObject { putJsonArray("accounts") { portal.store.all("account").map { Json.decodeFromString<Account>(it.data) }.forEach { a -> addJsonObject { put("name", a.name); put("email", a.email); put("at", a.at) } } } }
    }
    write("accounts/reset") { call, body ->
        val me = call.person(); if (!me.admin) refuse(403, "You do not have permission to do this.")
        val account = accounts.find(body.text("email")) ?: refuse(404, "There is no such account.")
        buildJsonObject { put("link", "${portal.url}/#/link/" + accounts.ticket(Ticket(portal.clock() + DAY, me.name, email = account.email))) }
    }

    write("accounts/delete") { call, body ->
        val me = call.person(); val email = Accounts.key(body.text("email")); if (email != me.email && !me.admin) refuse(403, "You do not have permission to do this.")
        if (email == me.email) accounts.signIn(me.email, body.text("password"))
        if (accounts.find(email)?.admin == true) refuse(409, "The first account looks after the portal, so it cannot be deleted.")
        portal.delete(email); if (email == me.email) call.remember(null); DONE
    }

    // ---- Apps ----
    read("apps") { call ->
        val me = call.person()
        buildJsonObject { putJsonArray("apps") { portal.appsOf(me.email).sortedBy { it.name.lowercase() }.forEach { a -> addJsonObject { put("id", a.id); put("name", a.name); put("role", a.members[me.email]?.name); put("people", a.members.size); put("closed", a.closed) } } } }
    }
    write("apps") { call, body -> buildJsonObject { put("id", portal.create(body.text("name"), call.person()).id) } }
    read("apps/{app}") { call ->
        val me = call.person(); val a = call.app(me)
        buildJsonObject {
            put("id", a.id); put("name", a.name); put("key", a.key); put("url", portal.url); put("role", a.members[me.email]?.name); put("closed", a.closed); put("needsApproval", a.needsApproval); put("start", a.start); put("slack", a.slack != null)
            putJsonArray("testers") { if (a.members.getValue(me.email) >= Role.Editor) a.testers.forEach { (name, id) -> addJsonObject { put("name", name); put("id", id) } } }
            putJsonArray("goals") { a.goals.forEach { add(it) } }; putJsonArray("roles") { Role.entries.forEach { add(it.name) } }
            putJsonObject("facts") { a.facts.forEach { (k, v) -> putJsonArray(k) { v.forEach { add(it) } } } }
            putJsonArray("members") { a.members.forEach { (email, role) -> addJsonObject { put("email", email); put("name", accounts.find(email)?.name ?: email); put("role", role.name) } } }
        }
    }
    write("apps/{app}/settings", HttpMethod.Put) { call, body ->
        val app = call.app(call.person(), Role.Owner); val name = body.text("name").trim(); if (name.isEmpty() || name.length > 60) refuse(422, "Give the app a name, with at most 60 characters.")
        val facts = (body["facts"] as? JsonObject ?: refuse(400, "The facts are missing.")).entries.associate { (k, v) ->
            if (!Portal.EVENT.matches(k)) refuse(422, "\"$k\" cannot be a name. Use letters, digits and underscores.")
            k to (v as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.take(200)?.ifEmpty { null } }.distinct().take(300)
        }
        if (facts.size > 30) refuse(422, "Use at most 30 facts.")
        val start = body.text("start").ifEmpty { null }; if (start != null && !Portal.SCREEN.matches(start)) refuse(422, "This is not the name of a screen.")
        // Left out means unchanged, since the page never gets to see it.
        val slack = (body["slack"] as? JsonPrimitive)?.contentOrNull?.trim(); if (!slack.isNullOrEmpty() && (!slack.startsWith("https://hooks.slack.com/services/") || slack.length > 300)) refuse(422, "This is not the address of a Slack webhook. It starts with https://hooks.slack.com/services/.")
        portal.edit(app.id) { it.copy(slack = if (slack == null) it.slack else slack.ifEmpty { null }, name = name, facts = facts, needsApproval = body["needsApproval"] == JsonPrimitive(true), start = start) }; DONE
    }
    write("apps/{app}/goals") { call, body ->
        val app = call.app(call.person(), Role.Releaser); val name = body.text("name"); val on = body["on"] == JsonPrimitive(true)
        if (on && (!Portal.EVENT.matches(name) || name == Portal.OPENED || name == Portal.PROBLEM)) refuse(422, "A goal is the name of an event that your app sends, such as ordered.")
        portal.edit(app.id) { a -> if (on && a.goals.size >= 50) refuse(422, "Use at most 50 goals."); a.copy(goals = if (on) (a.goals + name).distinct() else a.goals - name) }; DONE
    }
    write("apps/{app}/testers") { call, body ->
        val app = call.app(call.person(), Role.Editor); val name = body.text("name").trim().take(60); val user = body.text("id").trim()
        if (name.isEmpty()) refuse(422, "Enter a name for this phone."); if (user.length > 200) refuse(422, "This id is too long.")
        // Everyone without an id of their own would become a tester with one like these.
        if (user.isNotEmpty() && user.length < 6) refuse(422, "This id is too short to belong to only one phone.")
        portal.edit(app.id) { a -> if (user.isNotEmpty() && a.testers.size >= 50) refuse(422, "Use at most 50 testers."); a.copy(testers = if (user.isEmpty()) a.testers - name else a.testers + (name to user)) }; DONE
    }
    write("apps/{app}/members") { call, body ->
        val me = call.person(); val email = Accounts.key(body.text("email")); val role = body.text("role").ifEmpty { null }?.let { r -> Role.entries.find { it.name == r } ?: refuse(400, "This role is not known.") }
        // Anyone may leave.
        val app = if (role == null && email == me.email) call.app(me) else call.app(me, Role.Owner)
        portal.edit(app.id) { a -> if (email !in a.members) refuse(404, "This person is not in the team."); a.copy(members = if (role == null) a.members - email else a.members + (email to role)) }; DONE
    }
    write("apps/{app}/invites") { call, body ->
        val me = call.person(); val app = call.app(me, Role.Owner); val role = Role.entries.find { it.name == body.text("role") } ?: refuse(400, "This role is not known.")
        buildJsonObject { put("link", "${portal.url}/#/link/" + accounts.ticket(Ticket(portal.clock() + 7 * DAY, me.name, app.id, role))) }
    }
    write("apps/{app}/key") { call, _ -> val app = call.app(call.person(), Role.Owner); portal.edit(app.id) { it.copy(key = Accounts.secret().take(24)) }; DONE }
    write("apps/{app}/closed") { call, body -> val app = call.app(call.person(), Role.Owner); portal.edit(app.id) { it.copy(closed = body["closed"] == JsonPrimitive(true)) }; DONE }
    read("apps/{app}/flow") { call -> portal.flow(call.app(call.person())) }
    read("apps/{app}/tests") { call -> portal.tests(call.app(call.person())) }
    read("apps/{app}/events") { call ->
        val app = call.app(call.person()); val (days, counts) = portal.events(app.id, (call.request.queryParameters["days"]?.toIntOrNull() ?: 14).coerceIn(1, 90))
        buildJsonObject {
            putJsonArray("days") { days.forEach { add(it) } }; putJsonArray("goals") { app.goals.forEach { add(it) } }
            putJsonArray("events") {
                counts.groupBy { it.name }.entries.sortedByDescending { (_, c) -> c.sumOf { it.count } }.forEach { (name, c) -> addJsonObject {
                    put("name", name); putJsonArray("counts") { days.forEach { d -> add(c.filter { it.day == d }.sumOf { it.count }) } }
                    putJsonObject("screens") { c.groupBy { it.screen }.entries.sortedByDescending { (_, s) -> s.sumOf { it.count } }.take(20).forEach { (s, n) -> put(s, n.sumOf { it.count }) } }
                } }
            }
        }
    }

    // ---- The dashboard of one app ----
    route("/apps/{app}/screens") {
        weftDashboards { call ->
            val me = accounts.of(call.secret()); val app = portal.app(call.parameters["app"].orEmpty()); val role = me?.let { app?.members?.get(it.email) }
            // The address, not the name, since two people can have the same name.
            if (role == null) null else portal.dashboard(app!!) to DashboardUser(me.email, role >= Role.Editor && !app.closed, role >= Role.Releaser && !app.closed, role != Role.Viewer && !app.closed)
        }
    }

    // ---- For the apps themselves. They have no cookie; the key only says which app it is ----
    suspend fun ApplicationCall.forApp(work: suspend (App) -> Unit) {
        response.headers.append(HttpHeaders.AccessControlAllowOrigin, "*"); response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
        val app = portal.appSoon(parameters["app"].orEmpty())
        if (app == null || request.headers["Weft-Key"] != app.key) return respondText("The app or its key is not known.", status = HttpStatusCode.Unauthorized)
        if (app.closed) return respondText("This app is closed.", status = HttpStatusCode.Gone)
        work(app)
    }
    fun ApplicationCall.user() = request.headers["Weft-User"]?.takeIf { it.length in 1..200 }
    route("/v1/{app}") {
        options("{path...}") {
            call.response.headers.append(HttpHeaders.AccessControlAllowOrigin, "*"); call.response.headers.append(HttpHeaders.AccessControlAllowMethods, "GET, POST")
            call.response.headers.append(HttpHeaders.AccessControlAllowHeaders, "Weft-Key, Weft-User, Weft-Facts, Weft-Capabilities, Weft-App, Content-Type"); call.response.headers.append(HttpHeaders.AccessControlMaxAge, "86400"); call.respond(HttpStatusCode.NoContent)
        }
        get("/screens/{id}") { call.forApp { app ->
            val id = call.parameters["id"].orEmpty(); val document = portal.current(app, id, call.user(), portal.facts(app, call.request.headers["Weft-Facts"])) ?: return@forApp call.respondText("There is no such screen.", status = HttpStatusCode.NotFound)
            portal.count(app.id, Portal.OPENED, id); call.respondText(document.encode(), ContentType.Application.Json)
        } }
        get("/live/{id}") { call.forApp { app ->
            val id = call.parameters["id"].orEmpty(); val user = call.user(); val facts = portal.facts(app, call.request.headers["Weft-Facts"])
            if (portal.current(app, id, user, facts) == null) return@forApp call.respondText("There is no such screen.", status = HttpStatusCode.NotFound)
            val patches = portal.changes(app, id, user, call.request.queryParameters["revision"]?.toLongOrNull() ?: 0, facts)
            call.response.headers.append("X-Accel-Buffering", "no")
            call.respondBytesWriter(ContentType.Text.EventStream) {
                // The empty lines tell both ends that the other is still there.
                merge(patches.map { "data: ${it.encode()}\n\n" }, flow { while (true) { emit(":\n\n"); delay(20.seconds) } }).collect { writeStringUtf8(it); flush() }
            }
        } }
        post("/events") { call.forApp { app ->
            val body = try { call.body(100_000) } catch (e: Refused) { return@forApp call.respondText(e.message.orEmpty(), status = HttpStatusCode.fromValue(e.status)) }
            // One event with everything about it, for Analytics and Crash reports. WeftAppClient sends these.
            if ("event" in body) {
                val name = body.text("event"); val session = body.text("session"); val user = call.user()
                if (session.length !in 1..64 || name == Portal.OPENED || name == Portal.PROBLEM) return@forApp call.respondText("This is not an event.", status = HttpStatusCode.BadRequest)
                val new = portal.workspace(app).workspace.capture("${user.orEmpty()}/$session", body)
                if (new && portal.count(app.id, name, body.text("screen")) && name in app.goals && user != null) portal.running(app.id).rollouts.reached(name, user)
                return@forApp call.respondText("""{"accepted":$new}""", ContentType.Application.Json)
            }
            val events = body["events"] as? JsonArray; var taken = 0
            events.orEmpty().take(200).forEach { e ->
                if (e !is JsonObject) return@forEach; val name = e.text("name"); if (name == Portal.OPENED || name == Portal.PROBLEM) return@forEach
                if (portal.count(app.id, name, e.text("screen"))) { taken++; if (name in app.goals) call.user()?.let { portal.running(app.id).rollouts.reached(name, it) } }
            }
            call.respondText("""{"taken":$taken}""", ContentType.Application.Json)
        } }
        get("/config") { call.forApp { app ->
            val build = call.request.queryParameters["build"]?.toLongOrNull()?.takeIf { it >= 0 } ?: return@forApp call.respondText("The build number is missing.", status = HttpStatusCode.BadRequest)
            call.respondText(portal.workspace(app).workspace.configuration(call.user(), call.request.queryParameters["platform"].orEmpty(), build).toString(), ContentType.Application.Json)
        } }
        post("/problems") { call.forApp { app ->
            val report = try { ProblemReport.decode(call.body(20_000).toString()) } catch (_: WeftException) { return@forApp call.respondText("This is not a problem report.", status = HttpStatusCode.BadRequest) } catch (e: Refused) { return@forApp call.respondText(e.message.orEmpty(), status = HttpStatusCode.fromValue(e.status)) }
            portal.count(app.id, Portal.PROBLEM, report.screen); call.user()?.let { portal.running(app.id).rollouts.problem(report, it) }
            call.respond(HttpStatusCode.NoContent)
        } }
    }
    get("/pictures/{app}/{name}") {
        val type = when (call.parameters["name"].orEmpty().substringAfterLast('.')) { "png" -> ContentType.Image.PNG; "jpg", "jpeg" -> ContentType.Image.JPEG; "gif" -> ContentType.Image.GIF; "webp" -> ContentType("image", "webp"); "avif" -> ContentType("image", "avif"); else -> null }
        val bytes = type?.let { portal.store.picture(call.parameters["app"].orEmpty(), call.parameters["name"].orEmpty()) } ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append(HttpHeaders.AccessControlAllowOrigin, "*"); call.response.headers.append(HttpHeaders.CacheControl, "public, max-age=31536000, immutable", safeOnly = false)
        call.respondBytes(bytes, type)
    }

    // ---- The page ----
    for (name in listOf("", "portal.js", "portal.css", "logo.svg")) get("/$name") {
        val file = name.ifEmpty { "index.html" }; val bytes = checkNotNull(Portal::class.java.getResourceAsStream("/weft-portal/$file")).use { it.readBytes() }
        call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append("Referrer-Policy", "no-referrer"); call.response.headers.append(HttpHeaders.CacheControl, "no-cache", safeOnly = false)
        call.response.headers.append("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; frame-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
        call.respondBytes(bytes, when (file.substringAfterLast('.')) { "html" -> ContentType.Text.Html; "js" -> ContentType.Text.JavaScript; "css" -> ContentType.Text.CSS; else -> ContentType.Image.SVG }.let { if (it == ContentType.Image.SVG) it else it.withCharset(Charsets.UTF_8) })
    }
}

private val DONE = JsonObject(emptyMap())
private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
private suspend fun ApplicationCall.body(most: Long): JsonObject {
    val bytes = receiveChannel().readRemaining(most + 1).readByteArray(); if (bytes.size > most) refuse(413, "This is too large.")
    return try { if (bytes.isEmpty()) DONE else Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject ?: refuse(400, "This request is not valid.") } catch (_: kotlinx.serialization.SerializationException) { refuse(400, "This request is not valid JSON.") }
}
private suspend fun ApplicationCall.answer(work: suspend () -> JsonObject) {
    response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
    val (status, body) = try { 200 to work() } catch (e: Refused) { e.status to buildJsonObject { put("error", e.message) } }
    respondText(body.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(status))
}
