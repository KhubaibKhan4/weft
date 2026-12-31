@file:OptIn(ExperimentalTestApi::class)

package dev.weft.compose

import androidx.compose.foundation.layout.size
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
    /** What badges and avatars write with, on the theme's colors and on ones from a document, in light and dark. */
    @Test fun lettersOnAColorCanBeRead() = uiTest {
        val pairs = mutableListOf<Pair<Color, Color>>()
        setContent { for (scheme in listOf(lightColorScheme(), darkColorScheme())) MaterialTheme(scheme) { for (c in listOf(BadgeDefaults.containerColor, scheme.primaryContainer, scheme.tertiary, Color(0xFFFFE08A), Color(0xFF14324A), Color(0xFF7A7A7A))) pairs += c to onColor(c) } }
        waitForIdle(); assertEquals(12, pairs.size)
        for ((back, front) in pairs) { val a = back.luminance() + .05f; val b = front.luminance() + .05f; assertTrue(maxOf(a, b) / minOf(a, b) >= 4f, "$front on $back") }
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
