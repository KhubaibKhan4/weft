package dev.weft.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class AppleTest {
    @Test fun storesFiles() = runTest {
        val s = AppleStorage("weft-test"); s.write("a/../b", null); assertNull(s.read("a/../b")); s.write("a/../b", "héllo"); assertEquals("héllo", AppleStorage("weft-test").read("a/../b")); s.write("a/../b", null); assertNull(s.read("a/../b"))
    }
    @Test fun reportsTheNetwork() = runTest { AppleConnectivity().online.first() }
}
