package dev.weft.core

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class ReleasesTest {
    private val directory = createTempDirectory("weft-releases").toFile()
    private val releases = Releases(directory)
    private val old = Capabilities(components = setOf("text", "column"), actions = setOf("set"), functions = setOf("upper"))
    private val new = old.copy(components = old.components + "map")
    private val map = Document("place", Node("map"))
    private val plain = Document("place", Node("text"))

    @AfterTest fun clean() { directory.deleteRecursively() }

    @Test fun findsTheReleaseThatBreaks() {
        releases.record(old, "2.3.0"); releases.record(new, "2.4.0")
        assertEquals(mapOf("2.3.0" to old, "2.4.0" to new), releases.all())
        assertEquals(listOf(ReleaseProblem("2.3.0", "place", listOf("component map"))), releases.check { listOf(map, plain) })
        val message = assertFailsWith<AssertionError> { releases.assertCompatible(listOf(map)) }.message.orEmpty()
        assertContains(message, "place on 2.3.0 needs component map"); assertFalse("2.4.0" in message)
    }

    @Test fun acceptsAFallbackOrAnotherScreen() {
        releases.record(old, "2.3.0"); releases.record(new, "2.4.0")
        releases.assertCompatible(listOf(Document("place", Node("map", fallback = Node("text")))))
        releases.assertCompatible { client -> listOf(if (client.missing(map).isEmpty()) map else plain) }
    }

    @Test fun recordsOnlyWhenAskedAndNeverRewritesHistory() {
        releases.record(old, null); releases.record(old, ""); assertEquals(emptyMap(), releases.all())
        releases.record(old, "1.0"); releases.record(old, "1.0")
        assertFailsWith<WeftException> { releases.record(new, "1.0") }; assertEquals(old, releases.all()["1.0"])
        assertFailsWith<IllegalArgumentException> { releases.record(old, "../1.0") }
    }

    @Test fun neverPassesWithoutARealRelease() {
        assertFailsWith<AssertionError> { releases.assertCompatible(listOf(plain)) }
        assertFailsWith<AssertionError> { Releases(File(directory, "nowhere")).assertCompatible(listOf(plain)) }
        listOf("{}", "[]", "", "not json", """{"protocol":1,"components":7,"actions":[],"functions":[]}""").forEach {
            File(directory, "1.0.json").writeText(it)
            assertFailsWith<WeftException>(it) { releases.assertCompatible(listOf(plain)) }
        }
    }

    /** The standard components must be written out, or a later Weft would add its own new ones to an old release. */
    @Test fun writesTheStandardComponents() {
        releases.record(Capabilities(), "1.0")
        val text = File(directory, "1.0.json").readText()
        Catalog.Default.components.keys.forEach { assertContains(text, "\"$it\"") }
    }
}
