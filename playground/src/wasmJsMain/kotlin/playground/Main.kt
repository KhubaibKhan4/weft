@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package playground

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import dev.weft.compose.WeftIconNames
import kotlinx.serialization.json.*

/** The page's own script, `app.js`, runs the editor and calls these. */
private fun connect(edit: (String) -> String, samples: String, sample: (String) -> String, retheme: (String, String, Double, Double) -> String, live: String, step: (Int) -> String, dark: (Boolean) -> Unit, statusBar: (Boolean) -> Unit, restart: () -> Unit): Unit =
    js("globalThis.playgroundReady({ edit, samples: JSON.parse(samples), sample, retheme, live: JSON.parse(live), step, dark, statusBar, restart })")

/** What the builder needs, kept apart because it only matters once someone turns it on. */
private fun connectBuilder(parts: String, icons: String, build: (Boolean) -> Unit, select: (String) -> Unit, act: (String) -> Boolean, change: (String, String, String) -> Boolean, fill: (String) -> Boolean, add: (String) -> Boolean, over: (Double, Double) -> Boolean, drop: (String) -> Boolean, animate: (String, String) -> Boolean, kotlin: () -> String): Unit =
    js("{ globalThis.playgroundBuilder = { parts: JSON.parse(parts), icons: JSON.parse(icons), build, select, act, change, fill, add, over, drop, animate, kotlin }; }")

private fun send(kind: String, text: String): Unit = js("globalThis.playgroundLog(kind, text)")

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val playground = Playground(::send)
    connectBuilder(
        parts = JsonArray(starters.map { (id, s) -> JsonObject(mapOf("id" to JsonPrimitive(id), "label" to JsonPrimitive(s.label), "group" to JsonPrimitive(s.group))) }).toString(),
        icons = JsonArray(WeftIconNames.sorted().map(::JsonPrimitive)).toString(),
        build = playground::build, select = { playground.select(it.ifEmpty { null }) }, act = playground::act, change = playground::change, fill = playground::fill,
        add = playground::add, over = playground::over, drop = playground::drop, animate = playground::animate, kotlin = playground::kotlin,
    )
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
