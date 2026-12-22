package dev.weft.core

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.*

class FileStorageTest {
    @Test fun writesReadsAndDeletes(): Unit = runBlocking {
        val dir = kotlin.io.path.createTempDirectory("weft").toFile()
        try {
            val a = FileStorage(File(dir, "x")); val key = "../../etc/passwd:é/" + "k".repeat(500)
            assertNull(a.read(key)); a.write(key, "héllo\n"); a.write(key, "second"); assertEquals("second", FileStorage(File(dir, "x")).read(key)); a.write("b", "")
            assertEquals("", a.read("b")); assertEquals(2, File(dir, "x").listFiles()!!.size, "one file per key, inside the folder"); a.write(key, null); a.write("nope", null); assertNull(a.read(key))
        } finally { dir.deleteRecursively() }
    }
}
