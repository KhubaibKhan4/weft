@file:OptIn(ExperimentalTestApi::class)

package dev.weft.compose

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.JsonObject
import kotlin.random.Random
import kotlin.test.*

class ComposeTest {
    private fun ComposeUiTest.show(doc: Document, config: WeftConfig = WeftConfig(), registry: RendererRegistry = RendererRegistry.Default, modifier: Modifier = Modifier.size(400.dp, 700.dp)): () -> WeftSession {
        lateinit var session: WeftSession
        setContent { session = rememberWeftSession(doc, config); WeftView(session, modifier, registry, dark = false) }
        return { session }
    }

    @Test fun everyCatalogComponentHasARenderer() = assertEquals(Catalog.Default.components.keys - "lottie", RendererRegistry.Default.names, "lottie comes with weft-lottie")

    @Test fun tileProjectionWrapsAtTheDateLineAndClampsAtThePoles() {
        val tile = MapTile.at(Coordinate(0.0, 179.9), 3)
        assertEquals("https://tiles.example/3/7/4.png", tile.url("https://tiles.example/{z}/{x}/{y}.png"))
        assertEquals(0, tile.move(1, 0).x)
        assertEquals(0, MapTile.at(Coordinate(90.0, 0.0), 3).y)
        assertEquals(7, MapTile.at(Coordinate(-90.0, 0.0), 3).y)
        val center = tile.project(tile.center())
        assertEquals(0.5f, center.x, 0.0001f)
        assertEquals(0.5f, center.y, 0.0001f)
    }

    @Test fun mapPickerWritesCoordinatesAndFiresChange() = uiTest {
        val session = show(document("map") {
            content {
                node("locationPicker", "bind" to "selection", "north" to 60, "south" to 40, "west" to -10, "east" to 0) {
                    on("change") { set("updated", true) }
                }
            }
        })
        onNodeWithText("Select map center").performClick()
        onNodeWithText("50.0, -5.0").assertExists()
        assertEquals(50.0, session()["selection.latitude"].asNumber())
        assertEquals(-5.0, session()["selection.longitude"].asNumber())
        assertEquals(true, session()["updated"])
    }

    @Test fun workflowFieldBindsAndActionConfirms() = uiTest {
        val session = show(document("workflow") {
            state("email", "")
            content {
                column {
                    node("emailAddressField", "bind" to "email") { id = "email-field" }
                    node("checkoutAction", "confirm" to true) { onClick { set("confirmed", true) } }
                }
            }
        })
        onNodeWithTag("email-field").performTextInput("alex@example.org")
        onNodeWithText("Checkout").performClick()
        onNodeWithText("Cancel").performClick()
        assertNull(session()["confirmed"])
        onNodeWithText("Checkout").performClick()
        onNodeWithText("Confirm").performClick()
        waitForIdle()
        assertEquals("alex@example.org", session()["email"])
        assertEquals(true, session()["confirmed"])
    }

    @Test fun clicksStateAndConditions() = uiTest {
        show(document("a") { state("n", 0); content { column { text("Count {{n}}"); text("Big") { visibleIf = "n > 1" }; button("Add") { onClick { increment("n") } } } } })
        onNodeWithText("Count 0").assertExists(); onNodeWithText("Big").assertDoesNotExist()
        onNodeWithText("Add").performClick(); onNodeWithText("Add").performClick()
        onNodeWithText("Count 2").assertExists(); onNodeWithText("Big").assertExists()
    }
    @Test fun formBindsValidatesAndClearsErrors() = uiTest {
        val s = show(document("a") { state("email", ""); content { form("f") { textField("email", "Email") { id = "field"; rules(rule("required", "Needed"), rule("email", "Not an email")) }; button("Send") { onClick { validate("f") { set("sent", true) } } } } } })
        onNodeWithText("Send").performClick(); onNodeWithText("Needed", useUnmergedTree = true).assertExists()
        onNodeWithTag("field").performTextInput("ada"); onNodeWithText("Needed", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithText("Send").performClick(); onNodeWithText("Not an email", useUnmergedTree = true).assertExists()
        onNodeWithTag("field").performTextInput("@b.co"); onNodeWithText("Send").performClick(); waitForIdle()
        assertEquals("ada@b.co", s()["email"]); assertEquals(true, s()["sent"])
    }
    @Test fun unknownAndBrokenNodesDoNotBreakTheScreen() = uiTest {
        val problems = mutableListOf<Problem>()
        show(document("a") { content { column { node("hologram") { fallback { text("Flat version") } }; node("nothing"); text("{{nope(1)}}"); text("Still here") } } }, WeftConfig(onProblem = { problems += it }))
        onNodeWithText("Flat version").assertExists(); onNodeWithText("Still here").assertExists(); waitForIdle(); assertEquals(2, problems.size, "$problems")
    }
    @Test fun customComponentAndOnlyChangedNodesRecompose() = uiTest {
        val counts = mutableMapOf<String, Int>()
        val registry = RendererRegistry.Default.with("probe") { counts[props.text("name")] = (counts[props.text("name")] ?: 0) + 1; Text(props.text("value"), modifier) }
        val s = show(document("a") { state("a", 1); state("b", 1); content { column { node("probe", "name" to "a", "value" to "{{a}}"); node("probe", "name" to "b", "value" to "B{{b}}") } } }, registry = registry)
        waitForIdle(); val before = counts.toMap(); s()["a"] = 2; waitForIdle()
        assertEquals(before.getValue("a") + 1, counts["a"]); assertEquals(before["b"], counts["b"])
    }
    @Test fun changingOneRowRecomposesOneRow() = uiTest {
        var count = 0
        val registry = RendererRegistry.Default.with("probe") { count++; Text(props.text("value"), modifier) }
        val s = show(document("a") { state("rows", List(5) { mapOf("n" to it) }); content { column { node("probe", "value" to "r{{item.n}}") { repeat("rows") } } } }, registry = registry)
        waitForIdle(); count = 0; s()["rows[2].n"] = 99; waitForIdle(); onNodeWithText("r99").assertExists(); assertEquals(1, count)
    }
    @Test fun nestedScrollersFallBackInsteadOfCrashing() = uiTest {
        show(document("a") { state("l", listOf(1, 2, 3)); content { column(scroll = true) { lazyColumn { text("r{{item}}") { repeat("l") } }; grid(columns = 2) { text("g{{item}}") { repeat("l") } }; column(scroll = true) { text("deep") }; scaffold { text("frame") } } } })
        listOf("r3", "g3", "deep", "frame").forEach { onNodeWithText(it).assertExists() }
    }
    @Test fun impressionsNeedVisibilityAndDwell() = uiTest {
        val seen = mutableListOf<String>()
        show(document("a") { content { column(scroll = true) { text("top") { track = Tracking("top", dwellMs = 500) }; spacer(3000); text("below") { track = Tracking("below") } } } }, WeftConfig(analytics = { seen += it.name }))
        waitForIdle(); mainClock.advanceTimeBy(600); waitForIdle(); assertEquals(listOf("top"), seen)
        onNodeWithText("below").performScrollTo(); waitForIdle(); assertEquals(listOf("top", "below"), seen)
    }
    @Test fun streamsBuildUp() = uiTest {
        val json = """{"root":{"type":"column","children":[{"type":"text","props":{"text":"First"}},{"type":"text","props":{"text":"Second"}}]}}"""
        val chunks = MutableSharedFlow<String>(replay = 10)
        setContent { WeftStream(remember { chunks.toDocuments() }) }
        chunks.tryEmit(json.substring(0, 80)); waitForIdle(); onNodeWithText("First").assertExists(); onNodeWithText("Second").assertDoesNotExist()
        chunks.tryEmit(json.substring(80)); waitForIdle(); onNodeWithText("Second").assertExists()
    }
    @Test fun adaptiveOverridesFollowWidth() = uiTest {
        show(document("a") { content { text("small") { at("medium", mapOf("text" to "large")) } } }, modifier = Modifier.requiredSize(700.dp, 300.dp)); onNodeWithText("large").assertExists()
    }
    @Test fun dialogAndPatch() = uiTest {
        val a = document("a", 1) { template("d") { text("In dialog {{who}}") }; content { button("Open") { onClick { dialog("d", "who" to "Ada") } } } }
        val s = show(a); onNodeWithText("Open").performClick(); onNodeWithText("In dialog Ada").assertExists()
        s().show(null); s().apply(Patch(1, 2, listOf(PatchOp.Props("", JsonObject(mapOf("text" to "Changed".toJson())))))); waitForIdle(); onNodeWithText("Changed").assertExists()
    }

    @Test fun drawingsHaveASize() = uiTest {
        show(document("a") { content { column {
            iconButton("back", "Back") { }; icon("star") { id = "plain" }; node("icon", "name" to "star", "size" to 48) { id = "big" }
            node("sparkline", "values" to listOf(1, 2)) { id = "spark" }; node("canvas", "width" to 40, "height" to 20, "ops" to emptyList<Any>()) { id = "canvas" }
        } } }, modifier = Modifier.size(300.dp, 500.dp)) // narrower than any phone
        onNodeWithContentDescription("Back", useUnmergedTree = true).assertWidthIsEqualTo(24.dp)
        onNodeWithTag("plain").assertWidthIsEqualTo(24.dp); onNodeWithTag("big").assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
        onNodeWithTag("spark").assertWidthIsEqualTo(96.dp); onNodeWithTag("canvas").assertWidthIsEqualTo(300.dp).assertHeightIsEqualTo(150.dp) // fills the width, keeps 40:20
    }
    @Test fun squeezedSegmentsSettle() = uiTest {
        show(document("a") { state("v", "a"); content { node("segmented", "bind" to "v", "options" to listOf("a", "b", "c")) { modifier("maxWidth" to 1) } } }); waitForIdle()
    }

    /** The server controls every value, so none of them may crash the app. */
    private fun hostile(range: IntRange) = uiTest {
        val nasty = listOf<Any?>(null, "", "x", -1, 0, 1e18, -1e18, 0.5, true, emptyList<Any>(), listOf(null, -5, "a", listOf(1), mapOf("a" to 1)), mapOf("x" to -1), "#zzz", "{{1/0}}", "{{", "M 0 0 Q", List(3) { mapOf("label" to it, "value" to it, "key" to "k", "values" to listOf(1, -3, "z")) })
        val keys = listOf("width", "height", "size", "padding", "margin", "weight", "radius", "aspectRatio", "alpha", "scale", "rotate", "offset", "shadow", "border", "background", "minWidth", "maxWidth", "fill", "blur", "align")
        val specs = Catalog.Default.components.values.toList(); val r = Random(range.first + 11)
        var doc by mutableStateOf(Document("h", Node("text")))
        setContent { key(doc.revision) { WeftView(rememberWeftSession(doc), Modifier.size(400.dp, 600.dp), dark = false) } }
        for (round in range) specs.forEachIndexed { i, spec ->
            val props = spec.props.associate { it.name to if (it.name == "bind") "v" else nasty.random(r) }
            val node = Node(spec.name, "n", props.toJson() as JsonObject, List(3) { keys.random(r) to nasty.random(r) }.toMap().toJson() as JsonObject, listOf(Node("text", props = JsonObject(mapOf("text" to "kid".toJson())))), on = mapOf("click" to listOf(Action("nope")), "endReached" to listOf(Action("log"))))
            // The last line in the log names the culprit if the whole device dies.
            println("Trying $round ${spec.name}"); val started = kotlin.time.TimeSource.Monotonic.markNow()
            try { doc = Document("h", Node(listOf("column", "row", "box", "lazyColumn").random(r), children = listOf(node)), revision = round * 100L + i + 1, state = mapOf("v" to nasty.random(r)).toJson() as JsonObject); waitForIdle(); assertTrue(started.elapsedNow().inWholeSeconds < 10, "too slow") }
            catch (e: Throwable) { println("FUZZ ${doc.encode()}"); throw AssertionError("Crashed on ${WeftJson.encodeToString(Node.serializer(), node)} with ${doc.state}: $e after ${started.elapsedNow()}", e) }
        }
    }
    @Test fun theAppKnowsWhichScreenShows() = uiTest {
        val seen = mutableListOf<String?>(); val config = WeftConfig(onScreen = { seen += it?.let { s -> "${s.id}@${s.revision}" } }); var doc by mutableStateOf<Document?>(Document("home", Node("text"), revision = 3))
        setContent { doc?.let { d -> key(d.id) { WeftView(rememberWeftSession(d, config)) } } }; waitForIdle(); assertEquals(listOf<String?>("home@3"), seen)
        doc = Document("shop", Node("text"), revision = 8); waitForIdle(); assertEquals(listOf("home@3", "shop@8"), seen.filterNotNull(), "with a moment of nothing in between"); assertEquals("shop@8", seen.last()); doc = null; waitForIdle(); assertEquals(null, seen.last())
    }
    @Test fun hostilePropsNeverCrash1() = hostile(0..4)
    @Test fun hostilePropsNeverCrash2() = hostile(5..9)
    @Test fun hostilePropsNeverCrash3() = hostile(10..14)
    @Test fun hostilePropsNeverCrash4() = hostile(15..19)
    @Test fun hostilePropsNeverCrash5() = hostile(20..24)
    @Test fun hostilePropsNeverCrash6() = hostile(25..29)
    @Test fun hostilePropsNeverCrash7() = hostile(30..34)
    @Test fun hostilePropsNeverCrash8() = hostile(35..39)
    @Test fun hostilePropsNeverCrash9() = hostile(40..44)
    @Test fun hostilePropsNeverCrash10() = hostile(45..49)
    @Test fun hostilePropsNeverCrash11() = hostile(50..54)
    @Test fun hostilePropsNeverCrash12() = hostile(55..59)
}
