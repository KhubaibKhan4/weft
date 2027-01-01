package playground

import dev.weft.core.*
import dev.weft.server.SharedParts
import kotlinx.serialization.json.*

/*
 * The list of everything on the screen, and copying parts between screens.
 * A name and a lock are for the people who build the screen. They are kept in the node's `editor`, which apps skip.
 */

private const val EDITOR = "editor"
private fun JsonObject.note(key: String): JsonPrimitive? = (this[EDITOR] as? JsonObject)?.get(key) as? JsonPrimitive
private fun JsonObject.noted(key: String, value: JsonElement?) = with(EDITOR, JsonObject((this[EDITOR] as? JsonObject).orEmpty()).with(key, value).takeIf { it.isNotEmpty() })

/** A hidden part has a condition that is never true. What it had before is kept behind it. */
private val HIDDEN = Regex("^false(?: && \\((.*)\\))?$", RegexOption.DOT_MATCHES_ALL)
private fun JsonObject.condition(): String? = (this["if"] as? JsonPrimitive)?.contentOrNull
fun isHidden(node: JsonObject): Boolean = node.condition()?.let(HIDDEN::matches) == true
fun isLocked(node: JsonObject): Boolean = node.note("locked")?.booleanOrNull == true

fun hide(document: JsonObject, place: String): Edited? {
    val node = document.node(place) ?: return null
    if (parentOf(place) == null) return null
    val old = node.condition(); val known = old?.let(HIDDEN::find)
    // A condition can be written with or without braces.
    val next = when { known != null -> known.groupValues[1].ifEmpty { null }; old == null -> "false"; else -> "false && (${old.trim().removeSurrounding("{{", "}}").trim()})" }
    return change(document, place, "node", "if", next?.let(::JsonPrimitive))
}

fun lock(document: JsonObject, place: String): Edited? = document.node(place)?.let { n -> Edited(document.edit(place) { it.noted("locked", if (isLocked(n)) null else JsonPrimitive(true)) }, place) }

fun rename(document: JsonObject, place: String, name: String): Edited? =
    document.node(place)?.let { Edited(document.edit(place) { n -> n.noted("name", name.trim().take(60).ifEmpty { null }?.let(::JsonPrimitive)) }, place) }

/** Whether the part at [place], or a layout around it, is locked. */
fun isHeld(document: JsonObject, place: String): Boolean = generateSequence(place, ::parentOf).any { p -> document.node(p)?.let(::isLocked) == true }

private val WORDS = listOf("text", "title", "label", "name", "alt", "message", "placeholder", "value")

/** Every part in the order of the document, each with how deep it is. */
fun outline(document: JsonObject, open: String? = null): JsonArray = buildJsonArray {
    fun visit(n: JsonObject, at: String, depth: Int) {
        val inner = ((n["slots"] as? JsonObject).orEmpty().map { (k, v) -> "$at/@$k" to v } + (n["children"] as? JsonArray).orEmpty().mapIndexed { i, v -> "$at/$i" to v } + listOfNotNull(n["fallback"]?.let { "$at/fallback" to it })).mapNotNull { (p, v) -> (v as? JsonObject)?.let { p to it } }
        val props = (n["props"] as? JsonObject).orEmpty(); val step = at.substringAfterLast('/')
        addJsonObject {
            put("place", at); put("type", type(n)); put("depth", depth); put("inner", inner.size); put("holds", holdsChildren(type(n)))
            val shared = SharedParts.idOf(n); put("shared", shared != null); put("name", n.note("name")?.contentOrNull ?: shared?.let { library[it]?.name ?: it }.orEmpty())
            put("text", WORDS.firstNotNullOfOrNull { w -> (props[w] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null } }.orEmpty().take(60))
            put("role", if (step == "fallback") "fallback" else if (step.startsWith("@")) step.drop(1) else if (step.startsWith("template:" + SharedParts.PREFIX)) "on all screens" else if (step.startsWith("template:")) "template " + step.removePrefix("template:") else "")
            put("hidden", isHidden(n)); put("locked", isLocked(n)); put("root", parentOf(at) == null); put("child", step.toIntOrNull() != null)
        }
        inner.forEach { (p, c) -> visit(c, p, depth + 1) }
    }
    (document["root"] as? JsonObject)?.let { visit(it, "root", 0) }
    (document["templates"] as? JsonObject)?.forEach { (name, n) -> if (n is JsonObject && !closed(name, open)) visit(n, "template:$name", 0) }
}

// ---- Copying between screens ----

/** What a copied part may need from its screen, besides itself. */
private val SHARED = listOf("state", "computed", "sources", "machines", "templates", "icons", "animations")
/** These are looked up by their exact name, so the copy can use another one when the name is taken. */
private val RENAMED = setOf("templates", "icons", "animations")

/** Whether [e] uses [name]. Text that people read only counts inside braces. */
private fun uses(e: JsonElement, name: Regex, reads: Boolean = false): Boolean = when (e) {
    is JsonObject -> e.any { (k, v) -> uses(v, name, k == "props" || reads) }
    is JsonArray -> e.any { uses(it, name, reads) }
    is JsonPrimitive -> e.isString && (if (reads && "{{" in e.content) BRACES.findAll(e.content).any { name.containsMatchIn(it.value) } else (!reads || ' ' !in e.content) && name.containsMatchIn(e.content))
}
private val BRACES = Regex("\\{\\{.*?\\}\\}", RegexOption.DOT_MATCHES_ALL)
private fun word(name: String) = Regex("(?<![\\w-])" + Regex.escape(name) + "(?![\\w-])")

/** The part at [place] with the state, icons and animations it uses, as text. A whole screen gives what is inside its frame. */
fun copyOf(document: JsonObject, place: String): String? {
    var node = document.node(place) ?: return null
    if (type(node) == "scaffold") node = (node["children"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
    val taken = SHARED.associateWith { mutableMapOf<String, JsonElement>() }
    // What is taken along can use more, such as a computed value its state.
    val open = ArrayDeque<JsonElement>(listOf(node))
    while (open.isNotEmpty()) { val next = open.removeFirst(); for (kind in SHARED) (document[kind] as? JsonObject)?.forEach { (k, v) ->
        if (k !in taken.getValue(kind) && uses(next, word(k))) { taken.getValue(kind)[k] = v; if (kind != "animations" && kind != "icons") open += v }
    } }
    val all = JsonArray(listOf(node) + taken.getValue("templates").values)
    val strings = (document["strings"] as? JsonObject).orEmpty().mapValues { (_, t) -> JsonObject((t as? JsonObject).orEmpty().filterKeys { uses(all, word(it)) }) }.filterValues { it.isNotEmpty() }
    return buildJsonObject {
        put("weft", "part"); put("node", node)
        taken.forEach { (k, v) -> if (v.isNotEmpty()) put(k, JsonObject(v)) }
        if (strings.isNotEmpty()) put("strings", JsonObject(strings))
    }.toString()
}

/** Puts a part from [copyOf] after the selected one. Null when [text] is something else. */
fun paste(document: JsonObject, selected: String?, text: String): Edited? {
    val clip = try { Json.parseToJsonElement(text) as? JsonObject } catch (_: IllegalArgumentException) { null } ?: return null
    if ((clip["weft"] as? JsonPrimitive)?.contentOrNull != "part") return null
    var node = clip["node"] as? JsonObject ?: return null
    if (try { WeftJson.decodeFromJsonElement(Node.serializer(), node); false } catch (_: IllegalArgumentException) { true }) return null
    var ready = document; val other = mutableMapOf<String, String>()
    for (kind in SHARED) {
        val mine = (ready[kind] as? JsonObject).orEmpty(); val theirs = (clip[kind] as? JsonObject).orEmpty(); if (theirs.isEmpty()) continue
        val all = mine.toMutableMap()
        for ((k, v) in theirs) when {
            k !in all -> all[k] = v
            // The same name for something else. State stays this screen's own, so parts that share a name share a value.
            all[k] != v && kind in RENAMED && !k.startsWith(SharedParts.PREFIX) -> { val free = mine.entries.firstOrNull { it.value == v }?.key ?: unique(k, all.keys + theirs.keys); other[k] = free; all[free] = v }
        }
        ready = if (kind in ready || "root" !in ready) ready.with(kind, JsonObject(all)) else JsonObject(buildMap { ready.forEach { (k, v) -> if (k == "root") put(kind, JsonObject(all)); put(k, v) } })
    }
    (clip["strings"] as? JsonObject)?.let { theirs -> val mine = (ready["strings"] as? JsonObject).orEmpty(); ready = ready.with("strings", JsonObject(mine + theirs.mapValues { (l, t) -> JsonObject((t as? JsonObject).orEmpty() + (mine[l] as? JsonObject).orEmpty()) })) }
    fun renamed(e: JsonElement): JsonElement = when (e) { is JsonObject -> JsonObject(e.mapValues { renamed(it.value) }); is JsonArray -> JsonArray(e.map(::renamed)); is JsonPrimitive -> if (e.isString) other[e.content]?.let(::JsonPrimitive) ?: e else e }
    if (other.isNotEmpty()) node = renamed(node).jsonObject
    // A copy can be moved, whatever its original was.
    node = ready.ownIds(node).noted("locked", null)
    val kind = type(node)
    if (kind in BARS) return ready.framed().edit("root") { n -> n.with("slots", JsonObject((n["slots"] as? JsonObject).orEmpty() + (kind to node.with(NEW, YES)))) }.finish()
    val (parent, index) = afterSelection(ready, selected)
    return ready.put(parent, index, node).finish()
}
