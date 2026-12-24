package playground

import dev.weft.core.*
import dev.weft.server.document
import kotlinx.serialization.json.*

private val prettyDocument = Json(WeftJson) { prettyPrint = true; @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class) run { prettyPrintIndent = "  " } }

private val starter = document("hello") {
    theme = themeFrom("#7A3FA0", 12f)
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
    theme = themeFrom("#B4481E", 14f)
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

/** What the gallery offers, as formatted JSON. Each needs a picture; run `./gradlew :playground:thumbnails` after a change. */
val samples: Map<String, String> by lazy {
    val screens = sample.screens().associateBy { it.id }
    linkedMapOf("Tea shop" to shop(), "Trip" to trip(), "Dashboard" to screens.getValue("dashboard").tinted("#3451B2"), "Sign-up form" to screens.getValue("signup").tinted("#0F7285"), "Components" to screens.getValue("gallery").tinted("#B0305C"), "Data from a server" to server, "Hello" to starter)
        .mapValues { json(it.value) }
}

private fun Document.tinted(color: String): Document = themeFrom(color, 14f).let { new -> copy(theme = new.copy(light = theme?.light.orEmpty() + new.light, dark = theme?.dark.orEmpty() + new.dark)) }

internal fun json(document: Document): String = document.encode(prettyDocument)

/** The file name of a sample's picture. */
internal fun thumbnail(name: String): String = name.lowercase().replace(' ', '-') + ".webp"
