package dev.weft.server

import dev.weft.core.*
import kotlinx.serialization.json.*
import kotlin.test.*

class SharedPartsTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private val clip = json("""{"weft":"part","node":{"type":"row","id":"top","children":[{"type":"text","props":{"text":"Tea shop"}},{"type":"text","props":{"text":"{{t('hello')}} {{cups}}"}},{"type":"lottie","props":{"name":"cup"}}]},
        "state":{"cups":2},"animations":{"cup":"{}"},"strings":{"en":{"hello":"Hello"},"de":{"hello":"Hallo"}}}""")
    private fun pack(clip: JsonObject = this.clip, old: SharedPart? = null, picks: List<SharedParts.Pick> = listOf(SharedParts.Pick("/0", "text", "Title")), keep: Set<String> = emptySet(), id: String = "header") =
        SharedParts.pack(id, "Header", clip, picks, keep, old, "ann", 1)
    private fun screen(vararg parts: SharedPart, more: String = "") = json("""{"schema":1,"id":"home"$more,"root":{"type":"column","children":[${parts.joinToString(",") { SharedParts.use(it).toString() }}]}}""")
    private fun with(d: JsonObject, i: Int = 0) = d.getValue("root").jsonObject.getValue("children").jsonArray[i].jsonObject.getValue("props").jsonObject["with"]?.jsonObject

    @Test fun packsWithOwnNames() {
        val p = pack(); val text = p.node.toString()
        assertEquals(listOf("title"), p.fields.map { it.name }); assertEquals("Tea shop", p.fields[0].default.jsonPrimitive.content)
        assertTrue("{{title}}" in text && "t('shared:header.hello')" in text && "\"shared:header.cup\"" in text && "header-top" in text, text)
        assertEquals(setOf("shared:header.hello"), p.needs.getValue("strings").getValue("de").jsonObject.keys)
    }

    @Test fun refreshFillsAScreenThatLints() {
        val lib = mapOf("header" to pack()); val out = SharedParts.refresh(screen(lib.getValue("header")), lib)
        assertEquals(out, SharedParts.refresh(out, lib)); assertEquals(2, out.getValue("state").jsonObject.getValue("cups").jsonPrimitive.int)
        assertEquals(emptyList(), Linter().lint(Document.decode(out.toString())).filter { it.severity == Severity.Error })
    }

    @Test fun updatesKeepWhatAScreenChose() {
        val one = pack(); val lib = mapOf("header" to one); var a = SharedParts.refresh(screen(one), lib); val b = SharedParts.refresh(JsonObject(screen(one) + ("state" to json("""{"cups":9}"""))), lib)
        a = json(a.toString().replace("\"with\":{\"title\":\"Tea shop\"}", "\"with\":{\"title\":\"Basket\"}"))
        val edited = SharedParts.refresh(screen(one), lib); val node = edited.getValue("templates").jsonObject.getValue("shared:header")
        val next = pack(json("""{"weft":"part","node":$node,"state":{"cups":5},"strings":${edited["strings"]},"animations":${edited["animations"]}}"""), one, emptyList(), setOf("title"))
        assertEquals(one.node, next.node); assertEquals(2, next.version)
        val now = mapOf("header" to next); val a2 = SharedParts.refresh(a, now)
        assertEquals("Basket", with(a2)!!["title"]!!.jsonPrimitive.content)
        assertEquals(5, a2["state"]!!.jsonObject["cups"]!!.jsonPrimitive.int, "an untouched value follows"); assertEquals(9, SharedParts.refresh(b, now)["state"]!!.jsonObject["cups"]!!.jsonPrimitive.int, "someone's own stays")
    }

    @Test fun droppedFieldGoesBackToPlainText() {
        val one = pack(); val next = pack(json("""{"weft":"part","node":${one.node}}"""), one, emptyList(), emptySet())
        assertTrue("Tea shop" in next.node.toString()); assertTrue(next.fields.isEmpty())
        assertNull(with(SharedParts.refresh(screen(one), mapOf("header" to next))))
    }

    @Test fun nestedAndLeftovers() {
        val inner = pack(); val outer = pack(json("""{"weft":"part","node":{"type":"column","children":[${SharedParts.use(inner)}]},"templates":{"shared:header":${inner.node}}}"""), picks = emptyList(), id = "page")
        assertTrue(outer.needs.isEmpty()); val lib = mapOf("header" to inner, "page" to outer)
        val d = SharedParts.refresh(screen(outer), lib); assertEquals(setOf("shared:header", "shared:page"), d["templates"]!!.jsonObject.keys)
        assertTrue(SharedParts.contains("page", "header", lib)); assertFalse(SharedParts.contains("header", "page", lib))
        val empty = SharedParts.refresh(JsonObject(d + ("root" to json("""{"type":"column"}"""))), lib); assertNull(empty["templates"]); assertNull(empty["strings"]); assertNull(empty["animations"])
    }

    @Test fun unknownOnesStay() { val d = SharedParts.refresh(screen(pack()), mapOf("header" to pack())); assertEquals(d, SharedParts.refresh(d, emptyMap())) }

    @Test fun detachPutsValuesIn() {
        val node = json("""{"type":"text","if":"title != ''","props":{"text":"{{title}}","label":"Hi {{title}}!","x":"{{upper(title)}}","y":"{{item.title}}"}}""")
        val out = SharedParts.detach(node, json("""{"title":"Ann's"}""")); val p = out["props"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        assertEquals(mapOf("text" to "Ann's", "label" to "Hi Ann's!", "x" to "{{upper('Ann\\'s')}}", "y" to "{{item.title}}"), p); assertEquals("'Ann\\'s' != ''", out["if"]!!.jsonPrimitive.content)
        assertEquals("{{user.name}}", SharedParts.detach(node, json("""{"title":"{{user.name}}"}"""))["props"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun refusesAGoneText() { assertFailsWith<IllegalArgumentException> { pack(picks = listOf(SharedParts.Pick("/7", "text", "X"))) } }
}
