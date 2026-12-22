package playground

import kotlin.test.*

class CheckTest {
    private fun lines(text: String) = check(text).issues.map { it.line to it.severity }

    @Test fun samplesAreClean() = samples.forEach { (name, text) ->
        val result = check(text); assertNotNull(result.document, name); assertEquals(emptyList(), result.issues, name)
    }
    @Test fun pointsAtTheBrokenLine() {
        assertEquals(listOf(3 to "error"), lines("{\n  \"id\": \"a\",\n  \"root\" {}\n}"))
        assertEquals(listOf(5 to "error"), lines("""{ "id": "a", "root": { "type": "column", "children": [
            { "type": "text", "props": { "text": "ok" } },
            { "type": "row", "children": [
              { "type": "text", "props": { "text": "ok" } },
              { "type": "hologram" } ] } ] } }"""))
        assertEquals(listOf(3 to "error"), lines("""{ "id": "a",
            "root": { "type": "column", "children": [ { "type": "text", "props": { "text":
              "{{1 +}}" } } ] } }"""))
        assertEquals(listOf(3 to "error"), lines("""{ "id": "a", "root": { "type": "scaffold",
            "slots": {
              "topBar": { "type": "hologram" } } } }"""))
    }
    @Test fun survivesAnything() {
        val text = samples.getValue("Start here")
        for (cut in 0..text.length step 7) check(text.take(cut))
        listOf("", "[]", "null", "\"", "{\"id\":", "\\", "[".repeat(100_000), "{\"a\":".repeat(5_000)).forEach { assertNull(check(it).document); positions(it) }
    }
}
