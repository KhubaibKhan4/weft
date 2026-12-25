package dev.weft.dashboard

import kotlinx.serialization.json.*

/** Says in words what differs between two versions of a screen, for whoever has to approve it. It works on the document's JSON, like [Wiring]. */
internal object Changes {
    /** [at] is the part's place in the new version, if it is still there. */
    class Change(val text: String, val at: String? = null)
    private const val MOST = 60

    fun between(old: JsonObject, new: JsonObject): List<Change> {
        val out = mutableListOf<Change>(); val was = Words(old); val now = Words(new)
        val removed = mutableListOf<Pair<JsonObject, String>>(); val added = mutableListOf<Triple<JsonObject, String, String>>()

        fun compare(a: JsonObject, b: JsonObject, at: String) {
            val name = now.name(b)
            if (a.text("type") != b.text("type")) { removed += a to was.name(a); added += Triple(b, name, at); return }
            val before = a.map("props"); val after = b.map("props")
            (before.keys + after.keys).filter { before[it] != after[it] }.forEach { p ->
                val x = was.value(before[p]); val y = now.value(after[p])
                // The key of a translated text may change while people still read the same.
                if (x != y) out += Change(when { p == "text" || p == "title" && x != null && y != null -> "“$x” is now “${y.orEmpty()}”"; x == null -> "$name: ${spaced(p)} is $y"; y == null -> "$name: ${spaced(p)} is no longer set"; else -> "$name: ${spaced(p)} is now $y, was $x" }, at)
            }
            val looks = (a.map("modifier").keys + b.map("modifier").keys).filter { a.map("modifier")[it] != b.map("modifier")[it] }
            if (looks.isNotEmpty()) out += Change("$name: ${looks.joinToString { spaced(it) }} changed", at)
            (a.map("on").keys + b.map("on").keys).filter { a.map("on")[it] != b.map("on")[it] }.forEach { out += Change("$name: what happens on ${spaced(it)} changed", at) }
            if ((a.keys + b.keys - SHOWN).any { a[it] != b[it] }) out += Change("$name: its settings changed", at)

            val left = a.nodes(); val right = b.nodes()
            pairs(left, right, was, now).forEach { (i, j) ->
                when { i == null -> added += Triple(right[j!!], now.name(right[j]), "$at/$j"); j == null -> removed += left[i] to was.name(left[i]); left[i] != right[j] || was.differs(now, left[i], right[j]) -> compare(left[i], right[j], "$at/$j") }
            }
            val slots = a.map("slots"); val others = b.map("slots")
            (slots.keys + others.keys).forEach { s ->
                val x = slots[s] as? JsonObject; val y = others[s] as? JsonObject
                when { x != null && y != null -> if (x != y || was.differs(now, x, y)) compare(x, y, "$at/@$s"); y != null -> added += Triple(y, now.name(y), "$at/@$s"); x != null -> removed += x to was.name(x) }
            }
        }
        compare(old.map("root"), new.map("root"), "root")

        added.forEach { (node, name, at) ->
            val from = removed.indexOfFirst { it.first == node }
            if (from >= 0) { removed.removeAt(from); out += Change("$name moved", at) } else out += Change("$name was added", at)
        }
        removed.forEach { (_, name) -> out += Change("$name was removed") }
        // Nothing may go unsaid here, or someone would approve what they have not seen.
        fun meta(d: JsonObject) = d["meta"]?.let { JsonObject(it.jsonObject - Wiring.REPLIES) }?.ifEmpty { null }
        (old.keys + new.keys - OWN).filter { if (it == "meta") meta(old) != meta(new) else old[it] != new[it] }.forEach { out += Change(WHOLE[it] ?: "The screen's ${spaced(it)} changed") }
        val mine = was.table(was.base.orEmpty()); val theirs = now.table(now.base.orEmpty())
        if (was.base != null && was.base == now.base) (mine.keys + theirs.keys).filter { mine[it] != theirs[it] }.forEach { key ->
            val x = mine[key]?.let(::short); val y = theirs[key]?.let(::short)
            if (x != null && y != null && out.none { "“$y”" in it.text }) out += Change("“$x” is now “$y”")
        }
        (was.languages + now.languages).distinct().forEach { code ->
            when { code !in was.languages -> out += Change("${language(code)} was added"); code !in now.languages -> out += Change("${language(code)} was removed"); code != now.base && was.table(code) != now.table(code) -> out += Change("Texts in ${language(code)} changed") }
        }
        return if (out.size <= MOST) out else out.take(MOST) + Change("${out.size - MOST} more changes")
    }

    /** Which child became which: first those that stayed the same, then what is left between them, by type. */
    private fun pairs(a: List<JsonObject>, b: List<JsonObject>, was: Words, now: Words): List<Pair<Int?, Int?>> {
        // Two very long lists would take too long to line up, so those go by position.
        if (a.size.toLong() * b.size > 250_000) return (0 until maxOf(a.size, b.size)).map { i -> i.takeIf { it < a.size } to i.takeIf { it < b.size } }
        fun same(x: JsonObject, y: JsonObject) = x == y || x.text("type") == y.text("type") && (x.text("id").let { it.isNotEmpty() && it == y.text("id") } || was.words(x).let { it.isNotEmpty() && it == now.words(y) })
        val best = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) best[i][j] = if (same(a[i], b[j])) best[i + 1][j + 1] + 1 else maxOf(best[i + 1][j], best[i][j + 1])
        return buildList {
            var i = 0; var j = 0; val left = mutableListOf<Int>(); val right = mutableListOf<Int>()
            fun rest() { left.forEach { x -> val y = right.firstOrNull { b[it].text("type") == a[x].text("type") }; right.remove(y); add(x to y) }; right.forEach { add(null to it) }; left.clear(); right.clear() }
            while (i < a.size || j < b.size) when {
                i < a.size && j < b.size && same(a[i], b[j]) -> { rest(); add(i++ to j++) }
                j >= b.size || i < a.size && best[i + 1][j] >= best[i][j + 1] -> left += i++
                else -> right += j++
            }
            rest()
        }
    }

    private fun language(code: String) = java.util.Locale.forLanguageTag(code).getDisplayName(java.util.Locale.ENGLISH).ifEmpty { code }
    /** Reads a screen's texts as people do: in its first language. */
    private class Words(document: JsonObject) {
        private val tables = document.map("strings")
        val languages = tables.keys; val base = if ("en" in languages) "en" else languages.firstOrNull()
        fun table(code: String): Map<String, String> = (tables[code] as? JsonObject).orEmpty().mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }
        private val first = base?.let { tables[it] as? JsonObject }.orEmpty()
        private fun read(text: String) = CALL.replace(text) { m -> (first[m.groupValues[1]] as? JsonPrimitive)?.contentOrNull ?: m.value }
        fun value(e: JsonElement?): String? = when (e) { null, JsonNull -> null; is JsonPrimitive -> short(read(e.content)); is JsonArray -> "a list of ${e.size}"; is JsonObject -> "other values" }
        fun words(node: JsonObject): String = node.map("props").let { p -> TEXTS.firstNotNullOfOrNull { (p[it] as? JsonPrimitive)?.contentOrNull?.ifBlank { null } } }?.let(::read).orEmpty()
        fun name(node: JsonObject): String { val type = spaced(node.text("type")).replaceFirstChar(Char::uppercase); val inside = words(node).ifEmpty { generateSequence(node.nodes()) { l -> l.flatMap { it.nodes() }.ifEmpty { null } }.flatten().firstNotNullOfOrNull { words(it).ifEmpty { null } }.orEmpty() }; return if (inside.isEmpty()) type else "$type “${short(inside)}”" }
        /** The JSON may be equal while the text behind a key is not. */
        fun differs(other: Words, a: JsonObject, b: JsonObject): Boolean = (first != other.first) && (CALL.findAll(a.toString()).map { first[it.groupValues[1]] }.toList() != CALL.findAll(b.toString()).map { other.first[it.groupValues[1]] }.toList())
    }

    private fun JsonObject.map(name: String) = this[name] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.nodes() = (this["children"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun spaced(name: String) = name.replace(Regex("([a-z])([A-Z])")) { "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }
    private fun short(text: String) = text.replace('\n', ' ').let { if (it.length <= 60) it else it.take(57) + "…" }
    private val CALL = Regex("\\{\\{\\s*t\\('([^']+)'[^}]*\\)\\s*}}")
    private val TEXTS = listOf("text", "title", "label", "alt", "name", "url")
    private val SHOWN = setOf("type", "props", "modifier", "on", "children", "slots"); private val OWN = setOf("id", "root", "strings", "weft", "revision")
    private val WHOLE = mapOf("theme" to "The theme changed", "state" to "The starting values changed", "templates" to "The templates changed", "sources" to "What it loads from a server changed", "computed" to "Computed values changed", "machines" to "The state machines changed", "watch" to "What it reacts to changed", "onLoad" to "What happens when it opens changed", "icons" to "Its own icons changed", "animations" to "Its animations changed")
}
