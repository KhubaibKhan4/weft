package dev.weft.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class WebTest {
    @Test fun storesInTheBrowser() = runTest {
        val s = LocalStorage("test:")
        // Node has no localStorage; there a write must fail loudly instead of losing data.
        try { s.write("k", "héllo") } catch (e: WeftException) { assertNull(s.read("k")); return@runTest }
        assertEquals("héllo", s.read("k")); s.write("k", null); assertNull(s.read("k"))
    }
    @Test fun reportsTheNetwork() = runTest { assertTrue(BrowserConnectivity().online.first()) }
}
