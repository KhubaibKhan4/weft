package dev.weft.compose

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.*
import dev.weft.core.*
import kotlinx.coroutines.flow.Flow

/** Draws a component. Read [NodeScope.props], apply [NodeScope.modifier] once, and call [NodeScope.Children] if it has any. */
public typealias Renderer = @Composable NodeScope.() -> Unit

/** Loads images with whatever library the app already uses, such as Coil. */
public typealias ImageLoader = @Composable (url: String, description: String?, scale: ContentScale, modifier: Modifier) -> Unit

public class RendererRegistry private constructor(internal val renderers: Map<String, Renderer>, internal val ownsClick: Set<String>) {
    public val names: Set<String> get() = renderers.keys

    /** Adds or replaces a component. Set [handlesClick] when the renderer fires `click` itself. */
    public fun with(type: String, handlesClick: Boolean = false, renderer: Renderer): RendererRegistry =
        RendererRegistry(renderers + (type to renderer), if (handlesClick) ownsClick + type else ownsClick - type)

    /**
     * Adds a component whose props arrive as your own class. If the server sends props it cannot use, the node's fallback shows instead, and
     * the problem is reported.
     */
    public fun <T : Any> with(component: TypedComponent<T>, handlesClick: Boolean = false, renderer: @Composable NodeScope.(T) -> Unit): RendererRegistry = with(component.name, handlesClick) {
        val read = remember(component, props.values) { runCatching { component.read(props.values) } }
        val value = read.getOrNull()
        if (value != null) renderer(value) else {
            val problem = read.exceptionOrNull()
            LaunchedEffect(problem?.message) { session.report(problem?.message ?: "Component '${component.name}' got props it cannot use", node.id, problem) }
            node.fallback?.let { RenderNodes(listOf(it), locals, "$key!") }
        }
    }

    /** What this build can show. Send it to the server, and give it to [DocumentRepository]. */
    public fun capabilities(config: WeftConfig): Capabilities = config.capabilities.copy(components = names + Catalog.Structural)

    public companion object {
        public val Default: RendererRegistry = RendererRegistry(
            layoutRenderers + moreLayoutRenderers + displayRenderers + moreDisplayRenderers + chartRenderers + moreChartRenderers + inputRenderers + moreInputRenderers + engagementRenderers + loaderRenderers + socialRenderers + deviceDisplayRenderers + nativeControlRenderers + workflowRenderers,
            setOf("button", "iconButton", "fab", "card", "listItem") + workflowOwnsClick,
        )
    }
}

/**
 * For tools that need to know where nodes are drawn, such as a visual builder. The modifier it returns goes around every drawn node,
 * outside its margin. A node that repeats is drawn, and decorated, once per item.
 */
public val LocalNodeDecorator: ProvidableCompositionLocal<(@Composable (Node) -> Modifier)?> = staticCompositionLocalOf { null }

internal class Target(val view: androidx.compose.foundation.relocation.BringIntoViewRequester, val focus: androidx.compose.ui.focus.FocusRequester)

internal class RenderEnvironment(
    val session: WeftSession,
    val registry: RendererRegistry,
    val images: ImageLoader?,
    val media: MediaPlayer?,
    private val document: State<Document>,
    private val state: State<SessionState>,
    private val env: State<Map<String, Any?>>,
) {
    val resolver = TreeResolver(session)
    val targets = mutableMapOf<String, Target>()
    val lists = mutableListOf<suspend (String) -> Boolean>()

    /** Subscribes the current snapshot observer, so a node recomposes only when its own resolved values change. */
    fun observe() { document.value; state.value; env.value }
    val current: Document get() = document.value
    val snapshot: SessionState get() = state.value
}

internal val LocalWeft = staticCompositionLocalOf<RenderEnvironment> { error("Use this inside WeftView") }
/** Axis that already scrolls around the current node. A second scroller on the same axis would crash Compose. */
internal val LocalScrollsVertically = compositionLocalOf { false }
internal val LocalScrollsHorizontally = compositionLocalOf { false }

/**
 * Renders a running [session]. The caller owns the session and closes it; see [rememberWeftSession].
 *
 * @param images how to load images. Without it, images show their description.
 * @param media how to play video and audio. Without it, tapping opens the link.
 * @param dark overrides both the system setting and the `setTheme` action.
 */
@Composable
public fun WeftView(
    session: WeftSession,
    modifier: Modifier = Modifier,
    registry: RendererRegistry = RendererRegistry.Default,
    images: ImageLoader? = null,
    media: MediaPlayer? = null,
    dark: Boolean? = null,
) {
    val document = session.document.collectAsState()
    val state = session.state.collectAsState()
    val env = session.env.collectAsState()
    val environment = remember(session, registry, images, media) { RenderEnvironment(session, registry, images, media, document, state, env) }
    val choice by session.config.theme.collectAsState()
    val night = dark ?: when (choice) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val still = reducedMotion()
    val rtl = env.value["locale"].asText().substringBefore('-') in RTL
    CompositionLocalProvider(LocalWeft provides environment, LocalReducedMotion provides still, LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        WeftTheme(document.value.theme, night, dark == null && choice != "system") {
            BoxWithConstraints(modifier) {
                val width = if (maxWidth < 600.dp) "compact" else if (maxWidth < 840.dp) "medium" else "expanded"
                // Set before children compose, so the first frame already uses the right layout.
                remember(session, width, night, still) { session.setEnv("width", width); session.setEnv("dark", night); session.setEnv("reducedMotion", still); if ("platform" !in session.config.env) session.setEnv("platform", PLATFORM) }
                // Before drawing, so that a crash while drawing names this screen and not the one before it.
                val shown = ShownScreen(document.value.id, document.value.revision)
                remember(environment, shown) { session.config.shows(environment, shown) }
                DisposableEffect(environment) { onDispose { session.config.shows(environment, null) } }
                RenderNodes(listOf(document.value.root), emptyMap(), "")
                Overlays(session, state)
                Commands(environment)
            }
        }
    }
}

/** Carries out `scrollTo`, `focus` and `announce`. */
@Composable
private fun Commands(weft: RenderEnvironment) {
    var spoken by remember { mutableStateOf("") }
    LaunchedEffect(weft) {
        weft.session.commands.collect { command ->
            val id = when (command) { is UiCommand.Announce -> { spoken = command.text; return@collect }; is UiCommand.ScrollTo -> command.id; is UiCommand.Focus -> command.id }
            // The node may be about to appear, or sit in a lazy list that has to scroll first.
            if (weft.targets[id] == null) { withFrameNanos { }; if (weft.targets[id] == null) weft.lists.toList().firstOrNull { it(id) }; withFrameNanos { } }
            val target = weft.targets[id] ?: return@collect
            target.view.bringIntoView()
            if (command is UiCommand.Focus) runCatching { target.focus.requestFocus() }
        }
    }
    if (spoken.isNotEmpty()) Box(Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Assertive; contentDescription = spoken })
}

private val RTL = setOf("ar", "he", "fa", "ur", "ps", "sd", "yi", "dv")

/** Creates, starts and closes a session along with this composable. A new [document] with the same id is hot-swapped in. */
@Composable
public fun rememberWeftSession(document: Document, config: WeftConfig = remember { WeftConfig() }): WeftSession {
    val scope = rememberCoroutineScope()
    val session = remember(document.id, config) { WeftSession(document, config, scope).also { it.start() } }
    LaunchedEffect(session, document) { if (session.document.value != document && session.document.value.revision <= document.revision) session.replace(document) }
    DisposableEffect(session) { onDispose { session.close() } }
    return session
}

/** Renders documents as they arrive, for language-model output or slow networks. See [toDocuments]. */
@Composable
public fun WeftStream(
    documents: Flow<Document>,
    modifier: Modifier = Modifier,
    config: WeftConfig = remember { WeftConfig() },
    registry: RendererRegistry = RendererRegistry.Default,
    images: ImageLoader? = null,
    media: MediaPlayer? = null,
    placeholder: @Composable () -> Unit = { CircularProgressIndicator() },
) {
    var latest by remember(documents) { mutableStateOf<Document?>(null) }
    LaunchedEffect(documents) { documents.collect { latest = it } }
    val document = latest
    if (document == null) placeholder() else WeftView(rememberWeftSession(document, config), modifier, registry, images, media)
}

/**
 * Creates a router that survives rotation and, on Android, the system closing the app in the background.
 * [create] receives the saved back stack to pass on as `restored`.
 */
@Composable
public fun rememberRouter(create: (scope: kotlinx.coroutines.CoroutineScope, restored: String?) -> Router): Router {
    val scope = rememberCoroutineScope()
    return androidx.compose.runtime.saveable.rememberSaveable(saver = androidx.compose.runtime.saveable.Saver({ it.save() }, { create(scope, it) })) { create(scope, null) }
}

/** Runs [action] when the user presses or swipes back. The innermost active one wins. */
@Composable
public fun SystemBack(enabled: Boolean = true, action: () -> Unit) {
    // Absent in some hosts, such as a bare desktop window or a test.
    if (LocalNavigationEventDispatcherOwner.current == null) return
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = enabled, onBackCompleted = action)
}

/**
 * Shows the top screen of a [router], with loading, error and stale states. The system back button and gesture go back
 * through the router, and leave the app from its first screen. Pass `systemBack = false` to handle that yourself.
 */
@Composable
public fun WeftHost(
    router: Router,
    modifier: Modifier = Modifier,
    registry: RendererRegistry = RendererRegistry.Default,
    images: ImageLoader? = null,
    media: MediaPlayer? = null,
    systemBack: Boolean = true,
    loading: @Composable () -> Unit = { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() } },
    failed: @Composable (message: String, retry: () -> Unit) -> Unit = { message, retry ->
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Text(message); Button(retry) { Text("Try again") }
        }
    },
) {
    val stack by router.stack.collectAsState()
    if (systemBack) SystemBack(stack.size > 1) { router.back() }
    val still = reducedMotion()
    AnimatedContent(stack.last(), modifier, transitionSpec = {
        if (still) return@AnimatedContent fadeIn() togetherWith fadeOut()
        val forward = targetState.key > initialState.key
        (fadeIn() + slideInHorizontally { if (forward) it / 8 else -it / 8 }) togetherWith fadeOut()
    }, contentKey = { it.key }) { screen ->
        when (val status = screen.status.collectAsState().value) {
            ScreenStatus.Loading -> loading()
            is ScreenStatus.Failed -> failed(status.message) { router.reload(screen) }
            is ScreenStatus.Ready -> WeftView(status.session, Modifier.fillMaxSize(), registry, images, media)
        }
    }
}

/** Takes the state holder, not its value: reading it in [WeftView] would recompose the whole tree on every change. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.Overlays(session: WeftSession, holder: State<SessionState>) {
    val shown by remember(holder) { derivedStateOf { holder.value.overlay } }
    val pending by remember(holder) { derivedStateOf { holder.value.message } }
    shown?.let { overlay ->
        val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalScrollsVertically provides false, LocalScrollsHorizontally provides false) {
                RenderNodes(listOf(overlay.node), overlay.locals, "overlay")
            }
        }
        val dismiss = { session.show(null) }
        if (overlay.kind == "sheet") {
            ModalBottomSheet(onDismissRequest = dismiss) { Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) { content() } }
        } else {
            Dialog(dismiss, DialogProperties(dismissOnBackPress = overlay.dismissible, dismissOnClickOutside = overlay.dismissible)) {
                Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) { Box(Modifier.padding(24.dp)) { content() } }
            }
        }
    }
    val host = remember { SnackbarHostState() }; var last by remember { mutableStateOf<Message?>(null) }
    pending?.let { message ->
        LaunchedEffect(message.id) {
            last = message
            val shown = suspend { host.showSnackbar(message.text, message.actionLabel, message.durationMs == 0L, if (message.durationMs == null) SnackbarDuration.Short else SnackbarDuration.Indefinite) }
            val result = message.durationMs?.takeIf { it > 0 }?.let { kotlinx.coroutines.withTimeoutOrNull(it) { shown() } } ?: if ((message.durationMs ?: 0) > 0) SnackbarResult.Dismissed else shown()
            if (result == SnackbarResult.ActionPerformed) session.dispatch(message.onAction, message.locals)
            session.consumeMessage(message.id)
        }
    }
    val look = when (last?.kind) { "success" -> Color(0xFF1E7A57) to "check"; "warning" -> Color(0xFF8A5B00) to "warning"; "error" -> Color(0xFFB3261E) to "error"; "info" -> Color(0xFF2A5D9F) to "info"; else -> null }
    SnackbarHost(host, Modifier.align(if (last?.top == true) Alignment.TopCenter else Alignment.BottomCenter)) { data ->
        if (look == null) Snackbar(data) else Snackbar(Modifier.padding(12.dp), containerColor = look.first, contentColor = Color.White,
            action = data.visuals.actionLabel?.let { label -> { TextButton({ data.performAction() }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(label) } } },
            dismissAction = if (data.visuals.withDismissAction) ({ IconButton({ data.dismiss() }) { WeftIcon("close", "Close", tint = Color.White) } }) else null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { WeftIcon(look.second, null, Modifier.size(20.dp), Color.White); Text(data.visuals.message) }
        }
    }
}

/** Expands `if`, `repeat`, templates and switches, tracking exactly the state they read. */
@Composable
internal fun expanded(nodes: List<Node>, locals: Map<String, Any?>, prefix: String): List<Expanded> {
    val weft = LocalWeft.current
    val result by remember(weft, nodes, locals, prefix) {
        derivedStateOf {
            weft.observe()
            try { weft.resolver.expand(nodes, locals, prefix) to null } catch (e: WeftException) { emptyList<Expanded>() to e.message }
        }
    }
    result.second?.let { problem -> LaunchedEffect(problem) { weft.session.report(problem, prefix) } }
    return result.first
}

@Composable
internal fun RenderNodes(nodes: List<Node>, locals: Map<String, Any?>, prefix: String) {
    expanded(nodes, locals, prefix).forEach { key(it.key) { RenderNode(it) } }
}

private class Resolution(val visible: Boolean, val props: Map<String, Any?>, val modifier: Map<String, Any?>, val label: String?, val state: String?, val problem: String?) {
    // Lets derivedStateOf skip recomposition when nothing this node shows has changed.
    override fun equals(other: Any?) = other is Resolution && visible == other.visible && props == other.props && modifier == other.modifier && label == other.label && state == other.state && problem == other.problem
    override fun hashCode() = props.hashCode()
}

@Composable
internal fun RenderNode(item: Expanded, outer: Modifier = Modifier) {
    val weft = LocalWeft.current
    val node = item.node
    val resolution by remember(weft, node, item.locals) {
        derivedStateOf {
            weft.observe()
            try {
                val scope = weft.session.scope(item.locals)
                Resolution(
                    node.condition == null || weft.session.check(node.condition!!, item.locals),
                    weft.resolver.props(node, item.locals), weft.resolver.modifier(node, item.locals),
                    node.a11y?.label?.let { scope.resolve(it).asText() }, node.a11y?.state?.let { scope.resolve(it).asText() }, null,
                )
            } catch (e: WeftException) {
                Resolution(true, emptyMap(), emptyMap(), null, null, e.message ?: "Could not resolve node")
            }
        }
    }
    val r = resolution
    val renderer = weft.registry.renderers[node.type]
    val problem = r.problem ?: if (renderer == null) "Unknown component '${node.type}'" else null
    if (problem != null || renderer == null) {
        // One bad node never takes the screen down: show its fallback, or leave it out.
        LaunchedEffect(problem) { if (node.fallback == null || r.problem != null) weft.session.report(problem.orEmpty(), node.id) }
        node.fallback?.let { RenderNodes(listOf(it), item.locals, item.key + "!") }
        return
    }
    val animate = node.animate
    val decorate = LocalNodeDecorator.current
    val body: @Composable () -> Unit = {
        val around = if (animate == null) outer else Modifier
        val scope = NodeScope(weft, node, item.locals, item.key, Props(r.props), Modifier)
        val modifier = nodeModifier(scope, r.modifier, r.label, r.state, if (decorate == null) around else around.then(decorate(node)), node.type !in weft.registry.ownsClick)
        scope.copy(modifier).renderer()
    }
    if (animate == null) body() else {
        val still = reducedMotion()
        AnimatedVisibility(r.visible, outer, if (still) fadeIn() else enterOf(animate), if (still) fadeOut() else exitOf(animate)) { Box(loopModifier(animate)) { body() } }
    }
}

private fun <T> spec(a: Motion): FiniteAnimationSpec<T> = if (a.spring) spring(Spring.DampingRatioMediumBouncy) else tween(a.durationMs.coerceIn(0, 10_000))

private fun enterOf(a: Motion): EnterTransition = a.enter.split('+').fold(EnterTransition.None) { acc, name ->
    acc + when (name.trim()) {
        "fade" -> fadeIn(spec(a)); "scale" -> scaleIn(spec(a), 0.8f); "expand" -> expandVertically(spec(a))
        "slideUp" -> slideInVertically(spec(a)) { it / 2 }; "slideDown" -> slideInVertically(spec(a)) { -it / 2 }
        "slideStart" -> slideInHorizontally(spec(a)) { it / 2 }; "slideEnd" -> slideInHorizontally(spec(a)) { -it / 2 }
        else -> EnterTransition.None
    }
}

private fun exitOf(a: Motion): ExitTransition = a.exit.split('+').fold(ExitTransition.None) { acc, name ->
    acc + when (name.trim()) {
        "fade" -> fadeOut(spec(a)); "scale" -> scaleOut(spec(a), 0.8f); "expand" -> shrinkVertically(spec(a))
        "slideUp" -> slideOutVertically(spec(a)) { -it / 2 }; "slideDown" -> slideOutVertically(spec(a)) { it / 2 }
        "slideStart" -> slideOutHorizontally(spec(a)) { -it / 2 }; "slideEnd" -> slideOutHorizontally(spec(a)) { it / 2 }
        else -> ExitTransition.None
    }
}

@Composable
private fun loopModifier(a: Motion): Modifier {
    if (a.loop == null || reducedMotion()) return Modifier
    val spin = a.loop == "spin"
    val t by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(a.durationMs.coerceIn(100, 10_000), easing = if (spin) LinearEasing else FastOutSlowInEasing), if (spin) RepeatMode.Restart else RepeatMode.Reverse))
    return Modifier.graphicsLayer {
        when (a.loop) {
            "spin" -> rotationZ = t * 360
            "pulse" -> { scaleX = 1 + t * 0.06f; scaleY = scaleX }
            "bounce" -> translationY = -t * 8.dp.toPx()
            "shake" -> translationX = (t - 0.5f) * 6.dp.toPx()
        }
    }
}

/** Evaluated properties. Reads never throw: a missing or mistyped value becomes null or the default. */
public class Props internal constructor(public val values: Map<String, Any?>) {
    public fun text(name: String): String = values[name].asText()
    public fun textOrNull(name: String): String? = values[name]?.asText()?.takeIf { it.isNotEmpty() }
    public fun number(name: String): Double? = values[name].asNumber()?.takeIf { it.isFinite() }
    public fun number(name: String, default: Double, range: ClosedFloatingPointRange<Double> = 0.0..100_000.0): Double = (number(name) ?: default).coerceIn(range)
    public fun int(name: String, default: Int, range: IntRange = 0..100_000): Int = number(name, default.toDouble(), range.first.toDouble()..range.last.toDouble()).toInt()
    public fun bool(name: String, default: Boolean = false): Boolean = values[name]?.asBool() ?: default
    public fun list(name: String): List<Any?> = values[name].asList()
}

public class NodeScope internal constructor(
    internal val weft: RenderEnvironment,
    public val node: Node,
    public val locals: Map<String, Any?>,
    public val key: String,
    public val props: Props,
    /** Size, padding, background, gestures and accessibility from the payload. Apply it to the outermost element. */
    public val modifier: Modifier,
) {
    public val session: WeftSession get() = weft.session
    internal fun copy(modifier: Modifier) = NodeScope(weft, node, locals, key, props, modifier)

    public fun handles(event: String): Boolean = !node.on[event].isNullOrEmpty()

    /** Runs the node's actions for [event], with [extra] in scope for their expressions. */
    public fun fire(event: String, extra: Map<String, Any?> = emptyMap()) {
        val actions = node.on[event] ?: return
        session.dispatch(actions, if (extra.isEmpty()) locals else locals + extra.mapValues { normalize(it.value) })
    }

    /** The value at the path in the `bind` prop. */
    @Composable
    public fun bound(prop: String = "bind"): Any? {
        val path = props.textOrNull(prop) ?: return null
        val value by remember(weft, path) { derivedStateOf { weft.snapshot.data.getPath(StatePath.parse(path)) } }
        return value
    }

    /** Writes the bound value, then fires `change`. */
    public fun update(value: Any?, prop: String = "bind") {
        props.textOrNull(prop)?.let { session.bind(it, value) }
        fire("change", mapOf("value" to value))
    }

    /** Validation message for the bound path. */
    @Composable
    public fun error(): String? {
        val path = props.textOrNull("bind") ?: return null
        val message by remember(weft, path) { derivedStateOf { weft.snapshot.errors[StatePath.parse(path).toString()] } }
        return message
    }

    @Composable public fun children(): List<Expanded> = expanded(node.children, locals, key)
    @Composable public fun Children() { RenderNodes(node.children, locals, key) }
    @Composable public fun Child(item: Expanded, modifier: Modifier = Modifier) { RenderNode(item, modifier) }
    /** What the payload shows on apps without this component. For a renderer that has nothing to draw after all. */
    @Composable public fun Fallback() { node.fallback?.let { RenderNodes(listOf(it), locals, "$key!") } }
    @Composable public fun Slot(name: String) { node.slots[name]?.let { RenderNodes(listOf(it), locals, "$key@$name") } }
}

/** Shows one A2UI surface and keeps it in step with [adapter]. Its [config] is wrapped so that actions reach the agent. */
@Composable
public fun A2uiSurface(
    adapter: A2uiAdapter,
    surfaceId: String,
    modifier: Modifier = Modifier,
    config: WeftConfig = WeftConfig(host = rememberPlatformHost()),
    registry: RendererRegistry = RendererRegistry.Default,
    images: ImageLoader? = null,
    media: MediaPlayer? = null,
) {
    val open by adapter.open.collectAsState()
    val generation = open[surfaceId]
    if (generation != null) key(surfaceId, generation) { OpenSurface(adapter, surfaceId, modifier, config, registry, images, media) }
}

@Composable
private fun OpenSurface(adapter: A2uiAdapter, id: String, modifier: Modifier, config: WeftConfig, registry: RendererRegistry, images: ImageLoader?, media: MediaPlayer?) {
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf("") }
    val session = remember {
        try { adapter.document(id)?.let { WeftSession(it, config.withHost(adapter.host(config.host)), scope) } } catch (e: WeftException) { problem = e.message.orEmpty(); null }
    }
    if (session == null) Text(problem, modifier) else {
        DisposableEffect(session) { adapter.attach(id, session); session.start(); onDispose { adapter.detach(id, session); session.close() } }
        WeftView(session, modifier, registry, images, media)
    }
}
