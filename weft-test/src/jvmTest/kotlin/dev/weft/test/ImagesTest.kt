package dev.weft.test

import dev.weft.core.*
import dev.weft.server.*
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

class ImagesTest {
    private val card = document("card") { state("on", false); content { column(spacing = 8) { modifier("padding" to 16); text("Hello", "headlineMedium"); button("Turn on") { id = "go"; onClick { set("on", true) } }; text("It is on") { visibleIf = "on" } } } }
    private val folder: File = Files.createTempDirectory("weft-images").toFile().apply { deleteOnExit() }

    @Test fun comparesWithTheSavedPicture() {
        weftTest(card) {
            assertContains(assertFailsWith<AssertionError> { assertImage("card", directory = folder) }.message!!, "WEFT_RECORD")
            ImageIO.write(shot(), "png", File(folder, "card.png")); assertImage("card", directory = folder)
            tap("Turn on"); assertContains(assertFailsWith<AssertionError> { assertImage("card", directory = folder) }.message!!, "pixels differ")
            assertContains(assertFailsWith<AssertionError> { assertImage("card", "#go", folder) }.message!!, "but the picture is")
            assertFailsWith<IllegalArgumentException> { assertImage("../card", directory = folder) }
        }
        // The same screen in another test draws the same picture.
        weftTest(card) { assertImage("card", directory = folder) }
        assertFailsWith<AssertionError> { weftTest(card, dark = true) { assertImage("card", directory = folder) } }
    }
    private fun WeftTest.shot(): java.awt.image.BufferedImage = picture(null)

    @Test fun strictModeCatchesWhatATestForgot() {
        val call = document("a") { content { button("Go") { onClick { request("/x", then = { toast("ok") }, catch = { toast("no") }) } } } }
        assertContains(assertFailsWith<AssertionError> { weftTest(call) { tap("Go") } }.message!!, "No reply was set for GET https://weft.test/x")
        weftTest(call, strict = false) { tap("Go"); see("no") }
        assertContains(assertFailsWith<AssertionError> { weftTest(document("a") { content { node("hologram") } }) { } }.message!!, "Unknown component")
        assertContains(assertFailsWith<AssertionError> { weftTest(document("a") { state("n", 1); content { text("{{range(n * 99999)}}") } }) { } }.message!!, "reported problems")
    }
}
