package playground

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*
import kotlin.test.*

class SharedTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private val screen = json("""{"schema":1,"id":"home","state":{"cups":2},"strings":{"en":{"hi":"Hi"}},"root":{"type":"column","children":[
        {"type":"card","children":[{"type":"text","props":{"text":"Tea shop","style":"titleLarge"}},{"type":"text","props":{"text":"{{t('hi')}} {{cups}}"}},{"type":"button","props":{"text":"Buy"}}]},{"type":"text","props":{"text":"End"}}]}}""")
    private fun know(vararg p: SharedPart) = learnShared(WeftJson.encodeToString(ListSerializer(SharedPart.serializer()), p.toList()))
    @AfterTest fun clean() = know()
    private fun made(): SharedPart {
        val s = assertNotNull(shareOf(screen, "root/0", null)); val t = s.getValue("texts").jsonArray.map { it.jsonObject }
        assertEquals(listOf("Title", "Text", "Button"), t.map { it.getValue("label").jsonPrimitive.content })
        return SharedParts.pack("header", "Header", s.getValue("clip").jsonObject, listOf(SharedParts.Pick("/0", "text", "Title")), emptySet(), null, "ann", 1).also { know(it) }
    }
    private fun texts(d: JsonObject) = Linter().lint(Document.decode(d.toString())).filter { it.severity == Severity.Error }

    @Test fun aPartBecomesOnePart() {
        made(); val e = assertNotNull(replaceShared(screen, "root/0", "header")); assertEquals(emptyList(), texts(e.json)); assertNull(shareOf(screen, "root", null))
        val marked = mark(Document.decode(e.text)); val use = marked.root.children[0]; val inside = marked.templates.getValue(use.props.getValue("template").jsonPrimitive.content)
        assertEquals("root/0", placeOf(inside)); assertTrue(inside.children.none { placeOf(it) != null })
        val open = mark(Document.decode(e.text), "header"); assertEquals("template:shared:header/0", placeOf(open.templates.getValue("shared:header").children[0]))
        assertEquals(listOf("root", "root/0", "root/1"), outline(e.json).map { it.jsonObject.getValue("place").jsonPrimitive.content }); assertEquals(6, outline(e.json, "header").size + 0 - 1)
        val form = describe(e.json, "root/0")!!; assertEquals("Header", form.getValue("shared").jsonObject.getValue("name").jsonPrimitive.content); assertEquals(0, form.getValue("fields").jsonArray.size)
    }
    @Test fun itsOwnWordsStayAndDetachKeepsTheLook() {
        made(); val e = setShared(replaceShared(screen, "root/0", "header")!!.json, "root/0", "title", JsonPrimitive("Basket"))!!; val d = detachShared(e.json, "root/0")!!
        assertEquals("Basket", d.json.node("root/0/0")!!.getValue("props").jsonObject.getValue("text").jsonPrimitive.content); assertEquals("{{t('hi')}} {{cups}}", d.json.node("root/0/1")!!.getValue("props").jsonObject.getValue("text").jsonPrimitive.content.replace("header.", ""))
        assertNull(d.json["templates"]); assertEquals(emptyList(), texts(d.json)); assertFalse("shared:" in d.text)
    }
    @Test fun oneThatTheProjectLostCanStillBeDetached() { made(); val e = replaceShared(screen, "root/0", "header")!!; know(); val d = detachShared(e.json, "root/0")!!; assertEquals(emptyList(), texts(d.json)); assertFalse("shared:header\"" in d.text, d.text) }
    @Test fun aBarGoesToItsPlace() {
        know(SharedParts.pack("bar", "Bar", json("""{"weft":"part","node":{"type":"topBar","props":{"title":"Tea"}}}"""), emptyList(), emptySet(), null, "ann", 1)); val e = insertShared(screen, "root", 0, "bar")!!
        assertEquals("root/@topBar", e.selected); assertEquals(emptyList(), texts(e.json))
    }
}
