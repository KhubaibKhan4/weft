package dev.weft.server

import java.io.File
import java.net.*
import javax.tools.ToolProvider
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class HotReloadTest {
    private val folder = createTempDirectory("weft-hot").toFile(); private val log = mutableListOf<String>()
    private val live = LiveDocuments(); private val hot = HotReload("demo.Mine", live, listOf(folder), log::add)
    @AfterTest fun clean() { folder.deleteRecursively() }

    /** Compiles screens the way a build would, with the text in a second class. */
    private fun compile(body: String, title: String = "One") {
        val source = createTempDirectory("weft-src").toFile()
        val files = listOf(
            File(source, "Mine.java").apply { writeText("package demo; public class Mine implements dev.weft.server.HotScreens { public java.util.List<dev.weft.core.Document> screens() { $body } }") },
            File(source, "Words.java").apply { writeText("package demo; class Words { static dev.weft.core.Document screen(String id) { return dev.weft.core.Document.Companion.decode(\"{'id':'\".replace('\\'', '\"') + id + \"','state':{'typed':''},'root':{'type':'text','props':{'text':'$title'}}}\".replace('\\'', '\"'), new dev.weft.core.Limits()); } }") },
        )
        val compiler = assertNotNull(ToolProvider.getSystemJavaCompiler())
        assertEquals(0, compiler.run(null, null, null, "-cp", System.getProperty("java.class.path"), "-d", folder.path, *files.map { it.path }.toTypedArray())); source.deleteRecursively()
        // Two quick compilations can share a timestamp and a size.
        folder.walk().filter { it.isFile }.forEach { it.setLastModified(it.lastModified() + 1000L * ++stamp) }
    }
    private var stamp = 0
    private fun title(id: String = "a") = live.current(id)?.root?.props?.get("text")?.toString()
    private fun settle(): Boolean { hot.check(); return hot.check() }

    @Test fun showsChangesAndKeepsWorkingScreens() {
        compile("return java.util.List.of(Words.screen(\"a\"), Words.screen(\"b\"));"); assertTrue(hot.check()); assertEquals("\"One\"", title()); val first = live.current("a")!!.revision
        assertFalse(hot.check(), "nothing changed")
        compile("return java.util.List.of(Words.screen(\"a\"));", "Two"); assertFalse(hot.check(), "waits for the compiler to finish"); assertTrue(hot.check())
        assertEquals("\"Two\"", title()); assertNull(live.current("b"), "a deleted screen is gone"); assertNotNull(live.patch("a", first))
        compile("throw new IllegalStateException(\"oops\");"); assertFalse(settle()); assertEquals("\"Two\"", title()); assertContains(log.last(), "oops at demo.Mine.screens")
        File(folder, "demo/Words.class").delete(); compile("return missing();".let { "return java.util.List.of(Words.screen(\"a\"));" }, "Three"); assertTrue(settle()); assertEquals("\"Three\"", title())
        File(folder, "demo/Words.class").delete(); assertFalse(settle(), "a class is missing"); assertEquals("\"Three\"", title())
    }
    @Test fun theServerStreamsChanges() {
        compile("return java.util.List.of(Words.screen(\"a\"));"); hot.check()
        DevServer(live, port = 0) { "<$it>" }.use { server ->
            fun open(path: String, origin: String? = null) = (URI("http://127.0.0.1:${server.port}$path").toURL().openConnection() as HttpURLConnection).apply { origin?.let { setRequestProperty("Origin", it) }; readTimeout = 5000 }
            assertTrue(open("/ui/a").inputStream.reader().readText().startsWith("<{\"id\":\"a\"")); assertEquals(404, open("/ui/x").responseCode); assertEquals(404, open("/live/x").responseCode); assertEquals(404, open("/").responseCode)
            val stream = open("/live/a?revision=${live.current("a")!!.revision}").inputStream.bufferedReader(); assertEquals(": still here", stream.readLine())
            compile("return java.util.List.of(Words.screen(\"a\"));", "Two"); settle()
            val line = generateSequence { stream.readLine() }.first { it.startsWith("data: ") }; assertContains(line, "Two"); assertTrue(line.startsWith("data: <{") && line.endsWith("}>"))
        }
    }
}
