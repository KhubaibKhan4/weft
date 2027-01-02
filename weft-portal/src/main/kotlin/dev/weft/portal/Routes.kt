package dev.weft.portal

import dev.weft.core.*
import dev.weft.dashboard.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.http.content.staticResources
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.io.readByteArray
import kotlinx.serialization.json.*
import kotlin.time.Duration.Companion.seconds

private const val COOKIE = "weft_portal"; private const val ATTEMPT = "weft_google"; private const val DAY = 86_400_000L

/**
 * The portal's pages, the dashboard of each app, and the addresses apps load their screens from. [portal]'s `url` has to be the address of
 * this route.
 */
public fun Route.weftPortal(portal: Portal) {
    val accounts = portal.accounts; val https = portal.url.startsWith("https://"); val path = Url(portal.url).encodedPath.ifEmpty { "/" }

    fun ApplicationCall.secret() = request.cookies[COOKIE]
    fun ApplicationCall.remember(secret: String?) = response.cookies.append(Cookie(COOKIE, secret.orEmpty(), maxAge = if (secret == null) 0 else 30 * 86_400, path = path, secure = https, httpOnly = true, extensions = mapOf("SameSite" to "Lax")))
    suspend fun ApplicationCall.begin(account: Account) = accounts.begin(account, request.headers[HttpHeaders.UserAgent].orEmpty())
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
            val current = a.members[account.email]
            val invited = ticket.role ?: Role.Viewer
            if (current != null && current >= invited) a else
                a.copy(members = a.members + (account.email to invited), assignments = a.assignments - account.email)
        }
        return app
    }

    suspend fun advanced(app: App) = app.members.entries.any { (email, role) ->
        role == Role.Owner && portal.subscription(email).plan in setOf("Pro", "Team")
    }

    // ---- Accounts ----
    read("me") { call ->
        val me = accounts.of(call.secret())
        val plan = me?.let { try { portal.subscription(it.email).plan } catch (_: Refused) { "Unknown" } }
        buildJsonObject {
            put("setup", me == null && portal.needsSetup()); put("signUp", portal.openSignUp); put("github", portal.github != null); put("google", portal.google != null); put("mail", portal.mail != null)
            if (me != null) putJsonObject("me") { put("plan",plan); if (plan != null && plan != "Unknown") put("projectLimit",planLimit(plan)); put("name", me.name); put("email", me.email); put("admin", me.admin); put("password", me.chosen); put("github", me.github != null); put("google", me.google != null); put("title", me.title); put("unconfirmed", portal.mail != null && !me.confirmed); if (me.photo > 0) put("photo", photo(me)) }
        }
    }
    read("billing") { call ->
        val me = accounts.of(call.secret())
        val status = me?.let { portal.subscription(it.email,call.request.queryParameters["refresh"] == "1") }
        buildJsonObject {
            put("enabled",portal.billing != null)
            put("plan",status?.plan); put("status",status?.state)
            put("linked",status?.linked == true); put("ending",status?.ending == true)
            if (me != null) put("used",portal.appsOf(me.email).count { !it.closed && it.members[me.email] == Role.Owner })
            putJsonArray("plans") { for ((tier,price) in listOf("Free" to 0,"Pro" to 19,"Team" to 100)) addJsonObject {
                put("name",tier); put("price",price); put("limit",planLimit(tier))
            } }
        }
    }
    write("billing/checkout") { call,body ->
        val me = call.person()
        if (portal.mail != null && !me.confirmed) refuse(403,"Confirm your email before checkout.")
        val stripe = portal.billing ?: refuse(503,"Checkout is not configured.")
        buildJsonObject { put("url",stripe.checkout(portal,me,body.text("plan"))) }
    }
    write("billing/manage") { call,_ ->
        val me = call.person()
        val stripe = portal.billing ?: refuse(503,"Billing is not configured.")
        buildJsonObject { put("url",stripe.manage(portal,me.email)) }
    }
    write("setup") { call, body ->
        if (!portal.needsSetup()) refuse(409, "The portal is already set up. Sign in instead.")
        delay(300) // the code is long, and this makes guessing it hopeless
        if (!java.security.MessageDigest.isEqual(body.text("code").trim().uppercase().toByteArray(), portal.setupCode.uppercase().toByteArray())) refuse(403, "This is not the code. The server printed it when it started.")
        val account = accounts.create(body.text("email"), body.text("name"), body.text("password"), first = true)
        portal.askToConfirm(account); call.remember(call.begin(account)); DONE
    }
    write("sign-in") { call, body -> val account = accounts.signIn(body.text("email"), body.text("password")); accounts.end(call.secret()); call.remember(call.begin(account)); DONE }
    write("sign-out-everywhere") { call, _ -> val me = accounts.signOutEverywhere(call.person().email); call.remember(call.begin(me)); DONE }
    write("sign-out") { call, _ -> accounts.end(call.secret()); call.remember(null); DONE }
    write("sign-up") { call, body ->
        val token = body.text("invite").ifEmpty { null }; if (portal.needsSetup()) refuse(409, "The portal is not set up yet.")
        if (token == null && !portal.openSignUp) refuse(403, "You need an invitation. Ask someone who has an account.")
        val ticket = token?.let { accounts.look(it).also { t -> if (t.app == null) refuse(400, "This link is not an invitation.") } }
        if (ticket == null) accounts.openDoor()
        val account = accounts.create(body.text("email"), body.text("name"), body.text("password"))
        if (ticket != null) { accounts.use(token); joined(ticket, account) }
        portal.askToConfirm(account); call.remember(call.begin(account)); DONE
    }
    write("me/confirm") { call, _ -> if (!portal.askToConfirm(call.person())) refuse(429, "We sent you several links already. Look in your spam folder, or try again in 15 minutes."); DONE }
    write("forgot") { _, body ->
        if (portal.mail == null) refuse(409, "This portal sends no email. Ask the person who set it up for a new password link.")
        val email = Accounts.key(body.text("email")).take(200)
        // The answer is the same without an account, so nobody can find out who has one.
        if (accounts.mayMail(email)) accounts.find(email)?.let { portal.post(it.email, Letter.reset("${portal.url}/#/link/" + accounts.resetTicket(it))) }
        DONE
    }
    write("me", HttpMethod.Put) { call, body ->
        val me = call.person(); val name = body.text("name").trim(); val title = body.text("title").trim(); if (name.isEmpty() || name.length > 80) refuse(422, "Enter your name, with at most 80 characters."); if (title.length > 80) refuse(422, "Use at most 80 characters for what you do.")
        accounts.change(me.email) { it.copy(name = name, title = title) }; DONE
    }
    write("me/photo", HttpMethod.Put) { call, body ->
        val me = call.person(); val bytes = try { java.util.Base64.getDecoder().decode(body.text("data")) } catch (_: IllegalArgumentException) { refuse(422, "This is not a photo.") }
        if (imageType(bytes) == null) refuse(422, "Use a JPEG, PNG or WebP picture."); if (bytes.size > 100_000) refuse(413, "This photo is too large.")
        portal.store.savePicture(PEOPLE, face(me), bytes); val now = accounts.change(me.email) { it.copy(photo = portal.clock()) }; buildJsonObject { put("photo", photo(now)) }
    }
    write("me/photo", HttpMethod.Delete) { call, _ -> accounts.change(call.person().email) { it.copy(photo = 0) }; DONE }
    read("me/devices") { call ->
        val me = call.person(); val here = Accounts.digest(call.secret().orEmpty())
        buildJsonObject { putJsonArray("devices") { accounts.sessions(me).forEach { (id, s) -> addJsonObject { put("id", id); put("browser", s.browser); put("at", s.at); put("here", id == here) } } } }
    }
    write("me/devices/end") { call, body -> accounts.endOther(call.person(), body.text("id")); DONE }
    write("password") { call, body ->
        val me = call.person(); if (me.chosen) accounts.signIn(me.email, body.text("old")); accounts.end(call.secret())
        call.remember(call.begin(accounts.setPassword(me.email, body.text("new")))); if (me.confirmed) portal.post(me.email, Letter.changed(portal.url)); DONE
    }
    read("links/{token}") { call ->
        val ticket = accounts.look(call.parameters["token"].orEmpty())
        buildJsonObject { put("by", ticket.by); ticket.email?.let { put("email", it) }; put("confirm", ticket.confirm); ticket.app?.let { put("app", portal.app(it)?.name ?: refuse(404, "This app no longer exists.")); put("role", ticket.role?.name) } }
    }
    write("links/{token}") { call, body ->
        val token = call.parameters["token"].orEmpty(); val ticket = accounts.look(token)
        if (ticket.email != null && ticket.confirm) { accounts.use(token); accounts.change(ticket.email) { it.copy(confirmed = true) }; DONE }
        else if (ticket.email != null) {
            if (body.text("password").length < 10) refuse(422, "Use at least 10 characters. A few words are fine.")
            accounts.use(token); call.remember(call.begin(accounts.setPassword(ticket.email, body.text("password"), mailed = ticket.mark != null))); if (ticket.mark != null) portal.post(ticket.email, Letter.changed(portal.url)); DONE
        } else { val me = call.person(); accounts.use(token); buildJsonObject { put("app", joined(ticket, me).id) } }
    }
    read("admin/overview") { call ->
        if (!call.person().admin) refuse(403, "Administrator access required.")
        val projects = portal.store.all("app").map { Json.decodeFromString<App>(it.data) }
        buildJsonObject {
            put("accounts", portal.store.all("account").size)
            put("openProjects", projects.count { !it.closed })
            put("closedProjects", projects.count { it.closed })
            putJsonArray("projects") {
                projects.sortedBy { it.name.lowercase() }.forEach { app -> addJsonObject {
                    put("name", app.name); put("id", app.id); put("environment", app.environment)
                    put("members", app.members.size); put("closed", app.closed)
                } }
            }
        }
    }

    write("admin/projects/{app}") { call, body ->
        val admin = call.person()
        if (!admin.admin) refuse(403, "Administrator access required.")
        val id = call.parameters["app"].orEmpty()
        val name = (body["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        val closed = (body["closed"] as? JsonPrimitive)?.booleanOrNull
        if (body.keys.any { it !in setOf("name", "closed") } ||
            "name" in body && (name == null || name.length !in 1..60) ||
            "closed" in body && closed == null || name == null && closed == null)
            refuse(422, "Supply a valid project name or project status.")
        val changed = portal.edit(id) { it.copy(name = name ?: it.name, closed = closed ?: it.closed) }
        val action = when (closed) { true -> "Admin closed the project"; false -> "Admin reopened the project"; null -> "Admin renamed the project" }
        portal.workspace(changed).workspace.record("", admin.email, action, changed.name)
        DONE
    }
    write("admin/subscriptions/inspect") { call, body ->
        if (!call.person().admin) refuse(403, "Administrator access required.")
        val email = Accounts.key(body.text("email"))
        if (accounts.find(email) == null) refuse(404, "No account matches that email.")
        val status = portal.subscription(email, body["refresh"] == JsonPrimitive(true))
        buildJsonObject {
            put("email", email); put("plan", status.plan); put("status", status.state)
            put("ending", status.ending); put("linked", status.linked)
            put("customer", portal.billing?.customerId(portal, email))
        }
    }

    read("accounts") { call ->
        if (!call.person().admin) refuse(403, "You do not have permission to do this.")
        buildJsonObject { putJsonArray("accounts") { portal.store.all("account").map { Json.decodeFromString<Account>(it.data) }.forEach { a -> addJsonObject { put("name", a.name); put("email", a.email); put("at", a.at); put("unconfirmed", portal.mail != null && !a.confirmed) } } } }
    }
    write("accounts/reset") { call, body ->
        val me = call.person(); if (!me.admin) refuse(403, "You do not have permission to do this.")
        val account = accounts.find(body.text("email")) ?: refuse(404, "There is no such account.")
        buildJsonObject { put("link", "${portal.url}/#/link/" + accounts.ticket(Ticket(portal.clock() + DAY, me.name, email = account.email))) }
    }

    write("accounts/delete") { call, body ->
        val me = call.person(); val email = Accounts.key(body.text("email")); if (email != me.email && !me.admin) refuse(403, "You do not have permission to do this.")
        if (email == me.email && me.chosen) accounts.signIn(me.email, body.text("password"))
        if (accounts.find(email)?.admin == true) refuse(409, "The first account looks after the portal, so it cannot be deleted.")
        portal.delete(email); if (email == me.email) call.remember(null); DONE
    }

    // Keep provider cookies separate. Bind a linking attempt to the existing session.
    fun ApplicationCall.githubCookie(value: String?) = response.cookies.append(Cookie("weft_github",value.orEmpty(),
        maxAge = if (value == null) 0 else 600, path = path, secure = https, httpOnly = true, extensions = mapOf("SameSite" to "Lax")))
    val callback = "${portal.url}/auth/github/callback"
    get("/auth/github") {
        val github = portal.github ?: return@get call.respond(HttpStatusCode.NotFound)
        val link = call.request.queryParameters["connect"] == "true"
        if (link && accounts.of(call.secret()) == null) return@get call.respond(HttpStatusCode.Unauthorized)
        val attempt = GitHubSignIn.Attempt(Accounts.digest(call.secret().orEmpty()),portal.clock(),link)
        call.githubCookie(attempt.encode())
        call.response.headers.append(HttpHeaders.CacheControl,"no-store")
        call.respondRedirect(github.address(attempt, callback))
    }
    get("/auth/github/callback") {
        val github = portal.github ?: return@get call.respond(HttpStatusCode.NotFound)
        val a = GitHubSignIn.Attempt.decode(call.request.cookies["weft_github"])
        call.githubCookie(null)
        call.response.headers.append(HttpHeaders.CacheControl,"no-store")
        suspend fun finish(page: String = "github") = call.respondRedirect("${portal.url}/#/$page")
        val query = call.request.queryParameters
        if (a == null || query["state"] != a.state || a.session != Accounts.digest(call.secret().orEmpty()) ||
            portal.clock() - a.started !in 0..600_000L) return@get finish()
        if (a.state.length < 40 || a.verifier.length < 43) return@get finish()
        val id = github.identity(query["code"] ?: return@get finish(), a.verifier, callback) ?: return@get finish()
        if (a.connect) {
            val me = accounts.of(call.secret()) ?: return@get finish()
            if (me.github != null || portal.mail != null && !me.confirmed || !portal.store.put("github",id,0,me.email)) return@get finish()
            try {
                accounts.change(me.email) { if (it.github != null || it.stamp != me.stamp) refuse(409,"Account changed."); it.copy(github = id) }
            } catch (e: Refused) { portal.store.delete("github",id); return@get finish() }
            return@get finish("account/security")
        }
        val email = portal.store.get("github",id)?.data ?: return@get finish()
        val account = accounts.find(email)?.takeIf { it.github == id } ?: return@get finish()
        accounts.end(call.secret()); call.remember(call.begin(account)); finish("")
    }
    write("github/disconnect") { call, _ ->
        val me = call.person()
        if (!me.chosen && me.google == null) refuse(409,"Set a password first.")
        me.github?.let { id ->
            accounts.change(me.email) { if (it.github != id) refuse(409,"Account changed."); it.copy(github = null) }
            portal.store.delete("github",id)
        }
        DONE
    }

    // ---- Google ----
    write("google/disconnect") { call, _ ->
        val me = call.person(); if (!me.chosen) refuse(409, "Choose a password first. Without one, you could not sign in any more.")
        accounts.connect(me.email, null); DONE
    }
    val back = "${portal.url}/auth/google/callback"
    fun ApplicationCall.attempt(value: String?) = response.cookies.append(Cookie(ATTEMPT, value.orEmpty(), maxAge = if (value == null) 0 else 600, path = path, secure = https, httpOnly = true, extensions = mapOf("SameSite" to "Lax")))
    get("/auth/google") {
        val google = portal.google ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        val attempt = GoogleSignIn.Attempt(invite = call.request.queryParameters["invite"]?.take(100), connect = call.request.queryParameters["connect"] == "true")
        call.attempt(attempt.encode()); call.response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false); call.respondRedirect(google.address(attempt, back))
    }
    get("/auth/google/callback") {
        val google = portal.google ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        val given = call.request.queryParameters; val attempt = GoogleSignIn.Attempt.decode(call.request.cookies[ATTEMPT]); call.attempt(null)
        // The page explains what went wrong. It knows these words, so nobody can put a text of their own into a link.
        suspend fun end(where: String) { call.response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false); call.respondRedirect("${portal.url}/#/$where") }
        if (attempt == null || given["state"] != attempt.state) return@get end("google/again")
        val code = given["code"] ?: return@get end("google/cancelled")
        val person = google.person(code, attempt, back, portal.clock()) ?: return@get end("google/failed")
        try {
            if (attempt.connect) { val me = accounts.of(call.secret()) ?: return@get end("sign-in"); accounts.connect(me.email, person.id, person.email); return@get end("account/security") }
            if (portal.needsSetup()) return@get end("")
            val known = accounts.known(person)
            val ticket = attempt.invite?.let { accounts.look(it).also { t -> if (t.app == null) refuse(400, "This link is not an invitation.") } }
            if (known == null && ticket == null && !portal.openSignUp) return@get end("google/invitation")
            // Whoever made that account may not be the one who owns the address, so they have to connect the two themselves.
            // It may also have been made a moment ago, by this same person who pressed twice.
            if (known == null && accounts.find(person.email)?.let { it.google != person.id } == true) return@get end("google/exists")
            if (known == null && ticket == null) accounts.openDoor()
            val account = known ?: accounts.createWithGoogle(person)
            val app = ticket?.let { accounts.use(attempt.invite); joined(it, account) }
            accounts.end(call.secret()); call.remember(call.begin(account)); end(app?.let { "apps/${it.id}" } ?: if (known == null) "welcome" else "")
        } catch (e: Refused) {
            System.err.println("Weft portal: someone could not come in with Google: ${e.message}")
            end(when { e.status == 409 && attempt.connect -> "google/taken"; e.status == 429 -> "google/busy"; attempt.invite != null -> "google/link"; else -> "google/failed" })
        }
    }

    // ---- Apps ----
    read("apps") { call ->
        val me = call.person()
        buildJsonObject { putJsonArray("apps") { portal.appsOf(me.email).sortedBy { it.name.lowercase() }.forEach { a -> addJsonObject { put("id", a.id); put("name", a.name); put("role", a.members[me.email]?.name); put("environment", a.environment); put("people", a.members.size); put("closed", a.closed); putJsonArray("platforms") { a.platforms.forEach { add(it) } } } } } }
    }
    write("apps") { call, body -> buildJsonObject { put("id", portal.create(body.text("name"), call.person(), body.platforms().orEmpty()).id) } }
    read("apps/{app}") { call ->
        val me = call.person(); val a = call.app(me)
        buildJsonObject {
            put("advanced", advanced(a)); put("id", a.id); put("name", a.name); put("key", a.key); put("url", portal.url); put("role", a.members[me.email]?.name); put("closed", a.closed); put("environment", a.environment); put("needsApproval", a.needsApproval); put("start", a.start); put("slack", a.slack != null)
            putJsonArray("testers") { if (a.members.getValue(me.email) >= Role.Editor) a.testers.forEach { (name, id) -> addJsonObject { put("name", name); put("id", id) } } }
            putJsonArray("platforms") { a.platforms.forEach { add(it) } }
            putJsonArray("goals") { a.goals.forEach { add(it) } }; putJsonArray("roles") { Role.entries.forEach { add(it.name) } }
            putJsonObject("facts") { a.facts.forEach { (k, v) -> putJsonArray(k) { v.forEach { add(it) } } } }
            putJsonArray("customRoles") { a.roles.forEach { (name, role) ->
                addJsonObject { put("name", name); put("level", role.level.name); put("approve", role.approve) }
            } }
            putJsonArray("members") { a.members.forEach { (email, role) -> addJsonObject { put("email", email); put("custom", a.assignments[email]); val who = accounts.find(email); put("name", who?.name ?: email); if (who != null) { put("title", who.title); if (who.photo > 0) put("photo", photo(who)) }; put("role", role.name) } } }
        }
    }
    read("apps/{app}/glance") { call ->
        val a = call.app(call.person()); val team = a.members.entries.sortedByDescending { it.value }.take(4).map { it.key to accounts.find(it.key) }
        JsonObject(portal.glance(a) + ("team" to buildJsonArray { team.forEach { (email, who) -> addJsonObject { put("name", who?.name ?: email); if (who != null && who.photo > 0) put("photo", photo(who)) } } }))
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
        val platforms = body.platforms()
        val environment = if ("environment" in body) body.environment() else app.environment
        portal.edit(app.id) { it.copy(environment = environment, platforms = platforms ?: it.platforms, slack = if (slack == null) it.slack else slack.ifEmpty { null }, name = name, facts = facts, needsApproval = body["needsApproval"] == JsonPrimitive(true), start = start) }; DONE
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
    write("apps/{app}/roles") { call, body ->
        val me = call.person(); val app = call.app(me, Role.Owner)
        if (body["remove"] != JsonPrimitive(true) && !advanced(app)) refuse(403, "Custom roles require Pro or Team.")
        val name = body.text("name").trim()
        if (name.length !in 1..40 || name.any(Char::isISOControl) || Role.entries.any { it.name.equals(name, true) })
            refuse(400, "Choose a distinct role name up to 40 characters.")
        portal.edit(app.id) { a ->
            if (a.members[me.email] != Role.Owner) refuse(403, "Owner required.")
            if (body["remove"] == JsonPrimitive(true)) {
                if (name in a.assignments.values) refuse(409, "Reassign members before deleting this role.")
                a.copy(roles = a.roles - name)
            } else {
                val level = Role.entries.find { it.name == body.text("level") && it in listOf(Role.Viewer, Role.Editor, Role.Releaser) }
                    ?: refuse(400, "Choose view, edit or release access.")
                if (a.roles.size >= 30 || a.roles.keys.any { it.equals(name, true) }) refuse(409, "Choose a unique name. Limit 30 roles.")
                a.copy(roles = a.roles + (name to TeamRole(level, body["approve"] == JsonPrimitive(true))))
            }
        }
        DONE
    }
    read("apps/{app}/invites") { call ->
        val app = call.app(call.person(), Role.Owner)
        buildJsonObject { putJsonArray("pending") {
            portal.store.all("ticket").forEach { item ->
                val t = Json.decodeFromString<Ticket>(item.data)
                if (t.app == app.id && t.until > portal.clock()) addJsonObject {
                    put("id", item.id); put("role", t.role?.name); put("by", t.by); put("until", t.until)
                }
            }
        } }
    }
    write("apps/{app}/invites/revoke") { call, body ->
        val app = call.app(call.person(), Role.Owner); val id = body.text("id")
        val entry = portal.store.get("ticket", id) ?: refuse(404, "Invitation unavailable.")
        if (Json.decodeFromString<Ticket>(entry.data).app != app.id || !portal.store.delete("ticket", id))
            refuse(404, "Invitation unavailable.")
        DONE
    }
    write("apps/{app}/members") { call, body ->
        val me = call.person(); val email = Accounts.key(body.text("email")); val role = body.text("role").ifEmpty { null }?.let { r -> Role.entries.find { it.name == r } ?: refuse(400, "This role is not known.") }
        // Anyone may leave.
        val custom = body.text("custom").ifEmpty { null }
        val app = if (custom == null && role == null && email == me.email) call.app(me) else call.app(me, Role.Owner)
        portal.edit(app.id) { a -> if (email !in a.members) refuse(404, "This person is not in the team.")
            if ((custom != null || role != null || email != me.email) && a.members[me.email] != Role.Owner) refuse(403, "Owner required.")
            val effective = if (custom == null) role else a.roles[custom]?.level ?: refuse(400, "Unknown custom role.")
            a.copy(members = if (effective == null) a.members - email else a.members + (email to effective),
                assignments = if (custom == null) a.assignments - email else a.assignments + (email to custom)) }; DONE
    }
    write("apps/{app}/invites") { call, body ->
        val me = call.person(); val app = call.app(me, Role.Owner); val role = Role.entries.find { it.name == body.text("role") } ?: refuse(400, "This role is not known.")
        buildJsonObject { put("link", "${portal.url}/#/link/" + accounts.ticket(Ticket(portal.clock() + 7 * DAY, me.name, app.id, role))) }
    }
    write("apps/{app}/key") { call, _ -> val app = call.app(call.person(), Role.Owner); portal.edit(app.id) { it.copy(key = Accounts.secret().take(24)) }; DONE }
    write("apps/{app}/closed") { call, body -> val app = call.app(call.person(), Role.Owner); portal.edit(app.id) { it.copy(closed = body["closed"] == JsonPrimitive(true)) }; DONE }
    write("apps/{app}/copy") { call, body -> val me = call.person(); buildJsonObject { put("id", portal.copy(call.app(me, Role.Editor), body.text("name"), me, body.environment()).id) } }
    read("apps/{app}/problems") { call ->
        val app = call.app(call.person())
        buildJsonObject { putJsonArray("problems") { portal.troubles.of(app.id).forEach { t -> addJsonObject {
            put("key", t.key); put("screen", t.screen); put("message", t.message); put("node", t.node); put("revision", t.revision); put("count", t.count); put("first", t.first); put("last", t.last)
            putJsonArray("versions") { t.versions.forEach { add(it) } }; putJsonArray("platforms") { t.platforms.forEach { add(it) } }
        } } } }
    }
    write("apps/{app}/problems/solved") { call, body -> val app = call.app(call.person(), Role.Editor); portal.troubles.solved(app.id, body.text("key")); DONE }
    read("apps/{app}/tokens") { call ->
        val app = call.app(call.person(), Role.Owner)
        buildJsonObject { putJsonArray("tokens") { accounts.tokens(app.id).forEach { (id, t) -> addJsonObject { put("id", id); put("name", t.name); put("role", t.role.name); put("by", t.by); put("at", t.at); put("used", t.used); put("expires", t.expires); put("uses", t.uses) } } } }
    }
    write("apps/{app}/tokens") { call, body ->
        val me = call.person(); val app = call.app(me, Role.Owner); val name = body.text("name").trim(); if (name.isEmpty() || name.length > 60) refuse(422, "Give the token a name, with at most 60 characters.")
        val role = Role.entries.find { it.name == body.text("role") }?.takeIf { it == Role.Viewer || it == Role.Editor || it == Role.Releaser } ?: refuse(400, "A token can look, edit or release.")
        val days = if ("days" in body) (body["days"] as? JsonPrimitive)?.intOrNull else 0
        if (days == null || days !in 0..365) refuse(400, "Choose a lifetime of up to 365 days.")
        val now = portal.clock()
        val expires = if (days == 0) 0L else now + days * 86_400_000L
        buildJsonObject { put("token", accounts.token(Access(app.id, name, role, me.email, now, expires = expires))) }
    }
    write("apps/{app}/tokens/revoke") { call, body -> val app = call.app(call.person(), Role.Owner); accounts.revoke(app.id, body.text("id")); DONE }
    read("apps/{app}/flow") { call -> portal.flow(call.app(call.person())) }
    read("apps/{app}/ai") { call -> val app = call.app(call.person()); buildJsonObject {
        put("ready", portal.vault != null); put("local", !https); portal.aiSettings(app.id)?.let { s -> put("provider", s.provider.name); put("model", s.model); put("address", s.address); put("key", s.key.isNotEmpty()); put("works", s.key.isEmpty() || portal.vault?.open(s.key, "ai/${app.id}") != null); put("by", s.by) }
    } }
    write("apps/{app}/ai", HttpMethod.Put) { call, body -> val me = call.person(); val app = call.app(me, Role.Owner); portal.saveAi(app, portal.aiFrom(app, body, me).first); DONE }
    write("apps/{app}/ai", HttpMethod.Delete) { call, _ -> portal.saveAi(call.app(call.person(), Role.Owner), null); DONE }
    write("apps/{app}/ai/models") { call, body ->
        val me = call.person(); val (s, key) = portal.aiFrom(call.app(me, Role.Owner), body, me)
        val models = try { AiWriter(s.provider, s.model, key, s.address).models() } catch (e: IllegalStateException) { refuse(422, e.message.orEmpty()) }; buildJsonObject { putJsonArray("models") { models.take(300).forEach { add(it) } } }
    }
    write("apps/{app}/animations") { call, body ->
        val app = call.app(call.person(), Role.Editor)
        if (app.closed) refuse(409, "Project closed.")
        val data = body["animation"] as? JsonObject ?: refuse(422,"Choose a Lottie JSON file.")
        val layers = data["layers"] as? JsonArray
        if (layers.isNullOrEmpty() || data.text("fr").toDoubleOrNull()?.let { it > 0 && it.isFinite() } != true ||
            data.text("w").toIntOrNull() !in 1..8192 || data.text("h").toIntOrNull() !in 1..8192)
            refuse(422, "Expected a Lottie animation with layers, frame rate and dimensions.")
        val name = Accounts.digest(data.toString()) + ".json"
        portal.store.savePicture(app.id, name, data.toString().encodeToByteArray())
        buildJsonObject { put("url", "${portal.url}/pictures/${app.id}/$name") }
    }
    read("apps/{app}/payments") { call -> val app = call.app(call.person()); WeftJson.encodeToJsonElement(PaymentSettings.serializer(), portal.payments(app) ?: PaymentSettings()).jsonObject }
    write("apps/{app}/payments/sandbox") { call, body ->
        portal.savePayments(call.app(call.person(), Role.Owner), body, sandbox = true)
        DONE
    }
    write("apps/{app}/payments", HttpMethod.Put) { call, body -> portal.savePayments(call.app(call.person(), Role.Owner), body); DONE }
    read("apps/{app}/design") { call -> val app = call.app(call.person()); buildJsonObject { portal.design(app)?.let { put("design", Json.encodeToJsonElement(Design.serializer(), it)) } } }
    write("apps/{app}/design", HttpMethod.Put) { call, body -> val me = call.person(); Json.encodeToJsonElement(Design.serializer(), portal.saveDesign(call.app(me, Role.Editor), body, me)).jsonObject }
    write("apps/{app}/design/apply") { call, body ->
        val me = call.person(); val ids = (body["screens"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty(); if (ids.isEmpty()) refuse(422, "Choose at least one screen.")
        val (changed, missed) = portal.applyDesign(call.app(me, Role.Editor), ids, me)
        buildJsonObject { putJsonArray("changed") { changed.forEach { add(it) } }; putJsonArray("missed") { missed.forEach { add(it) } } }
    }
    read("apps/{app}/sketches") { call -> portal.sketches(call.app(call.person())) }
    read("apps/{app}/tests") { call -> portal.tests(call.app(call.person())) }
    read("apps/{app}/connections") { call ->
        val app = call.app(call.person())
        val streams = portal.running(app.id).streams.get()
        buildJsonObject { put("streams", streams) }
    }
    read("apps/{app}/events") { call ->
        val app = call.app(call.person()); val (days, counts) = portal.events(app.id, (call.request.queryParameters["days"]?.toIntOrNull() ?: 14).coerceIn(1, if (advanced(app)) 90 else 7))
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
            // A script shows its token instead of a cookie. It never approves drafts, which is for people.
            call.request.headers[HttpHeaders.Authorization]?.let { header ->
                val access = accounts.access(header.removePrefix("Bearer ").trim()); val app = access?.takeIf { it.app == call.parameters["app"] }?.let { portal.app(it.app) } ?: return@weftDashboards null
                return@weftDashboards portal.dashboard(app) to DashboardUser("${access.name} (token)", access.role >= Role.Editor && !app.closed, access.role >= Role.Releaser && !app.closed, false, advanced(app))
            }
            val me = accounts.of(call.secret()); val app = portal.app(call.parameters["app"].orEmpty()); val role = me?.let { app?.members?.get(it.email) }
            // The address, not the name, since two people can have the same name.
            if (role == null) null else portal.dashboard(app!!) to DashboardUser(me.email, role >= Role.Editor && !app.closed, role >= Role.Releaser && !app.closed, (app.assignments[me.email]?.let { app.roles[it]?.approve } ?: (role != Role.Viewer)) && !app.closed, advanced(app))
        }
    }

    // ---- For coding tools, which bring a token ----
    route("/mcp") {
        post {
            call.response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
            // A page in someone's browser must not reach a portal on their computer.
            call.request.headers[HttpHeaders.Origin]?.let { if (it != Url(portal.url).let { u -> "${u.protocol.name}://${u.hostWithPortIfSpecified}" }) return@post call.respondText("This page may not use the portal.", status = HttpStatusCode.Forbidden) }
            val access = call.request.headers[HttpHeaders.Authorization]?.takeIf { it.startsWith("Bearer ") }?.let { accounts.access(it.removePrefix("Bearer ").trim()) }; val app = access?.let { portal.app(it.app) }
            if (app == null) { call.response.headers.append(HttpHeaders.WWWAuthenticate, "Bearer"); return@post call.respondText("This token is not known.", status = HttpStatusCode.Unauthorized) }
            if (call.request.headers["MCP-Protocol-Version"]?.let { it !in MCP_VERSIONS } == true) return@post call.respondText("This version of the protocol is not known.", status = HttpStatusCode.BadRequest)
            val message = try { call.body(2_000_000) } catch (e: Refused) { return@post call.respondText("""{"jsonrpc":"2.0","id":null,"error":{"code":-32700,"message":"This is not one JSON object."}}""", ContentType.Application.Json, HttpStatusCode.fromValue(e.status)) }
            val answer = portal.dashboard(app).mcp(message, DashboardUser("${access.name} (token)", access.role >= Role.Editor && !app.closed, access.role >= Role.Releaser && !app.closed, false, advanced(app)))
            if (answer == null) call.respond(HttpStatusCode.Accepted) else call.respondText(answer.toString(), ContentType.Application.Json)
        }
        get { call.response.headers.append(HttpHeaders.Allow, "POST"); call.respond(HttpStatusCode.MethodNotAllowed) }
    }

    // ---- For the apps themselves. They have no cookie; the key only says which app it is ----
    val traffic = java.util.concurrent.ConcurrentHashMap<String, Pair<Long,Int>>()
    suspend fun ApplicationCall.forApp(work: suspend (App) -> Unit) {
        response.headers.append(HttpHeaders.AccessControlAllowOrigin, "*"); response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
        val app = portal.appSoon(parameters["app"].orEmpty())
        if (app == null || request.headers["Weft-Key"] != app.key) return respondText("The app or its key is not known.", status = HttpStatusCode.Unauthorized)
        if (app.closed) return respondText("This app is closed.", status = HttpStatusCode.Gone)
        val second = portal.clock() / 1000
        val window = traffic.compute(app.id) { _, last -> second to (if (last?.first == second) last.second + 1 else 1) }!!
        if (window.second > 1000) {
            response.headers.append(HttpHeaders.RetryAfter, "1")
            return respond(HttpStatusCode.TooManyRequests)
        }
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
            val header = call.request.headers["Weft-Capabilities"]
            if (header != null && !supported(header,document)) return@forApp call.respond(HttpStatusCode.NotAcceptable)
            portal.count(app.id, Portal.OPENED, id); call.respondText(document.encode(), ContentType.Application.Json)
        } }
        get("/live/{id}") { call.forApp { app ->
            val id = call.parameters["id"].orEmpty(); val user = call.user(); val facts = portal.facts(app, call.request.headers["Weft-Facts"])
            val initial = portal.current(app, id, user, facts) ?: return@forApp call.respondText("There is no such screen.", status = HttpStatusCode.NotFound)
            val header = call.request.headers["Weft-Capabilities"]
            if (header != null && !supported(header,initial)) return@forApp call.respond(HttpStatusCode.NotAcceptable)
            val streams = portal.running(app.id).streams
            val patches = portal.changes(app, id, user, call.request.queryParameters["revision"]?.toLongOrNull() ?: 0, facts)
            call.response.headers.append("X-Accel-Buffering", "no")
            call.respondBytesWriter(ContentType.Text.EventStream) {
                // The empty lines tell both ends that the other is still there.
                streams.incrementAndGet()
                try {
                    var current = initial
                    val messages = patches.map { patch ->
                        if (header != null) {
                            val next = if (patch.base == current.revision || patch.base == null) patch.applyTo(current)
                                else portal.current(app,id,user,facts)?.takeIf { it.revision == patch.revision } ?: return@map null
                            if (!supported(header,next)) return@map null
                            current = next
                        }
                        "data: ${patch.encode()}\n\n"
                    }
                    merge(messages, flow { while (true) { emit(":\n\n"); delay(20.seconds) } })
                        .takeWhile { it != null }.collect { writeStringUtf8(it!!); flush() }
                } finally { streams.decrementAndGet() }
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
        get("/payments") { call.forApp { app -> call.respondText(WeftJson.encodeToString(PaymentSettings.serializer(), portal.payments(app) ?: PaymentSettings()), ContentType.Application.Json) } }
        post("/problems") { call.forApp { app ->
            val report = try { ProblemReport.decode(call.body(20_000).toString()) } catch (_: WeftException) { return@forApp call.respondText("This is not a problem report.", status = HttpStatusCode.BadRequest) } catch (e: Refused) { return@forApp call.respondText(e.message.orEmpty(), status = HttpStatusCode.fromValue(e.status)) }
            portal.count(app.id, Portal.PROBLEM, report.screen); portal.troubles.add(app.id, report, portal.facts(app, call.request.headers["Weft-Facts"])); call.user()?.let { portal.running(app.id).rollouts.problem(report, it) }
            call.respond(HttpStatusCode.NoContent)
        } }
    }
    get("/people/{name}") {
        // Only people who are signed in see each other. The name in the address cannot be guessed from an email address alone.
        if (accounts.of(call.secret()) == null) return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        val bytes = portal.store.picture(PEOPLE, call.parameters["name"].orEmpty().take(100)); val type = bytes?.let(::imageType) ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append(HttpHeaders.CacheControl, "private, max-age=86400", safeOnly = false); call.respondBytes(bytes, type)
    }
    get("/pictures/{app}/{name}") {
        val type = when (call.parameters["name"].orEmpty().substringAfterLast('.')) { "png" -> ContentType.Image.PNG; "jpg", "jpeg" -> ContentType.Image.JPEG; "gif" -> ContentType.Image.GIF; "webp" -> ContentType("image", "webp"); "avif" -> ContentType("image", "avif"); "json" -> ContentType.Application.Json; else -> null }
        val bytes = type?.let { portal.store.picture(call.parameters["app"].orEmpty(), call.parameters["name"].orEmpty()) } ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append(HttpHeaders.AccessControlAllowOrigin, "*"); call.response.headers.append(HttpHeaders.CacheControl, "public, max-age=31536000, immutable", safeOnly = false)
        call.respondBytes(bytes, type)
    }

    weftPreviews(portal)

    // The read-only marketplace player contains only bundled resources.
    staticResources("/kit-preview", "weft-dashboard/builder") {
        modify { _, call ->
            call.response.headers.append("X-Content-Type-Options", "nosniff")
            call.response.headers.append("Content-Security-Policy", "frame-ancestors 'self'")
        }
    }

    // ---- The page ----
    get("/docs/{name}") {
        val bytes = call.parameters["name"]?.takeIf(DOC::matches)?.let { Portal::class.java.getResourceAsStream("/weft-portal/docs/$it.md") }?.use { it.readBytes() } ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append(HttpHeaders.CacheControl, "no-cache", safeOnly = false)
        call.respondBytes(bytes, ContentType.Text.Plain.withCharset(Charsets.UTF_8))
    }
    get("/pictures/{name}") {
        val name = call.parameters["name"].orEmpty()
        val bytes = name.takeIf { PICTURE.matches(it) || KIT_PICTURE.matches(it) }?.let { Portal::class.java.getResourceAsStream("/weft-portal/pictures/$it") }?.use { it.readBytes() } ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append(HttpHeaders.CacheControl, "public, max-age=86400", safeOnly = false)
        call.respondBytes(bytes, when (name.substringAfterLast('.')) { "gif" -> ContentType.Image.GIF; "png" -> ContentType.Image.PNG; "json" -> ContentType.Application.Json; else -> ContentType("image", "webp") })
    }
    for (name in listOf("", "request-worker.js", "portal.js", "pictures.js", "site.js", "docs.js", "charts.js", "templates.js", "kits.js", "welcome.js", "portal.css", "site.css", "welcome.css", "console.css", "design.js", "shared.js", "design.css", "projects.js", "projects.css", "logo.svg")) get("/$name") {
        val file = name.ifEmpty { "index.html" }; val bytes = checkNotNull(Portal::class.java.getResourceAsStream("/weft-portal/$file")).use { it.readBytes() }
        call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append("Referrer-Policy", "no-referrer"); call.response.headers.append(HttpHeaders.CacheControl, "no-cache", safeOnly = false)
        call.response.headers.append("Content-Security-Policy", if (file == "request-worker.js") "default-src 'none'; connect-src https:" else "default-src 'none'; script-src 'self'; worker-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; frame-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
        call.respondBytes(bytes, when (file.substringAfterLast('.')) { "html" -> ContentType.Text.Html; "js" -> ContentType.Text.JavaScript; "css" -> ContentType.Text.CSS; else -> ContentType.Image.SVG }.let { if (it == ContentType.Image.SVG) it else it.withCharset(Charsets.UTF_8) })
    }
}

private val DOC = Regex("[a-z-]{1,40}")
private val KIT_PICTURE = Regex("k-[a-z]{1,24}\\.png")
private val PICTURE = Regex("[A-Za-z][A-Za-z-]{0,40}\\.(webp|gif)|index\\.json")
private val DONE = JsonObject(emptyMap())
/** No app can have this name, since theirs are lower case. */
private const val PEOPLE = "People"
private fun face(a: Account) = Accounts.digest("photo:${a.email}:${a.at}").take(40)
private fun supported(header: String, document: Document): Boolean =
    try { Capabilities.decode(header).missing(document).isEmpty() } catch (_: WeftException) { false }

private fun photo(a: Account) = "people/${face(a)}?v=${a.photo}"
/** By its first bytes, whatever the sender calls it. An SVG could carry a script. */
private fun imageType(b: ByteArray): ContentType? {
    fun has(at: Int, s: String): Boolean = b.size >= at + s.length && s.indices.all { b[at + it] == s[it].code.toByte() }
    return when { has(0, "\u00ff\u00d8\u00ff") -> ContentType.Image.JPEG; has(1, "PNG\r\n") -> ContentType.Image.PNG; has(0, "RIFF") && has(8, "WEBP") -> ContentType("image", "webp"); else -> null }
}
private val PLATFORMS = listOf("android", "ios", "desktop", "web")
/** Null if the request says nothing about them. */
private fun JsonObject.platforms(): List<String>? = (this["platforms"] as? JsonArray)?.let { a -> val named = a.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }; if (named.any { it !in PLATFORMS }) refuse(422, "Choose from Android, iOS, Desktop and Web."); PLATFORMS.filter { it in named } }
private fun JsonObject.environment(): String = text("environment").also {
    if (it !in setOf("", "Development", "Staging", "Production")) refuse(422, "Unknown environment.")
}
internal fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
private suspend fun ApplicationCall.body(most: Long): JsonObject {
    val bytes = receiveChannel().readRemaining(most + 1).readByteArray(); if (bytes.size > most) refuse(413, "This is too large.")
    return try { if (bytes.isEmpty()) DONE else Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject ?: refuse(400, "This request is not valid.") } catch (_: kotlinx.serialization.SerializationException) { refuse(400, "This request is not valid JSON.") }
}
private suspend fun ApplicationCall.answer(work: suspend () -> JsonObject) {
    response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
    val (status, body) = try { 200 to work() } catch (e: Refused) { e.status to buildJsonObject { put("error", e.message) } }
    respondText(body.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(status))
}
