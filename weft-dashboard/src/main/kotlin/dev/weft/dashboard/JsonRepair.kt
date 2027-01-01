package dev.weft.dashboard

import dev.weft.core.*
import kotlinx.serialization.json.*

/** Reads JSON that a person or a model got slightly wrong, and mends the usual mistakes in a screen. It works by rules, without a model. */
internal object JsonRepair {
    class Fixed(val value: JsonObject, val notes: List<String>)

    fun read(text: String): Fixed {
        try { (Json.parseToJsonElement(text) as? JsonObject)?.let { return Fixed(it, emptyList()) } } catch (_: IllegalArgumentException) { }
        return Reader(text).document()
    }

    private class Reader(private val s: String) {
        private var i = 0; private val notes = linkedSetOf<String>(); private val open = ArrayDeque<Char>()
        private fun end() = i >= s.length

        fun document(): Fixed {
            val first = s.indexOf('{'); if (first < 0) refuse(422, "There is no { in this text, so there is nothing to repair.")
            if (s.take(first).isNotBlank()) notes += "Removed the text before the JSON"
            i = first; val value = value() as JsonObject; space()
            if (!end()) notes += "Removed the text after the JSON"
            return Fixed(value, notes.toList())
        }

        private fun space() {
            while (!end()) when {
                s[i].isWhitespace() || s[i] == '\uFEFF' -> i++
                s.startsWith("//", i) -> { notes += "Removed comments"; i = s.indexOf('\n', i).let { if (it < 0) s.length else it } }
                s.startsWith("/*", i) -> { notes += "Removed comments"; i = s.indexOf("*/", i + 2).let { if (it < 0) s.length else it + 2 } }
                else -> return
            }
        }

        private fun value(): JsonElement {
            if (open.size > 300) refuse(422, "This is nested too deeply to repair.")
            space()
            return when (val c = s.getOrNull(i)) {
                null -> JsonNull
                '{' -> { i++; open.addLast('}'); obj().also { open.removeLast() } }
                '[' -> { i++; open.addLast(']'); list().also { open.removeLast() } }
                else -> if (c in QUOTES) JsonPrimitive(string()) else word()
            }
        }

        /** True if the part that is open ends here. A closing bracket of an outer part ends it too. */
        private fun closes(own: Char): Boolean {
            if (end()) { notes += "Added a missing $own at the end"; return true }
            if (s[i] == own) { i++; return true }
            if (s[i] == '}' || s[i] == ']') { if (s[i] in open.dropLast(1)) { notes += "Added a missing $own"; return true }; notes += "Removed a ${s[i]} that closes nothing"; i++; return closesNext(own) }
            return false
        }
        private fun closesNext(own: Char): Boolean { space(); return closes(own) }

        private fun separator(own: Char) {
            space(); if (end() || s[i] == '}' || s[i] == ']') return
            if (s[i] != ',') { notes += "Added a missing comma"; return }
            i++; space()
            while (s.getOrNull(i) == ',') { i++; notes += "Removed an extra comma"; space() }
            if (s.getOrNull(i) == own) notes += "Removed an extra comma"
        }

        private fun obj(): JsonObject {
            val out = linkedMapOf<String, JsonElement>()
            while (true) {
                space(); if (closes('}')) return JsonObject(out)
                if (s[i] == ',' || s[i] == ':') { i++; notes += "Removed an extra ${s[i - 1].let { if (it == ',') "comma" else "colon" }}"; continue }
                val key = if (s[i] in QUOTES) string() else if (s[i] == '{' || s[i] == '[') { notes += "Removed a value without a name"; value(); separator('}'); continue } else name()
                space()
                if (s.getOrNull(i) == ':') i++ else if (s.getOrNull(i) == '=') { i++; notes += "Replaced = with a colon" } else { notes += "Added a missing colon"; if (end() || s[i] == ',' || s[i] == '}') { separator('}'); continue } }
                out[key] = value(); separator('}')
            }
        }
        private fun list(): JsonArray {
            val out = mutableListOf<JsonElement>()
            while (true) { space(); if (closes(']')) return JsonArray(out); if (s[i] == ',' || s[i] == ':') { i++; notes += "Removed an extra comma"; continue }; out += value(); separator(']') }
        }

        private fun name(): String { val from = i; while (!end() && (s[i].isLetterOrDigit() || s[i] in "_-$.")) i++; if (i == from) i++; notes += "Added missing quotes"; return s.substring(from, i) }

        private fun word(): JsonElement {
            val from = i; while (!end() && s[i] !in ",}]\n") i++
            if (i == from) { i++; return JsonNull }
            val text = s.substring(from, i).trim()
            return when {
                text == "true" || text == "false" -> JsonPrimitive(text == "true"); text == "null" -> JsonNull
                text == "True" || text == "False" -> { notes += "Wrote true and false in small letters"; JsonPrimitive(text == "True") }
                text == "None" || text == "undefined" || text == "NaN" -> { notes += "Replaced $text with null"; JsonNull }
                NUMBER.matches(text) -> JsonPrimitive(text.toLongOrNull() ?: text.toDouble())
                else -> { notes += "Added missing quotes"; JsonPrimitive(text.trimEnd('"', '\'')) }
            }
        }

        private fun string(): String {
            val quote = when (s[i]) { '“', '”' -> '”'; '‘', '’' -> '’'; else -> s[i] }; if (quote != '"') notes += "Replaced other quotes with \""; i++
            val out = StringBuilder()
            while (!end()) {
                val c = s[i++]
                when {
                    c == '\\' && !end() -> when (val e = s[i++]) {
                        'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r'); 'b' -> out.append('\b'); 'f' -> out.append('\u000C')
                        'u' -> s.substring(i, minOf(i + 4, s.length)).toIntOrNull(16)?.takeIf { i + 4 <= s.length }?.let { out.append(it.toChar()); i += 4 } ?: out.append('u')
                        else -> out.append(e)
                    }
                    c == quote || quote == '”' && c == '"' -> {
                        var k = i; while (k < s.length && (s[k] == ' ' || s[k] == '\t')) k++
                        // A quote in the middle of a sentence is part of it.
                        if (k >= s.length || s[k] in ",:}]\n\r/=" || s[k] in QUOTES) return out.toString()
                        notes += "Marked quotes inside a text"; out.append(c)
                    }
                    c == '\n' -> {
                        val next = s.indexOf(quote, i); val line = s.substring(i).trimStart()
                        val after = if (next < 0) null else s.substring(next + 1).trimStart().firstOrNull()
                        if (next < 0 || line.firstOrNull().let { it != null && it in QUOTES } || after != null && after !in ",:}]" || after == ':') {
                            notes += "Added a missing quote at the end of a text"; i--
                            val cut = out.toString().trimEnd(); val kept = cut.trimEnd(',', '}', ']', ' '); i -= out.length - kept.length; return kept
                        }
                        notes += "Kept a line break inside a text"; out.append('\n')
                    }
                    c == '\r' -> {}
                    else -> out.append(c)
                }
            }
            notes += "Added a missing quote at the end of a text"; return out.toString()
        }
    }

    // ---- A screen whose JSON is right, but not what Weft expects ----

    fun mend(given: JsonObject, catalog: Catalog, id: String): Fixed {
        val notes = linkedSetOf<String>(); var doc = given
        if (doc["root"] !is JsonObject) {
            val inner = listOf("screen", "document").firstNotNullOfOrNull { k -> (doc[k] as? JsonObject)?.takeIf { it["root"] is JsonObject } }
            doc = when {
                inner != null -> { notes += "Took the screen out of its wrapper"; inner }
                doc["type"] is JsonPrimitive && (doc["children"] != null || doc["props"] != null) -> { notes += "Put the parts into \"root\""; JsonObject(mapOf("id" to JsonPrimitive(id), "root" to doc)) }
                doc["children"] is JsonArray -> { notes += "Put the parts into a column"; JsonObject(doc - "children" + ("root" to buildJsonObject { put("type", "column"); put("children", doc.getValue("children")) })) }
                else -> refuse(422, "There is no \"root\" in this screen, so there is nothing to show. Undo your last change, or describe the screen to AI.")
            }
        }
        if (doc.str("id").isEmpty()) { doc = JsonObject(mapOf("id" to JsonPrimitive(id)) + doc); notes += "Added the screen's name" }
        val ids = mutableSetOf<String>(); val types = catalog.components.keys + Catalog.Structural

        fun node(e: JsonElement): JsonElement {
            if (e is JsonPrimitive && e.isString) { notes += "Turned a plain text into a text part"; return buildJsonObject { put("type", "text"); putJsonObject("props") { put("text", e.content) } } }
            var n = e as? JsonObject ?: return e; val type = n.str("type")
            if (type !in types && n["fallback"] == null) near(type, types)?.let { notes += "“$type” is now “$it”"; n = JsonObject(n + ("type" to JsonPrimitive(it))) }
            catalog.components[n.str("type")]?.let { spec ->
                val known = spec.props.associateBy { it.name }; val stray = n.filterKeys { it !in NODE && it in known }
                var props = (n["props"] as? JsonObject).orEmpty()
                if (stray.isNotEmpty()) { notes += "Moved ${stray.keys.joinToString { "“$it”" }} into \"props\""; props = stray + props; n = JsonObject(n - stray.keys) }
                props = props.entries.associate { (k, v) ->
                    val name = if (k in known) k else near(k, known.keys)?.takeIf { it !in props } ?.also { notes += "“$k” is now “$it”" } ?: k
                    val p = known[name]; val text = (v as? JsonPrimitive)?.takeIf { it.isString }?.content
                    name to when {
                        p == null || text == null || "{{" in text -> v
                        p.type == "number" && NUMBER.matches(text) -> { notes += "Wrote numbers without quotes"; JsonPrimitive(text.toLongOrNull() ?: text.toDouble()) }
                        p.type == "bool" && text in setOf("true", "false") -> { notes += "Wrote true and false without quotes"; JsonPrimitive(text == "true") }
                        p.type == "enum" && text !in p.options -> near(text, p.options)?.let { notes += "“$text” is now “$it”"; JsonPrimitive(it) } ?: v
                        else -> v
                    }
                }
                if (props.isNotEmpty() || n["props"] != null) n = JsonObject(n + ("props" to JsonObject(props)))
            }
            n.str("id").takeIf { it.isNotEmpty() && !ids.add(it) }?.let { old -> val new = generateSequence(2) { it + 1 }.map { "$old-$it" }.first { ids.add(it) }; notes += "A second “$old” is now called “$new”"; n = JsonObject(n + ("id" to JsonPrimitive(new))) }
            (n["on"] as? JsonObject)?.let { on -> if (on.values.any { it is JsonObject }) { notes += "Put an action into a list"; n = JsonObject(n + ("on" to JsonObject(on.mapValues { (_, a) -> if (a is JsonObject) JsonArray(listOf(a)) else a }))) } }
            (n["children"] as? JsonObject)?.let { notes += "Put a part into a list"; n = JsonObject(n + ("children" to JsonArray(listOf(it)))) }
            return JsonObject(n.mapValues { (k, v) -> when { k == "children" && v is JsonArray -> JsonArray(v.filter { it !is JsonNull }.map(::node)); k == "slots" && v is JsonObject -> JsonObject(v.mapValues { node(it.value) }); k == "fallback" && v is JsonObject -> node(v); else -> v } })
        }
        doc = JsonObject(doc.mapValues { (k, v) -> if (k == "root") node(v) else if (k == "templates" && v is JsonObject) JsonObject(v.mapValues { node(it.value) }) else v })
        return Fixed(doc, notes.toList())
    }

    /** The one name that [wrong] almost is. With several, a guess could change what the screen means. */
    private fun near(wrong: String, names: Collection<String>): String? {
        names.singleOrNull { it.equals(wrong, ignoreCase = true) }?.let { return it }
        if (wrong.length < 4) return null
        return names.map { it to distance(wrong.lowercase(), it.lowercase()) }.filter { it.second <= if (wrong.length < 7) 1 else 2 }.let { all -> val least = all.minOfOrNull { it.second }; all.filter { it.second == least }.singleOrNull()?.first }
    }
    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        a.forEachIndexed { i, x -> val next = IntArray(b.length + 1); next[0] = i + 1; b.forEachIndexed { j, y -> next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (x == y) 0 else 1) }; row = next }
        return row[b.length]
    }

    private const val QUOTES = "\"'“”‘’"
    private val NUMBER = Regex("-?\\d{1,15}(\\.\\d{1,15})?([eE][+-]?\\d{1,2})?")
    private val NODE = setOf("type", "id", "props", "modifier", "children", "slots", "on", "if", "repeat", "a11y", "fallback", "track", "animate", "adaptive")
}
