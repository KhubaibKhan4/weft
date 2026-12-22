@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package playground

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport

/** The page's own script, `app.js`, runs the editor and calls these. */
private fun connect(edit: (String) -> String, samples: String, sample: (String) -> String, dark: (Boolean) -> Unit, restart: () -> Unit): Unit =
    js("globalThis.playgroundReady({ edit, samples: JSON.parse(samples), sample, dark, restart })")

private fun send(kind: String, text: String): Unit = js("globalThis.playgroundLog(kind, text)")

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val playground = Playground(::send)
    connect(
        edit = { playground.edit(it).toJson() },
        samples = kotlinx.serialization.json.JsonArray(samples.keys.map { kotlinx.serialization.json.JsonPrimitive(it) }).toString(),
        sample = { samples[it].orEmpty() },
        dark = { playground.dark = it },
        restart = { playground.restart() },
    )
    ComposeViewport("preview") { playground.Preview() }
}
