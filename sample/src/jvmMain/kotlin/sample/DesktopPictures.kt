package sample

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import dev.weft.core.MemoryStorage
import dev.weft.core.desktopConnectivity
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.net.URI
import java.net.http.*

/**
 * Records the desktop app for the website, without opening a window. `:sample-server` has to run: a sale begins on it and ends again.
 * `platforms.cjs` starts this while it records the other platforms, so all of them show the same moment.
 */
object DesktopPictures {
    @JvmStatic fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }; val http = HttpClient.newHttpClient()
        fun sale(percent: Int) { http.send(java.net.http.HttpRequest.newBuilder(URI("http://localhost:$SAMPLE_PORT/admin/sale/$percent")).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build(), java.net.http.HttpResponse.BodyHandlers.discarding()) }
        val density = 2f; var time = 0L
        val scene = ImageComposeScene((920 * density).toInt(), (560 * density).toInt(), Density(density), kotlinx.coroutines.Dispatchers.Unconfined) { App(MemoryStorage(), desktopConnectivity()) }
        fun step(ms: Long = 80) = Thread.sleep(ms).let { time += ms * 1_000_000; scene.render(time) }
        fun settle(ms: Int) = repeat(ms / 80) { step() }
        fun click(x: Float, y: Float) {
            for (type in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) { scene.sendPointerEvent(type, Offset(x * density, y * density)); step(40) }
            scene.sendPointerEvent(PointerEventType.Move, Offset(400f * density, 2f)); settle(2400)
        }
        fun save(name: String) = File(out, name).writeBytes(step().encodeToData(EncodedImageFormat.PNG)!!.bytes)
        sale(0); settle(1500); click(775f, 28f); click(150f, 364f)
        for (i in 0 until 75) { if (i == 19) sale(20); if (i == 56) sale(0); save("f%03d.png".format(i)) }
        click(28f, 82f); click(762f, 360f); save("charts.png")
        kotlin.system.exitProcess(0)
    }
}
