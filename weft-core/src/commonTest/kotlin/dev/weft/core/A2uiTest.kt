package dev.weft.core

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class A2uiTest {
    private class Sent(val body: JsonObject, val data: JsonObject?)
    private val sent = mutableListOf<Sent>()
    private val adapter = A2uiAdapter({ m, d -> sent += Sent(m, d) }, { 0 })
    private fun accept(json: String) = adapter.accept(WeftJson.parseToJsonElement(json).jsonObject)
    private fun create(components: String, data: String = "{}", extra: String = "") = accept("""{"version":"1.0","createSurface":{"surfaceId":"s","catalogId":"c",$extra"dataModel":$data,"components":[$components]}}""")
    private fun TestScope.open(config: WeftConfig = WeftConfig(clock = { 0 }, host = adapter.host())): WeftSession =
        WeftSession(adapter.document("s")!!, config, backgroundScope).also { adapter.attach("s", it); it.start(); runCurrent() }
    private fun WeftSession.tree() = TreeResolver(this).resolve(document.value.root)!!
    private fun ResolvedNode.all(): List<ResolvedNode> = listOf(this) + children.flatMap { it.all() }
    private fun WeftSession.texts() = tree().all().filter { it.type == "text" || it.type == "markdown" }.map { it.text("text") }
    private fun text(value: String) = """{"id":"root","component":"Text","text":$value}"""
    private fun TestScope.shows(value: String, data: String = "{}"): String { accept("""{"deleteSurface":{"surfaceId":"s"}}"""); create(text(value), data); return open().texts().single() }

    @Test fun functionsAndInterpolation() = runTest {
        val data = """{"n":1234.5,"who":"O'Neil {{1+1}}","d":"2026-05-01T09:30:00Z","list":[1,2],"on":true}"""
        assertEquals("Hi O'Neil {{1+1}}!", shows("""{"@call":"formatString","args":{"value":"Hi ${'$'}{/who}!"}}""", data), "data is never evaluated")
        assertEquals("1,234.5 and \${x}", shows("""{"@call":"formatString","args":{"value":"${'$'}{formatNumber(value: ${'$'}{/n}, decimals: 1)} and \\${'$'}{x}"}}""", data))
        assertEquals("$1,234.50", shows("""{"@call":"formatCurrency","args":{"value":{"@path":"/n"},"currency":"USD"}}""", data))
        assertEquals("1 May 2026", shows("""{"@call":"formatDate","args":{"value":{"@path":"/d"},"format":"d MMM yyyy"}}""", data))
        assertEquals("two things", shows("""{"@call":"pluralize","args":{"value":2,"one":"one thing","other":"two things"}}"""))
        assertEquals("true", shows("""{"@call":"and","args":{"values":[{"@path":"/on"},{"@call":"not","args":{"value":false}}]}}""", data))
        assertEquals("false", shows("""{"@call":"regex","args":{"value":"abc","pattern":"^\\d+${'$'}"}}"""))
        assertEquals("true", shows("""{"@call":"length","args":{"value":"abc","min":2,"max":3}}""")); assertEquals("false", shows("""{"@call":"numeric","args":{"value":5,"max":3}}"""))
        assertEquals("literal {\u200B{state}}", shows("\"literal {{state}}\""))
    }
    @Test fun nestedTemplatesScopeAndWriteBack() = runTest {
        create("""{"id":"root","component":"Column","children":{"componentId":"group","path":"/groups"}},{"id":"group","component":"Column","children":["name","items"]},{"id":"name","component":"Text","text":{"@path":"name"}},
          {"id":"items","component":"Column","children":{"componentId":"item","path":"items"}},{"id":"item","component":"Row","children":["label","box"]},{"id":"label","component":"Text","text":{"@call":"formatString","args":{"value":"${'$'}{@index(offset: 1)} ${'$'}{title} ${'$'}{/unit}"}}},{"id":"box","component":"CheckBox","label":"x","value":{"@path":"done"}}""",
            """{"unit":"kg","groups":[{"name":"A","items":[{"title":"a1","done":false},{"title":"a2","done":true}]},{"name":"B","items":[{"title":"b1","done":false}]}]}""")
        val s = open(); assertEquals(listOf("A", "1 a1 kg", "2 a2 kg", "B", "1 b1 kg"), s.texts())
        val boxes = s.tree().all().filter { it.type == "checkbox" }; assertEquals(3, boxes.size)
        s.bind(boxes[2].text("bind"), true); assertEquals(true, s["/groups/1/items/0/done"]); assertEquals(false, s["/groups/0/items/0/done"])
    }
    @Test fun checksBlockTheButtonAndExplainAfterTouch() = runTest {
        create("""{"id":"root","component":"Column","children":["f","b"]},{"id":"f","component":"TextField","label":"Mail","value":{"@path":"/mail"},"@checks":[{"condition":{"@call":"required","args":{"value":{"@path":"/mail"}}},"message":"Needed"},{"condition":{"@call":"email","args":{"value":{"@path":"/mail"}}},"message":"Not an email"}]},
          {"id":"b","component":"Button","child":"t","@checks":[{"condition":{"@call":"email","args":{"value":{"@path":"/mail"}}}}],"action":{"event":{"name":"go","context":{"mail":{"@path":"/mail"},"n":2}}}},{"id":"t","component":"Text","text":"Go"}""", """{"mail":""}""", "\"sendDataModel\":true,")
        val s = open(); fun button() = s.tree().all().first { it.type == "button" }
        assertEquals(false, button().props["enabled"]); assertTrue(s.texts().isEmpty(), "quiet until touched")
        val field = s.tree().all().first { it.type == "textField" }; s.run(field.source.on.getValue("change"), field.locals); assertEquals(listOf("Needed"), s.texts())
        s.bind(field.text("bind"), "x"); assertEquals(listOf("Not an email"), s.texts()); s.bind(field.text("bind"), "a@b.co"); assertTrue(s.texts().isEmpty()); assertEquals(true, button().props["enabled"])
        s.run(button().source.on.getValue("click"), button().locals); runCurrent()
        val action = sent.single().body["action"]!!.jsonObject; assertEquals("go", action["name"]!!.jsonPrimitive.content); assertEquals("b", action["sourceComponentId"]!!.jsonPrimitive.content); assertEquals("1970-01-01T00:00:00Z", action["timestamp"]!!.jsonPrimitive.content)
        assertEquals("""{"mail":"a@b.co","n":2}""", action["context"].toString().replace("2.0", "2")); assertEquals("""{"s":{"mail":"a@b.co"}}""", sent.single().data.toString(), "private state stays private")
    }
    @Test fun agentAndRendererFunctions() = runTest {
        create("""{"id":"root","component":"Button","child":"t","action":{"functionCall":{"@call":"book","catalogId":"c2","args":{"seat":{"@path":"/seat"}}}}},{"id":"t","component":"Text","text":"Book"}""", """{"seat":"12A"}""")
        val s = open(); val b = s.tree(); val job = launch { s.run(b.source.on.getValue("click"), b.locals) }; runCurrent()
        val call = sent.single().body["callAgentFunction"]!!.jsonObject; assertEquals("""{"@call":"book","catalogId":"c2","args":{"seat":"12A"}}""", call["callFunction"].toString()); assertTrue(job.isActive)
        accept("""{"agentFunctionResponse":{"functionCallId":${call["functionCallId"]},"value":1}}"""); runCurrent(); assertTrue(job.isCompleted); sent.clear()
        accept("""{"callRendererFunction":{"surfaceId":"s","functionCallId":"1","callFunction":{"@call":"formatNumber","catalogId":"c","args":{"value":1000}}}}"""); accept("""{"callRendererFunction":{"functionCallId":"2","callFunction":{"@call":"nope","catalogId":"c"}}}""")
        accept("""{"callRendererFunction":{"functionCallId":"3","callFunction":{"@call":"openUrl","catalogId":"c","args":{"url":"https://x.test"}}}}""")
        assertEquals("1,000", sent[0].body["rendererFunctionResponse"]!!.jsonObject["value"]!!.jsonPrimitive.content)
        assertEquals(listOf("UNKNOWN_FUNCTION", "INVALID_FUNCTION_CALL"), sent.drop(1).map { it.body["rendererFunctionResponse"]!!.jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.content })
    }
    @Test fun liveUpdatesKeepUserInput() = runTest {
        create("""{"id":"root","component":"Column","children":["a","late"]},{"id":"a","component":"Text","text":{"@path":"/a"}}""", """{"a":"one","b":{"c":1}}"""); val s = open()
        assertTrue(s.tree().all().any { it.type == "skeleton" }, "a reference that has not arrived yet"); s["typed"] = "kept"
        accept("""{"updateDataModel":{"surfaceId":"s","path":"/a","value":"two"}}"""); accept("""{"updateDataModel":{"surfaceId":"s","path":"/b/c","value":null}}""")
        accept("""{"updateComponents":{"surfaceId":"s","components":[{"id":"late","component":"Text","text":"here"}]}}"""); runCurrent()
        assertEquals(listOf("two", "here"), s.texts()); assertEquals("kept", s["typed"]); assertEquals(emptyMap<String, Any?>(), s["b"])
    }
    @Test fun badMessagesAreReported() {
        create(text("\"x\"")); create(text("\"y\"")); accept("""{"updateComponents":{"surfaceId":"zzz","components":[]}}"""); assertNull(accept("""{"deleteSurface":{"surfaceId":"zzz"}}"""))
        assertEquals(listOf("INTEGRITY_ERROR", "INTEGRITY_ERROR"), sent.map { it.body["error"]!!.jsonObject["code"]!!.jsonPrimitive.content }); assertEquals("x", (adapter.document("s")!!.root.props["text"] as JsonPrimitive).content)
        accept("""{"deleteSurface":{"surfaceId":"s"}}"""); create("""{"id":"root","component":"Card","child":"root"}"""); assertFailsWith<WeftException> { adapter.document("s") }
        accept("""{"deleteSurface":{"surfaceId":"s"}}"""); val fan = (0..5).joinToString(",") { i -> """{"id":"${if (i == 0) "root" else "c$i"}","component":"Column","children":[${List(20) { "\"c${i + 1}\"" }.joinToString(",")}]}""" }; create(fan); assertFailsWith<LimitException> { adapter.document("s") }
    }
    @Test fun everyComponentConvertsToAKnownOne() {
        val all = listOf(""""component":"Text","text":"# T"""", """"component":"Image","url":"https://x.test/a.png"""", """"component":"Icon","name":"favorite"""", """"component":"Icon","name":{"svgPath":"M0 0h24v24z"}""", """"component":"Video","url":"https://x.test/v.mp4"""", """"component":"AudioPlayer","url":"https://x.test/a.mp3"""",
            """"component":"Row","children":["leaf"],"justify":"spaceBetween"""", """"component":"Column","children":["leaf"]""", """"component":"List","children":["leaf"],"direction":"horizontal"""", """"component":"List","children":["leaf"]""", """"component":"Card","child":"leaf"""", """"component":"Tabs","tabs":[{"title":"A","child":"leaf"}]""", """"component":"Modal","trigger":"leaf","content":"leaf"""", """"component":"Divider"""", """"component":"Button","child":"leaf","action":{"event":{"name":"x"}}""",
            """"component":"TextField","label":"L","value":"v"""", """"component":"CheckBox","label":"L","value":true""", """"component":"ChoicePicker","options":[{"label":"A","value":"a"}],"value":["a"],"variant":"multipleSelection","displayStyle":"chips","filterable":true""", """"component":"Slider","value":2,"max":5,"steps":5""", """"component":"DateTimeInput","value":"2026-05-01","enableDate":true,"min":"2026-01-01"""", """"component":"DateTimeInput","value":"","enableDate":true,"enableTime":true""", """"component":"DateTimeInput","value":"","enableTime":true""")
        create("""{"id":"root","component":"Column","children":[${all.indices.joinToString(",") { "\"n$it\"" }}]},{"id":"leaf","component":"Text","text":"t"},""" + all.mapIndexed { i, c -> """{"id":"n$i",$c}""" }.joinToString(","))
        val findings = Linter().lint(adapter.document("s")!!).filter { it.rule in setOf("unknown-component", "unknown-prop", "bad-value", "missing-prop", "expression", "unknown-function", "unknown-action", "unknown-event") }
        assertEquals(emptyList(), findings); assertTrue(sent.isEmpty(), sent.map { it.body }.toString())
    }
}
