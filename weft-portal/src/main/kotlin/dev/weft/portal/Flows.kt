package dev.weft.portal

import kotlinx.serialization.json.*

/** Which screens lead where, read from the documents' JSON. */
internal object Flows {
    /** [by] is what people tap, in words. [at] is its place on the screen, for the builder. */
    class Link(val from: String, val to: String, val by: String, val at: String, val external: Boolean = false)

    fun links(id: String, document: JsonObject): List<Link> {
        val out = mutableListOf<Link>(); val words = words(document)
        /** Every `navigate` in an action chain, also inside conditions and after a request. */
        fun chain(e: JsonElement?, by: String, at: String) { when (e) {
            is JsonArray -> e.forEach { chain(it, by, at) }
            is JsonObject -> {
                val route = (e["args"] as? JsonObject)?.text("route").orEmpty()
                // A route that is worked out on the phone can lead anywhere.
                if (e.text("do") == "navigate" && route.isNotEmpty() && "{{" !in route) out += Link(id, route.trim('/'),
                    e.text("if").takeIf { it.isNotEmpty() }?.let { "$by · $it" } ?: by, at)
                if (e.text("do") == "openUrl") {
                    val url = (e["args"] as? JsonObject)?.text("url").orEmpty()
                    if (url.startsWith("https://") && "{{" !in url) out += Link(id, url, by, at, external = true)
                }
                e.forEach { (key, child) ->
                    val label = if (e.text("do") !in setOf("request","validate")) "" else when (key) {
                        "then" -> if (e.text("do") == "validate") "Valid" else "Success"
                        "catch" -> if (e.text("do") == "validate") "Invalid" else "Failure"
                        else -> ""
                    }
                    chain(child, if (label.isEmpty()) by else "$by · $label", at)
                }
            }
            else -> {}
        } }
        fun visit(node: JsonObject, at: String) {
            val name = name(node, words)
            (node["on"] as? JsonObject)?.values?.forEach { chain(it, name, at) }
            (node["children"] as? JsonArray)?.forEachIndexed { i, c -> if (c is JsonObject) visit(c, "$at/$i") }
            (node["slots"] as? JsonObject)?.forEach { (slot, c) -> if (c is JsonObject) visit(c, "$at/@$slot") }
            (node["fallback"] as? JsonObject)?.let { visit(it, "$at/fallback") }
            // Bars list their destinations as values.
            ((node["props"] as? JsonObject)?.get("items") as? JsonArray)?.forEach { item -> (item as? JsonObject)?.get("on")?.let { chain(it, spoken(item.text("label").ifEmpty { name }, words), at) } }
        }
        (document["root"] as? JsonObject)?.let { visit(it, "root") }
        (document["templates"] as? JsonObject)?.values?.forEach { if (it is JsonObject) visit(it, "") }
        listOf("onLoad", "watch", "timers", "machines").forEach { chain(document[it], if (it == "onLoad") "When it opens" else "By itself", "") }
        return out.distinctBy { Triple(it.to, it.by, it.at) }
    }

    private fun name(node: JsonObject, words: Map<String, String>): String {
        fun own(n: JsonObject) = (n["props"] as? JsonObject)?.let { p -> listOf("text", "title", "label", "alt").firstNotNullOfOrNull { p.text(it).ifEmpty { null } } }
        // A card is named after the first text in it.
        fun first(n: JsonObject): String? = own(n) ?: (n["children"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.let(::first) }
        return spoken(first(node) ?: node.text("type"), words)
    }
    private fun spoken(text: String, words: Map<String, String>) = CALL.replace(text) { words[it.groupValues[1]] ?: it.value }.let { if (it.length <= 40) it else it.take(39) + "…" }
    private fun words(document: JsonObject): Map<String, String> = (document["strings"] as? JsonObject)?.let { it["en"] ?: it.values.firstOrNull() }.let { it as? JsonObject }.orEmpty().mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }
    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private val CALL = Regex("\\{\\{\\s*t\\('([^']+)'[^}]*\\)\\s*}}")
}
