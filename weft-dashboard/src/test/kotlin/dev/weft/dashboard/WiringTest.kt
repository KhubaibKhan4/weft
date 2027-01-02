package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

/** Connects the example design from Figma, and then uses the screens as an app would. */
class WiringTest {
    private val api = DashboardApi(SavedRollouts(MemoryScreenStore()), MemoryScreenStore(), Linter(), Limits(), null)
    private val design = Json.parseToJsonElement(java.io.File("../figma-plugin/example.weft.json").readText()).jsonObject["screens"]!!.jsonArray.associate { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["document"].toString() }
    private fun wire(text: String, step: String? = null) = api.wire(buildJsonObject { put("text", text); step?.let { put("step", Json.parseToJsonElement(it)) } })
    private fun after(text: String, step: String) = wire(text, step)["text"]!!.jsonPrimitive.content
    private fun JsonObject.all(name: String) = this[name]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.s(name: String) = this[name]?.jsonPrimitive?.content
    private fun errors(text: String) = Linter().lint(Document.decode(text)).filter { it.severity == Severity.Error || it.rule in setOf("unknown-state", "unknown-prop", "unknown-event") }.map { it.message }
    private fun refused(step: String, text: String) = assertFailsWith<Refused> { wire(text, step) }.message.orEmpty()

    @Test fun copySourceIntoNavigationRule() {
        val doc = """{"schema":1,"id":"home","root":{"type":"button","props":{"text":"Go"}},
            "sources":{"cart":{"method":"PATCH","url":"/cart","auto":false,"headers":{"X-Region":"west"},"body":{"items":2}}}}"""
        val rule = """{"do":"tap","at":"root","does":"rule","mode":"api","copySource":"cart","field":"ready","route":"done","fallback":"login"}"""
        val args = Document.decode(after(doc, rule)).root.on.getValue("click").single().args
        assertEquals("PATCH", args.s("method"))
        assertEquals("west", args.getValue("headers").jsonObject.s("X-Region"))
        assertEquals("2", args.getValue("body").jsonObject.s("items"))
        assertTrue(refused(rule.replace("cart","missing"),doc).isNotEmpty())
    }

    @Test fun screenOpenRulesCheckConditionsAndReplaceStartup() {
        val source = """{"id":"splash","root":{"type":"text","props":{"text":"Loading"}}}"""
        val step = """{"do":"tap","at":"@open","does":"rule","mode":"expression","field":"env.params.ready == true","route":"home"}"""
        val action = Document.decode(after(source, step)).onLoad.single()
        assertEquals("navigate", action.type)
        assertEquals("home", action.args.s("route"))
        assertEquals("true", action.args.s("replace"))
        assertTrue(refused(step.replace("home", "splash"), source).contains("reopen"))
        assertTrue(refused(step.replace("env.params.ready == true", "("), source).contains("expression"))
    }

    @Test fun navigationRules() {
        val doc = """{"schema":1,"id":"home","root":{"type":"button","props":{"text":"Go"}}}"""
        for (mode in listOf("auth","condition","api","validation","link")) {
            val result = after(doc, """{"do":"tap","at":"root","does":"rule","mode":"$mode","field":"ready","url":"https://example.com/test","route":"done","fallback":"login"}""")
            val actions = Document.decode(result).root.on.getValue("click")
            assertEquals(when(mode) { "api" -> "request"; "validation" -> "validate"; "link" -> "openUrl"; else -> "navigate" }, actions.first().type)
            if (mode != "link") assertTrue("login" in result && "done" in result)
        }
    }

    private class App(val session: WeftSession, val requests: List<HttpRequest>, val problems: List<String>) {
        private fun all(n: ResolvedNode): List<ResolvedNode> = listOf(n) + (n.children + n.slots.values).flatMap { all(it) }
        fun tree(): List<ResolvedNode> { return TreeResolver(session).resolve(session.document.value.root)?.let { all(it) }.orEmpty() }
        fun texts() = tree().mapNotNull { it.props["text"] as? String }
        suspend fun tap(text: String, index: Int = 0) { val n = tree().filter { it.type == "button" && it.text("text") == text }[index]; session.dispatch(n.source.on.getValue("click"), n.locals).join() }
        suspend fun until(what: String, test: () -> Boolean) {
            try { withTimeout(5_000) { while (!test()) delay(5) } } catch (_: TimeoutCancellationException) { fail("$what: ${texts()} $problems") }
        }
    }
    private fun app(text: String, env: Map<String, Any?> = emptyMap(), reply: (HttpRequest) -> HttpResponse, block: suspend App.(MutableList<Effect>) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1) + Job()); val requests = java.util.concurrent.CopyOnWriteArrayList<HttpRequest>(); val problems = java.util.concurrent.CopyOnWriteArrayList<String>(); val effects = java.util.concurrent.CopyOnWriteArrayList<Effect>()
        val session = WeftSession(Document.decode(text), WeftConfig(transport = { r -> requests += r; reply(r) }, baseUrl = "https://api.test", env = env, host = { effects += it; null }, onProblem = { problems += it.message }), scope); session.start()
        try { App(session, requests, problems).block(effects) } finally { scope.cancel() }
    }

    private val send = """{"do":"tap","at":"root/0/4","does":"send","url":"/sign-in","values":[{"from":"form.email","name":"email"},{"from":"form.password","name":"password"},{"from":"form.keepMeSignedIn","name":"remember"}],"message":"Welcome","then":"open","route":"home"}"""

    @Test fun aFormIsCheckedSentAndGoesOn() {
        val parts = wire(design.getValue("sign-in")); val button = parts.all("buttons").single(); assertEquals("open" to "home", button.s("does") to button.s("route")); assertEquals(listOf("email", "password", "keepMeSignedIn", ""), button.all("values").map { it.s("name") })
        var text = after(design.getValue("sign-in"), send)
        for (f in wire(text).all("fields").filter { "suggested" in it }) text = after(text, buildJsonObject { put("do", "check"); put("at", f["at"]!!); f["suggested"]!!.jsonObject.forEach { (k, v) -> put(k, v) } }.toString())
        assertEquals(emptyList(), errors(text)); assertEquals(listOf("form.password"), Document.decode(text).sensitive)
        assertTrue("/sign-in" in Document.decode(text).toKotlin()); var status = 422
        app(text, reply = { HttpResponse(status, if (status == 200) "{}" else """{"errors":{"email":"We do not know this address"}}""") }) { effects ->
            tap("Sign in"); assertTrue(requests.isEmpty()); assertEquals(setOf("form.email", "form.password"), session.state.value.errors.keys); assertEquals(emptyList(), problems, "an empty field is not a problem with the screen")
            session["form.email"] = "ada@example.com"; session["form.password"] = "short"; tap("Sign in"); assertEquals("Use at least 8 characters", session.state.value.errors["form.password"])
            session["form.password"] = "long enough"; tap("Sign in"); assertEquals("We do not know this address", session.state.value.errors["form.email"]); assertEquals("That did not work. Try again.", session.state.value.message?.text); assertEquals(false, session["sending"]); assertTrue(effects.none { it is Effect.Navigate }); assertEquals(emptyList(), problems)
            status = 200; session["form.email"] = "bob@example.com"; tap("Sign in"); assertEquals("""{"email":"bob@example.com","password":"long enough","remember":false}""", requests.last().body); assertEquals("https://api.test/sign-in", requests.last().url)
            assertEquals("Welcome", session.state.value.message?.text); assertEquals("home", effects.filterIsInstance<Effect.Navigate>().single().route); assertEquals(false, session["sending"])
        }
    }
    @Test fun aConnectionCanBeReadBackAndChanged() {
        val once = after(design.getValue("sign-in"), send); val button = wire(once).all("buttons").single()
        assertEquals(listOf("send", "/sign-in", "POST", "Welcome", "open", "home"), listOf("does", "url", "method", "message", "then", "route").map { button.s(it) }); assertEquals(listOf("email", "password", "remember", ""), button.all("values").map { it.s("name") })
        assertEquals(once, after(once, send), "the same step again changes nothing"); val undone = Document.decode(after(once, """{"do":"tap","at":"root/0/4","does":"nothing"}""")); assertFalse("loading" in undone.encode() || "sending" in undone.encode()); assertEquals("nothing", wire(undone.encode()).all("buttons").single().s("does"))
        assertEquals("custom", wire(once.replace("Some fields need attention", "Mine")).all("buttons").single().s("does"), "changed by hand")
        val checked = after(once, """{"do":"check","at":"root/0/1","required":true,"message":"We need it","format":"email"}"""); val field = wire(checked).all("fields")[0]; assertEquals(listOf("true", "We need it", "email", ""), listOf("required", "message", "format", "min").map { field.s(it) }); assertFalse("suggested" in field)
        assertEquals("email", Document.decode(checked).root.children[0].children[1].id, "so the app can scroll to it"); assertFalse("\"rules\"" in after(checked, """{"do":"check","at":"root/0/1"}""")); val own = checked.replace("\"email\"\n", "\"email\"\n").replaceFirst("\"rules\": [", "\"rules\": [{\"expr\":\"value != 'x'\"},"); assertTrue("value != 'x'" in after(own, """{"do":"check","at":"root/0/1"}"""), "a rule it does not know stays")
    }
    @Test fun aSavedConnectionIsStillRecognised() {
        for (message in listOf("", "Welcome")) for (then in listOf("stay", "back", "open")) for (values in listOf("[]", """[{"from":"form.email","name":"email"}]""")) {
            val step = """{"do":"tap","at":"root/0/4","does":"send","url":"/x","message":"$message","then":"$then","route":"home","values":$values}"""
            val saved = Document.decode(after(design.getValue("sign-in"), step)).encode(); val button = wire(saved).all("buttons").single()
            assertEquals(listOf("send", message, then), listOf("does", "message", "then").map { button.s(it) }, step)
        }
    }
    private val teas = """{"do":"list","at":"root/0","from":2,"url":"/teas","path":"data.items","id":"id","shows":["photo","name","price"],"answer":"{\"data\":{\"items\":[{\"id\":7,\"name\":\"Sencha\",\"price\":4.5,\"photo\":\"https://cdn.test/s.png\"}]}}"}"""
    @Test fun cardsBecomeAListFromTheServer() {
        val list = wire(design.getValue("home")).all("lists").single(); assertEquals("Green tea, Masala chai" to "2", list.s("text") to list.s("count")); assertEquals(listOf("image", "title", "price"), list.all("shows").map { it.s("name") }); assertEquals("root/0" to "2", list.s("at") to list.s("from"))
        val text = after(design.getValue("home"), teas); assertEquals(emptyList(), errors(text)); assertEquals("teas" to "/teas", wire(text).all("connected").single().let { it.s("source") to it.s("url") }); assertTrue(wire(text).all("lists").isEmpty()); assertTrue(wire(text).all("buttons").isEmpty(), "trying again is connected already")
        var answer = HttpResponse(500, "")
        app(text, reply = { answer }) { effects ->
            assertTrue(tree().any { it.type == "skeleton" } || "Try again" in texts()); until("failed") { "Try again" in texts() }; assertFalse(tree().any { it.type == "skeleton" })
            answer = HttpResponse(200, """{"data":{"items":[]}}"""); tap("Try again"); until("empty") { "Nothing here yet." in texts() }
            answer = HttpResponse(200, """{"data":{"items":[{"id":7,"name":"Sencha","price":4.5,"photo":"https://cdn.test/s.png"},{"id":8,"name":"Assam","price":3,"photo":"https://cdn.test/a.png"}]}}"""); session.load("teas").join(); until("loaded") { "Assam" in texts() }
            assertTrue(texts().containsAll(listOf("Sencha", "$4.50", "$3.00", "Good morning"))); assertFalse("Nothing here yet." in texts() || "Green tea" in texts()); val image = tree().filter { it.type == "image" }[1]; assertEquals("https://cdn.test/a.png" to "Photo of Assam", image.props["url"] to image.props["alt"])
            val card = tree().filter { "click" in it.source.on && it.type == "row" }[1]; session.dispatch(card.source.on.getValue("click"), card.locals).join(); assertEquals(mapOf("id" to 8.0), effects.filterIsInstance<Effect.Navigate>().single().params)
        }
    }
    @Test fun withoutAnExampleThePreviewShowsTheDesign() {
        val text = after(design.getValue("home"), """{"do":"list","at":"root/0","from":2,"url":"/api/teas?sort=new","id":"id","shows":["image","tea.title",""]}"""); val reply = Document.decode(text).meta["replies"]!!.jsonObject.getValue("GET /api/teas?sort=new")
        assertEquals("Masala chai", reply.jsonArray[1].jsonObject["tea"]!!.jsonObject["title"]!!.jsonPrimitive.content); app(text, reply = { HttpResponse(200, reply.toString()) }) { until("shown") { "Masala chai" in texts() }; assertEquals(2, texts().count { it == "$4.50" }, "a part without a name stays as it was drawn") }
    }
    @Test fun aGridKeepsItsColumns() {
        fun cell(n: Int) = """{"type":"column","modifier":{"weight":1},"children":[{"type":"text","props":{"text":"Tea $n"}},{"type":"button","props":{"text":"Add"}}]}"""
        val grid = """{"id":"g","root":{"type":"column","children":[{"type":"row","children":[${cell(1)},${cell(2)}]},{"type":"row","modifier":{"margin":{"top":8}},"children":[${cell(3)},{"type":"spacer","modifier":{"weight":1}}]}]}}"""
        val list = wire(grid).all("lists").single(); assertEquals("3", list.s("count")); var text = after(grid, """{"do":"list","at":"root","from":0,"url":"/teas","id":"id","shows":["title"]}""")
        val add = wire(text).all("buttons").first { it.s("text") == "Add" }; assertEquals("tea.id", add.all("values").single().s("from")); text = after(text, """{"do":"tap","at":"${add.s("at")}","does":"send","url":"/cart","values":[{"from":"tea.id","name":"id"}]}"""); assertEquals(emptyList(), errors(text))
        val gate = CompletableDeferred<Unit>()
        app(text, reply = { if (it.method == "GET") HttpResponse(200, """[{"id":"a","title":"A"},{"id":"b","title":"B"},{"id":"c","title":"C"}]""") else { runBlocking { gate.await() }; HttpResponse(200, "{}") } }) {
            until("shown") { "C" in texts() }; val rows = tree().filter { it.type == "row" }; assertEquals(listOf(2, 2), rows.map { it.children.size }); assertEquals("spacer", rows[1].children[1].type)
            val tapped = tree().filter { it.type == "button" }[1]; val job = session.dispatch(tapped.source.on.getValue("click"), tapped.locals); until("busy") { requests.size == 2 }; assertEquals(listOf(false, true, false), tree().filter { it.type == "button" }.map { it.props["loading"] }); gate.complete(Unit); job.join(); assertEquals("""{"id":"b"}""", requests.last().body)
        }
    }
    @Test fun anExampleAnswerNamesTheValues() {
        val step = JsonObject(Json.parseToJsonElement(teas).jsonObject + ("do" to JsonPrimitive("match")) - "path"); val m = wire(design.getValue("home"), step.toString())
        val other = JsonObject(step + ("answer" to JsonPrimitive("""[{"teaId":1,"name":"Sencha","photoUrl":"x"}]"""))); assertEquals(listOf("photoUrl", "name", ""), wire(design.getValue("home"), other.toString())["shows"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("data.items" to "id", m.s("path") to m.s("id")); assertEquals(listOf("photo", "name", "price"), m["shows"]!!.jsonArray.map { it.jsonPrimitive.content })
    }
    private val tea = """{"do":"item","url":"/teas/{id}","path":"data","shows":["name","about"],"answer":"{\"data\":{\"id\":7,\"name\":\"Sencha\",\"about\":\"Steamed.\"}}"}"""
    @Test fun aDetailsScreenLoadsTheItemThatWasTapped() {
        val drawn = design.getValue("green-tea-details"); val item = wire(drawn)["item"]!!.jsonObject
        assertEquals(listOf("Green tea" to "title", "Bright and grassy, from the first harvest." to "description"), item.all("shows").map { it.s("sample") to it.s("name") }, "the way back and the button are not part of the item")
        val m = wire(drawn, """{"do":"match","item":true,"answer":"{\"data\":{\"id\":7,\"name\":\"Sencha\",\"summary\":\"Steamed.\"}}"}"""); assertEquals("data", m.s("path")); assertEquals(listOf("name", "summary"), m["shows"]!!.jsonArray.map { it.jsonPrimitive.content })
        val text = after(drawn, tea); assertEquals(emptyList(), errors(text)); assertNull(wire(text)["item"]); assertEquals("tea", wire(text).all("connected").single().s("source")); assertTrue(wire(text).all("buttons").single().s("text") == "Add to cart")
        var answer = HttpResponse(500, "")
        app(text, mapOf("params" to mapOf("id" to "7/../8?x")), { answer }) {
            until("it says that it failed") { "This could not be loaded." in texts() }; assertTrue("Back" in texts(), "there is always a way back"); assertFalse("Green tea" in texts())
            assertEquals("https://api.test/teas/7%2F..%2F8%3Fx", requests.first().url, "an id cannot lead to another address")
            answer = HttpResponse(200, """{"data":{"name":"Oolong","about":"Half way."}}"""); tap("Try again"); until("it shows the item") { "Oolong" in texts() && "Half way." in texts() }; assertFalse("Try again" in texts())
        }
    }
    @Test fun anExampleCanBeGivenAgainAfterARelease() {
        val made = after(design.getValue("green-tea-details"), tea); val source = wire(made).all("connected").single(); assertEquals("{id}", source.s("url")!!.substringAfterLast('/')); assertTrue("example" in source)
        val released = Document.decode(made).let { it.copy(meta = JsonObject(it.meta - Wiring.REPLIES)) }.encode(); assertEquals(JsonNull, wire(released).all("connected").single()["example"])
        val again = after(released, """{"do":"example","source":"tea","answer":"{\"title\":\"Oolong\"}"}"""); assertTrue("Oolong" in wire(again).all("connected").single().s("example")!!); assertEquals(JsonNull, wire(after(again, """{"do":"example","source":"tea","answer":""}""")).all("connected").single()["example"])
        assertTrue("not valid" in refused("""{"do":"example","source":"tea","answer":"{"}""", made)); assertTrue("changed" in refused("""{"do":"example","source":"x","answer":"1"}""", made)); assertNull(wire(design.getValue("sign-in"))["item"], "a heading above a form is not an item")
    }
    @Test fun aDetailsScreenKeepsItsOwnConditions() {
        val text = """{"id":"a","root":{"type":"scaffold","slots":{"topBar":{"type":"topBar","props":{"title":"Green tea"}}},"children":[{"type":"column","children":[{"type":"text","props":{"text":"New here?"},"if":"env.dark"},{"type":"row","children":[{"type":"text","props":{"text":"$4.50"}},{"type":"text","props":{"text":"Green tea","size":28},"if":"env.dark || true"}]}]}]}}"""
        val shows = wire(text)["item"]!!.jsonObject.all("shows"); val step = buildJsonObject { put("do", "item"); put("url", "/teas/{id}"); putJsonArray("shows") { shows.forEach { add(it["name"]!!) } }; put("answer", """{"title":"Sencha","price":4.5}""") }.toString()
        val made = after(text, step); assertEquals(emptyList(), errors(made)); assertTrue("currency(tea.price, 'USD')" in made)
        val kids = Document.decode(made).root.children[0].children; assertEquals(listOf("text", "skeleton", "column", "row"), kids.map { it.type }); assertEquals("source.tea.loaded", kids.last().condition, "a row waits as a whole"); assertEquals("env.dark", kids.first().condition)
        assertEquals("{{tea.title}}", Document.decode(made).root.slots.getValue("topBar").props["title"]!!.jsonPrimitive.content)
        assertTrue("column" in refused("""{"do":"item","url":"/x","shows":["a"]}""", """{"id":"a","root":{"type":"text","props":{"text":"Hi"}}}""")); assertTrue("at least one" in refused(step.replace("title", "").replace("price", ""), text))
    }
    @Test fun wrongInputIsRefusedInWords() {
        val home = design.getValue("home"); val signIn = design.getValue("sign-in"); fun list(change: Pair<String, JsonElement>) = JsonObject(Json.parseToJsonElement(teas).jsonObject + change).toString()
        for (url in listOf("", "teas", "//evil.test/x", "http://x.test", "javascript:alert(1)")) assertTrue("address" in refused(list("url" to JsonPrimitive(url)), home), url)
        assertTrue("cannot be a name" in refused(list("shows" to JsonArray(listOf("a", "b }} {{x", "").map(::JsonPrimitive))), home)); assertTrue("changed in the meantime" in refused(list("from" to JsonPrimitive(1)), home)); assertTrue("no list at" in refused(list("path" to JsonPrimitive("rows")), home)); assertTrue("not valid JSON" in refused(list("answer" to JsonPrimitive("{")), home))
        assertTrue("named \"a\"" in refused("""{"do":"tap","at":"root/0/4","does":"send","url":"/x","values":[{"from":"form.email","name":"a"},{"from":"form.password","name":"a"}]}""", signIn)); assertTrue("Choose the screen" in refused("""{"do":"tap","at":"root/0/4","does":"open"}""", signIn))
        assertTrue("Fix the JSON" in assertFailsWith<Refused> { wire("{") }.message!!); assertTrue("changed" in refused("""{"do":"tap","at":"root/9","does":"back"}""", signIn))
    }
}
