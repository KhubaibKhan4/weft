@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package playground

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.serialization.json.*

/** The page's own script, `app.js`, runs the editor and calls these. */
private fun connect(edit: (String) -> String, samples: String, sample: (String) -> String, retheme: (String, String, Double, Double) -> String, live: String, step: (Int) -> String, dark: (Boolean) -> Unit, statusBar: (Boolean) -> Unit, restart: () -> Unit): Unit =
    js("globalThis.playgroundReady({ edit, samples: JSON.parse(samples), sample, retheme, live: JSON.parse(live), step, dark, statusBar, restart })")

private fun send(kind: String, text: String): Unit = js("globalThis.playgroundLog(kind, text)")

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val playground = Playground(::send)
    connect(
        edit = { playground.edit(it).toJson() },
        samples = JsonArray(samples.keys.map { JsonObject(mapOf("name" to JsonPrimitive(it), "image" to JsonPrimitive("samples/" + thumbnail(it)))) }).toString(),
        sample = { samples[it].orEmpty() },
        // An empty color and negative numbers mean "leave it". An empty answer means the text is broken.
        retheme = { text, color, radius, scale -> retheme(text, color.ifEmpty { null }, radius.toFloat().takeIf { it >= 0 }, scale.toFloat().takeIf { it > 0 }).orEmpty() },
        live = JsonArray(live.map { JsonPrimitive(it.caption) }).toString(),
        step = { live.getOrNull(it)?.document?.let(::json).orEmpty() },
        dark = { playground.dark = it },
        statusBar = { playground.statusBar = it },
        restart = { playground.restart() },
    )
    ComposeViewport("preview") { playground.Preview() }
}
