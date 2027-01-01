package dev.weft.dashboard

import dev.weft.core.*
import kotlinx.serialization.json.*

/** Finds what makes a screen hard to use with a screen reader, large text, low vision or an unsteady hand. What has one right answer it can also change. */
internal object Accessible {
    class Issue(val rule: String, val message: String, val at: String, val error: Boolean, val fix: ((JsonObject) -> JsonObject)? = null)

    fun review(document: Document, linter: Linter): List<Issue> {
        val out = linter.lint(document).filter { it.rule in RULES }.map { f -> Issue(f.rule, f.message, f.at.substringBefore('#'), f.severity == Severity.Error) }.toMutableList()
        val light = LIGHT + document.theme?.light.orEmpty(); val dark = DARK + (document.theme?.dark?.ifEmpty { null } ?: emptyMap())

        fun visit(node: Node, at: String, ground: String) {
            fun prop(name: String) = (node.props[name] as? JsonPrimitive)?.contentOrNull
            fun size(name: String) = (node.modifier[name] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
            fun add(rule: String, message: String, error: Boolean = false, fix: ((JsonObject) -> JsonObject)? = null) { out += Issue(rule, message, at, error, fix) }
            val named = !node.a11y?.label.isNullOrBlank(); val spec = linter.catalog.components[node.type]
            val back = (node.modifier["background"] as? JsonPrimitive)?.contentOrNull ?: prop("color")?.takeIf { node.type == "card" } ?: if (node.type == "card") "surfaceContainerHighest" else ground

            if (node.type == "text") {
                val color = prop("color"); val large = prop("style").orEmpty().let { it.startsWith("display") || it.startsWith("headline") } || (prop("size")?.toDoubleOrNull() ?: 0.0) >= 24
                if ((color != null || back !in OWN) && out.none { it.at == at && it.rule == "a11y-contrast" }) {
                    val need = if (large) 3.0 else 4.5
                    fun hex(c: String, colors: Map<String, String>) = (colors[c] ?: c).takeIf { it.startsWith("#") }?.let(::parseColor)?.takeIf { it ushr 24 == 0xffL }
                    fun ratio(colors: Map<String, String>): Double? = contrast(hex(color ?: "onSurface", colors) ?: return null, hex(back, colors) ?: return null)
                    val (mode, worst) = listOf("" to ratio(light), " in dark mode" to ratio(dark)).filter { it.second != null }.minByOrNull { it.second!! } ?: ("" to null)
                    if (worst != null && worst < need) add("a11y-contrast", "“${short(prop("text"))}” is hard to read$mode: its contrast is ${round(worst)}:1, and $need:1 is needed")
                }
                prop("size")?.toDoubleOrNull()?.takeIf { it < 12 }?.let { add("small-text", "“${short(prop("text"))}” is very small (${round(it)}). Use at least 12") { n -> n.prop("size", JsonPrimitive(12)) } }
                size("height")?.let { h -> add("fixed-height", "“${short(prop("text"))}” has a fixed height, so large text is cut off") { n -> n.modifier { m -> JsonObject(m - "height" + ("minHeight" to JsonPrimitive(h))) } } }
            }
            if (spec != null && spec.props.any { it.name == "bind" } && spec.props.any { it.name == "label" } && prop("label").isNullOrBlank() && !named) {
                val hint = prop("placeholder")?.takeIf { it.isNotBlank() }
                add("field-label", if (hint == null) "A field has no label, so nobody knows what to write" else "“${short(hint)}” is only a placeholder, and disappears while someone types", fix = hint?.let { h -> { n -> n.prop("label", JsonPrimitive(h)) } })
            }
            if (node.type in setOf("button", "link") && prop("text").orEmpty().trim().lowercase().trimEnd('.', '!', '…') in VAGUE && !named) add("vague-text", "“${prop("text")}” does not say what happens. A screen reader often reads it alone")
            if (node.type == "icon" && "click" in node.on && prop("alt").isNullOrBlank() && !named) add("a11y-label", "A tappable icon has no description")
            node.children.forEachIndexed { i, c -> visit(c, "$at/$i", back) }; node.slots.forEach { (name, c) -> visit(c, "$at/@$name", back) }
        }
        visit(document.root, "root", "surface"); document.templates.forEach { (name, n) -> visit(n, "template:$name", "surface") }
        return out.map { i -> if (i.fix != null) i else Issue(i.rule, i.message, i.at, i.error, fix(i.rule)) }.distinctBy { it.at + it.message }.sortedByDescending { it.error }
    }

    private fun fix(rule: String): ((JsonObject) -> JsonObject)? = when (rule) {
        "touch-target" -> { n -> n.modifier { m -> JsonObject(m.mapValues { (k, v) -> if (k in setOf("width", "height", "size") && ((v as? JsonPrimitive)?.doubleOrNull ?: 48.0) < 48) JsonPrimitive(48) else v }) } }
        "a11y-role" -> { n -> JsonObject(n + ("a11y" to JsonObject((n["a11y"] as? JsonObject).orEmpty() + ("role" to JsonPrimitive("button"))))) }
        else -> null
    }

    /** Changes everything that has one right answer. Returns the screen, and what was done. */
    fun mend(json: JsonObject, issues: List<Issue>): Pair<JsonObject, List<String>> {
        var out = json; val done = mutableListOf<String>()
        for (i in issues) { val f = i.fix ?: continue; val next = out.part(i.at, f) ?: continue; if (next != out) { out = next; done += i.message } }
        return out to done
    }

    private fun JsonObject.part(at: String, work: (JsonObject) -> JsonObject): JsonObject? {
        fun go(n: JsonObject, rest: List<String>): JsonObject? {
            val step = rest.firstOrNull() ?: return work(n)
            if (step.startsWith("@")) { val slots = n["slots"] as? JsonObject ?: return null; val c = slots[step.drop(1)] as? JsonObject ?: return null; return JsonObject(n + ("slots" to JsonObject(slots + (step.drop(1) to (go(c, rest.drop(1)) ?: return null))))) }
            val kids = n["children"] as? JsonArray ?: return null; val k = step.toIntOrNull() ?: return null; val c = kids.getOrNull(k) as? JsonObject ?: return null; val next = go(c, rest.drop(1)) ?: return null
            return JsonObject(n + ("children" to JsonArray(kids.mapIndexed { x, old -> if (x == k) next else old })))
        }
        if (at == "root" || at.startsWith("root/")) return (this["root"] as? JsonObject)?.let { go(it, at.split('/').drop(1)) }?.let { JsonObject(this + ("root" to it)) }
        val templates = this["templates"] as? JsonObject ?: return null; val name = templates.keys.filter { at == "template:$it" || at.startsWith("template:$it/") }.maxByOrNull { it.length } ?: return null
        // A shared component is changed in one place for all screens, not here.
        if (name.startsWith("shared:")) return null
        val next = go(templates.getValue(name) as? JsonObject ?: return null, at.removePrefix("template:$name").split('/').drop(1)) ?: return null
        return JsonObject(this + ("templates" to JsonObject(templates + (name to next))))
    }
    private fun JsonObject.prop(name: String, value: JsonElement) = JsonObject(this + ("props" to JsonObject((this["props"] as? JsonObject).orEmpty() + (name to value))))
    private fun JsonObject.modifier(work: (JsonObject) -> JsonObject) = JsonObject(this + ("modifier" to work(this["modifier"] as? JsonObject ?: JsonObject(emptyMap()))))
    private fun short(text: String?) = text.orEmpty().let { if (it.length > 40) it.take(39) + "…" else it }
    private fun round(n: Double) = (kotlin.math.floor(n * 10) / 10).let { if (it % 1 == 0.0) it.toInt().toString() else it.toString() }

    private val RULES = setOf("a11y-label", "a11y-role", "a11y-contrast", "touch-target")
    private val OWN = setOf("surface", "background", "surfaceContainerHighest")
    private val VAGUE = setOf("here", "click here", "tap here", "more", "read more", "this", "link")
    /** The colors Material uses where a theme names none. */
    private val LIGHT = mapOf("primary" to "#6750A4", "onPrimary" to "#FFFFFF", "primaryContainer" to "#EADDFF", "onPrimaryContainer" to "#21005D", "secondary" to "#625B71", "onSecondary" to "#FFFFFF", "secondaryContainer" to "#E8DEF8", "onSecondaryContainer" to "#1D192B",
        "tertiary" to "#7D5260", "onTertiary" to "#FFFFFF", "tertiaryContainer" to "#FFD8E4", "onTertiaryContainer" to "#31111D", "error" to "#B3261E", "onError" to "#FFFFFF", "errorContainer" to "#F9DEDC", "onErrorContainer" to "#410E0B", "background" to "#FEF7FF", "onBackground" to "#1D1B20",
        "surface" to "#FEF7FF", "onSurface" to "#1D1B20", "surfaceVariant" to "#E7E0EC", "onSurfaceVariant" to "#49454F", "outline" to "#79747E", "outlineVariant" to "#CAC4D0", "surfaceContainerHighest" to "#E6E0E9", "surfaceContainer" to "#F3EDF7", "inverseSurface" to "#322F35", "inverseOnSurface" to "#F5EFF7")
    private val DARK = mapOf("primary" to "#D0BCFF", "onPrimary" to "#381E72", "primaryContainer" to "#4F378B", "onPrimaryContainer" to "#EADDFF", "secondary" to "#CCC2DC", "onSecondary" to "#332D41", "secondaryContainer" to "#4A4458", "onSecondaryContainer" to "#E8DEF8",
        "tertiary" to "#EFB8C8", "onTertiary" to "#492532", "tertiaryContainer" to "#633B48", "onTertiaryContainer" to "#FFD8E4", "error" to "#F2B8B5", "onError" to "#601410", "errorContainer" to "#8C1D18", "onErrorContainer" to "#F9DEDC", "background" to "#141218", "onBackground" to "#E6E0E9",
        "surface" to "#141218", "onSurface" to "#E6E0E9", "surfaceVariant" to "#49454F", "onSurfaceVariant" to "#CAC4D0", "outline" to "#938F99", "outlineVariant" to "#49454F", "surfaceContainerHighest" to "#36343B", "surfaceContainer" to "#211F26", "inverseSurface" to "#E6E0E9", "inverseOnSurface" to "#322F35")
}
