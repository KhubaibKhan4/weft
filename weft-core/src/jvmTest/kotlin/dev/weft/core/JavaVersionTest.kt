package dev.weft.core

import kotlin.test.*

class JavaVersionTest {
    /** An app built for an older Java than the library cannot use its inline functions, and a server on one cannot start. */
    @Test fun runsOnJava11() {
        val bytes = TypedComponent::class.java.getResourceAsStream("TypedComponent.class")!!.use { it.readNBytes(8) }
        assertEquals(11, bytes[7] - 44)
    }
}
