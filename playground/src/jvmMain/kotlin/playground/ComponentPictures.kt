package playground

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.*
import dev.weft.compose.*
import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

private val BRAND = themeFrom("#0B6E4F", 14f)
private const val WIDE = 320; private const val TALL = 200; internal const val FRAME = 80

private fun document(type: String, shot: Shot) = document("shot-$type") {
    theme = BRAND; shot.state.forEach { (k, v) -> state(k, v) }; if (type == "lottie") animation("tick", sample.TICK_ANIMATION)
    content { shot.build(this) }
}

@OptIn(ExperimentalMaterial3Api::class)
internal class Stage(document: Document, private val shot: Shot, private val density: Float, dark: Boolean, private val width: Int = WIDE, private val height: Int = TALL) : AutoCloseable {
    lateinit var session: WeftSession; private set
    private var finger by mutableStateOf<Offset?>(null); private var time = 0L; private var down = false
    private val scene = ImageComposeScene((width * density).toInt(), (height * density).toInt(), Density(density), Dispatchers.Unconfined) {
        MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
            val back = Color(if (dark) 0xFF141B1D else 0xFFF8FBF9)
            Surface(Modifier.fillMaxSize(), color = back, contentColor = MaterialTheme.colorScheme.onSurface) { Box(Modifier.fillMaxSize(), Alignment.Center) {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(density * shot.zoom), LocalFilePicker provides FilePicker { _, _ -> null }, LocalRippleConfiguration provides null) {
                    WeftView(rememberWeftSession(document, remember { WeftConfig() }).also { session = it }, if (shot.full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().padding(horizontal = 24.dp).wrapContentSize(), COMPONENTS, images = remember { pictureLoader(null) }, dark = dark)
                }
                finger?.let { at -> Box(Modifier.align(Alignment.TopStart).offset((at.x / density - 13).dp, (at.y / density - 13).dp).size(26.dp).background(Color(0x665B7F95), CircleShape).border(1.5.dp, Color(0xCCFFFFFF), CircleShape)) }
            } }
        }
    }

    private fun place(p: Pair<Double, Double>) = Offset((p.first * width * density).toFloat(), (p.second * height * density).toFloat())
    private fun send(type: PointerEventType, at: Offset) = scene.sendPointerEvent(type, at, timeMillis = time / 1_000_000, type = androidx.compose.ui.input.pointer.PointerType.Touch)
    fun step(ms: Int): org.jetbrains.skia.Image { Thread.sleep(ms.toLong()); time += ms * 1_000_000L; return scene.render(time) }
    fun settle(ms: Int) { repeat(ms / 40) { step(40) } }

    /** Moves the finger to where it is after [ms] of [touches]. */
    fun touch(touches: List<Touch>, ms: Int) {
        val now = touches.find { ms >= it.at && ms < it.at + maxOf(it.during, FRAME) }
        if (now == null) { finger?.let { if (down) { send(PointerEventType.Release, it); down = false } }; finger = null; return }
        val share = ((ms - now.at).toFloat() / now.during).coerceIn(0f, 1f); val at = androidx.compose.ui.geometry.lerp(place(now.from), place(now.to), share)
        if (!down) { send(PointerEventType.Press, place(now.from)); down = true } else send(PointerEventType.Move, at)
        finger = at
    }
    /** What happens before the picture is taken. A negative duration keeps the finger down. */
    fun prepare() = shot.before.forEach { t ->
        send(PointerEventType.Press, place(t.from)); if (t.during < 0) { repeat(18) { step(40); send(PointerEventType.Move, androidx.compose.ui.geometry.lerp(place(t.from), place(t.to), it / 17f)) } } else { step(60); send(PointerEventType.Release, place(t.from)) }
    }
    override fun close() = scene.close()
}

/**
 * Draws every component for the website: `<type>.webp` and `<type>-dark.webp`, and frames for a recording of those that move.
 * Run `./gradlew :playground:componentPictures`, which also turns the frames into GIFs and needs `ffmpeg`.
 */
fun main(args: Array<String>) {
    val out = File(args[0]).apply { mkdirs() }; val frames = File(args[1]); val only = args.getOrNull(2)?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    val missing = Catalog.Default.components.keys - shots.keys; check(missing.isEmpty()) { "Add a picture for $missing" }
    val index = buildJsonObject { shots.toSortedMap().forEach { (type, shot) -> putJsonObject(type) { put("group", shot.group); if (shot.film > 0) put("film", true) } } }
    File(out, "index.json").writeText(index.toString())
    val staticWorkflows = WorkflowComponent.entries.map { it.type }.toSet()
    for ((type, shot) in shots) if (only.isEmpty() || type in only) for (dark in listOf(false, true)) {
        val name = if (dark) "$type-dark" else type
        Stage(document(type, shot), shot, 2f, dark).use { stage ->
            if (type in staticWorkflows) stage.settle(80) else {
                stage.settle(if (type == "typewriter") 2_600 else 1_200)
                stage.prepare()
                stage.settle(if (type == "confetti") 900 else 600)
            }
            File(out, "$name.webp").writeBytes(stage.step(20).encodeToData(EncodedImageFormat.WEBP, 86)!!.bytes)
        }
        if (shot.film > 0) Stage(document(type, shot), shot, 1.5f, dark).use { stage ->
            // Things that begin at once are filmed from the start; the others first come to rest.
            if (shot.touches.isNotEmpty()) stage.settle(900)
            val folder = File(frames, name).apply { deleteRecursively(); mkdirs() }
            for (i in 0 until shot.film / FRAME) { stage.touch(shot.touches, i * FRAME); File(folder, "%03d.png".format(i)).writeBytes(stage.step(FRAME).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        }
    }
    kotlin.system.exitProcess(0)
}
