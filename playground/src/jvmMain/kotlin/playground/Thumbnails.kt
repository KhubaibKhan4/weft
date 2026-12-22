package playground

import androidx.compose.ui.*
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.*
import java.io.File

/** Draws the gallery's pictures from the samples. Run `./gradlew :playground:thumbnails`. */
fun main(args: Array<String>) {
    val out = File(args.first()).apply { mkdirs() }
    samples.forEach { (name, text) ->
        val playground = Playground { _, _ -> }.apply { edit(text) }
        val scene = ImageComposeScene(390 * 2, 560 * 2, Density(2f), Dispatchers.Unconfined) { playground.Preview() }
        try {
            // Long enough for the fake server to answer and for charts to finish drawing.
            var image = scene.render(0); for (i in 1..60) { Thread.sleep(25); image = scene.render(i * 50_000_000L) }
            val small = Surface.makeRasterN32Premul(312, 448)
            small.canvas.drawImageRect(image, Rect.makeWH(780f, 1120f), Rect.makeWH(312f, 448f), SamplingMode.MITCHELL, null, true)
            File(out, thumbnail(name)).writeBytes(small.makeImageSnapshot().encodeToData(EncodedImageFormat.WEBP, 84)!!.bytes)
        } finally { scene.close() }
    }
}
