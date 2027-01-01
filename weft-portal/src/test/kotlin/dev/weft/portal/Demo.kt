package dev.weft.portal

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.time.*
import java.util.Base64

/**
 * `./gradlew :weft-portal:demo` opens a portal with made-up apps, people and visitors. Sign in as ann@example.com or ed@example.com, with
 * the password "tea and biscuits". It forgets everything when it stops.
 */
fun main(): Unit = runBlocking(Dispatchers.Default) {
    val store = MemoryPortalStore(); val portal = Portal(store, "http://localhost:$PORT", this, openSignUp = true, google = google(), secret = "only-for-the-demo-only-for-the-demo", mail = mail(), previews = phones())
    val ann = portal.accounts.create("ann@example.com", "Ann Ames", "tea and biscuits", first = true); val ed = portal.accounts.create("ed@example.com", "Ed Eaton", "tea and biscuits")
    for (p in listOf(ann, ed)) portal.accounts.change(p.email) { it.copy(confirmed = true) }
    portal.exampleOwners = setOf(ann.email)
    val tea = portal.create("Tea shop", ann, listOf("android", "ios", "web")); more(portal, ann, ed)
    portal.edit(tea.id) { it.copy(members = it.members + (ed.email to Role.Editor), goals = listOf("ordered"), facts = it.facts + ("country" to listOf("PK", "IN", "GB"))) }
    val r = portal.running(tea.id)
    fun screen(id: String, title: String, vararg to: Pair<String, String>) = document(id) { content { column(spacing = 12) { modifier("padding" to 16); text(title, "headlineSmall"); to.forEach { (label, route) -> button(label) { on("click") { navigate(route) } } } } } }
    val home = r.rollouts.publish(screen("home", "Good morning", "See all teas" to "teas", "Your basket" to "basket", "Help" to "help"), by = ann.email)
    r.rollouts.publish(screen("teas", "All teas", "Sencha" to "tea", "Earl Grey" to "tea"), by = ann.email)
    val sencha = r.rollouts.publish(screen("tea", "Sencha", "Add to basket" to "basket", "Back to all teas" to "teas"), by = ann.email)
    r.rollouts.publish(screen("basket", "Your basket", "Pay" to "pay"), by = ann.email); r.rollouts.publish(screen("help", "How can we help?", "Write to us" to "contact"), by = ann.email)
    r.screens.saveDraft(ScreenDraft("pay", screen("pay", "Pay", "Done" to "home").encode(), ed.email, System.currentTimeMillis(), 1)); r.screens.saveDraft(ScreenDraft("autumn-sale", screen("autumn-sale", "Autumn sale").encode(), ed.email, System.currentTimeMillis(), 1))
    r.rollouts.start(screen("home", "Good morning", "Order your usual tea" to "basket", "See all teas" to "teas", "Help" to "help"), 50, by = ann.email, goal = "ordered")
    val today = LocalDate.now(ZoneOffset.UTC); val luck = java.util.Random(4)
    store.addCounts(tea.id, (0L..40L).flatMap { d -> val day = today.minusDays(d).toString(); val n = 90 + luck.nextInt(60) - d.toInt()
        listOf(EventCount(day, "screen_opened", "home", n.toLong()), EventCount(day, "screen_opened", "teas", n / 2L), EventCount(day, "screen_opened", "tea", n / 3L), EventCount(day, "screen_opened", "basket", n / 4L), EventCount(day, "ordered", "basket", n / 8L), EventCount(day, "searched", "teas", n / 5L), EventCount(day, "problem", "tea", luck.nextInt(3).toLong())) })
    launch { var n = 0; while (true) { val who = "user${n++}"; r.rollouts.current("home", who); portal.count(tea.id, Portal.OPENED, "home"); if (n % 100 < if (r.rollouts.included("home", who)) 26 else 12) { r.rollouts.reached("ordered", who); portal.count(tea.id, "ordered", "basket") }; delay(60) } }
    fun trouble(times: Int, version: String, platform: String, report: ProblemReport) = repeat(times) { portal.troubles.add(tea.id, report, mapOf("app_version" to version, "platform" to platform)) }
    trouble(9, "2.3", "android", ProblemReport("home", 1, "Unknown component \"map\". It was left out.", "root/2")); trouble(4, "2.4", "ios", ProblemReport("home", home.revision, "Unknown component \"map\". It was left out.", "root/2"))
    trouble(3, "2.4", "ios", ProblemReport("basket", 0, "The screen could not be loaded: it needs a newer version of the app.")); trouble(1, "2.4", "web", ProblemReport("tea", sencha.revision, "The picture could not be loaded.", "root/0"))
    // Phones only reach the pages that need a secret link. The portal itself, with its known password, stays on this computer.
    phones()?.let { embeddedServer(Netty, port = PORT + 1, host = "0.0.0.0") { routing { weftPreviews(portal) } }.start(wait = false); println("Phones in this network can open previews at $it") }
    embeddedServer(Netty, port = PORT, host = "127.0.0.1") { routing { standIn(); standInAi(); weftPortal(portal) } }.start(wait = true)
}

/** With `PHONES=yes` in the environment, phones in the same network can show drafts. */
private fun phones(): String? = if (System.getenv("PHONES") != "yes") null else networkAddress()?.let { "http://$it:${PORT + 1}" }

/** Google, if there are keys for it in the environment. Otherwise a page of this demo that only pretends, so the button can be tried. */
private fun google(): GoogleSignIn {
    val id = System.getenv("GOOGLE_CLIENT_ID"); val secret = System.getenv("GOOGLE_CLIENT_SECRET")
    return if (!id.isNullOrBlank() && !secret.isNullOrBlank()) GoogleSignIn(id, secret) else GoogleSignIn("demo", "demo", "http://localhost:$PORT/stand-in") { it.getValue("code").let { code -> """{"id_token":"x.$code.x"}""" } }
}
/** Your mail server, if there is one in the environment. Otherwise a mailbox of this demo at /stand-in/mail, and nothing is sent. */
private fun mail(): PortalMail {
    fun setting(name: String) = System.getenv(name)?.ifBlank { null }
    return setting("SMTP_HOST")?.let { SmtpMail(it, setting("SMTP_PORT")?.toInt() ?: 587, setting("SMTP_USER"), setting("SMTP_PASSWORD"), setting("MAIL_FROM") ?: error("MAIL_FROM is missing")) }
        ?: PortalMail { to, subject, _, html -> println("An email for $to: http://localhost:$PORT/stand-in/mail"); mailbox.add(0, Triple(to, subject, html)) }
}
private val mailbox = java.util.concurrent.CopyOnWriteArrayList<Triple<String, String, String>>()
private fun Route.standIn() {
    fun ApplicationCall.given(name: String) = request.queryParameters[name].orEmpty()
    fun safe(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
    get("/stand-in") {
        val kept = listOf("state", "nonce").joinToString("") { """<input type="hidden" name="$it" value="${safe(call.given(it))}">""" }
        call.respondText("""<!doctype html><html lang="en"><meta name="viewport" content="width=device-width"><title>Not Google</title><link rel="icon" href="/logo.svg"><body style="font:16px system-ui;max-width:400px;margin:12vh auto;padding:20px">
            <h1 style="font-size:24px">This is not Google</h1><p>The demo has no keys for Google, so this page takes its place. Nothing leaves your computer.</p>
            <form action="/stand-in/go">$kept<p><label>Name<br><input name="name" value="Gul Green" required></label></p><p><label>Email<br><input name="email" type="email" value="gul@example.com" required></label></p><button>Continue</button></form>""", ContentType.Text.Html)
    }
    get("/stand-in/mail") {
        val all = mailbox.joinToString("") { (to, subject, html) -> """<h2 style="font-size:17px;margin:32px 0 2px">${safe(subject)}</h2><p style="margin:0 0 10px">To ${safe(to)}</p><iframe title="${safe(subject)}" sandbox="allow-top-navigation-by-user-activation" srcdoc="${safe(html.replace("<head>", "<head><base target=\"_top\">"))}" style="width:100%;height:430px;border:1px solid #ccc;border-radius:12px"></iframe>""" }
        call.respondText("""<!doctype html><html lang="en"><meta name="viewport" content="width=device-width"><title>The demo's mailbox</title><link rel="icon" href="/logo.svg"><body style="font:16px system-ui;max-width:600px;margin:6vh auto;padding:20px"><h1 style="font-size:24px">The demo's mailbox</h1><p>The demo has no mail server, so its emails end up here. Nothing leaves your computer.</p>${all.ifEmpty { "<p>There is nothing yet.</p>" }}""", ContentType.Text.Html)
    }
    get("/stand-in/go") {
        val said = buildJsonObject { put("iss", "https://accounts.google.com"); put("aud", "demo"); put("sub", "demo-" + call.given("email")); put("nonce", call.given("nonce")); put("exp", System.currentTimeMillis() / 1000 + 600); put("email", call.given("email")); put("email_verified", true); put("name", call.given("name")) }
        val code = Base64.getUrlEncoder().withoutPadding().encodeToString(said.toString().toByteArray())
        call.respondRedirect("/auth/google/callback?state=" + call.given("state") + "&code=" + code)
    }
}

private val PORT = System.getenv("PORT")?.toIntOrNull() ?: 8792

/** Three more projects, so the list has something to show: one that is used, one that waits for its first release, and an empty one. */
private suspend fun more(portal: Portal, ann: Account, ed: Account) {
    val today = LocalDate.now(ZoneOffset.UTC); val luck = java.util.Random(7); val trails = portal.create("Trail maps", ann, listOf("android", "ios"))
    portal.edit(trails.id) { it.copy(members = it.members + (ed.email to Role.Releaser)) }
    portal.running(trails.id).rollouts.publish(document("home") {
        theme = ThemeSpec(light = mapOf("primary" to "#8A4A08"), dark = mapOf("primary" to "#FFB870"))
        content { column(spacing = 12) { modifier("padding" to 16); text("Where to today?", "headlineSmall"); node("search", "bind" to "q", "placeholder" to "Find a trail"); node("chips", "bind" to "kind", "options" to listOf("Easy", "Lakes", "Steep"))
            card { image("https://example.com/lake.jpg", "A lake"); text("Lake round", "titleMedium"); text("7 km, mostly flat") }; button("Start walking") { onClick { toast("Off you go") } } } }
    }, by = ann.email)
    portal.store.addCounts(trails.id, (0L..20L).map { d -> EventCount(today.minusDays(d).toString(), Portal.OPENED, "home", 240L + luck.nextInt(90) - d * 9) })
    val books = portal.create("Book club", ann, listOf("ios", "desktop"))
    val draft = document("home") {
        theme = ThemeSpec(light = mapOf("primary" to "#5B3AA6"), dark = mapOf("primary" to "#D9C8FF")); state("tab", "read")
        content { column(spacing = 10) { modifier("padding" to 16); text("This month", "headlineSmall"); card { text("The Sea at Night", "titleMedium"); text("Chapter 4 of 12") }
            node("listItem", "title" to "Ann finished chapter 6"); node("listItem", "title" to "Ed has a question"); button("Write to the club") { onClick { toast("Sent") } } } }
    }
    portal.running(books.id).screens.saveDraft(ScreenDraft("home", draft.encode(), ann.email, System.currentTimeMillis() - 7_200_000, 1)); portal.create("Garden diary", ann, listOf("android"))
}
