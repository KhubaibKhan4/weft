@file:OptIn(ExperimentalTestApi::class)

package dev.weft.compose

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import dev.weft.server.*
import kotlin.test.*

/** Tests that look at pixels. Only on desktop: Android's emulator cannot always hand over a picture. */
class PictureTest {
    @Test fun aRadiusShapesTheButtonItself() = uiTest {
        val doc = document("a") { content { column {
            node("button", "text" to "Go", "color" to "#000000") { id = "square"; modifier("radius" to 0, "width" to 120, "height" to 60) }
            node("button", "text" to "Go", "color" to "#000000") { id = "round"; modifier("radius" to "full", "width" to 120, "height" to 60) }
        } } }
        setContent { WeftView(rememberWeftSession(doc), dark = false) }
        fun corner(id: String) = onNodeWithTag(id).captureToImage().toPixelMap()[1, 1]
        assertEquals(Color.Black, corner("square")); assertNotEquals(Color.Black, corner("round"))
    }
}
