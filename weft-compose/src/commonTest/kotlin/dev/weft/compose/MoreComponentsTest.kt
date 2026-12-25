@file:OptIn(ExperimentalTestApi::class)

package dev.weft.compose

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import dev.weft.core.*
import dev.weft.server.*
import kotlin.test.*
import kotlinx.serialization.json.jsonObject

class MoreComponentsTest {
    private fun ComposeUiTest.show(config: WeftConfig = WeftConfig(clock = { 1_777_593_600_000 }), dark: Boolean? = false, width: Int = 400, state: Map<String, Any?> = emptyMap(), build: NodesBuilder.() -> Unit): WeftSession {
        lateinit var session: WeftSession
        val doc = document("a") { state.forEach { (k, v) -> state(k, v) }; content(build) }
        setContent { session = rememberWeftSession(doc, config); WeftView(session, Modifier.requiredSize(width.dp, 700.dp), dark = dark) }
        waitForIdle(); return session
    }

    @Test fun dropdownSearchesDescriptionsAndBindsTheValue() = uiTest {
        val s = show(state = mapOf("place" to "")) {
            node("dropdown","label" to "City","bind" to "place","searchable" to true,
                "options" to listOf(mapOf("label" to "Tokyo","description" to "Japan","value" to "TYO"),
                    mapOf("label" to "London","description" to "UK","value" to "LON")))
        }
        onNode(hasSetTextAction()).performClick()
        onNode(hasSetTextAction()).performTextInput("jap")
        waitForIdle()
        onNodeWithText("London").assertDoesNotExist()
        onNodeWithText("Tokyo").performClick()
        waitForIdle()
        assertEquals("TYO",s["place"])
    }

    @Test fun engagementInputsAndActions() = uiTest {
        val s = show(state = mapOf("done" to emptyList<String>(), "read" to emptyList<String>(), "score" to -1)) {
            column(scroll = true) {
                node("checklist","bind" to "done","options" to listOf("Task")) { on("complete") { set("finished",true) } }
                node("feedbackScale","bind" to "score","max" to 5)
                node("messageList","bind" to "read","unreadOnly" to true,"items" to listOf(mapOf("id" to "1","title" to "News","text" to "Hello")))
                node("releaseNotes","title" to "Version","items" to listOf("alpha","beta"),"preview" to 1)
                node("comparisonBars","items" to listOf(mapOf("label" to "Old","value" to 1)))
                node("updateCard","title" to "New release","message" to "Available") { on("later") { set("later",true) } }
            }
        }
        onNodeWithText("Task").performClick()
        onNodeWithContentDescription("4 / 5").performClick()
        onNodeWithText("News").performClick()
        onNodeWithText("No messages").assertExists()
        onNodeWithText("Show all").performClick()
        onNodeWithText("•  beta").assertExists()
        onNodeWithText("Old").assertExists()
        onNodeWithText("Later").performScrollTo().performClick()
        waitForIdle()
        assertEquals(true,s["finished"]); assertEquals(4.0,s["score"]); assertEquals(listOf("1"),s["read"]); assertEquals(true,s["later"])
    }

    @Test fun optionalUpdatesCanBeDismissedAndRequiredOnesHideContent() = uiTest {
        var required by mutableStateOf(false)
        var opened = ""
        setContent {
            val config = kotlinx.serialization.json.Json.parseToJsonElement("""{"update":{"required":$required,"message":"New release","url":"https://play.google.com/store"}}""").jsonObject
            WeftAppGate(config,{ opened = it }) { androidx.compose.material3.Text("App content") }
        }
        onNodeWithText("Later").performClick()
        onNodeWithText("App content").assertExists()
        runOnIdle { required = true }
        onNodeWithText("Later").assertDoesNotExist()
        onNodeWithText("App content").assertDoesNotExist()
        onNodeWithText("Update now").performClick()
        assertEquals("https://play.google.com/store",opened)
    }

    @Test fun themeCornersShapeBuiltInParts() = uiTest {
        var shapes: androidx.compose.material3.Shapes? = null; var app: androidx.compose.material3.Shapes? = null
        setContent {
            app = androidx.compose.material3.MaterialTheme.shapes
            WeftTheme(ThemeSpec(radius = mapOf("medium" to 30f, "large" to Float.NaN, "small" to -5f)), dark = false, chosen = false) { shapes = androidx.compose.material3.MaterialTheme.shapes }
        }
        waitForIdle()
        fun round(n: Int) = androidx.compose.foundation.shape.RoundedCornerShape(n.dp)
        assertEquals(round(30), shapes!!.medium); assertEquals(round(0), shapes!!.small); assertEquals(app!!.large, shapes!!.large); assertEquals(app!!.extraLarge, shapes!!.extraLarge)
    }
    @Test fun choicesBindTheRightShapes() = uiTest {
        val s = show(state = mapOf("one" to emptyList<Any>(), "many" to listOf("b"), "grid" to emptyMap<String, Any>(), "poll" to null)) { column(scroll = true) {
            node("choiceList", "bind" to "one", "options" to listOf("a", "bee")); node("choiceList", "bind" to "many", "multiple" to true, "style" to "chips", "options" to listOf(mapOf("label" to "Bee", "value" to "b"), mapOf("label" to "Sea", "value" to "c")))
            node("matrix", "bind" to "grid", "rows" to listOf("Speed"), "options" to listOf("Bad", "Good")); node("poll", "bind" to "poll", "options" to listOf(mapOf("label" to "Tea", "votes" to 1), mapOf("label" to "Coffee", "votes" to 2)))
        } }
        onNodeWithText("a").performClick(); onNodeWithText("Sea").performClick(); onNodeWithText("Bee").performClick(); onNodeWithContentDescription("Speed: Good").performClick(); onNodeWithText("Tea").performScrollTo().performClick(); waitForIdle()
        assertEquals(listOf("a"), s["one"]); assertEquals(listOf("c"), s["many"]); assertEquals(mapOf("Speed" to "Good"), s["grid"]); assertEquals("Tea", s["poll"]); assertEquals(2, onAllNodesWithText("50%").fetchSemanticsNodes().size)
    }
    @Test fun typedInputs() = uiTest {
        val s = show(state = mapOf("tags" to listOf("x"), "phone" to "", "city" to "")) { column {
            node("tagsInput", "bind" to "tags", "label" to "Tags"); node("maskedField", "bind" to "phone", "mask" to "(###) ###-####") { id = "phone"; on("complete") { set("done", true) } }; node("autocomplete", "bind" to "city", "options" to listOf("Lahore", "London", "Paris")) { id = "city" }
        } }
        onNodeWithText("Tags").performTextInput("new,"); onNodeWithContentDescription("Remove x", useUnmergedTree = true).assertExists(); assertEquals(listOf("x", "new"), s["tags"])
        onNodeWithTag("phone").performTextInput("41555"); onNodeWithTag("phone").assertTextContains("(415) 55"); onNodeWithTag("phone").performTextInput("a512349"); waitForIdle(); assertEquals("4155551234", s["phone"]); assertEquals(true, s["done"])
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("city"))).performTextInput("lo"); onNodeWithText("Paris").assertDoesNotExist(); onNodeWithText("London").performClick(); waitForIdle(); assertEquals("London", s["city"])
    }
    @Test fun calendarPicksAndPages() = uiTest {
        val s = show(state = mapOf("d" to "2026-02-10")) { node("calendar", "bind" to "d", "max" to "2026-03-15") }
        onNodeWithText("February 2026").assertExists(); onNodeWithContentDescription("2026-02-28").assertExists(); onNodeWithContentDescription("2026-02-29").assertDoesNotExist()
        onNodeWithContentDescription("Next month").performClick(); onNodeWithContentDescription("2026-03-31").assertIsNotEnabled(); onNodeWithContentDescription("2026-03-02").performClick(); waitForIdle(); assertEquals("2026-03-02", s["d"]); onNodeWithText("March 2026").assertExists()
    }
    @Test fun reorderByDragAndByAccessibilityAction() = uiTest {
        val s = show(state = mapOf("l" to listOf("a", "b", "c"))) { node("reorderable", "bind" to "l") { id = "list"; text("row {{item}}") { repeat("l", key = "item"); modifier("height" to 50) } } }
        onNodeWithTag("list").performTouchInput { down(center.copy(y = 25.dp.toPx())); advanceEventTime(800); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, 8.dp.toPx())) }; up() }; waitForIdle(); assertEquals(listOf("b", "c", "a"), s["l"])
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))[0].fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Move down" }.action(); waitForIdle(); assertEquals(listOf("c", "b", "a"), s["l"])
    }
    @Test fun confirmationsNeedTheFullGesture() = uiTest {
        val s = show(state = mapOf("n" to 0)) { column { node("slideToConfirm", "text" to "Slide") { id = "slide"; on("confirm") { increment("n") } }; node("holdButton", "text" to "Hold", "holdMs" to 1000) { id = "hold"; on("confirm") { increment("n", 10) } } } }
        onNodeWithTag("slide").performTouchInput { swipe(centerLeft, center, 200) }; waitForIdle(); assertEquals(0.0, s["n"]); onNodeWithTag("slide").performTouchInput { swipe(centerLeft, centerRight, 200) }; waitForIdle(); assertEquals(1.0, s["n"])
        onNodeWithTag("hold").performTouchInput { down(center); advanceEventTime(100); up() }; waitForIdle(); assertEquals(1.0, s["n"])
        onNodeWithTag("hold").performSemanticsAction(SemanticsActions.OnClick); waitForIdle(); assertEquals(11.0, s["n"])
    }
    @Test fun navigationAndPanes() = uiTest {
        val s = show(width = 900, state = mapOf("open" to false, "tab" to "a")) { row { node("navigationRail", "bind" to "tab", "items" to listOf(mapOf("label" to "Alpha", "value" to "a"), mapOf("label" to "Beta", "value" to "b"))); node("listDetail", "bind" to "open") { slot("list") { button("Pick") { onClick { set("open", true) } } }; slot("detail") { text("Detail") } } } }
        onNodeWithText("Beta").performClick(); onNodeWithText("Pick").performClick(); waitForIdle(); assertEquals("b", s["tab"]); onNodeWithText("Detail").assertExists(); onNodeWithText("Pick").assertExists()
    }
    @Test fun narrowPanesShowOne() = uiTest {
        show(state = mapOf("open" to true)) { node("listDetail", "bind" to "open") { slot("list") { text("List") }; slot("detail") { text("Detail") } } }; onNodeWithText("Detail").assertExists(); onNodeWithText("List").assertDoesNotExist()
    }
    @Test fun menuTreeAndFlip() = uiTest {
        val s = show { column { node("menu", "text" to "Actions", "items" to listOf(mapOf("label" to "Delete", "value" to "del"))) { on("select") { set("m", "{{value}}") } }; node("tree", "items" to listOf(mapOf("label" to "Root", "children" to listOf(mapOf("label" to "Leaf"))))) { on("select") { set("t", "{{value}}") } }
            node("flipCard") { id = "flip"; slot("front") { text("Front") }; slot("back") { text("Back") } } } }
        onNodeWithText("Actions").performClick(); onNodeWithText("Delete").performClick(); onNodeWithText("Leaf").assertDoesNotExist(); onNodeWithText("Root").performClick(); onNodeWithText("Leaf").performClick(); onNodeWithTag("flip").performClick(); waitForIdle()
        assertEquals("del", s["m"]); assertEquals("Leaf", s["t"]); onNodeWithText("Back").assertExists(); onNodeWithText("Front").assertDoesNotExist()
    }
    @Test fun scrollToReachesLazyItemsAndFocusMoves() = uiTest {
        val s = show(state = mapOf("rows" to List(200) { it }, "v" to "")) { node("lazyColumn") { text("r{{item}}") { repeat("rows") }; textField("v", "Last") { id = "last" } } }
        onNodeWithTag("last").assertDoesNotExist(); s.dispatch(actionsOf { action("focus", "id" to "last") }); waitForIdle(); onNodeWithTag("last").assertIsDisplayed().assertIsFocused()
    }
    @Test fun invalidFormFocusesTheFirstProblem() = uiTest {
        show(state = mapOf("a" to "ok", "b" to "")) { form("f") { button("Send") { onClick { validate("f") { } } }; textField("a", "A") { id = "a"; rules(rule("required")) }; textField("b", "B") { id = "b"; rules(rule("required", "Needed")) } } }
        onNodeWithText("Send").performClick(); waitForIdle(); onNodeWithTag("b").assertIsFocused()
    }
    @Test fun confirmDialogAndThemeSwitch() = uiTest {
        val s = show(dark = null) { column { text("{{env.dark ? 'night' : 'day'}}"); button("Ask") { onClick { action("confirm", "title" to "Sure?", "ok" to "Do it", "do" to listOf(mapOf("do" to "set", "args" to mapOf("path" to "r", "value" to 1)))) } }; button("Dark") { onClick { action("setTheme", "mode" to "dark") } }; button("Light") { onClick { action("setTheme", "mode" to "light") } } } }
        onNodeWithText("Ask").performClick(); onNodeWithText("Do it").performClick(); waitForIdle(); assertEquals(1.0, s["r"]); onNodeWithText("Sure?").assertDoesNotExist()
        onNodeWithText("Dark").performClick(); onNodeWithText("night").assertExists(); onNodeWithText("Light").performClick(); onNodeWithText("day").assertExists()
    }
    @Test fun mediaUsesTheAppsPlayerOrOpensTheLink() = uiTest {
        val opened = mutableListOf<Effect>(); show(WeftConfig(host = HostBridge { opened += it; null })) { node("video", "url" to "https://x.test/v.mp4", "title" to "Clip {{'{{'}}1") }
        onNodeWithContentDescription("Clip {{1").performClick(); waitForIdle(); assertEquals(listOf<Effect>(Effect.OpenUrl("https://x.test/v.mp4")), opened)
    }
    @Test fun sectionsAndMasonry() = uiTest {
        show(state = mapOf("g" to listOf(mapOf("t" to "Fruit", "i" to listOf("Apple")), mapOf("t" to "Veg", "i" to listOf("Kale"))))) { node("sections") { node("section", "title" to "{{item.t}}") { repeat("g"); text("{{x}}") { repeat("item.i", "x") } } } }
        listOf("Fruit", "Apple", "Veg", "Kale").forEach { onNodeWithText(it).assertExists() }
    }
    @Test fun a2uiSurfaceRuns() = uiTest {
        val sent = mutableListOf<String>(); val a = A2uiAdapter({ m, _ -> sent += m.toString() }, { 0 })
        a.accept(WeftJson.parseToJsonElement("""{"createSurface":{"surfaceId":"s","catalogId":"c","dataModel":{"name":""},"components":[{"id":"root","component":"Column","children":["f","b"]},{"id":"f","component":"TextField","label":"Name","value":{"@path":"/name"},"@checks":[{"condition":{"@call":"length","args":{"value":{"@path":"/name"},"min":3}},"message":"Too short"}]},{"id":"b","component":"Button","child":"t","@checks":[{"condition":{"@call":"length","args":{"value":{"@path":"/name"},"min":3}}}],"action":{"event":{"name":"save","context":{"n":{"@path":"/name"}}}}},{"id":"t","component":"Text","text":"Save"}]}}""") as kotlinx.serialization.json.JsonObject)
        setContent { A2uiSurface(a, "s") }
        onNodeWithText("Save").assertIsNotEnabled(); onNodeWithText("Name").performTextInput("Al"); onNodeWithText("Too short").assertExists(); onNodeWithText("Name").performTextInput("an"); onNodeWithText("Too short").assertDoesNotExist(); onNodeWithText("Save").performClick(); waitForIdle()
        assertTrue(sent.single().contains("\"name\":\"save\"") && sent.single().contains("anAl") || sent.single().contains("Alan"), sent.toString())
        a.accept(WeftJson.parseToJsonElement("""{"updateDataModel":{"surfaceId":"s","path":"/name","value":"Zed"}}""") as kotlinx.serialization.json.JsonObject); waitForIdle(); onNodeWithText("Zed").assertExists()
    }

    @Test fun nothingMovesWhenThatIsAskedFor() = uiTest {
        val doc = document("a") { state("on", false); state("done", 0); content { column {
            node("typewriter", "text" to "A long sentence", "charMs" to 1_000)
            node("confetti", "trigger" to "{{on}}") { on("finish") { set("done", "{{done + 1}}") } }
            text("{{env.reducedMotion ? 'still' : 'moving'}}")
        } } }
        lateinit var s: WeftSession; mainClock.autoAdvance = false
        setContent { CompositionLocalProvider(LocalReducedMotion provides true) { s = rememberWeftSession(doc); WeftView(s, dark = false) } }
        mainClock.advanceTimeBy(100)
        onNodeWithText("A long sentence").assertExists(); onNodeWithText("still").assertExists()
        s["on"] = true; mainClock.advanceTimeBy(200); assertEquals(1.0, s["done"])
    }
}
