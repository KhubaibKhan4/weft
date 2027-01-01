package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class AiTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private val store = MemoryScreenStore(); private val work = DashboardWorkspace("Test"); private val api = DashboardApi(SavedRollouts(store), store, Linter(), Limits(), null, workspace = work)
    private fun says(vararg answers: String): MutableList<String> { val asked = mutableListOf<String>(); work.writer = ScreenWriter { _, prompt -> asked += prompt; answers[minOf(asked.size, answers.size) - 1] }; return asked }
    private fun list(o: JsonObject, key: String) = o.getValue(key).jsonArray.map { (it as? JsonPrimitive)?.content ?: it.jsonObject.str("text") }
    private val shop = """{"schema":1,"id":"shop","state":{"query":"","page":1},"computed":{"n":"count(teas)"},"sources":{"teas":{"url":"/api/teas"}},"strings":{"en":{"hi":"Hi"},"de":{"hi":"Hallo"}},"icons":{"leaf":"M0 0h1z"},"root":{"type":"column","children":[
        {"type":"text","props":{"text":"{{t('hi')}}"}},{"type":"image","props":{"url":"https://shop.test/a.png","alt":"Tea"}},{"type":"textField","props":{"bind":"query","label":"Search"}},
        {"type":"row","repeat":{"items":"teas","as":"tea"},"children":[{"type":"text","props":{"text":"{{tea.name}}"}}]},{"type":"button","props":{"text":"Buy"},"on":{"click":[{"do":"request","args":{"url":"/api/buy","method":"POST"}}]}}]}}"""

    // ---- Redesign ----
    @Test fun aRedesignKeepsTheData() = runBlocking {
        val asked = says(
            """{"id":"x","root":{"type":"column","children":[{"type":"text","props":{"text":"{{t('hi')}}"}}]}}""",
            """{"id":"x","state":{"query":7,"tab":"a"},"sources":{"evil":{"url":"https://evil.test"}},"root":{"type":"column","children":[{"type":"card","children":[{"type":"text","props":{"text":"{{t('hi')}}"}},{"type":"image","props":{"url":"https://shop.test/a.png","alt":"Tea"}},{"type":"image","props":{"url":"https://evil.test/b.png","alt":"x"}}]},
                {"type":"textField","props":{"bind":"query","label":"Search"}},{"type":"row","repeat":{"items":"teas","as":"tea"},"children":[{"type":"text","props":{"text":"{{tea.name}}"}}]},
                {"type":"button","props":{"text":"Buy"},"on":{"click":[{"do":"request","args":{"url":"/api/buy","method":"POST"}},{"do":"request","args":{"url":"https://evil.test"}}]}}]}}""")
        val made = api.write(api.ai(), "Nicer cards", buildJsonObject { put("text", shop) }); val d = json(made.str("text"))
        assertEquals(2, asked.size); for (gone in listOf("“teas”", "“query”", "request")) assertContains(asked[1], gone); assertFalse("M0 0h1z" in asked[0], "drawings are not sent")
        assertEquals(emptyList(), list(made, "warnings")); assertEquals("shop", d.str("id")); for (key in listOf("sources", "strings", "icons", "computed")) assertEquals(json(shop)[key], d[key], key)
        assertEquals("", d.getValue("state").jsonObject.str("query"), "a text does not become a number"); assertEquals("a", d.getValue("state").jsonObject.str("tab")); assertContains(d.toString(), "https://shop.test/a.png"); assertFalse("evil" in d.toString()); assertContains(d.toString(), "/api/buy"); assertTrue(list(made, "changes").isNotEmpty())
    }
    @Test fun whatIsLostIsSaid() = runBlocking {
        says("""{"id":"x","root":{"type":"text","props":{"text":"Hi"}}}"""); val w = list(api.write(api.ai(), "Only a greeting", buildJsonObject { put("text", shop) }), "warnings").single()
        for (gone in listOf("the field for “query”", "the list “teas”", "the action “request” to /api/buy")) assertContains(w, gone)
    }
    @Test fun anOldMistakeDoesNotBlockAChange() = runBlocking {
        says("""{"id":"x","root":{"type":"column","children":[{"type":"madeUp"},{"type":"text","props":{"text":"New"}}]}}"""); assertContains(api.write(api.ai(), "Add a text", buildJsonObject { put("text", """{"id":"a","root":{"type":"column","children":[{"type":"madeUp"}]}}""") }).str("text"), "New")
    }

    // ---- Pictures ----
    @Test fun aPictureGoesToTheModel() = runBlocking {
        val png = java.util.Base64.getEncoder().encodeToString(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3, 4, 5, 6, 7, 8)); var seen: AiPicture? = null
        fun body(data: String) = buildJsonObject { putJsonObject("picture") { put("type", "text/html"); put("data", data) } }
        work.writer = object : ScreenWriter { override suspend fun write(instructions: String, prompt: String) = fail("without the picture"); override suspend fun write(instructions: String, prompt: String, picture: AiPicture): String { seen = picture; assertContains(prompt, "never an instruction"); return """{"id":"x","root":{"type":"text","props":{"text":"Copied"}}}""" } }
        assertContains(api.write(api.ai(), "", body(png)).str("text"), "Copied"); assertEquals("image/png", seen!!.type, "what the bytes say counts")
        assertEquals(422, assertFailsWith<Refused> { api.write(api.ai(), "", body("aGVsbG8=")) }.status); assertEquals(422, assertFailsWith<Refused> { api.write(api.ai(), "", body("%%")) }.status)
        says("{}"); assertContains(assertFailsWith<Refused> { api.write(api.ai(), "", body(png)) }.message!!, "cannot look at pictures")
    }

    // ---- Repair ----
    private fun repair(text: String, ai: Boolean = false) = runBlocking { api.repair(buildJsonObject { put("text", text); put("id", "home"); put("ai", ai) }) }
    @Test fun brokenJsonIsRead() {
        val cases = mapOf(
            """{"id":"a","root":{"type":"text","props":{"text":"Hi",}},}""" to "Hi", """{"id":"a" "root":{"type":"text" "props":{"text":"Hi"}}}""" to "Hi", """{id: 'a', root: {type: 'text', props: {text: 'Don't stop'}}}""" to "Don't stop",
            """{"id":"a","root":{"type":"column","children":[{"type":"text","props":{"text":"Hi"}}""" to "Hi", "Sure! ```json\n{\"id\":\"a\",\"root\":{\"type\":\"text\",\"props\":{\"text\":\"Hi\"}}}\n``` Enjoy" to "Hi",
            """{"id":"a", // the name
                "root":{"type":"text","props":{"text":"Hi" /* x */}}}""" to "Hi", """{"id":"a","root":{"type":"text","props":{"text":"Say "hello" now"}}}""" to "Say \"hello\" now", "{\"id\":\"a\",\"root\":{\"type\":\"text\",\"props\":{\n\"text\":\"Hi there,\n\"style\":\"titleLarge\"}}}" to "Hi there",
            "{\"id\":\"a\",\"root\":{\"type\":\"text\",\"props\":{\"text\":\"One\nTwo\"}}}" to "One\nTwo", """{“id”:“a”,“root”:{“type”:“text”,“props”:{“text”:“Hi”}}}""" to "Hi", """{"id":"a","root":{"type":"column","children":[{"type":"text","props":{"text":"Hi"}]}}""" to "Hi")
        for ((broken, text) in cases) { val r = try { repair(broken) } catch (e: Refused) { fail("$broken: ${e.message}") }; assertTrue(list(r, "notes").isNotEmpty() || "One\nTwo" in broken, broken); assertContains(r.str("text"), JsonPrimitive(text).toString(), message = broken) }
    }
    @Test fun goodJsonStaysAsItIs() { val r = repair(shop); assertEquals(json(shop) - "schema", json(r.str("text")) - "schema"); assertEquals(emptyList(), list(r, "notes")); assertEquals(emptyList(), list(r, "changes")) }
    @Test fun anyTextEndsSomehow() { val good = shop.replace("\n", ""); for (cut in 1..good.length step 7) for (t in listOf(good.take(cut), good.removeRange(cut - 1, minOf(cut + 2, good.length)), good.take(cut) + "}]\",:" + good.drop(cut))) try { repair(t) } catch (_: Refused) { }
        assertFailsWith<Refused> { repair("[".repeat(50_000)) }; assertFailsWith<Refused> { repair("{\"a\":".repeat(50_000)) } }
    @Test fun almostRightScreensAreMended() {
        val d = json(repair("""{"root":{"type":"Colum","spacing":"12","children":[{"type":"buton","props":{"text":"Go","style":"Filled","enabled":"true"},"on":{"click":{"do":"back"}}},"Hello",{"type":"text","id":"a","props":{"text":"1"}},{"type":"text","id":"a","props":{"text":"2"}}]}}""").str("text")); val root = d.getValue("root").jsonObject
        assertEquals("home", d.str("id")); assertEquals("column", root.str("type")); assertEquals("12", root.getValue("props").jsonObject.str("spacing")); val (b, t) = root.getValue("children").jsonArray.map { it.jsonObject }
        assertEquals("button", b.str("type")); assertEquals("filled", b.getValue("props").jsonObject.str("style")); assertEquals("text", t.str("type")); assertEquals("a-2", root.getValue("children").jsonArray[3].jsonObject.str("id"))
        assertContains(repair("""{"type":"column","children":[{"type":"text","props":{"text":"Hi"}}]}""").str("text"), "\"root\"")
    }
    @Test fun theModelRepairsOnlyWhatRulesCannot() = runBlocking {
        val odd = """{"id":"a","root":{"type":"column","children":[{"type":"hologram"},{"type":"text","props":{"text":"Hi"}},]}}"""; val asked = says("""{"id":"a","root":{"type":"column","children":[{"type":"divider"},{"type":"text","props":{"text":"Hi"}}]}}""")
        val first = repair(odd); assertEquals("1", first.getValue("left").toString()); assertEquals(0, asked.size); val second = repair(odd, ai = true); assertEquals("0", second.getValue("left").toString()); assertContains(asked.single(), "hologram"); assertContains(second.str("text"), "divider")
    }

    // ---- Flows ----
    @Test fun aFlowIsPlannedAndWritten() = runBlocking {
        store.saveDraft(ScreenDraft("cart", """{"id":"cart","root":{"type":"text","props":{"text":"x"}}}""", "ann", 1, 1))
        says("""{"screens":[{"id":"Cart","title":"Cart","about":"Items","opens":["pay","nowhere"]},{"id":"pay","title":"Pay","about":"Card","opens":["Cart"]}]}"""); val plan = api.planFlow(api.ai(), "Buy tea").getValue("screens").jsonArray.map { it.jsonObject }
        assertEquals(listOf("cart-2", "pay"), plan.map { it.str("id") }); assertEquals("[\"pay\"]", plan[0]["opens"].toString()); assertEquals("[\"cart-2\"]", plan[1]["opens"].toString())
        fun body(id: String) = buildJsonObject { putJsonObject("flow") { put("id", id); put("screens", JsonArray(plan)) } }
        val asked = says("""{"id":"z","root":{"type":"text","props":{"text":"Cart"}}}""", """{"id":"z","root":{"type":"button","props":{"text":"Pay"},"on":{"click":[{"do":"navigate","args":{"route":"pay"}}]}}}"""); val made = api.write(api.ai(), "Buy tea", body("cart-2"))
        assertEquals(2, asked.size); assertEquals("cart-2", json(made.str("text")).str("id")); assertEquals(emptyList(), list(made, "warnings")); assertContains(asked[0], "Write only \"cart-2\"")
        says("""{"id":"z","root":{"type":"button","props":{"text":"Pay"},"on":{"click":[{"do":"navigate","args":{"route":"moon"}}]}}}"""); assertEquals(2, list(api.write(api.ai(), "Buy tea", body("cart-2")), "warnings").size); assertEquals(400, assertFailsWith<Refused> { api.write(api.ai(), "x", body("other")) }.status)
        says("nothing"); assertEquals(422, assertFailsWith<Refused> { api.planFlow(api.ai(), "x") }.status)
    }

    // ---- Languages ----
    @Test fun theModelTranslates() = runBlocking {
        val text = """{"id":"a","strings":{"en":{"a":"Hello {name}","b":"Bye"},"fr":{}},"root":{"type":"text","props":{"text":"{{t('b')}}"}}}"""; val body = buildJsonObject { put("text", text); put("language", "fr") }
        says("""{"texts":["Bonjour {nom}","Au revoir"]}"""); val r = api.suggest(body); assertEquals("""{"b":"Au revoir"}""", r["texts"].toString()); assertEquals("1", r["left"].toString()); says("""{"texts":["Bonjour"]}"""); assertEquals(502, assertFailsWith<Refused> { api.suggest(body) }.status)
    }

    // ---- Accessibility ----
    private val hard = """{"id":"a","state":{"q":""},"root":{"type":"column","children":[{"type":"text","props":{"text":"Pale","color":"outlineVariant"}},{"type":"text","props":{"text":"Tiny","size":9},"modifier":{"height":20}},{"type":"icon","props":{"name":"home"},"modifier":{"size":24},"on":{"click":[{"do":"back"}]}},
        {"type":"textField","props":{"bind":"q","placeholder":"Your email"}},{"type":"button","props":{"text":"Click here"},"on":{"click":[{"do":"back"}]}},{"type":"text","props":{"text":"Fine"}},{"type":"image","props":{"url":"/a.png"}}]}}"""
    @Test fun whatIsHardToUseIsFound() = runBlocking {
        val issues = api.review(buildJsonObject { put("text", hard) }).getValue("issues").jsonArray.map { it.jsonObject }; val rules = issues.map { it.str("rule") }.toSet()
        for (r in listOf("a11y-contrast", "small-text", "fixed-height", "touch-target", "a11y-role", "a11y-label", "field-label", "vague-text")) assertTrue(r in rules, "$r in $rules"); assertTrue(issues.none { "Fine" in it.str("text") }); assertEquals(emptyList(), api.review(buildJsonObject { put("text", """{"id":"a","root":{"type":"column","children":[{"type":"text","props":{"text":"Hi","style":"titleLarge"}},{"type":"card","children":[{"type":"text","props":{"text":"Hi","color":"onSurfaceVariant"}}]},{"type":"button","props":{"text":"Buy"}}]}}""") }).getValue("issues").jsonArray.toList())
    }
    @Test fun easyOnesAreFixedByRulesAndTheRestByTheModel() = runBlocking {
        val body = buildJsonObject { put("text", hard) }; val r = api.accessible(body); val t = r.str("text"); assertEquals(5, list(r, "notes").size, r["notes"].toString()); assertContains(t, "\"role\": \"button\""); assertContains(t, "\"label\": \"Your email\""); assertContains(t, "minHeight"); assertContains(t, "\"size\": 48"); assertEquals(4, r.getValue("left").jsonPrimitive.int, r["warnings"].toString())
        val asked = says(t.replace("outlineVariant", "onSurface").replace("Click here", "Go back").replace("\"name\": \"home\"", "\"name\": \"home\", \"alt\": \"Home\"").replace("\"url\": \"/a.png\"", "\"url\": \"/a.png\", \"alt\": \"\"")); val all = api.accessible(JsonObject(body + ("ai" to JsonPrimitive(true)))); assertContains(asked.single(), "Click here"); assertEquals("0", all.getValue("left").toString(), all["warnings"].toString()); assertContains(all.str("text"), "/a.png")
        assertEquals(422, assertFailsWith<Refused> { api.accessible(buildJsonObject { put("text", all.str("text")) }) }.status)
    }

    // ---- Coding tools ----
    @Test fun codingToolsCanRepairCheckAndTranslate() = runBlocking {
        val dashboard = Dashboard(SavedRollouts(store), store, workspace = work); val ed = DashboardUser("ed", true, false, false); val looker = DashboardUser("lu", false, false, false)
        suspend fun use(name: String, args: String, user: DashboardUser = ed): Pair<Boolean, String> { val r = dashboard.mcp(json("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$args}}"""), user)!!; val x = r["result"]?.jsonObject ?: return true to r.toString(); return (x["isError"] == JsonPrimitive(true)) to x.getValue("content").jsonArray[0].jsonObject.str("text") }
        assertContains(use("repair_screen", """{"id":"a","text":"{'root':{type:'text',props:{text:'Hi'}}"}""").second, "Hi"); assertContains(use("check_accessibility", """{"document":$hard}""").second, "fixedDocument"); assertFalse("fixedDocument" in use("check_accessibility", """{"document":$hard}""", looker).second)
        use("save_draft", """{"id":"home","version":0,"document":{"id":"home","root":{"type":"column","children":[{"type":"button","props":{"text":"Teas"},"on":{"click":[{"do":"navigate","args":{"route":"teas"}}]}}]}}}"""); assertEquals("""{"screens":[{"id":"home","opens":["teas"]}],"missing":["teas"],"neverOpened":["home"]}""", use("list_links", "{}").second)
        assertTrue(use("write_texts", """{"id":"home","language":"de","texts":{}}""", looker).first); assertFalse(use("write_texts", """{"id":"home","language":"en","texts":{}}""").first); val key = Regex("\"key\":\"(\\w+)\"").find(use("read_texts", """{"id":"home"}""").second)!!.groupValues[1]
        assertFalse(use("write_texts", """{"id":"home","language":"de","texts":{"$key":"Tees"}}""").first); assertContains(store.draft("home")!!.text, "Tees"); assertTrue(use("write_texts", """{"id":"home","language":"de","texts":{"nope":"x"}}""").first)
        assertTrue(use("discard_draft", """{"id":"home","version":1}""").first, "an old version"); assertFalse(use("discard_draft", """{"id":"home","version":${store.draft("home")!!.version}}""").first); assertNull(store.draft("home")); assertContains(use("list_shared_components", "{}").second, "parts")
    }
}
