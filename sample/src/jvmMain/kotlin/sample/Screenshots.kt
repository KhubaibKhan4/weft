package sample

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import dev.weft.compose.*
import dev.weft.core.*
import kotlinx.serialization.json.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Renders the pictures in the README from the sample screens. Run `./gradlew :sample:screenshots`, then:
 * `ffmpeg -y -framerate 12 -i sample/build/live/%02d.png -vf "scale=900:-1:flags=lanczos,tpad=stop_mode=clone:stop_duration=2,split[a][b];[a]palettegen=stats_mode=diff[p];[b][p]paletteuse" docs/images/live.gif`
 */
fun main(args: Array<String>) {
    val out = File(args.first()).apply { mkdirs() }
    val phone = DpSize(390.dp, 780.dp)

    fun save(name: String, size: DpSize, content: @Composable () -> Unit) {
        val scene = scene(size, content)
        try { File(out, "$name.png").writeBytes(scene.settle().encodeToData(EncodedImageFormat.PNG)!!.bytes) } finally { scene.close() }
    }

    save("shop", phone) { Framed { Shown(screen("shop")) } }
    save("inputs", phone) { Framed { Shown(screen("gallery")) } }
    save("display", phone) { Framed { Shown(screen("gallery").with("tab", 1)) } }
    save("charts", phone) { Framed { Shown(screen("gallery").with("tab", 2), dark = true) } }
    save("signup", phone) { Framed { Shown(screen("signup")) } }
    save("agent", phone) { Framed { Agent() } }
    save("hero", DpSize(1280.dp, 640.dp)) { Hero() }

    // The live update: the same patch a server would send, applied to a running screen.
    val before = screen("shop"); val after = screens(sale = 20).first { it.id == "shop" }.copy(revision = 2)
    lateinit var session: WeftSession
    var typed by mutableStateOf(""); var done by mutableStateOf(false)
    val command = "curl -X POST localhost:8787/admin/sale/20"
    val scene = scene(DpSize(900.dp, 640.dp)) { Live(typed, done) { Scaled { Shown(before) { session = it } } } }
    try {
        scene.settle()
        val frames = File(args[1]).apply { deleteRecursively(); mkdirs() }
        var time = SETTLE
        repeat(60) { i ->
            typed = command.take(((i - 4) * 2).coerceAtLeast(0))
            if (i == 30) { done = true; session.apply(Diff.between(before, after)) }
            time += 80_000_000; Thread.sleep(15)
            File(frames, "%02d.png".format(i)).writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    } finally { scene.close() }
}

private const val SETTLE = 3_000_000_000L

private fun scene(size: DpSize, content: @Composable () -> Unit) =
    ImageComposeScene((size.width.value * 2).toInt(), (size.height.value * 2).toInt(), Density(2f), content = content)

/** Lets sessions start and entry animations finish. */
private fun ImageComposeScene.settle(): org.jetbrains.skia.Image {
    for (i in 0 until 60) { render(i * SETTLE / 60); Thread.sleep(8) }
    return render(SETTLE)
}

private fun screen(id: String) = screens().first { it.id == id }
private fun Document.with(key: String, value: Any?) = copy(state = JsonObject(state + (key to value.toJson())))

@Composable
private fun Shown(document: Document, dark: Boolean = false, onSession: (WeftSession) -> Unit = {}) {
    MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) { WeftView(rememberWeftSession(document, remember { WeftConfig() }).also(onSession), dark = dark) }
    }
}

@Composable
private fun Agent() {
    val adapter = remember { A2uiAdapter({ _, _ -> }).also { a -> AGENT_MESSAGES.forEach { a.accept(WeftJson.parseToJsonElement(it).jsonObject) } } }
    MaterialTheme { Surface(Modifier.fillMaxSize()) { A2uiSurface(adapter, "trip", Modifier.fillMaxSize().padding(16.dp)) } }
}

@Composable
private fun Framed(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxSize().padding(6.dp).clip(shape).border(2.dp, Color(0xFF9AA8A1), shape).padding(2.dp)) { content() }
}

@Composable
private fun Hero() {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B6E4F), Color(0xFF12324A))))) {
        Column(Modifier.align(Alignment.CenterStart).padding(start = 64.dp).width(430.dp), Arrangement.spacedBy(16.dp)) {
            Text("Weft", color = Color.White, fontSize = 84.sp, lineHeight = 88.sp, fontWeight = FontWeight.Bold)
            Text("Server-driven UI for Kotlin Multiplatform", color = Color.White, fontSize = 28.sp, lineHeight = 36.sp)
            Text("Android  ·  iOS  ·  Desktop  ·  Web", color = Color(0xFFBFE8D6), fontSize = 20.sp)
        }
        Device(Modifier.align(Alignment.TopEnd).offset((-330).dp, 90.dp)) { Scaled { Shown(screen("gallery").with("tab", 2), dark = true) } }
        Device(Modifier.align(Alignment.TopEnd).offset((-60).dp, 40.dp)) { Scaled { Shown(screen("shop")) } }
    }
}

/** Draws at a smaller scale, so a small frame still shows a full-size phone screen. */
@Composable
private fun Scaled(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density * 0.8f, d.fontScale), content)
}

@Composable
private fun Live(typed: String, done: Boolean, phone: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B6E4F), Color(0xFF12324A)))).padding(32.dp), Arrangement.spacedBy(32.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(14.dp)) {
            Text("On the server", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF0A0F0D)).padding(18.dp), Arrangement.spacedBy(10.dp)) {
                Text("$ $typed", color = Color(0xFFD8F0E6), fontSize = 17.sp, fontFamily = FontFamily.Monospace)
                if (done) Text("{\"ok\":true}", color = Color(0xFF7FDBB6), fontSize = 17.sp, fontFamily = FontFamily.Monospace)
            }
            Text("Open screens change at once.\nNo app update, no refresh.", color = Color(0xFFBFE8D6), fontSize = 17.sp, lineHeight = 24.sp)
        }
        Device(Modifier, 576.dp) { phone() }
    }
}

@Composable
private fun Device(modifier: Modifier, height: Dp = 680.dp, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Box(modifier.requiredSize(330.dp, height).shadow(24.dp, shape).clip(shape).background(Color(0xFF0A0F0D)).padding(6.dp).clip(RoundedCornerShape(20.dp))) { content() }
}
