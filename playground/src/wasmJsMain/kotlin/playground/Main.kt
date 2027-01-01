@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package playground

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ComposeViewport
import dev.weft.compose.WeftIconNames
import dev.weft.compose.weftIconPath
import kotlinx.coroutines.await
import kotlinx.serialization.json.*
import org.jetbrains.skia.Image
import kotlin.js.Promise

/** The page's own script, `app.js`, runs the editor and calls these. */
private fun connect(edit: (String) -> String, samples: String, sample: (String) -> String, retheme: (String, String, Double, Double) -> String, live: String, step: (Int) -> String, dark: (Boolean) -> Unit, platform: (String) -> Unit, statusBar: (Boolean) -> Unit, restart: () -> Unit): Unit =
    js("globalThis.playgroundReady({ edit, samples: JSON.parse(samples), sample, retheme, live: JSON.parse(live), step, dark, platform, statusBar, restart })")

/** What the builder needs, kept apart because it only matters once someone turns it on. */
private fun connectBuilder(parts: String, icons: String, build: (Boolean) -> Unit, select: (String) -> Unit, act: (String) -> Boolean, change: (String, String, String, String) -> Boolean, fill: (String) -> Boolean, add: (String) -> Boolean, over: (Double, Double) -> Boolean, drop: (String) -> Boolean, animate: (String, String) -> Boolean, picture: (String, String, String) -> Boolean, kotlin: () -> String, learn: (String) -> String, locale: (String) -> Unit, outline: () -> String, rename: (String) -> Boolean, move: (String, String, Int) -> Boolean, copy: () -> String, paste: (String) -> Boolean, shared: (String, String, String) -> String): Unit =
    js("{ globalThis.playgroundBuilder = { parts: JSON.parse(parts), icons: JSON.parse(icons), build, select, act, change, fill, add, over, drop, animate, picture, kotlin, learn, locale, outline, rename, move, copy, paste, shared }; }")

private fun send(kind: String, text: String): Unit = js("globalThis.playgroundLog(kind, text)")

private fun parts(all: Map<String, Starter>) = JsonArray(all.map { (id, s) -> JsonObject(mapOf("id" to JsonPrimitive(id), "label" to JsonPrimitive(s.label), "group" to JsonPrimitive(s.group))) }).toString()

/** The page loads pictures, since only it knows whether it may. It answers with a PNG or nothing. */
private fun fetchPicture(url: String): Promise<JsAny?> = js("globalThis.playgroundPicture(url)")
private fun size(bytes: JsAny): Int = js("bytes.length")
private fun byteAt(bytes: JsAny, i: Int): Byte = js("bytes[i]")

private suspend fun picture(url: String): ImageBitmap? {
    val bytes = fetchPicture(url).await<JsAny?>() ?: return null
    return Image.makeFromEncoded(ByteArray(size(bytes)) { byteAt(bytes, it) }).toComposeImageBitmap()
}

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val playground = Playground(::picture, ::send)
    connectBuilder(
        parts = parts(starters),
        icons = JsonObject(WeftIconNames.sorted().associateWith { JsonPrimitive(weftIconPath(it)) }).toString(),
        build = playground::build, select = { playground.select(it.ifEmpty { null }) }, act = playground::act, change = playground::change, fill = playground::fill,
        add = playground::add, over = playground::over, drop = playground::drop, animate = playground::animate, picture = playground::picture, kotlin = playground::kotlin,
        learn = { learn(it); parts(ownStarters) }, locale = { playground.locale = it },
        outline = playground::outline, rename = playground::rename, move = playground::move, copy = playground::copy, paste = playground::paste, shared = playground::shared,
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
        platform = { playground.previewPlatform = it },
        statusBar = { playground.statusBar = it },
        restart = { playground.restart() },
    )
    ComposeViewport("preview") { playground.Preview() }
}
