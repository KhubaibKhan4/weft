package playground

import dev.weft.core.*
import kotlin.test.*

class ThemeTest {
    private val colors = listOf("#0B6E4F", "#1F5FA8", "#7A3FA0", "#B0305C", "#B4481E", "#475569", "#FFFF00", "#00FFFF", "#FF0000", "#000000", "#FFFFFF", "#808080")

    @Test fun everyColorStaysReadable() = colors.forEach { color ->
        val theme = themeFrom(color, 12f)
        for (roles in listOf(theme.light, theme.dark)) for (background in listOf("surface", "background", "surfaceContainerLow", "surfaceContainer", "surfaceContainerHighest", "secondaryContainer")) {
            val ratio = contrast(parseColor(roles.getValue("primary"))!!, parseColor(roles.getValue(background))!!)
            assertTrue(ratio >= 4.5, "$color on $background: $ratio")
        }
    }
    @Test fun everySampleTakesEveryColor() = samples.forEach { (name, text) ->
        colors.forEach { assertEquals(emptyList(), check(assertNotNull(retheme(text, it, 20f, 1.2f))).issues, "$name in $it") }
    }
    @Test fun changesOnlyTheTheme() {
        val text = """{ "id": "a", "extra": [1, null], "theme": { "light": { "ember": "#AA0000", "onPrimary": "#123456" } }, "root": { "type": "text", "props": { "text": "Hi" } } }"""
        val after = Document.decode(assertNotNull(retheme(text, color = "#1F5FA8"))); val theme = assertNotNull(after.theme)
        assertEquals("#AA0000", theme.light["ember"]); assertNull(theme.light["onPrimary"]); assertEquals(emptyMap(), theme.radius)
        assertTrue("null" in retheme(text, color = "#1F5FA8")!!)
        assertEquals(Document.decode(text).root, after.root)
        val look = lookOf(Document.decode(retheme(text, radius = 24f, fontScale = 1.3f)!!))
        assertEquals(24f, look.radius); assertEquals(1.3f, look.fontScale)
        assertNull(retheme("{ broken", color = "#1F5FA8")); assertNull(retheme("[]", radius = 3f))
    }
}
