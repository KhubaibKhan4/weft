package sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.weft.compose.*
import dev.weft.core.*
import dev.weft.lottie.withLottie
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.jsonObject

/** What this app can draw. */
internal val COMPONENTS = RendererRegistry.Default.withLottie()

class SampleHooks(
    val remote: StateFlow<Map<String,Any?>> = MutableStateFlow(emptyMap()),
    val shown: (ShownScreen?) -> Unit = {},
    val event: (AnalyticsEvent) -> Unit = {},
    val problem: (Problem) -> Unit = {},
    val demoAudience: String? = null,
    val goal: (String) -> Unit = {},
)

/** [serverUrl] is where `:sample-server` runs. The app starts on the pretend server, which needs nothing. */
@Composable
fun App(storage: Storage, connectivity: Connectivity, modifier: Modifier = Modifier, serverUrl: String = "http://localhost:$SAMPLE_PORT", hooks: SampleHooks = SampleHooks()) {
    var real by rememberSaveable { mutableStateOf(false) }
    key(real) { Demo(remember { if (real) realBackend(serverUrl, storage, hooks.demoAudience) else fakeBackend(storage) }, connectivity, modifier, real, hooks) { real = it } }
}

@Composable
private fun Demo(server: Backend, connectivity: Connectivity, modifier: Modifier, real: Boolean, hooks: SampleHooks, onReal: (Boolean) -> Unit) {
    DisposableEffect(server) { onDispose { server.close() } }
    val host = rememberPlatformHost { println("host: $it"); null }
    val config = remember { WeftConfig(env = mapOf("remote" to hooks.remote.value), transport = server.transport, storage = server.storage, baseUrl = server.baseUrl, recorder = Recorder(), analytics = { hooks.event(it); if (real) hooks.goal(it.name) }, onProblem = { hooks.problem(it); println("weft: ${it.screen}@${it.revision}: ${it.message}") }, onScreen = { hooks.shown(it); println("screen: ${it?.id}@${it?.revision}") }, host = host) }
    val native = remember { mutableStateOf<String?>(null) }
    val router = rememberRouter { routes, saved -> Router(DocumentRepository(server.loader, config.storage, server.verifier, capabilities = COMPONENTS.capabilities(config)), "home", routes, config, native = { (it.route == "stream" || it.route == "agent").also { ours -> if (ours) native.value = it.route } }, restored = saved, live = server.live) }
    // Update the SDUI expression environment without replacing navigation or draft state.
    val remote by hooks.remote.collectAsState()
    val stack by router.stack.collectAsState()
    stack.forEach { screen ->
        val status by screen.status.collectAsState()
        LaunchedEffect(status, remote) { (status as? ScreenStatus.Ready)?.session?.setEnv("remote", remote) }
    }
    // The queue empties itself when both the real network and the pretend server are up.
    LaunchedEffect(Unit) { config.queue.autoFlush(this, object : Connectivity { override val online = combine(connectivity.online, server.up) { a, b -> a && b } }) }
    val dark = when (config.theme.collectAsState().value) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val online by server.up.collectAsState()
    var inspect by remember { mutableStateOf(false) }
    var queued by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { queued = config.queue.pending().size; delay(300) } }

    MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
        Surface(modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding()) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                val compact = maxWidth < 390.dp
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Switch(online, { on -> server.up.value = on })
                    Text(if (online) "Online" else if (compact) "Offline" else "Offline, $queued queued", Modifier.weight(1f),
                        maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    FilterChip(real, { onReal(!real) }, { Text(if (compact) "Server" else "Local server") })
                    if (compact) TextButton({ inspect = !inspect }) { Text(if (inspect) "Hide" else "Inspect") }
                    else TextButton({ inspect = !inspect }) { Text(if (inspect) "Hide inspector" else "Inspector") }
                }
            }
            if (native.value != null) Column {
                SystemBack { native.value = null }
                TextButton({ native.value = null }) { Text("Back to demos") }
                if (native.value == "agent") {
                    var said by remember { mutableStateOf("") }
                    val agent = remember { A2uiAdapter({ message, _ -> said = message.toString() }).also { a -> AGENT_MESSAGES.forEach { a.accept(WeftJson.parseToJsonElement(it).jsonObject) } } }
                    if (said.isNotEmpty()) Text("Sent to the agent: $said", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
                    A2uiSurface(agent, "trip", Modifier.fillMaxSize().padding(16.dp))
                } else WeftStream(remember { flow { STREAM.chunked(7).forEach { emit(it); delay(35) } }.toDocuments() }, Modifier.fillMaxSize())
            } else BoxWithConstraints(Modifier.fillMaxSize()) {
                val stack by router.stack.collectAsState()
                val session = (stack.last().status.collectAsState().value as? ScreenStatus.Ready)?.session
                val wide = maxWidth > 900.dp
                if (wide) Row { WeftHost(router, Modifier.weight(1f), COMPONENTS); if (inspect && session != null) WeftInspector(session, Modifier.width(380.dp).fillMaxHeight()) }
                else Column { WeftHost(router, Modifier.weight(1f), COMPONENTS); if (inspect && session != null) WeftInspector(session, Modifier.fillMaxWidth().height(260.dp)) }
            }
        } }
    }
}
