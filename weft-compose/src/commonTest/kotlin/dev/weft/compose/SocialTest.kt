@file:OptIn(ExperimentalTestApi::class)

package dev.weft.compose

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import dev.weft.core.*
import kotlin.test.*

class SocialTest {
    private fun ComposeUiTest.show(json: String, state: String = "", config: WeftConfig = WeftConfig()): () -> WeftSession {
        lateinit var s: WeftSession; val doc = Document.decode("""{"id":"t","state":{$state},"root":$json}""")
        setContent { MaterialTheme { s = rememberWeftSession(doc, config); WeftView(s, Modifier.size(400.dp, 700.dp)) } }; waitForIdle(); return { s }
    }
    private fun set(path: String, value: String) = """[{"do":"set","args":{"path":"$path","value":"$value"}}]"""

    @Test fun anIconCanBeAPictureWithItsOwnColors() = uiTest {
        val asked = mutableListOf<String>(); val images: ImageLoader = { url, _, _, modifier -> asked += url; androidx.compose.foundation.layout.Box(modifier) }
        val doc = Document.decode("""{"id":"t","icons":{"logo":"https://cdn.test/logo.png","dot":"M4 4h16v16h-16Z"},"root":{"type":"row","children":[{"type":"icon","props":{"name":"logo"}},{"type":"icon","props":{"name":"dot"}}]}}""")
        setContent { MaterialTheme { WeftView(rememberWeftSession(doc, WeftConfig()), images = images) } }; waitForIdle(); assertEquals(setOf("https://cdn.test/logo.png"), asked.toSet())
    }
    @Test fun likesCountThisPersonOnTop() = uiTest {
        val s = show("""{"type":"likeButton","props":{"bind":"mine","count":12}}""", """"mine":false"""); onNodeWithText("12", useUnmergedTree = true).assertExists()
        onNode(hasClickAction()).performClick(); waitForIdle(); assertEquals(true, s()["mine"]); onNodeWithText("13", useUnmergedTree = true).assertExists()
    }
    @Test fun messagesAreSentOnlyWithWords() = uiTest {
        val s = show("""{"type":"chatInput","props":{"bind":"m","placeholder":"Message"},"on":{"send":${set("sent", "{{m}}")}}}""", """"m":"","sent":"""""); onNode(hasSetTextAction()).performTextInput("Hi"); waitForIdle()
        onNode(hasContentDescription("Send")).performClick(); waitForIdle(); assertEquals("Hi", s()["sent"])
    }
    @Test fun aSplashEndsByItself() = uiTest {
        val s = show("""{"type":"splash","props":{"title":"Tea shop","durationMs":900},"on":{"finish":${set("done", "yes")}}}"""); onNodeWithText("Tea shop").assertExists(); mainClock.advanceTimeBy(1_500); waitForIdle(); assertEquals("yes", s()["done"])
    }
    @Test fun bottomNavigationKeepsTheChoice() = uiTest {
        val s = show("""{"type":"bottomBar","props":{"bind":"tab","items":[{"label":"Home","icon":"home","value":"a"},{"label":"Me","icon":"person","value":"b","badge":3}]}}""", """"tab":"a""""); onNodeWithText("Me").performClick(); waitForIdle(); assertEquals("b", s()["tab"])
    }
    @Test fun platformsAreKnown() = uiTest { val s = show("""{"type":"text","props":{"text":"{{env.platform}}"}}"""); assertEquals(PLATFORM, s().evaluate("env.platform")); onNodeWithText(PLATFORM).assertExists() }
}
