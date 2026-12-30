@file:OptIn(ExperimentalTestApi::class)

package dev.weft.test

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.*
import dev.weft.compose.*
import dev.weft.core.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.test.TestResult

internal const val ROOT = "weft-test-root"

/** The time a test starts at: 1 May 2026, 00:00 UTC. */
public const val TEST_START_MS: Long = 1_777_593_600_000

/**
 * Opens [document] as an app would, and runs [block] against it.
 *
 * ```
 * @Test fun likes() = weftTest(shop) {
 *     network.on("POST /like/{id}", """{"ok":true}""")
 *     tap("128 likes")
 *     see("129 likes")
 * }
 * ```
 * Return the result from the test function. On the web the test has not finished until that result has.
 *
 * @param strict fails the test for anything the linter calls an error, a problem the session reports, and a request the
 * test did not expect.
 */
public fun weftTest(
    document: Document,
    network: FakeNetwork = FakeNetwork(),
    size: DpSize = DpSize(390.dp, 800.dp),
    dark: Boolean = false,
    locale: String = "en",
    env: Map<String, Any?> = emptyMap(),
    experiments: Map<String, String> = emptyMap(),
    registry: RendererRegistry = RendererRegistry.Default,
    catalog: Catalog = Catalog.Default,
    functions: FunctionRegistry = FunctionRegistry.Default,
    actions: Map<String, ActionHandler> = emptyMap(),
    images: ImageLoader? = null,
    host: HostBridge = HostBridge.None,
    strict: Boolean = true,
    /** What the screen may do. Add the hosts it asks, as in your app. The answers still come from [network]. */
    policy: Policy = Policy(),
    block: suspend WeftTest.() -> Unit,
): TestResult = weftTest(listOf(document), document.id, network, size, dark, locale, env, experiments, registry, catalog, functions, actions, images, host, strict, policy, block)

/** Opens the screen with id [start]. `navigate` moves between [screens]; a route that is not one of them is only recorded in [WeftTest.effects]. */
public fun weftTest(
    screens: List<Document>,
    start: String = screens.first().id,
    network: FakeNetwork = FakeNetwork(),
    size: DpSize = DpSize(390.dp, 800.dp),
    dark: Boolean = false,
    locale: String = "en",
    env: Map<String, Any?> = emptyMap(),
    experiments: Map<String, String> = emptyMap(),
    registry: RendererRegistry = RendererRegistry.Default,
    catalog: Catalog = Catalog.Default,
    functions: FunctionRegistry = FunctionRegistry.Default,
    actions: Map<String, ActionHandler> = emptyMap(),
    images: ImageLoader? = null,
    host: HostBridge = HostBridge.None,
    strict: Boolean = true,
    /** What the screen may do. Add the hosts it asks, as in your app. The answers still come from [network]. */
    policy: Policy = Policy(),
    block: suspend WeftTest.() -> Unit,
): TestResult = runUi(size) {
    val ui = this
    val byId = screens.associateBy { it.id }
    require(start in byId) { "No screen has the id '$start'" }
    val effects = mutableListOf<Effect>(); val events = mutableListOf<AnalyticsEvent>(); val problems = mutableListOf<Problem>()
    val config = WeftConfig(
        transport = network, policy = policy, baseUrl = "https://weft.test", env = env, locale = locale, experimentOverrides = experiments, functions = functions, actions = actions,
        host = { effects += it; host.handle(it) },
        analytics = { events += it }, onProblem = { problems += it },
        // Time only moves when the test moves it.
        clock = { TEST_START_MS + ui.mainClock.currentTime },
    )
    config.setTheme(if (dark) "dark" else "light")
    if (strict) screens.forEach { screen ->
        val errors = Linter(catalog, config.capabilities).lint(screen).filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) throw AssertionError("The linter found errors in '${screen.id}':\n" + errors.joinToString("\n") { "  ${it.rule}: ${it.message} (${it.at})" })
    }
    lateinit var router: Router
    val repository = DocumentRepository({ route, _ -> (byId[route] ?: throw HttpException(404, "")).encode() })
    val files = ChosenFile()
    setContent {
        router = rememberRouter { scope, saved -> Router(repository, start, scope, config, native = { if (it.route in byId) { effects += it; false } else true }, restored = saved) }
        MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.requiredSize(size).testTag(ROOT)) { CompositionLocalProvider(LocalFilePicker provides files) { WeftHost(router, registry = registry, images = images, systemBack = false) } }
        }
    }
    waitForIdle()
    val test = WeftTest(ui, router, network, config, effects, events, problems, files)
    test.block()
    waitForIdle()
    if (strict) {
        test.assertNoProblems()
        if (network.unexpected.isNotEmpty()) throw AssertionError("No reply was set for " + network.unexpected.joinToString { "${it.method} ${it.url}" } + ". Add network.on(...).")
    }
}

internal class ChosenFile : FilePicker {
    var file: PickedFile? = null
    override suspend fun pick(accept: List<String>, maxBytes: Long): PickedFile? = file
}

/**
 * A running screen. Targets are what a user would name: visible text, a label for screen readers, or `#id` for the node
 * with that id. When several match, [WeftTest.tap] and the others need an `index`.
 */
public class WeftTest internal constructor(
    /** The Compose test underneath, for anything not covered here. */
    @property:ExperimentalTestApi public val ui: ComposeUiTest,
    public val router: Router,
    public val network: FakeNetwork,
    public val config: WeftConfig,
    private val recordedEffects: List<Effect>,
    private val recordedEvents: List<AnalyticsEvent>,
    private val recordedProblems: MutableList<Problem>,
    private val files: ChosenFile,
) {
    /** What the screen asked the app to do: navigate, open a link, copy, share and so on. */
    public val effects: List<Effect> get() = recordedEffects.toList()
    public val events: List<AnalyticsEvent> get() = recordedEvents.toList()
    public val problems: List<Problem> get() = recordedProblems.toList()
    /** The id of the screen on top. */
    public val screen: String get() = router.stack.value.last().route

    /** The session of the screen on top. */
    public val session: WeftSession get() = when (val status = router.stack.value.last().status.value) {
        is ScreenStatus.Ready -> status.session
        is ScreenStatus.Failed -> throw AssertionError("'$screen' did not load: ${status.message}")
        ScreenStatus.Loading -> throw AssertionError("'$screen' is still loading")
    }

    /** Reads a value from the state, for example `this["cart.tea"]`. Numbers are doubles. */
    public operator fun get(path: String): Any? = session[path]

    public fun tap(target: String, index: Int? = null) { act(target, index) { performClick() } }
    public fun longPress(target: String, index: Int? = null) { act(target, index) { performTouchInput { longClick() } } }

    /** Taps [target], which opens the file dialog, and chooses [file] there. Null closes the dialog. */
    public fun pick(target: String, file: PickedFile?, index: Int? = null) { files.file = file; tap(target, index) }

    /** Adds [text] to a field. The target can be the field's label. */
    public fun type(target: String, text: String, index: Int? = null) { field(target, index) { performTextInput(text) } }
    /** Replaces what a field holds. */
    public fun fill(target: String, text: String, index: Int? = null) { field(target, index) { performTextReplacement(text) } }

    /** Scrolls until [target] is visible, also when it is further down a lazy list. */
    public fun scrollTo(target: String) {
        if (count(target) == 0) {
            val lists = ui.onAllNodes(hasScrollToNodeAction())
            for (i in lists.fetchSemanticsNodes().indices) if (runCatching { lists[i].performScrollToNode(matcher(target)) }.isSuccess) break
        }
        reveal(find(target, null)); ui.waitForIdle()
    }

    /** Fails unless [target] is on the screen. Set [count] to require an exact number of matches. */
    public fun see(target: String, count: Int? = null) {
        ui.waitForIdle()
        val found = count(target)
        if (if (count == null) found == 0 else found != count) throw AssertionError("Expected ${count?.let { "$it of " }.orEmpty()}\"$target\" but found $found.\n${visible()}")
    }
    public fun dontSee(target: String) { see(target, 0) }

    /**
     * Taps everything that can be tapped, once, and goes back whenever that opened a screen or a dialog. Fails if one of them reports a problem.
     * Things are told apart by what they say, so of ten equal "Remove" buttons it taps one. Leave out what must not be tapped with [except].
     */
    public suspend fun tapEverything(except: Set<String> = emptySet(), most: Int = 200) {
        val home = screen; val done = mutableSetOf<String>()
        fun name(n: androidx.compose.ui.semantics.SemanticsNode): String { val c = n.config; return ((c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")).ifEmpty { c.getOrNull(SemanticsProperties.TestTag) ?: "a ${c.getOrNull(SemanticsProperties.Role) ?: "part"} without a name" } }
        repeat(most) {
            ui.waitForIdle(); val nodes = ui.onAllNodes(hasClickAction() and isEnabled()); val all = nodes.fetchSemanticsNodes(false)
            val i = all.indexOfFirst { n -> name(n).let { it !in done && it !in except } }; if (i < 0) return
            val target = name(all[i]); done += target; reveal(nodes[i])
            try { nodes[i].performClick(); ui.waitForIdle() } catch (e: Exception) { throw AssertionError("Tapping \"$target\" failed: ${e.message}") }
            if (recordedProblems.isNotEmpty()) throw AssertionError("Tapping \"$target\" reported: " + recordedProblems.joinToString { it.message })
            if (session.state.value.overlay != null) { session.show(null); ui.waitForIdle() }
            while (screen != home && router.back()) ui.waitForIdle()
        }
    }

    /** Lets time pass: timers, debounces, retries and animations run. */
    public fun advance(milliseconds: Long) { ui.mainClock.advanceTimeBy(milliseconds); ui.waitForIdle() }

    /** Goes back a screen, like the system back button. Returns false on the first screen. */
    public fun back(): Boolean = router.back().also { ui.waitForIdle() }

    public fun goOffline() { network.online = false }
    /** Reconnects and sends the queued actions, as `autoFlush` does in an app. */
    public suspend fun goOnline(): FlushResult { network.online = true; return config.queue.flush().also { ui.waitForIdle() } }

    /** Applies a change from the server to the open screen. */
    public fun publish(document: Document) { session.replace(document); ui.waitForIdle() }

    /** Accepts the problems so far. Use it after a step that is meant to go wrong. */
    public fun clearProblems() { recordedProblems.clear() }
    public fun assertNoProblems() {
        if (recordedProblems.isNotEmpty()) throw AssertionError("The screen reported problems:\n" + recordedProblems.joinToString("\n") { "  ${it.message}" })
    }

    // Both trees are searched: buttons merge their text, while a field's error or a nested label is only in the other one.
    private fun matcher(target: String) = if (target.startsWith("#")) hasTestTag(target.drop(1)) else hasText(target) or hasContentDescription(target)
    private fun nodes(target: String): SemanticsNodeInteractionCollection {
        val merged = ui.onAllNodes(matcher(target))
        return if (merged.fetchSemanticsNodes(false).isNotEmpty()) merged else ui.onAllNodes(matcher(target), useUnmergedTree = true)
    }
    private fun count(target: String) = nodes(target).fetchSemanticsNodes(false).size

    internal fun find(target: String, index: Int?): SemanticsNodeInteraction {
        ui.waitForIdle()
        val found = count(target)
        return when {
            found == 0 -> throw AssertionError("Nothing on '$screen' matches \"$target\".\n${visible()}")
            index == null && found > 1 -> throw AssertionError("$found nodes match \"$target\". Pass index = 0 to ${found - 1}, or give the node an id.")
            else -> nodes(target)[index ?: 0]
        }
    }

    private fun reveal(node: SemanticsNodeInteraction) { runCatching { node.performScrollTo() } }

    private fun act(target: String, index: Int?, action: SemanticsNodeInteraction.() -> Unit) {
        val node = find(target, index)
        reveal(node)
        // Compose clicks a disabled button without complaint, which would hide a mistake in the test or the screen.
        if (runCatching { node.assertIsNotEnabled() }.isSuccess) throw AssertionError("\"$target\" is disabled")
        node.action(); ui.waitForIdle()
    }

    private fun field(target: String, index: Int?, action: SemanticsNodeInteraction.() -> Unit) {
        val node = find(target, index)
        val self = runCatching { node.assert(hasSetTextAction()) }.isSuccess
        val inside = ui.onAllNodes(hasSetTextAction() and (hasAnyAncestor(matcher(target)) or hasAnyDescendant(matcher(target))), useUnmergedTree = true)
        val input = if (self) node else if (inside.fetchSemanticsNodes(false).isNotEmpty()) inside[index ?: 0] else throw AssertionError("\"$target\" is not a text field")
        reveal(input); input.action(); ui.waitForIdle()
    }

    /** What is on the screen, to make a failure readable. */
    private fun visible(): String {
        val texts = ui.onAllNodes(SemanticsMatcher("has text") { node -> node.config.any { it.key == SemanticsProperties.Text || it.key == SemanticsProperties.ContentDescription } }, useUnmergedTree = true)
            .fetchSemanticsNodes(false).flatMap { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } }
        return "On the screen: " + texts.filter { it.isNotBlank() }.distinct().take(40).joinToString(" | ").ifEmpty { "nothing" }
    }
}

internal fun WeftTest.imageNode(target: String?): SemanticsNodeInteraction = if (target == null) ui.onNodeWithTag(ROOT) else find(target, null)

/** Runs [block] on a display that can hold [size]. */
internal expect fun runUi(size: DpSize, block: suspend ComposeUiTest.() -> Unit): TestResult
