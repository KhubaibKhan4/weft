package sample.server

import dev.weft.core.*
import sample.screens
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** The sample's screens against app versions, as your own server test would do it with recorded files. */
class ReleasesTest {
    private val directory = createTempDirectory("weft-releases").toFile()
    private val current = WeftConfig().capabilities

    @AfterTest fun clean() { directory.deleteRecursively() }

    @Test fun screensWorkOnThisVersion() {
        val releases = Releases(directory).apply { record(current, "current") }
        releases.assertCompatible(screens())
    }

    @Test fun anOlderAppWouldBreak() {
        val releases = Releases(directory).apply { record(current.copy(components = current.components - "qrCode"), "old") }
        assertEquals(listOf(ReleaseProblem("old", "gallery", listOf("component qrCode"))), releases.check { screens() })
    }
}
