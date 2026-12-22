@file:OptIn(ExperimentalTestApi::class)

package dev.weft.test

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * Compares the screen, or one [target], with the picture `[directory]/[name].png`. Set `WEFT_RECORD=1` to create or replace
 * pictures, then look at them before you commit them. A mismatch writes the new picture and one with the differences in red
 * to `build/weft-images`.
 *
 * Desktop only. Operating systems draw text differently, so record and compare on the same one.
 *
 * @param tolerance the share of pixels that may differ, from 0 to 1.
 */
public fun WeftTest.assertImage(name: String, target: String? = null, directory: File = File("src/jvmTest/images"), tolerance: Double = 0.001) {
    require(name.isNotEmpty() && name.all { it.isLetterOrDigit() || it in "-_." } && !name.startsWith(".")) { "Use letters, digits, '-', '_' and '.' in an image name" }
    ui.waitForIdle()
    val actual = picture(target)
    val file = File(directory, "$name.png")
    if (System.getenv("WEFT_RECORD") == "1") { directory.mkdirs(); ImageIO.write(actual, "png", file); return }
    if (!file.exists()) throw AssertionError("There is no picture at $file. Run the test once with WEFT_RECORD=1 to create it.")
    val expected = ImageIO.read(file)
    val output = File("build/weft-images").apply { mkdirs() }
    fun fail(message: String): Nothing { ImageIO.write(actual, "png", File(output, "$name-actual.png")); throw AssertionError("$message See ${File(output, "$name-actual.png")}.") }
    if (expected.width != actual.width || expected.height != actual.height) fail("\"$name\" is ${actual.width}x${actual.height}, but the picture is ${expected.width}x${expected.height}.")
    val difference = BufferedImage(actual.width, actual.height, BufferedImage.TYPE_INT_RGB)
    var changed = 0
    for (y in 0 until actual.height) for (x in 0 until actual.width) {
        val a = actual.getRGB(x, y); val b = expected.getRGB(x, y)
        // Ignores rounding in smoothed edges.
        val same = listOf(0, 8, 16).all { abs(((a shr it) and 0xff) - ((b shr it) and 0xff)) <= 4 }
        if (!same) changed++
        difference.setRGB(x, y, if (same) (a and 0xfefefe).shr(1) + 0x7f7f7f else 0xff0000)
    }
    val share = changed.toDouble() / (actual.width * actual.height)
    if (share > tolerance) {
        ImageIO.write(difference, "png", File(output, "$name-difference.png"))
        fail("\"$name\" changed: %.2f%% of its pixels differ.".format(java.util.Locale.ROOT, share * 100))
    }
}

internal fun WeftTest.picture(target: String?): BufferedImage = imageNode(target).captureToImage().toAwtImage()
