package playground

import androidx.compose.ui.geometry.*
import dev.weft.core.*
import kotlinx.serialization.json.*
import kotlin.test.*

class BuildTest {
    private val source = Json.parseToJsonElement("""{ "id": "a", "mine": [1, null], "state": { "text": "x" }, "root": { "type": "column", "keep": true, "children": [
        { "type": "text", "props": { "text": "One" } },
        { "type": "row", "children": [ { "type": "text", "props": { "text": "Left" } }, { "type": "text", "props": { "text": "Right" } } ] },
        { "type": "card", "id": "c", "children": [ { "type": "button", "id": "b", "props": { "text": "Go" }, "on": { "click": [ { "do": "focus", "args": { "id": "b" } } ] } } ] }
    ] } }""").jsonObject
    private fun Edited.texts(at: String) = (json.node(at)?.get("children") as? JsonArray).orEmpty().map { c -> (c.jsonObject["props"] as? JsonObject)?.get("text")?.jsonPrimitive?.content ?: c.jsonObject.getValue("type").jsonPrimitive.content }
    private fun clean(e: Edited): Edited { assertFalse("@" in e.text.replace("@top", ""), e.text); assertEquals(source["mine"], e.json["mine"]); Document.decode(e.text); return e }

    @Test fun movesBetweenLayouts() {
        val e = clean(assertNotNull(move(source, "root/0", "root/1", 1)))
        assertEquals(listOf("row", "card"), e.texts("root")); assertEquals(listOf("Left", "One", "Right"), e.texts("root/0")); assertEquals("root/0/1", e.selected)
        assertTrue("\"keep\"" in e.text)
        assertNull(move(source, "root/1", "root/1", 0)); assertNull(move(source, "root/1", "root/1/0", 0)); assertNull(move(source, "root", "root/1", 0))
        assertEquals(source, move(source, "root/1", "root", 1)!!.json); assertEquals(source, move(source, "root/1", "root", 2)!!.json, "next to itself changes nothing")
        val empty = clean(move(source, "root/2/0", "root", 0)!!); assertNull(empty.json.node("root/3")!!["children"])
    }
    @Test fun aScreenKeepsOnlyTheIconsItUses() {
        fun doc(root: String, icons: String = "{}") = Json.parseToJsonElement("""{ "id": "a", "icons": $icons, "root": $root }""").jsonObject
        fun icon(name: String) = """{ "type": "icon", "props": { "name": "$name" } }"""
        fun JsonObject.icons() = (this["icons"] as? JsonObject)?.keys.orEmpty()
        val star = buildJsonObject { put("starOutlined", "M1 1Z") }; val first = withIcons(doc(icon("starOutlined")), doc(icon("star")), star); assertEquals(setOf("starOutlined"), first.icons())
        assertEquals(setOf("cart"), withIcons(JsonObject(first + ("root" to doc(icon("cart")).getValue("root"))), first, buildJsonObject { put("cart", "M2 2Z") }).icons(), "the one it replaces goes")
        assertNull(withIcons(JsonObject(first + ("root" to doc(icon("home")).getValue("root"))), first, JsonObject(emptyMap()))["icons"], "a built-in icon needs none")
        // Written by hand and not used yet, or used in an expression.
        assertEquals(setOf("mine", "on"), withIcons(doc(icon("home"), """{"mine":"M3 3Z","on":"M4 4Z"}"""), doc(icon("{{x ? 'on' : 'home'}}"), """{"mine":"M3 3Z","on":"M4 4Z"}""").let { JsonObject(it - "root") }, JsonObject(emptyMap())).icons())
    }
    @Test fun nudgesAndRemoves() {
        assertEquals(listOf("row", "One", "card"), clean(nudge(source, "root/0", 1)!!).texts("root")); assertEquals("root/1", nudge(source, "root/0", 1)!!.selected)
        assertEquals(listOf("One", "card", "row"), clean(nudge(source, "root/2", -1)!!).texts("root")); assertNull(nudge(source, "root/0", -1)); assertNull(nudge(source, "root/2", 1))
        val e = clean(remove(source, "root/1")!!); assertEquals(listOf("One", "card"), e.texts("root")); assertEquals("root", e.selected); assertNull(remove(source, "root")); assertNull(remove(source, "root/9"))
    }
    @Test fun copiesGetTheirOwnIds() {
        val e = clean(duplicate(source, "root/2")!!); assertEquals("root/3", e.selected)
        val copy = Document.decode(e.text).root.children[3]; assertEquals("c2", copy.id); assertEquals("b2", copy.children[0].id); assertEquals("b2", copy.children[0].on.getValue("click")[0].args["id"]!!.jsonPrimitive.content)
        assertEquals(emptyList(), check(e.text).issues.filter { it.severity == "error" })
    }
    @Test fun everyStarterIsClean() {
        val empty = Json.parseToJsonElement("""{ "id": "a", "root": { "type": "column" } }""").jsonObject
        starters.filterValues { s -> s.node { it }.type !in setOf("topBar", "bottomBar", "fab") }.forEach { (id, s) ->
            val once = insert(empty, "root", 0, s); assertEquals("root/0", once.selected, id); val twice = insert(once.json, "root", 0, s)
            assertEquals(emptyList(), check(twice.text).issues, id); assertEquals(2, twice.json.node("root")!!["children"]!!.jsonArray.size)
            assertNotNull(describe(twice.json, "root/0"), id)
        }
        Catalog.Default.components.values.flatMap { it.slots }.toSet().forEach { slot ->
            val e = insertSlot(insert(empty, "root", 0, starters.getValue("listItem")).json, "root/0", slot)!!
            assertEquals("root/0/@$slot", e.selected); assertEquals(emptyList(), check(e.text).issues, slot)
        }
    }
    @Test fun barsGoIntoTheFrameAroundTheScreen() {
        val once = insert(source, "root", 1, starters.getValue("topBar")); assertEquals("root/@topBar", once.selected); assertEquals("scaffold", once.json.node("root")!!["type"]!!.jsonPrimitive.content)
        assertEquals(source["root"], once.json.node("root/0"), "the screen itself stays as it was")
        val twice = insert(once.json, "root/0", 0, starters.getValue("floatingBar")); assertEquals("root/@bottomBar", twice.selected); assertNotNull(twice.json.node("root/@topBar")); assertEquals("column", twice.json.node("root/0")!!["type"]!!.jsonPrimitive.content)
        assertEquals(emptyList(), check(twice.text).issues.filter { it.severity == "error" })
    }
    @Test fun starterStateIsNewEachTime() {
        val e = clean(insert(source, "root", 3, starters.getValue("textField"))); assertEquals(setOf("text", "text2"), e.json["state"]!!.jsonObject.keys)
        assertEquals("text2", e.json.node("root/3")!!["props"]!!.jsonObject["bind"]!!.jsonPrimitive.content)
    }
    @Test fun picturesGoWhereTheyWereMeantTo() {
        val empty = Json.parseToJsonElement("""{ "id": "a", "mine": [1, null], "root": { "type": "column", "children": [{ "type": "avatar", "props": { "name": "Ada" } }] } }""").jsonObject
        fun Edited.props(place: String) = json.node(place)!!["props"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        assertEquals(mapOf("name" to "Ada", "url" to "https://a.b/1.png"), clean(picture(empty, "root/0", null, "ada", "https://a.b/1.png")).props("root/0"))
        val sample = insert(empty, "root", 0, starters.getValue("image")); val at = sample.selected!!; assertEquals("ada", clean(picture(sample.json, at, null, "ada", "https://a.b/1.png")).props(at)["alt"])
        val dropped = clean(picture(empty, "root/0", "root" to 1, "green-tea", "https://a.b/2.png")); assertEquals("root/1", dropped.selected); assertEquals("green tea", dropped.props("root/1")["alt"]); assertEquals("https://a.b/2.png", dropped.props("root/1")["url"])
        assertEquals("image", clean(picture(empty, null, null, "x", "https://a.b/2.png")).let { it.json.node(it.selected!!)!!["type"]!!.jsonPrimitive.content })
    }
    @Test fun anExampleAnswersForEveryId() {
        val replies = Json.parseToJsonElement("""{"GET /teas/{{urlEncode(env.params.id)}}":1,"GET /teas/new":2,"GET /a.b":3}""").jsonObject
        assertEquals(listOf("1", "1", "2", null, null, null), listOf("GET /teas/7", "GET /teas/", "GET /teas/new", "GET /teas/7/more", "POST /teas/7", "GET /aXb").map { replyTo(it, replies)?.toString() }); assertNull(replyTo("GET /x", null))
    }
    @Test fun importedAnimationsAreKeptOnceAndCleanedUp() {
        fun Edited.names() = json["animations"]!!.jsonObject.keys
        val empty = Json.parseToJsonElement("""{ "id": "a", "mine": [1, null], "root": { "type": "column" } }""").jsonObject
        val one = clean(animate(empty, null, null, "cat", "{}")!!); assertEquals(setOf("cat"), one.names()); assertEquals("root/0", one.selected); assertEquals("cat", one.json.node("root/0")!!["props"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val swapped = clean(animate(one.json, "root/0", null, "dog", "[]")!!); assertEquals(setOf("dog"), swapped.names(), "nothing plays the cat now")
        val two = clean(duplicate(one.json, "root/0")!!); assertEquals(setOf("cat", "dog"), clean(animate(two.json, "root/1", null, "dog", "[]")!!).names(), "the first still plays it")
        val again = clean(animate(one.json, null, "root" to 0, "other", "{}")!!); assertEquals(setOf("cat"), again.names(), "the same file once"); assertEquals("root/0", again.selected)
        assertEquals(setOf("cat", "cat2"), clean(animate(one.json, null, "root" to 0, "cat", "[]")!!).names())
        fun Edited.alt() = json.node("root/0")!!["props"]!!.jsonObject["alt"]!!.jsonPrimitive.content
        assertEquals("dog", swapped.alt(), "the description follows the animation")
        val own = change(one.json, "root/0", "props", "alt", JsonPrimitive("Our cat"))!!; assertEquals("Our cat", animate(own.json, "root/0", null, "dog", "[]")!!.alt(), "one that someone wrote stays")
        val linked = change(one.json, "root/0", "props", "url", JsonPrimitive("https://a.b/c.json"))!!; assertNull(animate(linked.json, "root/0", null, "x", "[]")!!.json.node("root/0")!!["props"]!!.jsonObject["url"])
        val chosen = change(two.json, "root/1", "props", "name", JsonPrimitive("{{which}}"))!!; assertEquals(setOf("cat", "x"), animate(chosen.json, "root/0", null, "x", "[]")!!.names(), "an expression may still name it")
    }
    @Test fun aLonelyRootIsWrapped() {
        val one = Json.parseToJsonElement("""{ "id": "a", "root": { "type": "text", "props": { "text": "Hi" } } }""").jsonObject
        assertEquals(listOf("Hi", "New text"), insert(one, "root", 1, starters.getValue("text")).texts("root")); assertEquals(listOf("New text", "Hi"), insert(one, "root", 0, starters.getValue("text")).texts("root"))
    }
    @Test fun framesPassPartsOn() {
        val framed = Json.parseToJsonElement("""{ "id": "a", "root": { "type": "scaffold", "children": [ { "type": "column", "children": [ { "type": "text", "props": { "text": "Hi" } } ] } ] } }""").jsonObject
        assertEquals("root/0" to 1, afterSelection(framed, null)); assertEquals("root/0" to 1, afterSelection(framed, "root/0/0"))
        val top = insertSlot(framed, "root", "topBar")!!; assertEquals("root/@topBar", top.selected); assertEquals("root/0" to 1, afterSelection(top.json, "root/@topBar"))
        assertNull(remove(top.json, "root/@topBar")!!.json.node("root")!!["slots"])
        assertEquals("root/0", dropAt(framed, listOf(Spot("root", Rect(0f, 0f, 300f, 600f)), Spot("root/0", Rect(0f, 0f, 300f, 20f))), Offset(50f, 500f))?.parent)
    }
    @Test fun changesOneThing() {
        val e = clean(change(source, "root/0", "props", "size", JsonPrimitive(20))!!); assertEquals("""{"text":"One","size":20}""", e.json.node("root/0")!!["props"].toString())
        assertNull(change(e.json, "root/1", "modifier", "padding", JsonPrimitive(4))!!.let { change(it.json, "root/1", "modifier", "padding", null) }!!.json.node("root/1")!!["modifier"])
        val form = describe(source, "root/0")!!; assertEquals("text", form["fields"]!!.jsonArray[0].jsonObject["name"]!!.jsonPrimitive.content); assertNull(describe(source, "root/7"))
    }

    private val spots = listOf(
        Spot("root", Rect(0f, 0f, 300f, 600f)), Spot("root/0", Rect(0f, 0f, 300f, 100f)), Spot("root/1", Rect(0f, 110f, 300f, 210f)), Spot("root/1/0", Rect(0f, 110f, 100f, 210f)), Spot("root/1/1", Rect(110f, 110f, 210f, 210f)),
        Spot("root/2", Rect(0f, 220f, 300f, 400f)), Spot("root/2/0", Rect(10f, 240f, 90f, 280f)),
    )
    private fun at(x: Float, y: Float, moving: String? = null) = dropAt(source, spots, Offset(x, y), 1f, moving)?.let { it.parent to it.index }
    @Test fun findsThePlaceUnderThePointer() {
        assertEquals("root/1/1", pick(spots, Offset(150f, 150f))); assertEquals("root", pick(spots, Offset(150f, 500f))); assertNull(pick(spots, Offset(-5f, 0f)))
        assertEquals("root" to 0, at(50f, 20f)); assertEquals("root" to 1, at(50f, 80f)); assertEquals("root" to 3, at(50f, 550f))
        assertEquals("root/1" to 0, at(20f, 150f)); assertEquals("root/1" to 1, at(90f, 150f)); assertEquals("root/1" to 2, at(280f, 150f))
        assertEquals("root" to 1, at(250f, 113f), "the edge of a row is outside it"); assertEquals("root" to 2, at(250f, 207f))
        assertEquals("root/2" to 1, at(200f, 350f)); assertEquals("root" to 2, at(200f, 380f, moving = "root/2"), "a part cannot go into itself")
        assertEquals("root" to 0, dropAt(source, emptyList(), Offset(5f, 5f))?.let { it.parent to 0 })
    }
    @Test fun marksEveryNodeOnce() {
        val doc = Document.decode(source.toString()); val seen = mutableListOf<String>(); mark(doc).root.walk { seen += placeOf(it)!! }
        assertEquals(listOf("root", "root/0", "root/1", "root/1/0", "root/1/1", "root/2", "root/2/0"), seen); seen.forEach { assertNotNull(source.node(it), it) }
    }
}
