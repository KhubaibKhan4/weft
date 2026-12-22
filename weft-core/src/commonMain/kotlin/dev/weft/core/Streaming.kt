package dev.weft.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.*

/** Closes truncated JSON so a document can render while it is still arriving. */
public object PartialJson {
    /** Text that reads well half-finished. Any other cut-off string, such as a `type`, is dropped until complete. */
    private val STREAMABLE = setOf("text", "title", "subtitle", "label", "caption", "placeholder", "helper", "body")

    public fun parse(prefix: String): JsonElement? {
        val start = prefix.indexOf('{')
        if (start < 0) return null
        return try { Reader(prefix, start).value(null) } catch (_: Incomplete) { null }
    }

    private class Incomplete : Exception()

    /** A small tolerant reader: it returns what it has when the input ends. */
    private class Reader(val s: String, var i: Int) {
        var depth = 0
        fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(key: String?): JsonElement {
            skip()
            if (i >= s.length) throw Incomplete()
            if (depth > 200) throw LimitException("JSON is nested too deeply")
            return when (s[i]) {
                '{' -> { depth++; obj().also { depth-- } }
                '[' -> { depth++; arr().also { depth-- } }
                '"' -> string(key in STREAMABLE)
                else -> {
                    val from = i
                    while (i < s.length && s[i] !in ",]} \n\r\t") i++
                    // A number at the very end may still grow, so it is not trusted yet.
                    if (i >= s.length) throw Incomplete()
                    try { WeftJson.parseToJsonElement(s.substring(from, i)) } catch (_: IllegalArgumentException) { throw Incomplete() }
                }
            }
        }

        fun obj(): JsonObject {
            i++
            val out = linkedMapOf<String, JsonElement>()
            try {
                while (true) {
                    skip()
                    if (i >= s.length) break
                    if (s[i] == '}') { i++; break }
                    if (s[i] == ',') { i++; continue }
                    if (s[i] != '"') throw Incomplete()
                    val key = string(false).content
                    skip()
                    if (i >= s.length || s[i] != ':') break
                    i++
                    out[key] = value(key)
                }
            } catch (_: Incomplete) { i = s.length }
            return JsonObject(out)
        }

        fun arr(): JsonArray {
            i++
            val out = mutableListOf<JsonElement>()
            try {
                while (true) {
                    skip()
                    if (i >= s.length) break
                    if (s[i] == ']') { i++; break }
                    if (s[i] == ',') { i++; continue }
                    out += value(null)
                }
            } catch (_: Incomplete) { i = s.length }
            return JsonArray(out)
        }

        fun string(streamable: Boolean): JsonPrimitive {
            val from = i++
            while (i < s.length) {
                if (s[i] == '\\') i++ else if (s[i] == '"') {
                    i++
                    return WeftJson.parseToJsonElement(s.substring(from, i)) as JsonPrimitive
                }
                i++
            }
            i = s.length
            if (!streamable) throw Incomplete()
            var body = s.substring(from + 1)
            // Drop an escape that was cut in half.
            val slash = body.indices.lastOrNull { body[it] == '\\' && body.substring(0, it).takeLastWhile { c -> c == '\\' }.length % 2 == 0 }
            if (slash != null && (slash == body.length - 1 || body[slash + 1] == 'u' && body.length < slash + 6)) body = body.substring(0, slash)
            val text = (WeftJson.parseToJsonElement("\"$body\"") as JsonPrimitive).content
            // An unfinished expression would fail to evaluate.
            val open = text.lastIndexOf("{{")
            return JsonPrimitive(if (open >= 0 && "}}" !in text.substring(open)) text.substring(0, open) else text.removeSuffix("{"))
        }
    }
}

/** Renders a document from a token stream, such as an LLM reply or a slow connection. */
public class StreamingDocument(private val id: String = "stream", private val limits: Limits = Limits()) {
    private val buffer = StringBuilder()
    private var last: Document? = null

    /** Adds [chunk] and returns the largest valid document so far, or null when nothing new can be shown. */
    public fun append(chunk: String): Document? {
        buffer.append(chunk)
        if (buffer.length > limits.maxPayloadChars) throw LimitException("Payload is larger than ${limits.maxPayloadChars} characters")
        val json = PartialJson.parse(buffer.toString()) as? JsonObject ?: return null
        // Accept a bare node too; models often skip the envelope.
        val root = json["root"] as? JsonObject ?: json.takeIf { "type" in it } ?: return null
        val node = prune(root) ?: return null
        val envelope = if ("root" in json) json else JsonObject(emptyMap())
        val document = try {
            WeftJson.decodeFromJsonElement(Document.serializer(), JsonObject(envelope + mapOf("id" to (json["id"].takeIf { "root" in json } ?: JsonPrimitive(id)), "root" to node)))
        } catch (_: IllegalArgumentException) { return null }
        limits.check(document)
        if (document == last) return null
        last = document
        return document
    }

    /** Removes children that have no complete `type` yet. */
    private fun prune(node: JsonObject): JsonObject? {
        if ((node["type"] as? JsonPrimitive)?.isString != true) return null
        return JsonObject(node.mapValues { (k, v) ->
            when {
                k == "children" && v is JsonArray -> JsonArray(v.mapNotNull { (it as? JsonObject)?.let(::prune) })
                k == "slots" && v is JsonObject -> JsonObject(v.mapNotNull { (n, c) -> (c as? JsonObject)?.let(::prune)?.let { n to it } }.toMap())
                k == "fallback" && v is JsonObject -> prune(v) ?: JsonNull
                k == "on" && v is JsonObject -> JsonObject(v.filterValues { it is JsonArray && it.all { a -> a is JsonObject && "do" in a } })
                else -> v
            }
        })
    }
}

public fun Flow<String>.toDocuments(id: String = "stream", limits: Limits = Limits()): Flow<Document> = flow {
    val stream = StreamingDocument(id, limits)
    collect { chunk -> stream.append(chunk)?.let { emit(it) } }
}
