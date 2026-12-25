package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.server.engine.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.sse.*
import io.ktor.sse.*
import kotlin.time.Duration.Companion.seconds
import sample.server.Signer
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

val StoreMap = Catalog.component("storeMap", "A map with one pin.", "lat:number! lng:number! zoom:number style:enum(Streets,Satellite)", "click")
val Panel = Catalog.component("panel", "Your own frame around other parts.", "title:text! accent:color", slots = "header", container = true)

/** `./gradlew :weft-dashboard:demo` opens the dashboard with made-up screens and users. It forgets everything when it stops. */
fun main(): Unit = runBlocking {
    val environments = mapOf("Development" to "/weft/", "Staging" to "/staging/", "Production" to "/production/")
    val simulateTraffic = System.getenv("WEFT_DEMO_TRAFFIC") != "off"
    val integrations = System.getenv().takeIf { it["WEFT_DEMO_INTEGRATIONS"] == "on" }.orEmpty()
    val development = DashboardWorkspace("Development", environments,
        slackWebhook = integrations["WEFT_SLACK_WEBHOOK"], resendKey = integrations["WEFT_RESEND_KEY"],
        emailFrom = integrations["WEFT_EMAIL_FROM"], emailTo = integrations["WEFT_EMAIL_TO"],
        generate = integrations["WEFT_AI_KEY"]?.let {
            screenGenerator(integrations.getValue("WEFT_AI_ENDPOINT"), integrations.getValue("WEFT_AI_MODEL"), it)
        }).apply { demo = true; simulated = simulateTraffic }
    val port = (System.getenv("WEFT_DEMO_PORT") ?: System.getenv("PORT"))?.toIntOrNull() ?: 8790
    val store = MemoryScreenStore(); val rollouts = SavedRollouts(store)
    val others = environments.filterKeys { it != "Development" }.map { (name, path) ->
        val isolated = MemoryScreenStore()
        val releases = SavedRollouts(isolated)
        releases.publish(welcome(name, "This is an isolated demo environment."), by = "demo")
        releases.follow(this)
        Triple(path, DashboardWorkspace(name, environments), isolated to releases)
    }
    rollouts.publish(welcome("Good morning", "Your usual is ready in 5 minutes."), by = "ann")
    rollouts.start(welcome("Good morning", "Order now and skip the line."), 25, by = "ann")
    rollouts.publish(document("help") { content { column(spacing = 12) { modifier("padding" to 16); text("How can we help?", "headlineSmall"); listOf("My order is late", "Something is missing", "Another question").forEach { node("listItem", "title" to it) } } } }, by = "ben")
    rollouts.publish(offer("Tea of the week", "See it"), by = "ann"); rollouts.start(offer("Try our new tea for half the price", "Try it now"), 50, by = "ann", goal = "ordered")
    rollouts.publish(document("account") { content { text("Your profile") } }, by = "ann")
    rollouts.publish(document("account") { content { text("Your profile and settings") } }, by = "ben")
    rollouts.publish(document("rewards") { content { text("Your rewards") } }, by = "ann")
    rollouts.schedule(document("rewards") { content { text("Double points today") } },
        System.currentTimeMillis() + 86400000, System.currentTimeMillis() + 172800000, "ben")
    development.record("offer", "ann", "Commented on", "Review checkout conversion before expanding this test.")
    development.delivery.publish(Json.parseToJsonElement("""{"version":0,"entries":[
        {"key":"rewards.enabled","kind":"flag","value":"true","platform":"All","percent":80},
        {"key":"welcome","kind":"message","value":"Double points start tomorrow.","platform":"All","percent":100},
        {"key":"update.Android","kind":"update","value":"Update for the latest checkout improvements.","platform":"Android","minimum":108,"latest":112,"url":"https://play.google.com/store","percent":100}
    ]}""").jsonObject, "demo")
    rollouts.follow(this)
    val random = kotlin.random.Random(90)
    fun simulate(n: Int, time: Long) {
        val session = n / 4
        val device = session % 5
        val event = when {
            n % 197 == 0 -> "crash"
            n % 73 == 0 -> "error"
            n % 113 == 0 -> "bug"
            n % 4 == 0 && session % 3 == 0 -> "install"
            n % 4 == 3 && session % 6 == 0 -> "purchase"
            else -> listOf("open", "screen_view", "tap", "checkout")[n % 4]
        }
        val screen = listOf("home", "offer", "help", "account", "rewards")[random.nextInt(5)]
        development.insights.add("sample-$session", buildJsonObject {
            put("event", event); put("screen", screen); put("durationMs", random.nextLong(40, 560))
            put("device", listOf("Pixel 9", "iPhone 16", "Galaxy S24", "iPhone 15", "Pixel 8")[device])
            put("platform", if (device % 2 == 0) "Android" else "iOS")
            put("os", listOf("Android 16", "iOS 18", "Android 15", "iOS 17", "Android 15")[device])
            put("build", 109 + session % 4); put("network", if (session % 3 == 0) "5G" else "Wi-Fi")
            put("country", listOf("US", "DE", "GB", "CA", "PK", "JP", "FR")[session % 7])
            put("source", listOf("Organic", "Search", "Social", "Referral")[session % 4])
            put("campaign", listOf("Spring", "Launch", "Direct")[session % 3])
            put("revision", rollouts.screens.first { it.id == screen }.published.revision)
            if (event == "purchase") put("revenueCents", random.nextLong(400, 4600))
            if (event in listOf("crash","error","bug")) put("code", when (event) {
                "crash" -> "RenderException"; "error" -> "ImageTimeout"; else -> "ClippedTitle"
            })
        }, time)
    }
    if (simulateTraffic) {
        val now = System.currentTimeMillis()
        var number = 0
        for (minute in 60 downTo 1) {
            val count = random.nextInt(30, 105)
            repeat(count) { simulate(number++, now - minute * 60000 + it * 60000 / count) }
        }
        launch(Dispatchers.Default) { while (true) { simulate(number++, System.currentTimeMillis()); delay(720) } }
    }
    val pictures = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    if (simulateTraffic) launch(Dispatchers.Default) {
        // People open the app, and now and then something goes wrong for one of them.
        var n = 0
        while (true) { val who = "user${n++}"; val seen = rollouts.current("home", who, facts(n))!!; rollouts.current("offer", who, facts(n)); if (n % 100 < if (rollouts.included("offer", who, facts(n))) 24 else 11) rollouts.reached("ordered", who); if (n % 400 == 0) rollouts.problem(ProblemReport("home", seen.revision, "Unknown icon"), who); delay(150) }
    }
    val signer = Signer.demo()
    fun ApplicationCall.audience() = request.headers["Weft-Demo-Audience"]?.takeIf {
        it.length in 1..64 && SAFE.matches(it)
    }
    embeddedServer(Netty, port = port, host = "127.0.0.1") {
        install(SSE)
        routing {
            route("/app") {
                weftAppServices(development) {
                    if (it.request.headers["Weft-Demo"] == "local") it.audience() ?: "demo-subject" else null
                }
                get("/ui/{id}") {
                    val doc = rollouts.current(call.parameters["id"].orEmpty(), call.audience())
                        ?: return@get call.respond(HttpStatusCode.NotFound)
                    val client = call.request.headers["Weft-Capabilities"]?.let { runCatching { Capabilities.decode(it) }.getOrNull() }
                    if (!client?.missing(doc).isNullOrEmpty()) return@get call.respond(HttpStatusCode.UpgradeRequired)
                    call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                    val payload = doc.copy(expiresAt = System.currentTimeMillis() + 86_400_000L).encode()
                    call.respondText(signer.sign(payload), ContentType.Application.Json)
                }
                sse("/live/{id}") {
                    heartbeat { period = 15.seconds; event = ServerSentEvent(comments = "connected") }
                    val id = call.parameters["id"].orEmpty()
                    val revision = call.request.queryParameters["revision"]?.toLongOrNull() ?: 0
                    rollouts.changes(id,call.audience(),revision).collect { send(data = signer.sign(it.encode())) }
                }
                post("/goal/{name}") {
                    val audience = call.audience() ?: return@post call.respond(HttpStatusCode.Unauthorized)
                    val goal = call.parameters["name"].orEmpty()
                    if (goal !in setOf("ordered","signed_up")) return@post call.respond(HttpStatusCode.BadRequest)
                    rollouts.reached(goal,audience)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
            get("/") { call.respondRedirect("/weft/") }
            for ((path, workspace, services) in others) {
                route(path.trimEnd('/')) {
                    weftDashboard(workspace, services.second, services.first) { DashboardUser("you", true, true) }
                }
            }
            // Not a real translation service. It only shows how suggestions look.
            route("/weft") { weftDashboard(development, rollouts, store, translate = { texts, _, to -> texts.map { "[$to] $it" } }, facts = FACTS, goals = listOf("ordered", "signed_up"), saveImage = { name, bytes -> pictures[name] = bytes; "https://example.com/$name" }, loadImage = { pictures[it.removePrefix("https://example.com/")] }, linter = Linter(Catalog.Default + StoreMap + Panel)) { DashboardUser(it.request.queryParameters["as"] ?: "you", canEdit = true, canRelease = true) } }
            route("/look") { weftDashboard(development, rollouts, store) { DashboardUser("guest") } }
            // The same screens with stricter rules: nothing goes out before a second person has approved it.
            for (person in listOf(DashboardUser("ann", canEdit = true, canRelease = true), DashboardUser("rita", canEdit = true, canRelease = true)))
                route("/strict/${person.name}") { weftDashboard(rollouts, store, facts = FACTS, needsApproval = true) { person } }
        }
    }.start()
    println("Open http://localhost:$port/weft/ to try everything, or http://localhost:$port/look/ as someone who may only look. /strict/ann/ and /strict/rita/ need each other's approval.")
}

private fun facts(n: Int) = mapOf("country" to listOf("PK", "IN", "DE", "US")[n % 4], "platform" to listOf("android", "ios", "web")[n % 3], "app_version" to "2.${n % 12}", "plan" to if (n % 5 == 0) "plus" else "free")
private val FACTS = mapOf("country" to listOf("PK", "IN", "DE", "US"), "platform" to listOf("android", "ios", "web"), "app_version" to emptyList(), "plan" to listOf("free", "plus"))

private fun welcome(title: String, line: String) = document("home") {
    theme = ThemeSpec(light = mapOf("primary" to "#7A3FA0"))
    content { column(spacing = 16) { modifier("padding" to 16, "fillWidth" to true); text(title, "headlineMedium"); text(line); button("Order") { onClick { navigate("offer") } } } }
}

private fun offer(title: String, button: String) = document("offer") { content { column(spacing = 16) { modifier("padding" to 16, "fillWidth" to true); text(title, "headlineMedium"); button(button) { onClick { track("ordered"); toast("Order received") } } } } }
