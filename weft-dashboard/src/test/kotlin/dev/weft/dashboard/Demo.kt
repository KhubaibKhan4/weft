package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*

/** `./gradlew :weft-dashboard:demo` opens the dashboard with made-up screens and users. It forgets everything when it stops. */
fun main(): Unit = runBlocking {
    val store = MemoryScreenStore(); val rollouts = SavedRollouts(store)
    rollouts.publish(welcome("Good morning", "Your usual is ready in 5 minutes."), by = "ann")
    rollouts.start(welcome("Good morning", "Order now and skip the line."), 25, by = "ann")
    rollouts.publish(document("help") { content { column(spacing = 12) { modifier("padding" to 16); text("How can we help?", "headlineSmall"); listOf("My order is late", "Something is missing", "Another question").forEach { node("listItem", "title" to it) } } } }, by = "ben")
    val pictures = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    launch(Dispatchers.Default) {
        // People open the app, and now and then something goes wrong for one of them.
        var n = 0
        while (true) { val who = "user${n++}"; val seen = rollouts.current("home", who)!!; if (n % 400 == 0) rollouts.problem(ProblemReport("home", seen.revision, "Unknown icon"), who); delay(150) }
    }
    embeddedServer(Netty, port = 8790, host = "127.0.0.1") { 
        routing {
            get("/") { call.respondRedirect("/weft/") }
            route("/weft") { weftDashboard(rollouts, store, saveImage = { name, bytes -> pictures[name] = bytes; "https://example.com/$name" }) { DashboardUser(it.request.queryParameters["as"] ?: "you", canEdit = true, canRelease = true) } }
            route("/look") { weftDashboard(rollouts, store) { DashboardUser("guest") } }
        }
    }.start()
    println("Open http://localhost:8790/weft/ to try everything, or http://localhost:8790/look/ as someone who may only look.")
}

private fun welcome(title: String, line: String) = document("home") {
    theme = ThemeSpec(light = mapOf("primary" to "#7A3FA0"))
    content { column(spacing = 16) { modifier("padding" to 16, "fillWidth" to true); text(title, "headlineMedium"); text(line); button("Order") { onClick { toast("On its way") } } } }
}
