package dev.weft.server

import dev.weft.core.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@DslMarker
public annotation class WeftDsl

private fun json(values: Map<String, Any?>) = JsonObject(values.filterValues { it != null }.mapValues { it.value.toJson() })

/** Builds a [Document] in Kotlin. The result is plain data: encode it, diff it, lint it or sign it. */
public fun document(id: String, revision: Long = 0, build: DocumentBuilder.() -> Unit): Document =
    DocumentBuilder(id, revision).apply(build).build()

@WeftDsl
public class DocumentBuilder internal constructor(private val id: String, private val revision: Long) {
    private var state: Any? = emptyMap<String, Any?>()
    private val computed = linkedMapOf<String, String>()
    private val watch = mutableListOf<Watcher>()
    private val sources = linkedMapOf<String, DataSource>()
    private val timers = linkedMapOf<String, TimerSpec>()
    private val machines = linkedMapOf<String, MachineSpec>()
    private val experiments = linkedMapOf<String, Experiment>()
    private val templates = linkedMapOf<String, Node>()
    private val strings = linkedMapOf<String, Map<String, String>>()
    private val icons = linkedMapOf<String, String>()
    private val animations = linkedMapOf<String, String>()
    private val persist = mutableListOf<String>()
    private val undoable = mutableListOf<String>()
    private val secure = mutableListOf<String>()
    private val sensitive = mutableListOf<String>()
    private val meta = linkedMapOf<String, Any?>()
    private var load = emptyList<Action>()
    private var root: Node? = null
    public var theme: ThemeSpec? = null
    public var expiresAt: Long? = null
    public var requires: Requirements = Requirements()

    public fun state(path: String, value: Any?, persist: Boolean = false, undoable: Boolean = false, sensitive: Boolean = false, secure: Boolean = false) {
        state = state.withPath(StatePath.parse(path), normalize(value))
        if (persist) this.persist += path
        if (undoable) this.undoable += path
        if (sensitive) this.sensitive += path
        if (secure) this.secure += path
    }
    /** Keeps state at these [paths] across launches. The same as `persist = true` on [state], for a path inside a value. */
    public fun persist(vararg paths: String) { persist += paths }
    /** Tracks these [paths] for undo and redo. */
    public fun undoable(vararg paths: String) { undoable += paths }
    /** Keeps these [paths] out of storage, logs and analytics. */
    public fun sensitive(vararg paths: String) { sensitive += paths }
    /** Keeps state at these [paths] across launches in encrypted storage, such as a sign-in token. */
    public fun secure(vararg paths: String) { secure += paths }
    /** Data for your own tools. Weft does not read it. */
    public fun meta(vararg values: Pair<String, Any?>) { meta += values }
    public fun computed(name: String, expression: String) { computed[name] = expression }
    public fun watch(expression: String, actions: ActionsBuilder.() -> Unit) { watch += Watcher(expression, actionsOf(actions)) }
    public fun source(name: String, url: String, into: String? = null, refreshMs: Long? = null, condition: String? = null, cacheMs: Long? = null) { sources[name] = DataSource(url, into = into, refreshMs = refreshMs, condition = condition, cacheMs = cacheMs) }
    /** A source with a method, headers or a body. */
    public fun source(name: String, source: DataSource) { sources[name] = source }
    public fun timer(name: String, everyMs: Long, times: Int? = null, autoStart: Boolean = true, actions: ActionsBuilder.() -> Unit) { timers[name] = TimerSpec(everyMs, times, autoStart, actionsOf(actions)) }
    public fun machine(name: String, initial: String, build: MachineBuilder.() -> Unit) { machines[name] = MachineSpec(initial, MachineBuilder().apply(build).states) }
    public fun experiment(name: String, vararg variants: Pair<String, Int>) { experiments[name] = Experiment(variants.toMap()) }
    public fun experiment(name: String, experiment: Experiment) { experiments[name] = experiment }
    public fun template(name: String, build: NodesBuilder.() -> Unit) { templates[name] = NodesBuilder().apply(build).single("template '$name'") }
    public fun strings(locale: String, vararg entries: Pair<String, String>) { strings[locale] = strings[locale].orEmpty() + entries }
    public fun icon(name: String, path: String) { icons[name] = path }
    /** Puts a Lottie animation in the screen, for [NodesBuilder.lottie]. [json] is the text of the file. */
    public fun animation(name: String, json: String) { animations[name] = json }
    public fun onLoad(actions: ActionsBuilder.() -> Unit) { load = actionsOf(actions) }
    public fun content(build: NodesBuilder.() -> Unit) { root = NodesBuilder().apply(build).single("content") }

    internal fun build() = Document(
        id, root ?: error("Document '$id' has no content { }"), revision = revision, expiresAt = expiresAt, requires = requires, state = state.toJson() as JsonObject,
        computed = computed, watch = watch, sources = sources, timers = timers, machines = machines, experiments = experiments, templates = templates,
        strings = strings, theme = theme, icons = icons, animations = animations, persist = persist, undoable = undoable, sensitive = sensitive, secure = secure, onLoad = load, meta = json(meta),
    )
}

@WeftDsl
public class MachineBuilder internal constructor() {
    internal val states = linkedMapOf<String, MachineState>()
    public fun state(name: String, build: StateBuilder.() -> Unit = {}) { states[name] = StateBuilder().apply(build).build() }
}

@WeftDsl
public class StateBuilder internal constructor() {
    private val on = linkedMapOf<String, List<Transition>>()
    private var entry = emptyList<Action>(); private var exit = emptyList<Action>(); private var after: Timeout? = null
    public fun on(event: String, target: String, condition: String? = null, actions: ActionsBuilder.() -> Unit = {}) { on[event] = on[event].orEmpty() + Transition(target, condition, actionsOf(actions)) }
    public fun entry(actions: ActionsBuilder.() -> Unit) { entry = actionsOf(actions) }
    public fun exit(actions: ActionsBuilder.() -> Unit) { exit = actionsOf(actions) }
    public fun after(ms: Long, target: String) { after = Timeout(ms, target) }
    internal fun build() = MachineState(on, entry, exit, after)
}

public fun actionsOf(build: ActionsBuilder.() -> Unit): List<Action> = ActionsBuilder().apply(build).list

@WeftDsl
public class ActionsBuilder internal constructor() {
    internal val list = mutableListOf<Action>()

    /** Any action, including ones your app registered. */
    public fun action(type: String, vararg args: Pair<String, Any?>, condition: String? = null, then: (ActionsBuilder.() -> Unit)? = null, catch: (ActionsBuilder.() -> Unit)? = null, finally: (ActionsBuilder.() -> Unit)? = null) {
        list += Action(type, json(args.toMap()), condition, then?.let(::actionsOf).orEmpty(), catch?.let(::actionsOf).orEmpty(), finally?.let(::actionsOf).orEmpty())
    }
    private fun nested(build: ActionsBuilder.() -> Unit) = JsonArray(actionsOf(build).map { WeftJson.encodeToJsonElement(Action.serializer(), it) })

    public fun set(path: String, value: Any?) { action("set", "path" to path, "value" to value) }
    public fun toggle(path: String) { action("toggle", "path" to path) }
    public fun increment(path: String, by: Number = 1) { action("increment", "path" to path, "by" to by) }
    public fun append(path: String, value: Any?) { action("append", "path" to path, "value" to value) }
    /** Removes items for which [where] is true. `it` and `index` are in scope, along with the enclosing repeat. */
    public fun removeWhere(path: String, where: String) { action("remove", "path" to path, "where" to where) }
    public fun undo() { action("undo") }
    public fun redo() { action("redo") }
    public fun send(machine: String, event: String) { action("send", "machine" to machine, "event" to event) }
    public fun navigate(route: String, vararg params: Pair<String, Any?>) { action("navigate", "route" to route, "params" to params.toMap()) }
    public fun back() { action("back") }
    public fun popTo(route: String) { action("popTo", "route" to route) }
    public fun reload() { action("reload") }
    public fun prefetch(route: String, vararg params: Pair<String, Any?>) { action("prefetch", "route" to route, "params" to params.toMap()) }
    public fun copy(text: String) { action("copy", "text" to text) }
    public fun share(text: String) { action("share", "text" to text) }
    public fun haptic(kind: String = "tap") { action("haptic", "kind" to kind) }
    public fun announce(text: String) { action("announce", "text" to text) }
    public fun scrollTo(id: String) { action("scrollTo", "id" to id) }
    public fun focus(id: String) { action("focus", "id" to id) }
    public fun setTheme(mode: String) { action("setTheme", "mode" to mode) }
    public fun setLocale(locale: String) { action("setLocale", "locale" to locale) }
    public fun confirm(title: String, text: String? = null, ok: String? = null, cancel: String? = null, danger: Boolean? = null, otherwise: (ActionsBuilder.() -> Unit)? = null, yes: ActionsBuilder.() -> Unit) { action("confirm", "title" to title, "text" to text, "ok" to ok, "cancel" to cancel, "danger" to danger, "do" to nested(yes), "else" to otherwise?.let(::nested)) }
    public fun retry(times: Int = 3, delayMs: Long = 500, actions: ActionsBuilder.() -> Unit) { action("retry", "times" to times, "delayMs" to delayMs, "do" to nested(actions)) }
    public fun openUrl(url: String) { action("openUrl", "url" to url) }
    /** A snackbar. [kind] is `info`, `success`, `warning` or `error`. It stays until closed when [durationMs] is 0, and [position] can be `top`. */
    public fun toast(text: String, actionLabel: String? = null, kind: String? = null, durationMs: Long? = null, position: String? = null, onAction: (ActionsBuilder.() -> Unit)? = null) { action("toast", "text" to text, "actionLabel" to actionLabel, "kind" to kind, "durationMs" to durationMs, "position" to position, "onAction" to onAction?.let(::nested)) }
    public fun sheet(template: String, vararg with: Pair<String, Any?>) { action("sheet", "template" to template, "with" to with.toMap()) }
    public fun dialog(template: String, vararg with: Pair<String, Any?>) { action("dialog", "template" to template, "with" to with.toMap()) }
    public fun dismiss() { action("dismiss") }
    public fun delay(ms: Long) { action("delay", "ms" to ms) }
    public fun load(source: String) { action("load", "source" to source) }
    /**
     * Loads the next page into [into], which then has `items`, `loading`, `refreshing`, `error` and `end`. Call it in `onLoad` and from `endReached` of
     * a list. [url] can use `next`, what the server named last, and `page`, which starts at 1. [items] and [next] say where they are in the answer.
     */
    public fun loadPage(url: String, into: String, items: String? = null, next: String? = null, size: Int? = null, key: String? = null, reset: Boolean = false) {
        action("loadPage", "url" to url, "into" to into, "items" to items, "next" to next, "size" to size, "key" to key, "reset" to if (reset) true else null)
    }
    /** Forgets what sources with `cacheMs` kept, for example when someone signs out. */
    public fun clearCache(source: String? = null) { action("clearCache", "source" to source) }
    /** Buys [product] in the store the app uses. `result.status` is `bought`, `pending` or `cancelled`. */
    public fun purchase(product: String, into: String? = null, then: (ActionsBuilder.() -> Unit)? = null, catch: (ActionsBuilder.() -> Unit)? = null) { action("purchase", "product" to product, "into" to into, then = then, catch = catch) }
    public fun restorePurchases(into: String) { action("restorePurchases", "into" to into) }
    /** Names and prices of [products], in the person's own currency. */
    public fun loadProducts(into: String, vararg products: String) { action("loadProducts", "products" to products.toList(), "into" to into) }
    /** Shows a notification later, also when the app is closed. Give [inMs], or [at] in epoch milliseconds or as an expression. */
    public fun remind(id: String, title: String, text: String? = null, inMs: Long? = null, at: Any? = null, everyMs: Long? = null, route: String? = null, exact: Boolean = false) {
        action("schedule", "id" to id, "title" to title, "text" to text, "inMs" to inMs, "at" to at, "everyMs" to everyMs, "route" to route, "exact" to if (exact) true else null)
    }
    /** Runs a job the app registered under the name [work]. */
    public fun scheduleWork(id: String, work: String, inMs: Long, everyMs: Long? = null, network: Boolean = false, charging: Boolean = false) {
        action("schedule", "id" to id, "work" to work, "inMs" to inMs, "everyMs" to everyMs, "network" to if (network) true else null, "charging" to if (charging) true else null)
    }
    public fun cancelSchedule(id: String) { action("cancelSchedule", "id" to id) }
    public fun track(event: String, vararg params: Pair<String, Any?>) { action("track", "event" to event, "params" to params.toMap()) }
    public fun emit(name: String, vararg payload: Pair<String, Any?>) { action("emit", "name" to name, "payload" to payload.toMap()) }
    public fun validate(form: String? = null, invalid: (ActionsBuilder.() -> Unit)? = null, valid: ActionsBuilder.() -> Unit) { action("validate", "form" to form, then = valid, catch = invalid) }
    public fun request(url: String, method: String = "GET", body: Any? = null, into: String? = null, retry: Int? = null, queueOffline: Boolean = false, then: (ActionsBuilder.() -> Unit)? = null, catch: (ActionsBuilder.() -> Unit)? = null) {
        action("request", "url" to url, "method" to method, "body" to body, "into" to into, "retry" to retry, "offline" to if (queueOffline) "queue" else null, then = then, catch = catch)
    }
    /** Applies [apply] at once and takes it back if [commit] fails. */
    public fun optimistic(apply: ActionsBuilder.() -> Unit, commit: ActionsBuilder.() -> Unit, catch: (ActionsBuilder.() -> Unit)? = null) {
        action("optimistic", "apply" to nested(apply), "commit" to nested(commit), catch = catch)
    }
    public fun whenever(test: String, otherwise: (ActionsBuilder.() -> Unit)? = null, then: ActionsBuilder.() -> Unit) { action("when", "test" to test, "do" to nested(then), "else" to otherwise?.let(::nested)) }
    public fun debounce(ms: Long, key: String = "default", actions: ActionsBuilder.() -> Unit) { action("debounce", "ms" to ms, "key" to key, "do" to nested(actions)) }
}

/** Everything about a node besides its children. */
@WeftDsl
public class NodeBuilder internal constructor(private val type: String, private val props: Map<String, Any?>) : NodesBuilder() {
    public var id: String? = null
    /** Condition for showing the node. */
    public var visibleIf: String? = null
    public var animate: Motion? = null
    public var a11y: Accessibility? = null
    public var track: Tracking? = null
    private var repeat: Repeat? = null
    private var fallback: Node? = null
    private val modifier = linkedMapOf<String, Any?>()
    private val extra = linkedMapOf<String, Any?>()
    private val slots = linkedMapOf<String, Node>()
    private val on = linkedMapOf<String, List<Action>>()
    private val adaptive = linkedMapOf<String, Override>()

    public fun prop(name: String, value: Any?) { extra[name] = value }
    public fun modifier(vararg values: Pair<String, Any?>) { modifier += values }
    public fun repeat(items: String, name: String = "item", key: String? = null) { repeat = Repeat(items, name, key) }
    public fun on(event: String, actions: ActionsBuilder.() -> Unit) { on[event] = actionsOf(actions) }
    public fun onClick(actions: ActionsBuilder.() -> Unit) { on("click", actions) }
    public fun slot(name: String, build: NodesBuilder.() -> Unit) { slots[name] = NodesBuilder().apply(build).single("slot '$name'") }
    public fun fallback(build: NodesBuilder.() -> Unit) { fallback = NodesBuilder().apply(build).single("fallback") }
    public fun rules(vararg rules: Map<String, Any?>) { extra["rules"] = rules.toList() }
    /** Overrides for `medium` or `expanded` widths. */
    public fun at(width: String, props: Map<String, Any?> = emptyMap(), modifier: Map<String, Any?> = emptyMap()) { adaptive[width] = Override(json(props), json(modifier)) }

    // Not named `build`: that would shadow the lambda parameters of the helpers below.
    internal fun toNode() = Node(type, id, json(props + extra), json(modifier), nodes, slots, on, visibleIf, repeat, fallback, adaptive, a11y, track, animate)
}

private typealias N = NodeBuilder.() -> Unit

@WeftDsl
public open class NodesBuilder internal constructor() {
    internal val nodes = mutableListOf<Node>()
    internal fun single(what: String): Node = when (nodes.size) { 0 -> error("$what is empty"); 1 -> nodes[0]; else -> Node("column", children = nodes) }

    /** Any component, including ones your app registered. */
    public fun node(type: String, vararg props: Pair<String, Any?>, build: NodeBuilder.() -> Unit = {}) { nodes += NodeBuilder(type, props.toMap()).apply(build).toNode() }

    /** Your own component, with its props checked by the compiler. */
    public fun <T : Any> node(component: TypedComponent<T>, props: T, build: NodeBuilder.() -> Unit = {}) { node(component, props, *emptyArray(), build = build) }

    /**
     * The same, with an expression for some of the props: `node(StoreMap, MapProps(0.0, 0.0), StoreMap[MapProps::lat] to "{{shop.lat}}")`.
     * An expression replaces the value in [props].
     */
    public fun <T : Any> node(component: TypedComponent<T>, props: T, vararg expressions: Pair<String, String>, build: NodeBuilder.() -> Unit = {}) {
        node(component.name, *(component.write(props) + expressions).toList().toTypedArray(), build = build)
    }

    public fun column(spacing: Number? = null, align: String? = null, scroll: Boolean? = null, build: N) { node("column", "spacing" to spacing, "align" to align, "scroll" to scroll, build = build) }
    public fun row(spacing: Number? = null, align: String? = "center", arrange: String? = null, build: N) { node("row", "spacing" to spacing, "align" to align, "arrange" to arrange, build = build) }
    public fun box(align: String? = null, build: N) { node("box", "align" to align, build = build) }
    public fun flowRow(spacing: Number? = null, build: N) { node("flowRow", "spacing" to spacing, "runSpacing" to spacing, build = build) }
    public fun lazyColumn(spacing: Number? = null, padding: Number? = null, build: N) { node("lazyColumn", "spacing" to spacing, "padding" to padding, build = build) }
    public fun grid(columns: Int? = null, minCell: Number? = null, spacing: Number? = null, build: N) { node("grid", "columns" to columns, "minCell" to minCell, "spacing" to spacing, build = build) }
    public fun scaffold(build: N) { node("scaffold", build = build) }
    public fun topBar(title: String, build: N = {}) { node("topBar", "title" to title, build = build) }
    public fun card(style: String? = null, spacing: Number? = null, build: N) { node("card", "style" to style, "spacing" to spacing, build = build) }
    public fun form(id: String, spacing: Number? = 12, build: N) { node("form", "spacing" to spacing) { this.id = id; build() } }
    public fun tabs(bind: String, labels: List<String>, build: N) { node("tabs", "bind" to bind, "labels" to labels, build = build) }
    public fun text(text: String, style: String? = null, color: String? = null, build: N = {}) { node("text", "text" to text, "style" to style, "color" to color, build = build) }
    public fun markdown(text: String, build: N = {}) { node("markdown", "text" to text, build = build) }
    public fun image(url: String, alt: String, build: N = {}) { node("image", "url" to url, "alt" to alt, build = build) }
    public fun icon(name: String, color: String? = null, build: N = {}) { node("icon", "name" to name, "color" to color, build = build) }
    public fun spacer(size: Number? = null) { node("spacer", "size" to size) }
    public fun divider() { node("divider") }
    public fun button(text: String, style: String? = null, icon: String? = null, build: N) { node("button", "text" to text, "style" to style, "icon" to icon, build = build) }
    public fun iconButton(icon: String, alt: String, build: N) { node("iconButton", "icon" to icon, "alt" to alt, build = build) }
    public fun textField(bind: String, label: String, kind: String? = null, build: N = {}) { node("textField", "bind" to bind, "label" to label, "kind" to kind, build = build) }
    public fun toggle(bind: String, label: String, build: N = {}) { node("toggle", "bind" to bind, "label" to label, build = build) }
    public fun chips(bind: String, options: List<Any?>, multiple: Boolean? = null, build: N = {}) { node("chips", "bind" to bind, "options" to options, "multiple" to multiple, build = build) }
    public fun sections(spacing: Number? = null, build: N) { node("sections", "spacing" to spacing, build = build) }
    public fun section(title: String, build: N) { node("section", "title" to title, build = build) }
    public fun reorderable(bind: String, spacing: Number? = null, build: N) { node("reorderable", "bind" to bind, "spacing" to spacing, build = build) }
    public fun calendar(bind: String, marks: List<Any?>? = null, min: String? = null, max: String? = null, build: N = {}) { node("calendar", "bind" to bind, "marks" to marks, "min" to min, "max" to max, build = build) }
    public fun qrCode(text: String, alt: String? = null, size: Number? = null) { node("qrCode", "text" to text, "alt" to alt, "size" to size) }
    /** A Lottie animation: [name] from [DocumentBuilder.animation], or a [url]. Apps need `weft-lottie`. */
    public fun lottie(name: String? = null, url: String? = null, alt: String? = null, loop: Boolean? = null, build: N = {}) { node("lottie", "name" to name, "url" to url, "alt" to alt, "loop" to loop, build = build) }
    public fun video(url: String, title: String? = null, poster: String? = null) { node("video", "url" to url, "title" to title, "poster" to poster) }
    public fun use(template: String, vararg with: Pair<String, Any?>, build: N = {}) { node("use", "template" to template, "with" to with.toMap(), build = build) }
}

public fun rule(name: String, message: String? = null, value: Any? = null): Map<String, Any?> = mapOf("rule" to name, "message" to message, "value" to value).filterValues { it != null }
public fun check(expression: String, message: String): Map<String, Any?> = mapOf("expr" to expression, "message" to message)
