package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*

val StoreMap = Catalog.component("storeMap", "A map with one pin.", "lat:number! lng:number! zoom:number style:enum(Streets,Satellite)", "click")
val Panel = Catalog.component("panel", "Your own frame around other parts.", "title:text! accent:color", slots = "header", container = true)

/** `./gradlew :weft-dashboard:demo` opens the dashboard with made-up screens and users. It forgets everything when it stops. */
fun main(): Unit = runBlocking {
    val store = MemoryScreenStore(); val rollouts = SavedRollouts(store)
    rollouts.publish(welcome("Good morning", "Your usual is ready in 5 minutes."), by = "ann")
    rollouts.start(welcome("Good morning", "Order now and skip the line."), 25, by = "ann")
    rollouts.publish(document("help") { content { column(spacing = 12) { modifier("padding" to 16); text("How can we help?", "headlineSmall"); listOf("My order is late", "Something is missing", "Another question").forEach { node("listItem", "title" to it) } } } }, by = "ben")
    rollouts.publish(offer("Tea of the week", "See it"), by = "ann"); rollouts.start(offer("Try our new tea for half the price", "Try it now"), 50, by = "ann", goal = "ordered")
    rollouts.follow(this)
    val pictures = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    launch(Dispatchers.Default) {
        // People open the app, and now and then something goes wrong for one of them.
        var n = 0
        while (true) { val who = "user${n++}"; val seen = rollouts.current("home", who, facts(n))!!; rollouts.current("offer", who, facts(n)); if (n % 100 < if (rollouts.included("offer", who, facts(n))) 24 else 11) rollouts.reached("ordered", who); if (n % 400 == 0) rollouts.problem(ProblemReport("home", seen.revision, "Unknown icon"), who); delay(150) }
    }
    embeddedServer(Netty, port = PORT, host = "127.0.0.1") { 
        routing {
            get("/") { call.respondRedirect("/weft/") }
            // Not a real translation service. It only shows how suggestions look.
            route("/weft") { weftDashboard(rollouts, store, translate = { texts, _, to -> texts.map { "[$to] $it" } }, goals = listOf("ordered", "signed_up"), facts = FACTS, saveImage = { name, bytes -> pictures[name] = bytes; "https://example.com/$name" }, loadImage = { pictures[it.removePrefix("https://example.com/")] }, linter = Linter(Catalog.Default + StoreMap + Panel)) { DashboardUser(it.request.queryParameters["as"] ?: "you", canEdit = true, canRelease = true) } }
            route("/look") { weftDashboard(rollouts, store) { DashboardUser("guest") } }
            // The same screens with stricter rules: nothing goes out before a second person has approved it.
            for (person in listOf(DashboardUser("ann", canEdit = true, canRelease = true), DashboardUser("rita", canEdit = true, canRelease = true)))
                route("/strict/${person.name}") { weftDashboard(rollouts, store, facts = FACTS, needsApproval = true) { person } }
        }
    }.start()
    println("Open http://localhost:$PORT/weft/ to try everything, or http://localhost:$PORT/look/ as someone who may only look. /strict/ann/ and /strict/rita/ need each other's approval.")
}

private val PORT = System.getenv("PORT")?.toIntOrNull() ?: 8790
private fun facts(n: Int) = mapOf("country" to listOf("PK", "IN", "DE", "US")[n % 4], "platform" to listOf("android", "ios", "web")[n % 3], "app_version" to "2.${n % 12}", "plan" to if (n % 5 == 0) "plus" else "free")
private val FACTS = mapOf("country" to listOf("PK", "IN", "DE", "US"), "platform" to listOf("android", "ios", "web"), "app_version" to emptyList(), "plan" to listOf("free", "plus"))

private fun welcome(title: String, line: String) = document("home") {
    theme = ThemeSpec(light = mapOf("primary" to "#7A3FA0"))
    content { column(spacing = 16) { modifier("padding" to 16, "fillWidth" to true); text(title, "headlineMedium"); text(line); button("Order") { onClick { toast("On its way") } } } }
}

private fun offer(title: String, button: String) = document("offer") { content { column(spacing = 16) { modifier("padding" to 16, "fillWidth" to true); text(title, "headlineMedium"); button(button) { onClick { track("tapped") } } } } }
