package dev.weft.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.pow

public enum class Severity { Error, Warning }
public data class Finding(val severity: Severity, val rule: String, val message: String, val at: String)

/** Catches broken payloads before users do. Run it in CI, in a CMS, or on every publish. */
public class Linter(
    /** The components it knows. The dashboard's builder offers the same ones. */
    public val catalog: Catalog = Catalog.Default,
    private val capabilities: Capabilities = Capabilities(actions = BuiltInActions.keys, functions = FunctionRegistry.Default.names + "t"),
) {
    public fun lint(document: Document): List<Finding> {
        val out = mutableListOf<Finding>()
        fun error(rule: String, message: String, at: String) { out += Finding(Severity.Error, rule, message, at) }
        fun warn(rule: String, message: String, at: String) { out += Finding(Severity.Warning, rule, message, at) }

        val usage = Usage.of(document)
        usage.invalid.forEach { (source, problem) -> error("expression", problem, source) }
        (usage.actions - capabilities.actions).forEach { error("unknown-action", "Unknown action '$it'", "document") }
        (usage.functions - capabilities.functions).forEach { error("unknown-function", "Unknown function '$it'", "document") }

        val ids = mutableMapOf<String, Int>()
        val locals = mutableSetOf("it", "index", "value", "event", "result", "error", "tick", "item")
        document.templates.values.plus(document.root).forEach { r -> r.walk { n ->
            n.repeat?.let { locals += it.name }
            (n.props["with"] as? kotlinx.serialization.json.JsonObject)?.let { locals += it.keys }
        } }
        Regex("\"with\":\\{\"(\\w+)\"").findAll(document.encode()).forEach { locals += it.groupValues[1] }

        fun visit(node: Node, at: String, background: String?) {
            val here = node.id?.let { "$at#$it" } ?: at
            node.id?.let { ids[it] = (ids[it] ?: 0) + 1 }
            val spec = catalog.components[node.type]
            if (spec == null && node.type !in Catalog.Structural) {
                if (node.fallback == null) error("unknown-component", "Unknown component '${node.type}' has no fallback", here)
            }
            spec?.let { s ->
                s.props.filter { it.required && it.name !in node.props }.forEach {
                    error(if (it.name == "alt") "a11y-label" else "missing-prop", "'${node.type}' needs '${it.name}'", here)
                }
                val known = s.props.map { it.name }
                node.props.keys.filter { it !in known }.forEach { warn("unknown-prop", "'${node.type}' has no prop '$it'", here) }
                s.props.filter { it.type == "enum" }.forEach { p ->
                    val v = (node.props[p.name] as? JsonPrimitive)?.contentOrNull
                    if (v != null && "{{" !in v && v !in p.options) error("bad-value", "'${p.name}' cannot be '$v'", here)
                }
                node.on.keys.filter { it !in s.events && it !in GESTURES }.forEach { warn("unknown-event", "'${node.type}' never fires '$it'", here) }
                if (node.children.isNotEmpty() && !s.container) warn("ignored-children", "'${node.type}' does not show children", here)
            }
            if (node.type == "image" && node.props["alt"] == null && node.a11y == null) warn("a11y-label", "Image has no 'alt'. Use an empty one for decoration", here)
            if (node.type == "lottie") {
                val name = (node.props["name"] as? JsonPrimitive)?.contentOrNull
                if (name == null && node.props["url"] == null) error("missing-prop", "'lottie' needs a 'name' or a 'url'", here)
                if (name != null && "{{" !in name && name !in document.animations) error("unknown-animation", "The document has no animation '$name'", here)
                if (node.props["alt"] == null && node.a11y == null) warn("a11y-label", "Animation has no 'alt'. Use an empty one for decoration", here)
            }
            if ("click" in node.on && node.type in setOf("box", "row", "column", "image", "icon") && node.a11y?.role == null) warn("a11y-role", "Tappable '${node.type}' has no a11y role", here)
            listOf("width", "height", "size").mapNotNull { (node.modifier[it] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() }.minOrNull()
                ?.let { if ("click" in node.on && it < 44) warn("touch-target", "Touch target is ${it.toInt()}dp; use at least 44", here) }

            val ground = (node.modifier["background"] as? JsonPrimitive)?.contentOrNull ?: (node.props["color"] as? JsonPrimitive)?.contentOrNull?.takeIf { node.type == "card" } ?: background
            fun prop(name: String) = (node.props[name] as? JsonPrimitive)?.contentOrNull
            val (front, back) = when (node.type) { "text" -> prop("color") to ground; "button", "badge" -> prop("contentColor") to prop("color"); else -> null to null }
            fun ratio(colors: Map<String, String>): Double? {
                fun hex(c: String?) = c?.let { colors[it] ?: it }?.takeIf { it.startsWith("#") }?.let(::parseColor)?.takeIf { it ushr 24 == 0xffL }
                return contrast(hex(front) ?: return null, hex(back) ?: return null)
            }
            document.theme.let { theme ->
                val light = ratio(theme?.light.orEmpty()); val dark = ratio(theme?.dark.orEmpty())
                fun low(ratio: Double?) = ratio != null && ratio < 4.5
                if (low(light)) warn("a11y-contrast", "Contrast is ${formatNumber(light!!, 1, ',')}:1; aim for 4.5:1", here)
                if (low(dark) && dark != light) warn("a11y-contrast", "Contrast in dark mode is ${formatNumber(dark!!, 1, ',')}:1; aim for 4.5:1", here)
            }
            if (node.type == "button" && prop("text")?.isBlank() == true) warn("a11y-label", "Button has no text", here)
            // Text that has room to grow wraps. These parts do not grow, so a longer language is cut off.
            if (prop("maxLines") == "1" || node.type in ONE_LINE || (node.modifier["width"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() != null) {
                val key = prop("text")?.let { CALL.find(it)?.groupValues?.get(1) }
                val texts = document.strings.mapNotNull { (language, table) -> key?.let { table[it] }?.let { language to it.length } }
                val first = document.strings["en"]?.get(key) ?: texts.firstOrNull()?.let { document.strings.getValue(it.first)[key] }
                if (first != null) texts.filter { (_, length) -> length > first.length * 1.5 && length > first.length + 8 }.forEach { (language, _) -> warn("long-translation", "'$key' is much longer in '$language' and may be cut off", here) }
            }
            if (node.type == "use") {
                val name = (node.props["template"] as? JsonPrimitive)?.contentOrNull
                if (name == null || "{{" !in name && name !in document.templates) error("unknown-template", "Unknown template '$name'", here)
            }
            node.children.forEachIndexed { i, c -> visit(c, "$at/$i", ground) }
            node.slots.forEach { (name, c) -> visit(c, "$at/@$name", ground) }
            node.fallback?.let { visit(it, "$at/fallback", ground) }
        }
        visit(document.root, "root", null)
        document.templates.forEach { (name, n) -> visit(n, "template:$name", null) }
        ids.filterValues { it > 1 }.keys.forEach { error("duplicate-id", "Id '$it' is used more than once", "#$it") }

        cycle(document)?.let { error("template-cycle", "Templates include each other: ${it.joinToString(" -> ")}", "templates") }
        document.machines.forEach { (name, m) ->
            if (m.initial !in m.states) error("machine", "Initial state '${m.initial}' does not exist", "machine:$name")
            val targets = m.states.values.flatMap { s -> s.on.values.flatten().map { it.target } + listOfNotNull(s.after?.target) }
            (targets.toSet() - m.states.keys).forEach { error("machine", "Transition to missing state '$it'", "machine:$name") }
            (m.states.keys - targets.toSet() - m.initial).forEach { warn("machine", "State '$it' cannot be reached", "machine:$name") }
        }
        val known = document.state.keys + document.computed.keys + locals + RESERVED + document.sources.map { (n, s) -> StatePath.parse(s.into ?: n).segments.first() } + binds(document)
        usage.expressions.forEach { source ->
            val e = runCatching { Expressions.parse(source) }.getOrNull() ?: return@forEach
            e.walk { if (it is Expr.Ref && it.name !in known) warn("unknown-state", "'${it.name}' is not declared in state", source) }
        }
        if (document.strings.size > 1) {
            val all = document.strings.values.flatMap { it.keys }.map { it.stem() }.toSet()
            document.strings.forEach { (locale, table) -> (all - table.keys.map { it.stem() }.toSet()).forEach { warn("missing-translation", "'$it' is not translated", "strings.$locale") } }
        }
        return out.distinct().sortedBy { it.severity }
    }

    private fun String.stem() = if (substringAfterLast('.') in PLURALS) substringBeforeLast('.') else this

    private fun binds(document: Document): Set<String> {
        val out = mutableSetOf<String>()
        (document.templates.values + document.root).forEach { r -> r.walk { n -> (n.props["bind"] as? JsonPrimitive)?.contentOrNull?.let { b -> StatePath.parse(b).segments.firstOrNull()?.let(out::add) } } }
        Regex("\"(?:path|into)\":\"([^\"]+)\"").findAll(document.encode()).forEach { m -> StatePath.parse(m.groupValues[1]).segments.firstOrNull()?.let(out::add) }
        return out
    }

    private fun cycle(document: Document): List<String>? {
        val edges = document.templates.mapValues { (_, n) -> buildSet { n.walk { if (it.type == "use") (it.props["template"] as? JsonPrimitive)?.contentOrNull?.let(::add) } } }
        fun search(name: String, trail: List<String>): List<String>? {
            if (name in trail) return trail.dropWhile { it != name } + name
            return edges[name].orEmpty().firstNotNullOfOrNull { search(it, trail + name) }
        }
        return edges.keys.firstNotNullOfOrNull { search(it, emptyList()) }
    }

    private companion object {
        val GESTURES = setOf("click", "longPress", "doubleClick", "appear", "disappear", "hoverStart", "hoverEnd")
        val RESERVED = setOf("state", "env", "machine", "errors", "source", "uploads", "exp", "now", "canUndo", "canRedo")
        /** Parts that keep their text on one line. */
        val ONE_LINE = setOf("button", "badge", "chip", "tab")
        val CALL = Regex("\\bt\\('([^']+)'")
        val PLURALS = setOf("zero", "one", "two", "few", "many", "other")
    }
}

/** `#RGB`, `#RRGGBB` or `#AARRGGBB` as 0xAARRGGBB. */
public fun parseColor(text: String): Long? {
    val hex = text.removePrefix("#")
    if (!text.startsWith("#") || hex.any { it.digitToIntOrNull(16) == null }) return null
    return when (hex.length) {
        3 -> hex.map { "$it$it" }.joinToString("").toLong(16) or 0xff000000L
        6 -> hex.toLong(16) or 0xff000000L
        8 -> hex.toLong(16)
        else -> null
    }
}

/** WCAG 2 contrast ratio. */
public fun contrast(a: Long, b: Long): Double {
    fun luminance(c: Long): Double {
        fun channel(shift: Int): Double { val v = ((c shr shift) and 0xff) / 255.0; return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
    val x = luminance(a); val y = luminance(b)
    return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
}
