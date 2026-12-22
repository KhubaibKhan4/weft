package playground

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.weft.compose.*
import dev.weft.core.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*

/** The open document and what it does. [log] receives a kind and a line of text; `state` replaces the previous one. */
class Playground(private val log: (kind: String, text: String) -> Unit) {
    var document by mutableStateOf<Document?>(null)
        private set
    var dark by mutableStateOf(false)
    /** Room for the clock and the camera of the phone frame. */
    var statusBar by mutableStateOf(false)
    private var run by mutableStateOf(0)

    /** Checks [text]. A broken text keeps the last working screen. */
    fun edit(text: String): Checked = check(text).also { if (it.document != null) document = it.document }

    /** Starts again from the document's own state. */
    fun restart() { run++ }

    // Nothing leaves the page. A shared link can hold anyone's screen, so requests and links are only reported.
    private val transport = Transport { request ->
        val path = request.url.removePrefix(BASE)
        log("request", "${request.method} $path" + request.body?.let { " $it" }.orEmpty())
        delay(400)
        val replies = document?.meta?.get("replies") as? JsonObject
        HttpResponse(200, (replies?.get("${request.method} $path") ?: buildJsonObject { put("ok", true) }).toString())
    }

    private fun config() = WeftConfig(
        transport = transport, baseUrl = BASE,
        host = { effect -> log("app", describe(effect)); null },
        analytics = { log("event", "${it.name} ${it.params.toJson()}") },
        onProblem = { log("problem", it.message) },
    )

    private fun describe(effect: Effect): String = when (effect) {
        is Effect.Navigate -> "Go to '${effect.route}' ${effect.params.toJson()}"
        Effect.Back -> "Go back"
        is Effect.PopTo -> "Go back to '${effect.route}'"
        Effect.Reload -> "Reload the screen"
        is Effect.Prefetch -> "Load '${effect.route}' in advance"
        is Effect.OpenUrl -> "Open ${effect.url}"
        is Effect.Copy -> "Copy \"${effect.text}\""
        is Effect.Share -> "Share \"${effect.text}\""
        is Effect.Haptic -> "Vibrate (${effect.kind})"
        is Effect.Emit -> "Emit '${effect.name}' ${effect.payload.toJson()}"
    }

    @Composable
    fun Preview() {
        MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                val current = document ?: return@Surface
                key(run, current.id) {
                    val session = rememberWeftSession(current, remember { config() })
                    val state by session.state.collectAsState()
                    LaunchedEffect(state.data, state.machines) { log("state", show(session.redact(state.data).toJson(), state.machines)) }
                    Column(Modifier.fillMaxSize().background(top(current))) {
                        if (statusBar) Spacer(Modifier.height(44.dp))
                        WeftView(session, Modifier.weight(1f).fillMaxWidth(), images = pictureLoader, dark = dark)
                    }
                }
            }
        }
    }

    @Composable
    private fun top(document: Document): Color {
        val colors = document.theme?.let { if (dark) it.dark.ifEmpty { it.light } else it.light }
        return colors?.get("surface")?.let(::parseColor)?.let { Color(it) } ?: MaterialTheme.colorScheme.surface
    }

    private fun show(data: JsonElement, machines: Map<String, String>) =
        STATE.encodeToString(JsonElement.serializer(), if (machines.isEmpty()) data else JsonObject((data as JsonObject) + ("machine" to machines.toJson())))

    private companion object {
        const val BASE = "https://playground.invalid"
        val STATE = Json { prettyPrint = true }
    }
}
