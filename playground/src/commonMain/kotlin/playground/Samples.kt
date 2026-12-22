package playground

import dev.weft.core.*
import dev.weft.server.document
import kotlinx.serialization.json.*

private val pretty = Json(WeftJson) { prettyPrint = true; @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class) run { prettyPrintIndent = "  " } }

private val starter = document("hello") {
    state("name", ""); state("likes", 128)
    content {
        column(spacing = 16, scroll = true) {
            modifier("padding" to 24, "fillWidth" to true)
            text("Hello{{name ? ', ' + name : ''}}", "headlineMedium")
            text("This whole screen is JSON. Change something in the editor and watch.")
            textField("name", "Your name")
            row(spacing = 12) {
                button("Like", icon = "heart") { onClick { increment("likes") } }
                text("{{likes |> compact}} likes")
            }
            card(spacing = 8) {
                visibleIf = "likes > 130"
                text("Popular!", "titleMedium"); text("This card appears after three likes, with no code in the app.")
            }
        }
    }
}

private val server = document("server") {
    source("tasks", "/tasks")
    content {
        column(spacing = 12, scroll = true) {
            modifier("padding" to 24, "fillWidth" to true)
            text("Tasks", "headlineMedium")
            text("The playground never uses the network. It answers with \"replies\" from \"meta\".", "bodyMedium")
            node("progress") { visibleIf = "source.tasks.loading" }
            card("outlined") {
                repeat("tasks", "task", "task.id")
                row(arrange = "spaceBetween") {
                    modifier("fillWidth" to true); text("{{task.title}}")
                    button("Done", "text") { onClick { request("/done", "POST", mapOf("id" to "{{task.id}}"), then = { removeWhere("tasks", "it.id == task.id"); toast("Well done") }) } }
                }
            }
            text("All done") { visibleIf = "source.tasks.loaded && tasks.size == 0" }
        }
    }
}.copy(meta = mapOf("replies" to mapOf(
    "GET /tasks" to listOf(mapOf("id" to 1, "title" to "Water the plants"), mapOf("id" to 2, "title" to "Call the bank")),
    "POST /done" to mapOf("ok" to true),
)).toJson() as JsonObject)

/** What the sample menu offers, as formatted JSON. */
val samples: Map<String, String> by lazy {
    val screens = sample.screens().associateBy { it.id }
    linkedMapOf("Start here" to starter, "Data from a server" to server, "Shop" to screens.getValue("shop"), "Sign-up form" to screens.getValue("signup"), "Dashboard" to screens.getValue("dashboard"), "Component gallery" to screens.getValue("gallery"))
        .mapValues { it.value.encode(pretty) }
}
