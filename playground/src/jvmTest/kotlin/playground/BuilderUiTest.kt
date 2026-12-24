@file:OptIn(ExperimentalTestApi::class)

package playground

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import dev.weft.core.*
import kotlinx.serialization.json.*
import kotlin.test.*

/** The builder as a visitor uses it, with this test in the place of the page. */
class BuilderUiTest {
    private class Page(val ui: ComposeUiTest) {
        var text = ""; var form: JsonObject? = null
        val playground: Playground = Playground { kind, t -> when (kind) { "edited" -> set(t); "selected" -> form = t.ifEmpty { null }?.let { Json.parseToJsonElement(it).jsonObject } } }
        fun set(t: String) { text = t; playground.edit(t) }
        val selected get() = form?.get("place")?.jsonPrimitive?.content
        val root get() = Document.decode(text).root
        fun mouse(block: MouseInjectionScope.() -> Unit) { ui.onRoot().performMouseInput(block); ui.waitForIdle() }
        fun center(label: String) = ui.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.center
    }
    private fun page(sample: String, block: Page.() -> Unit) = runComposeUiTest {
        val page = Page(this); setContent { Box(Modifier.size(400.dp, 800.dp)) { page.playground.Preview() } }
        page.set(sample); page.playground.build(true); waitForIdle(); page.block()
    }
    private val simple = """{ "id": "a", "state": { "n": 0, "t": "" }, "root": { "type": "column", "props": { "spacing": 20 }, "modifier": { "padding": 20 }, "children": [
        { "type": "button", "props": { "text": "Add" }, "on": { "click": [ { "do": "increment", "args": { "path": "n" } } ] } }, { "type": "text", "props": { "text": "n is {{n}}" } }, { "type": "text", "props": { "text": "Last" } }, { "type": "textField", "props": { "bind": "t", "label": "Name" } } ] } }"""

    @Test fun clickingSelectsInsteadOfPressing() = page(simple) {
        val add = center("Add"); mouse { click(add) }; assertEquals("root/0", selected); ui.onNodeWithText("n is 0").assertExists()
        assertTrue(playground.change("props", "text", "\"More\"")); ui.waitForIdle(); ui.onNodeWithText("More").assertExists(); assertEquals("root/0", selected)
        playground.build(false); ui.waitForIdle(); val more = center("More"); mouse { click(more) }; ui.onNodeWithText("n is 1").assertExists()
    }
    @Test fun yourOwnComponentsAreParts() = try {
        learn("""[{"name":"storeMap","description":"A map.","events":["click"],"props":[{"name":"lat","type":"number","required":true},{"name":"style","type":"enum","options":["Streets","Satellite"]},{"name":"pin","type":"bind","required":true}]},{"name":"panel","container":true,"slots":["header"],"props":[{"name":"title","type":"text","required":true}]}]""")
        page(simple) {
            assertTrue(playground.add("storeMap")); ui.waitForIdle(); ui.onNodeWithText("Store map").assertExists(); ui.onNodeWithText("lat: 0").assertExists()
            assertEquals(emptyList(), check(text).issues.filter { it.severity == "error" }); assertTrue("pin" in Document.decode(text).state)
            assertEquals(listOf("lat", "pin", "style"), form!!["fields"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }); assertTrue(playground.change("props", "style", "\"Satellite\"")); ui.waitForIdle(); ui.onNodeWithText("style: Satellite").assertExists()
            assertTrue(playground.add("panel")); val panel = selected!!; assertTrue(playground.add("text")); assertEquals("$panel/0", selected, "a container takes parts inside"); ui.waitForIdle(); ui.onNodeWithText("New text").assertExists()
            playground.select(panel); assertTrue(playground.fill("header")); ui.waitForIdle(); ui.onNodeWithText("Header").assertExists(); assertTrue("storeMap" in playground.kotlin())
        }
    } finally { learn("[]") }
    @Test fun picturesFromTheWebShowOnlyWhereTheyMay() = runComposeUiTest {
        val asked = mutableListOf<String>(); val screen = """{ "id": "a", "root": { "type": "column", "children": [ { "type": "image", "props": { "url": "https://cdn.test/a.png", "alt": "Tea" } }, { "type": "image", "props": { "url": "http://cdn.test/b.png", "alt": "Cup" } } ] } }"""
        val inside = Playground({ asked += it; androidx.compose.ui.graphics.ImageBitmap(8, 8) }) { _, _ -> }; val outside = Playground { _, _ -> }; inside.edit(screen); outside.edit(screen)
        setContent { Row { Box(Modifier.size(200.dp)) { inside.Preview() }; Box(Modifier.size(200.dp)) { outside.Preview() } } }
        waitUntil(timeoutMillis = 5_000) { asked.isNotEmpty() }; mainClock.advanceTimeBy(1_000); waitForIdle()
        assertEquals(setOf("https://cdn.test/a.png", "http://cdn.test/b.png"), asked.toSet()); onAllNodesWithContentDescription("Tea").assertCountEquals(2)
    }
    @Test fun aFingerSelectsAndNeverMoves() = page(simple) {
        val add = center("Add"); val last = center("Last"); val before = root.children.map { it.type }
        ui.onRoot().performTouchInput { click(add) }; ui.waitForIdle(); assertEquals("root/0", selected); ui.onNodeWithText("n is 0").assertExists()
        ui.onRoot().performTouchInput { swipe(last, Offset(last.x, 22f)) }; ui.waitForIdle(); assertEquals(before, root.children.map { it.type })
    }
    @Test fun draggingMoves() = page(simple) {
        val last = center("Last"); val add = center("Add")
        mouse { moveTo(last); press(); moveBy(Offset(0f, -20f)); moveTo(Offset(add.x, 22f)); release() }
        assertEquals(listOf("Last", "Add"), root.children.take(2).map { it.props["text"]!!.jsonPrimitive.content }); assertEquals("root/0", selected)
    }
    @Test fun draggingRightAfterTyping() = page(simple) {
        val last = center("Last"); mouse { click(last) }
        "Hello".indices.forEach { playground.change("props", "text", "\"${"Hello".take(it + 1)}\""); ui.waitForIdle() }
        val now = center("Hello"); mouse { moveTo(now); press(); moveTo(Offset(now.x, 60f)); moveTo(Offset(now.x, 22f)); release() }
        assertEquals("Hello", root.children[0].props["text"]!!.jsonPrimitive.content); assertEquals("root/0", selected)
    }
    @Test fun aNewPartScrollsIntoView() = page("""{ "id": "a", "root": { "type": "column", "props": { "scroll": true }, "children": [ { "type": "spacer", "props": { "size": 1500 } } ] } }""") {
        playground.add("checkbox"); ui.waitForIdle(); ui.onNodeWithText("I agree").assertIsDisplayed()
    }
    @Test fun aNewPartScrollsIntoViewOnARealScreen() = page(samples.values.first { "Kettle & Leaf" in it }) {
        repeat(3) { n -> playground.add("checkbox"); ui.waitForIdle(); val at = ui.onAllNodesWithText("I agree").fetchSemanticsNodes().last().boundsInRoot; assertTrue(at.height > 0 && at.bottom <= 800f, "part $n is at $at") }
    }
    @Test fun droppingFromTheList() = page(simple) {
        val n = center("n is 0"); assertTrue(playground.over(n.x.toDouble(), n.y - 6.0)); assertTrue(playground.drop("checkbox")); ui.waitForIdle()
        assertEquals("checkbox", root.children[1].type); ui.onNodeWithText("I agree").assertExists(); assertEquals("root/1", selected)
        assertFalse(playground.over(-1.0, -1.0)); assertFalse(playground.drop("checkbox"))
        assertTrue(playground.add("divider")); assertEquals("divider", root.children[2].type); assertTrue(playground.act("remove")); assertEquals("text", root.children[2].type)
        set(text.dropLast(2)); assertFalse(playground.add("text"), "broken text is left alone")
    }
    @Test fun everySampleCanBeBuiltOn() = samples.forEach { (name, text) -> page(text) {
        assertTrue(playground.add("text"), name); ui.waitForIdle(); assertEquals(emptyList(), check(this.text).issues.filter { it.severity == "error" }, name)
        mouse { click(Offset(200f, 400f)) }; assertTrue(playground.kotlin().isNotEmpty())
    } }
}
