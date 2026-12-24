package dev.weft.lottie

import androidx.compose.ui.graphics.*
import androidx.compose.ui.test.*
import dev.weft.compose.RendererRegistry
import dev.weft.core.*
import dev.weft.server.*
import dev.weft.test.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.HttpStatusCode
import java.io.ByteArrayOutputStream
import java.util.zip.*
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class LottieTest {
    /** A square that is red for the first half and blue for the second, 1 second long. */
    private val square = """{"v":"5.7.4","fr":30,"ip":0,"op":30,"w":100,"h":100,"nm":"s","ddd":0,"assets":[],"layers":[${layer("[1,0,0,1]", 0, 15)},${layer("[0,0,1,1]", 15, 30)}]}"""
    private fun layer(color: String, from: Int, to: Int) = """{"ty":4,"ind":${from + 1},"nm":"l","ip":$from,"op":$to,"st":0,"ks":{"o":{"a":0,"k":100},"r":{"a":0,"k":0},"p":{"a":0,"k":[50,50,0]},"a":{"a":0,"k":[0,0,0]},"s":{"a":0,"k":[100,100,100]}},"shapes":[{"ty":"gr","it":[{"ty":"rc","p":{"a":0,"k":[0,0]},"s":{"a":0,"k":[100,100]},"r":{"a":0,"k":0}},{"ty":"fl","c":{"a":0,"k":$color},"o":{"a":0,"k":100},"r":1},{"ty":"tr","p":{"a":0,"k":[0,0]},"a":{"a":0,"k":[0,0]},"s":{"a":0,"k":[100,100]},"r":{"a":0,"k":0},"o":{"a":0,"k":100}}]}]}"""
    private fun screen(vararg props: Pair<String, Any?>, json: String = square) = document("a") {
        state("done", 0); state("at", 0.0); state("go", false); animation("square", json)
        content { column { node("lottie", "alt" to "Square", *props) { modifier("size" to 100); on("finish") { increment("done") }; fallback { text("Flat") } }; text("Done {{done}}") } }
    }
    private fun WeftTest.color(): Color { val m = ui.onNodeWithContentDescription("Square").captureToImage().toPixelMap(); return m[m.width / 2, m.height / 2] }
    private fun WeftTest.settles(color: Color) { val end = System.nanoTime() + 5_000_000_000; while (runCatching { color() }.getOrNull() != color) { check(System.nanoTime() < end) { "Never $color; problems: $problems" }; Thread.sleep(20); ui.waitForIdle() } }
    private val registry = RendererRegistry.Default.withLottie()

    @Test fun showsTheMomentItIsTold() = weftTest(screen("name" to "square", "progress" to "{{at}}"), registry = registry) {
        settles(Color.Red); session["at"] = 0.9; ui.waitForIdle(); settles(Color.Blue); see("Done 0"); assertEquals(emptyList(), problems)
    }
    @Test fun playsOnceWhenAskedAndSaysSo() = weftTest(screen("name" to "square", "loop" to false, "playing" to "{{go}}"), registry = registry) {
        settles(Color.Red); advance(3_000); settles(Color.Red); see("Done 0")
        session["go"] = true; ui.waitForIdle(); advance(3_000); settles(Color.Blue); see("Done 1")
        session["go"] = false; ui.waitForIdle(); session["go"] = true; ui.waitForIdle(); advance(3_000); see("Done 2")
    }
    private fun served(vararg files: Pair<String, ByteArray>) = HttpClient(MockEngine { r -> files.toMap()[r.url.encodedPath]?.let { respond(it) } ?: respond("", HttpStatusCode.NotFound) })
    @Test fun loadsJsonAndDotLottieFiles() {
        val zip = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { z -> fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            put("manifest.json", """{"version":"1.0","generator":"test","animations":[{"id":"one","speed":1,"loop":true}]}"""); put("animations/one.json", square) } }.toByteArray()
        val client = served("/a.json" to square.toByteArray(), "/b.lottie" to zip)
        for (file in listOf("a.json", "b.lottie")) weftTest(screen("url" to "https://cdn.test/$file", "progress" to 0.9), registry = RendererRegistry.Default.withLottie(client)) { settles(Color.Blue); assertEquals(emptyList(), problems) }
    }
    private fun failing(doc: Document, why: String, registry: RendererRegistry = this.registry) = weftTest(doc, registry = registry, strict = false) {
        val end = System.nanoTime() + 5_000_000_000; while (problems.isEmpty()) { check(System.nanoTime() < end) { "no problem reported" }; Thread.sleep(20); ui.waitForIdle() }
        see("Flat"); assertContains(problems.first().message, why); assertEquals("a", problems.first().screen)
    }
    @Test fun whatCannotPlayShowsTheFallback() {
        failing(screen("name" to "nope"), "no animation 'nope'"); failing(screen("url" to "http://cdn.test/a.json"), "does not allow")
        failing(screen("name" to "square", json = "not json"), "could not play"); failing(screen("url" to "https://cdn.test/gone.json"), "404", RendererRegistry.Default.withLottie(served()))
    }
    @Test fun appsWithoutItShowTheFallback() = weftTest(screen("name" to "square")) { see("Flat") }
    @Test fun onlyAppsWithItSayTheyCan() { assertFalse("lottie" in RendererRegistry.Default.names); assertTrue("lottie" in registry.capabilities(WeftConfig()).components) }
    @Test fun hostileValuesNeverCrash() {
        for (json in listOf(square, "{}", "[]", "", square.replace("\"w\":100,\"h\":100", "\"w\":0,\"h\":-5"), square.replace("\"fr\":30", "\"fr\":0"), square.replace("\"op\":30,\"w\"", "\"op\":0,\"w\"")))
            for (bad in listOf(null, -1, 1e18, "x", listOf(1), true)) weftTest(screen("name" to "square", "speed" to bad, "progress" to bad.takeIf { it != -1 }, "ratio" to bad, "fit" to bad, "loop" to bad, json = json), registry = registry, strict = false) { Thread.sleep(15); advance(100) }
    }
}
