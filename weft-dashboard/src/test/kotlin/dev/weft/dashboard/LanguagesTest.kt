package dev.weft.dashboard

import dev.weft.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import kotlin.test.*

class LanguagesTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun JsonObject.go(step: String) = Languages.change(this, json(step))
    private val JsonObject.loose get() = Languages.parts(this)["loose"]!!.jsonArray.map { it.jsonPrimitive.content }
    private val JsonObject.missing get() = Languages.parts(this)["languages"]!!.jsonArray.associate { it.jsonObject["code"]!!.jsonPrimitive.content to it.jsonObject["missing"]!!.jsonPrimitive.int }
    private fun JsonObject.strings(code: String) = this["strings"]!!.jsonObject[code]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }

    private val screen = json("""{"id":"s","state":{"user":{"name":"Ada"},"n":2,"size":"Small","note":"Not shown"},"root":{"type":"column","children":[
        {"type":"text","props":{"text":"Hello {{user.name}}, it's {{ n > 1 ? 'late' : 'early' }}!","style":"titleLarge"},"a11y":{"label":"A greeting"}},
        {"type":"text","props":{"text":"{{n}}"}},{"type":"text","props":{"text":"€ 12"}},{"type":"codeBlock","props":{"text":"val x"}},{"type":"image","props":{"url":"https://a.b/Pic.png","alt":"A cup"}},
        {"type":"dropdown","props":{"bind":"size","label":"Size","options":["Small",{"label":"Large","value":"L"}],"rules":[{"rule":"required","message":"Choose one"}]}},
        {"type":"bulletList","props":{"items":["First","Second"]}},{"type":"bottomBar","props":{"bind":"n","items":[{"label":"Home","value":"home","icon":"home"}]}},
        {"type":"button","props":{"text":"Order"},"on":{"click":[{"do":"confirm","args":{"title":"Sure?","ok":"Yes","do":[{"do":"toast","args":{"text":"Order"}},{"do":"navigate","args":{"route":"done"}}]}},{"do":"request","args":{"url":"/x","body":{"text":"Raw"}},"catch":[{"do":"toast","args":{"text":"Failed"}}]}]}}
        ],"slots":{"header":{"type":"text","props":{"text":"Top"}}}}}""")

    @Test fun findsWhatPeopleRead() {
        assertEquals(listOf("Hello {{user.name}}, it's {{ n > 1 ? 'late' : 'early' }}!", "A greeting", "A cup", "Size", "Small", "Large", "Choose one", "First", "Second", "Home", "Order", "Sure?", "Yes", "Failed", "Top"), screen.loose)
        assertEquals(JsonNull, Languages.parts(screen)["base"]); assertEquals(409, assertFailsWith<Refused> { screen.go("""{"do":"add","language":"ur"}""") }.status)
    }
    @Test fun theScreenLooksTheSameAfterwards() = runTest {
        val after = screen.go("""{"do":"start","language":"en"}"""); assertEquals(emptyList(), after.loose); assertEquals(15, after.strings("en").size); assertEquals("Hello {name}, it's {value}!", after.strings("en")["hello_it_s"])
        fun shown(d: JsonObject, locale: String = "en"): List<Any?> {
            val s = WeftSession(Document.decode(d.toString()), WeftConfig(locale = locale), backgroundScope); val c = d["root"]!!.jsonObject["children"]!!.jsonArray
            fun at(i: Int, prop: String) = TreeResolver(s).resolve(WeftJson.decodeFromJsonElement(Node.serializer(), c[i]))!!.props[prop]
            return listOf(at(0, "text"), at(1, "text"), at(6, "items"), at(5, "options"), at(8, "text"))
        }
        assertEquals(shown(screen).filterIndexed { i, _ -> i != 3 }, shown(after).filterIndexed { i, _ -> i != 3 }); assertEquals(listOf(mapOf("label" to "Small", "value" to "Small"), mapOf("label" to "Large", "value" to "L")), shown(after)[3])
        val ur = after.go("""{"do":"add","language":"ur"}""").go("""{"do":"write","language":"ur","texts":{"order":"آرڈر","hello_it_s":"{value}، {name}","size":"  "}}"""); assertEquals(mapOf("en" to 0, "ur" to 13), ur.missing)
        assertEquals("late، Ada" to "آرڈر", shown(ur, "ur-PK").let { it[0] to it[4] }); assertEquals("Order", shown(ur, "fr")[4]); assertEquals("https://a.b/Pic.png", ur["root"]!!.jsonObject["children"]!!.jsonArray[4].jsonObject["props"]!!.jsonObject["url"]!!.jsonPrimitive.content)
        assertEquals(emptyList(), Linter().lint(Document.decode(after.toString())).filter { it.severity == Severity.Error && it !in Linter().lint(Document.decode(screen.toString())) })
    }
    @Test fun newTextsJoinTheList() {
        val one = json("""{"id":"s","root":{"type":"text","props":{"text":"Guten Tag"}}}""").go("""{"do":"start","language":"de"}"""); assertEquals("de", Languages.parts(one)["base"]!!.jsonPrimitive.content)
        val two = JsonObject(one.go("""{"do":"add","language":"tr"}""") + ("root" to json("""{"type":"column","children":[${one["root"]},{"type":"text","props":{"text":"Guten Tag"}},{"type":"text","props":{"text":"Guten, Tag"}}]}"""))); val three = two.go("""{"do":"start"}""")
        assertEquals(mapOf("guten_tag" to "Guten Tag", "guten_tag2" to "Guten, Tag"), three.strings("de")); assertEquals(listOf("de", "tr"), three["strings"]!!.jsonObject.keys.toList()); assertEquals("Guten Tag", Translator(mapOf("de" to mapOf("a" to "Guten Tag")), "fr").translate("a"))
        listOf("""{"do":"add","language":"tr"}""", """{"do":"add","language":"Turkish!"}""", """{"do":"remove","language":"de"}""", """{"do":"write","language":"de","texts":{"guten_tag":""}}""").forEach { s -> assertEquals(422, assertFailsWith<Refused>(s) { three.go(s) }.status) }
        assertEquals(setOf("de"), three.go("""{"do":"remove","language":"tr"}""")["strings"]!!.jsonObject.keys); assertEquals(400, assertFailsWith<Refused> { three.go("""{"do":"x"}""") }.status); assertEquals(409, assertFailsWith<Refused> { three.go("""{"do":"write","language":"fr"}""") }.status)
    }
    @Test fun pluralsCountOnce() {
        val s = json("""{"id":"s","root":{"type":"text","props":{"text":"{{t('cups', {count: 2})}}"}},"strings":{"en":{"cups.one":"1 cup","cups.other":"{count} cups"},"ja":{"cups.other":"{count}"},"ru":{}}}"""); assertEquals(mapOf("en" to 0, "ja" to 0, "ru" to 1), s.missing); assertEquals(emptyList(), s.loose)
    }
    @Test fun connectStillWorksOnATranslatedScreen() {
        val card = { title: String -> """{"type":"card","children":[{"type":"text","props":{"text":"$title"}},{"type":"text","props":{"text":"Add"}}]}""" }
        val shop = json("""{"id":"s","root":{"type":"column","children":[{"type":"text","props":{"text":"Mint"}},{"type":"column","children":[${card("Mint")},${card("Green")},${card("Black")}]}]}}""")
        val ur = shop.go("""{"do":"start","language":"en"}""").let { d -> json(d.toString().replaceFirst("t('mint')", "t('title')").replace("\"en\":{", "\"en\":{\"title\":\"Mint\",")) }.go("""{"do":"add","language":"ur"}""").go("""{"do":"write","language":"ur","texts":{"add":"شامل کریں","mint":"پودینہ","title":"عنوان"}}""")
        val parts = Languages.spelled(ur) { Wiring.parts(it) }; assertEquals(Wiring.parts(shop)["lists"], parts["lists"]); val list = parts["lists"]!!.jsonArray.single().jsonObject
        val live = Languages.spelled(ur) { Wiring.connect(it, json("""{"do":"list","at":${list["at"]},"from":${list["from"]},"url":"/teas","id":"id","shows":["name",""]}""")) }
        assertEquals(mapOf("title" to "Mint", "add" to "Add"), live.strings("en").filterKeys { it != "mint" }, "examples need no translation"); assertFalse("mint" in live.strings("en")); assertEquals(setOf("title", "add"), live.strings("ur").keys)
        val text = live.toString(); assertTrue("t('title')" in text && "t('add')" in text && ".name}}" in text, text); assertTrue(text.none { it in '\u2061'..'\u2064' })
    }
}
