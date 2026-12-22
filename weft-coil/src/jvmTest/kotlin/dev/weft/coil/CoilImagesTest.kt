package dev.weft.coil

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class CoilImagesTest {
    /** A narrow red picture, so a missing crop leaves the sides empty. */
    private fun picture(): String {
        val image = BufferedImage(10, 40, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 10) for (y in 0 until 40) image.setRGB(x, y, 0xFF0000)
        val file = File.createTempFile("weft", ".png").apply { deleteOnExit() }
        ImageIO.write(image, "png", file)
        return file.toURI().toString().replace("file:/", "file:///")
    }

    @Test fun croppedImageFillsItsBox() = runComposeUiTest {
        val url = picture(); val images = coilImages { true }
        setContent { images(url, "Red", ContentScale.Crop, Modifier.size(100.dp).testTag("box")) }
        fun corners() = onNodeWithTag("box").captureToImage().toPixelMap().let { p -> listOf(p[1, 1], p[p.width - 2, 1], p[1, p.height - 2], p[p.width - 2, p.height - 2]) }
        waitUntil(timeoutMillis = 10_000) { corners().all { it == Color.Red } }
    }

    @Test fun refusedAddressShowsItsDescription() = runComposeUiTest {
        val images = coilImages()
        setContent { images("http://example.test/a.png", "A mug", ContentScale.Crop, Modifier.size(100.dp)) }
        onNodeWithText("A mug").assertExists()
    }
}
