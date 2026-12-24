package playground

import dev.weft.core.*
import kotlinx.serialization.json.*

/** One line in the problem list. [line] counts from 1. */
data class Issue(val severity: String, val message: String, val line: Int)

class Checked(val document: Document?, val issues: List<Issue>) {
    /** What the page needs, including the current look for the theme controls. */
    fun toJson(): String = JsonObject(mapOf(
        "ok" to JsonPrimitive(document != null),
        "look" to (document?.let(::lookOf)?.let { JsonObject(mapOf("color" to JsonPrimitive(it.color), "radius" to JsonPrimitive(it.radius), "scale" to JsonPrimitive(it.fontScale))) } ?: JsonNull),
        "issues" to JsonArray(issues.map { JsonObject(mapOf("severity" to JsonPrimitive(it.severity), "message" to JsonPrimitive(it.message), "line" to JsonPrimitive(it.line))) }),
    )).toString()
}

/** Reads and lints [text], and finds the line of every problem. */
fun check(text: String): Checked {
    fun line(offset: Int) = text.take(offset.coerceIn(0, text.length)).count { it == '\n' } + 1
    val document = try { Document.decode(text) } catch (e: Exception) {
        val message = e.message ?: "This is not a Weft document"
        val offset = Regex("at offset (\\d+)").find(message)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("at path:? (\\$\\S*)").find(message)?.groupValues?.get(1)?.let { positions(text)[it.removePrefix("$").removePrefix(".")] }
        return Checked(null, listOf(Issue("error", message.removePrefix("Not a valid Weft document: "), line(offset ?: 0))))
    }
    val findings = try { Linter(catalog).lint(document) } catch (e: Exception) { return Checked(document, listOf(Issue("error", "The linter stopped: ${e.message}", 1))) }
    val places = if (findings.isEmpty()) emptyMap() else positions(text)
    return Checked(document, findings.map { Issue(it.severity.name.lowercase(), it.message, line(locate(it.at, text, places))) })
}

/** Turns the linter's `root/0/@top#title` into an offset in [text]. */
internal fun locate(at: String, text: String, places: Map<String, Int>): Int {
    fun find(part: String) = text.indexOf(JsonPrimitive(part).toString().removeSurrounding("\"")).coerceAtLeast(0)
    if (at.startsWith("#")) return Regex("\"id\"\\s*:\\s*" + Regex.escape(JsonPrimitive(at.drop(1)).toString())).find(text)?.range?.first ?: 0
    if (at.startsWith("machine:")) return places["machines." + at.removePrefix("machine:")] ?: 0
    places[at]?.let { if (!at.startsWith("root")) return it }
    val steps = at.substringBefore('#').split('/')
    val start = when { steps[0] == "root" -> "root"; steps[0].startsWith("template:") -> "templates." + steps[0].removePrefix("template:"); else -> return find(at) }
    val path = steps.drop(1).fold(start) { p, s -> when { s == "fallback" -> "$p.fallback"; s.startsWith("@") -> "$p.slots.${s.drop(1)}"; else -> "$p.children[$s]" } }
    return places[path] ?: places[start] ?: 0
}

/** The offset of every value in a JSON text, by a path such as `root.children[0]`. Stops quietly where the text is broken. */
internal fun positions(text: String): Map<String, Int> {
    val out = mutableMapOf<String, Int>()
    var i = 0
    fun space() { while (i < text.length && text[i].isWhitespace()) i++ }
    fun string(): String? {
        if (text.getOrNull(i) != '"') return null
        val start = i++
        while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
        if (i >= text.length) return null
        i++
        return runCatching { Json.parseToJsonElement(text.substring(start, i)).jsonPrimitive.content }.getOrNull()
    }
    fun value(path: String, depth: Int): Boolean {
        space()
        if (depth > 400 || i >= text.length) return false
        out[path] = i
        val close = when (text[i]) { '{' -> '}'; '[' -> ']'; '"' -> return string() != null; else -> { while (i < text.length && text[i] !in ",]}" && !text[i].isWhitespace()) i++; return true } }
        i++; space()
        if (text.getOrNull(i) == close) { i++; return true }
        var index = 0
        while (true) {
            space()
            val next = if (close == '}') {
                val key = string() ?: return false
                space(); if (text.getOrNull(i) != ':') return false
                i++; if (path.isEmpty()) key else "$path.$key"
            } else "$path[${index++}]"
            if (!value(next, depth + 1)) return false
            space()
            when (text.getOrNull(i)) { ',' -> i++; close -> { i++; return true }; else -> return false }
        }
    }
    value("", 0)
    return out
}
