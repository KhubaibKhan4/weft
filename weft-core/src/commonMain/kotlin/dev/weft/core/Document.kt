package dev.weft.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

public const val WEFT_PROTOCOL_VERSION: Int = 1

private val Empty = JsonObject(emptyMap())

/** One server-delivered screen: UI, state, logic and resources. */
@Serializable
public data class Document(
    val id: String,
    val root: Node,
    @SerialName("weft") val protocol: Int = WEFT_PROTOCOL_VERSION,
    /** Increases with every publish. Signed documents use it to reject rollbacks. */
    val revision: Long = 0,
    /** Epoch milliseconds after which a cached or signed copy is stale. */
    val expiresAt: Long? = null,
    val requires: Requirements = Requirements(),
    val state: JsonObject = Empty,
    /** Name to expression. Computed values may use each other. */
    val computed: Map<String, String> = emptyMap(),
    val watch: List<Watcher> = emptyList(),
    val sources: Map<String, DataSource> = emptyMap(),
    val timers: Map<String, TimerSpec> = emptyMap(),
    val machines: Map<String, MachineSpec> = emptyMap(),
    val experiments: Map<String, Experiment> = emptyMap(),
    val templates: Map<String, Node> = emptyMap(),
    val strings: Map<String, Map<String, String>> = emptyMap(),
    val theme: ThemeSpec? = null,
    /** Icon name to SVG path data on a 24x24 canvas. */
    val icons: Map<String, String> = emptyMap(),
    /** Name to Lottie JSON, as text, for the `lottie` component. They play without a network. */
    val animations: Map<String, String> = emptyMap(),
    /** State paths kept across launches. */
    val persist: List<String> = emptyList(),
    /** State paths tracked by undo and redo. */
    val undoable: List<String> = emptyList(),
    /** State paths that are never persisted, logged or sent to analytics. */
    val sensitive: List<String> = emptyList(),
    /** State paths kept across launches in encrypted storage, such as a sign-in token. They are [sensitive] too. */
    val secure: List<String> = emptyList(),
    val onLoad: List<Action> = emptyList(),
    val meta: JsonObject = Empty,
) {
    public fun encode(json: Json = WeftJson): String = json.encodeToString(serializer(), this)

    public companion object {
        public fun decode(text: String, limits: Limits = Limits()): Document {
            if (text.length > limits.maxPayloadChars) throw LimitException("Payload is larger than ${limits.maxPayloadChars} characters")
            val document = try {
                WeftJson.decodeFromString(serializer(), text)
            } catch (e: IllegalArgumentException) {
                throw WeftException("Not a valid Weft document: ${e.message?.lineSequence()?.first()}", e)
            }
            return document.also(limits::check)
        }
    }
}

@Serializable
public data class Requirements(
    val protocol: Int = 1,
    val components: List<String> = emptyList(),
    val actions: List<String> = emptyList(),
    val functions: List<String> = emptyList(),
)

@Serializable
public data class Node(
    val type: String,
    val id: String? = null,
    val props: JsonObject = Empty,
    val modifier: JsonObject = Empty,
    val children: List<Node> = emptyList(),
    /** Named regions, such as a scaffold's `topBar`. */
    val slots: Map<String, Node> = emptyMap(),
    /** Event name to actions. */
    val on: Map<String, List<Action>> = emptyMap(),
    /** Condition. The node leaves the tree, animated when [animate] is set, while it is false. */
    @SerialName("if") val condition: String? = null,
    val repeat: Repeat? = null,
    /** Rendered when the client does not know [type] or this node fails to render. */
    val fallback: Node? = null,
    /** Prop and modifier overrides per width class: `compact`, `medium`, `expanded`. */
    val adaptive: Map<String, Override> = emptyMap(),
    val a11y: Accessibility? = null,
    val track: Tracking? = null,
    val animate: Motion? = null,
)

@Serializable
public data class Override(val props: JsonObject = Empty, val modifier: JsonObject = Empty)

@Serializable
public data class Repeat(
    /** Expression producing a list. */
    val items: String,
    /** Name bound to each item. `index` is always bound too, and so is `<name>Index` for nested repeats. */
    @SerialName("as") val name: String = "item",
    /** Expression producing a stable key, such as `item.id`. */
    val key: String? = null,
)

@Serializable
public data class Accessibility(
    val label: String? = null,
    val role: String? = null,
    val heading: Boolean = false,
    val hidden: Boolean = false,
    /** Announce changes: `polite` or `assertive`. */
    val live: String? = null,
    val state: String? = null,
)

/** Fires [event] once the node has been [threshold] visible for [dwellMs]. */
@Serializable
public data class Tracking(
    val event: String,
    val params: JsonObject = Empty,
    val threshold: Float = 0.5f,
    val dwellMs: Long = 0,
    val once: Boolean = true,
)

@Serializable
public data class Motion(
    /** Any of `fade`, `slideUp`, `slideDown`, `slideStart`, `slideEnd`, `scale`, `expand`, joined with `+`. */
    val enter: String = "fade+expand",
    val exit: String = "fade+expand",
    val durationMs: Int = 300,
    val spring: Boolean = false,
    /** Continuous effect: `pulse`, `spin`, `shake`, `bounce`. */
    val loop: String? = null,
)

/** A step of behaviour. [type] selects a handler; everything else is data for it. */
@Serializable
public data class Action(
    @SerialName("do") val type: String,
    val args: JsonObject = Empty,
    @SerialName("if") val condition: String? = null,
    /** Runs after success with `result` bound. */
    val then: List<Action> = emptyList(),
    /** Runs after failure with `error` bound. Without it, the failure stops the chain. */
    val catch: List<Action> = emptyList(),
    val finally: List<Action> = emptyList(),
)

@Serializable
public data class Watcher(@SerialName("when") val expression: String, @SerialName("do") val actions: List<Action>)

@Serializable
public data class DataSource(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: JsonElement? = null,
    /** State path that receives the response. Defaults to the source's name. */
    val into: String? = null,
    /** Condition. The source loads when it becomes true. */
    @SerialName("if") val condition: String? = null,
    val refreshMs: Long? = null,
    val auto: Boolean = true,
    /** Shows the last answer at once, also without a network, and asks the server again when it is older than this. */
    val cacheMs: Long? = null,
)

@Serializable
public data class TimerSpec(
    val everyMs: Long,
    val times: Int? = null,
    val autoStart: Boolean = true,
    @SerialName("do") val actions: List<Action> = emptyList(),
)

@Serializable
public data class MachineSpec(val initial: String, val states: Map<String, MachineState>)

@Serializable
public data class MachineState(
    val on: Map<String, List<Transition>> = emptyMap(),
    val entry: List<Action> = emptyList(),
    val exit: List<Action> = emptyList(),
    /** Automatic transition after a delay. */
    val after: Timeout? = null,
)

@Serializable
public data class Transition(
    val target: String,
    @SerialName("if") val condition: String? = null,
    @SerialName("do") val actions: List<Action> = emptyList(),
)

@Serializable
public data class Timeout(val ms: Long, val target: String)

/** Variant name to weight. Assignment is deterministic per user, on the device, with no extra request. */
@Serializable
public data class Experiment(val variants: Map<String, Int>, val salt: String = "")

@Serializable
public data class ThemeSpec(
    /** Material color roles (`primary`, `surface`, ...) or your own names, as `#RRGGBB` or `#AARRGGBB`. */
    val light: Map<String, String> = emptyMap(),
    val dark: Map<String, String> = emptyMap(),
    val spacing: Map<String, Float> = emptyMap(),
    val radius: Map<String, Float> = emptyMap(),
    val fontScale: Float = 1f,
    /** Follows the colors of the phone's wallpaper, on Android 12 and later. Colors with your own names stay. Elsewhere [light] and [dark] apply. */
    val dynamic: Boolean = false,
)

public val WeftJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}

public class LimitException(message: String) : WeftException(message)

/** Structural limits checked before anything renders. */
public data class Limits(
    val maxPayloadChars: Int = 2_000_000,
    val maxNodes: Int = 10_000,
    val maxDepth: Int = 60,
    val maxRepeatItems: Int = 5_000,
    val maxExpressionSteps: Int = 50_000,
) {
    public fun check(document: Document) {
        var count = 0
        fun visit(node: Node, depth: Int) {
            if (++count > maxNodes) throw LimitException("Document has more than $maxNodes nodes")
            if (depth > maxDepth) throw LimitException("Document is nested deeper than $maxDepth levels")
            node.children.forEach { visit(it, depth + 1) }
            node.slots.values.forEach { visit(it, depth + 1) }
            node.fallback?.let { visit(it, depth + 1) }
        }
        visit(document.root, 1)
        document.templates.values.forEach { visit(it, 1) }
    }
}

/** Visits this node and every descendant, including slots and fallbacks. */
public fun Node.walk(visit: (Node) -> Unit) {
    visit(this)
    children.forEach { it.walk(visit) }
    slots.values.forEach { it.walk(visit) }
    fallback?.walk(visit)
}

public fun Node.find(id: String): Node? {
    if (this.id == id) return this
    return children.firstNotNullOfOrNull { it.find(id) } ?: slots.values.firstNotNullOfOrNull { it.find(id) }
}
