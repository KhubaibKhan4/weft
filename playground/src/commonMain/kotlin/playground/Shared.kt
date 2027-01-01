package playground

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

/*
 * Components that many screens of a project use. The dashboard keeps them; this page shows one as a single part,
 * and opens it up only when someone edits it for all screens. See [SharedParts] for how a screen holds its copy.
 */

/** The project's components, by id. Empty outside the dashboard. */
internal var library: Map<String, SharedPart> = emptyMap()
    private set

internal fun learnShared(text: String) { library = WeftJson.decodeFromString(ListSerializer(SharedPart.serializer()), text).associateBy { it.id } }

internal fun sharedRoot(id: String) = "template:${SharedParts.PREFIX}$id"
/** Whether the template [name] is the inside of a shared component that is not open now. */
internal fun closed(name: String, open: String?): Boolean = name.startsWith(SharedParts.PREFIX) && (open == null || name != SharedParts.PREFIX + open && !name.startsWith("${SharedParts.PREFIX}$open."))

/**
 * Lets a closed component be selected as one part: each place that shows it gets a template of its own, whose outermost node has the place
 * of the `use`. What is inside has no place, so the pointer finds the whole.
 */
internal fun Document.whole(open: String?): Document {
    if (templates.keys.none { closed(it, open) }) return this
    val made = mutableMapOf<String, Node>()
    fun own(name: String, at: String, seen: Set<String>): String {
        val inside = templates.getValue(name); val key = "$name @$at"
        val deeper = (inside.props["template"] as? JsonPrimitive)?.content?.takeIf { inside.type == "use" && it in templates && closed(it, open) && it !in seen }
        made[key] = if (deeper != null) inside.copy(props = JsonObject(inside.props + ("template" to JsonPrimitive(own(deeper, at, seen + deeper))))) else placed(inside, at)
        return key
    }
    fun visit(n: Node): Node {
        val name = (n.props["template"] as? JsonPrimitive)?.content; val at = placeOf(n)
        val props = if (n.type == "use" && at != null && name != null && name in templates && closed(name, open)) JsonObject(n.props + ("template" to JsonPrimitive(own(name, at, setOf(name))))) else n.props
        return n.copy(props = props, children = n.children.map(::visit), slots = n.slots.mapValues { visit(it.value) }, fallback = n.fallback?.let(::visit))
    }
    return copy(root = visit(root), templates = templates.mapValues { (k, n) -> if (closed(k, open)) n else visit(n) } + made)
}

private fun JsonObject.up(): JsonObject = SharedParts.refresh(this, library)
private fun Edited.up() = Edited(json.up(), selected)

/** Brings every component on the screen up to date. Null if they are already. */
fun refreshShared(document: JsonObject, selected: String?): Edited? = document.up().let { next -> if (next == document) null else Edited(next, selected?.takeIf { next.node(it) != null }) }

fun insertShared(document: JsonObject, parent: String, index: Int, id: String): Edited? {
    val part = library[id] ?: return null; val node = SharedParts.use(part); val kind = type(part.node)
    if (kind in BARS) return document.framed().edit("root") { n -> n.with("slots", JsonObject((n["slots"] as? JsonObject).orEmpty() + (kind to node.with(NEW, YES)))) }.finish().up()
    return document.put(parent, index, node).finish().up()
}

/** Puts the component [id] where the part it was made of is. */
fun replaceShared(document: JsonObject, place: String, id: String): Edited? {
    val part = library[id] ?: return null; if (parentOf(place) == null || document.node(place) == null) return null
    return Edited(document.edit(place) { SharedParts.use(part) }.up(), place)
}

/** Turns one use of a component into ordinary parts of this screen. The copy on the screen is enough, so this works for deleted components too. */
fun detachShared(document: JsonObject, place: String): Edited? {
    val use = document.node(place) ?: return null; val id = SharedParts.idOf(use) ?: return null
    val inside = (document["templates"] as? JsonObject)?.get(SharedParts.PREFIX + id) as? JsonObject ?: return null
    val own = "${SharedParts.PREFIX}$id."; var ready = document
    val texts = (document["strings"] as? JsonObject).orEmpty(); val kinds = listOf("templates", "animations")
    fun JsonObject.taken() = (kinds.flatMap { (this[it] as? JsonObject)?.keys.orEmpty() } + (this["strings"] as? JsonObject).orEmpty().values.flatMap { (it as? JsonObject)?.keys.orEmpty() }).toSet()
    val all = document.taken(); val mine = all.filter { it.startsWith(own) }.map { it.removePrefix(own) }
    val start = (sequenceOf("") + generateSequence(1) { it + 1 }.map { if (it == 1) "$id." else "$id$it." }).first { s -> mine.none { s + it in all } }
    fun <T : JsonElement> moved(e: T): JsonElement = Json.parseToJsonElement(e.toString().replace(own, start))
    fun more(now: JsonObject): JsonObject = JsonObject(now + now.filterKeys { it.startsWith(own) }.map { (k, v) -> k.replace(own, start) to moved(v) })
    for (kind in kinds) (ready[kind] as? JsonObject)?.let { ready = ready.with(kind, more(it)) }
    if (texts.isNotEmpty()) ready = ready.with("strings", JsonObject(texts.mapValues { (_, t) -> (t as? JsonObject)?.let(::more) ?: t }))
    val node = ready.ownIds(SharedParts.detach(moved(inside).jsonObject, (use["props"] as? JsonObject)?.get("with") as? JsonObject ?: JsonObject(emptyMap()))).let { n -> use["if"]?.let { c -> if ("if" in n) n else n.with("if", c) } ?: n }
    val out = ready.edit(place) { node }
    // The last use is gone, so the copy is not needed. A component that the library lost has nobody else to remove it.
    val left = if (id in library || Regex.escape("\"${SharedParts.PREFIX}$id\"").toRegex().containsMatchIn(JsonObject(out - "templates").toString()) ) out else out.with("templates", JsonObject((out["templates"] as? JsonObject).orEmpty().filterKeys { it != SharedParts.PREFIX + id && !it.startsWith(own) }).takeIf { it.isNotEmpty() })
    return Edited(left, place).up()
}

fun setShared(document: JsonObject, place: String, field: String, value: JsonElement?): Edited? {
    val node = document.node(place) ?: return null; val id = SharedParts.idOf(node) ?: return null
    val props = node["props"]?.jsonObject ?: return null; val with = props["with"] as? JsonObject ?: JsonObject(emptyMap())
    val next = value ?: library[id]?.fields?.find { it.name == field }?.default ?: JsonPrimitive("")
    return change(document, place, "props", "with", JsonObject(with + (field to next)))
}

/** What the form shows for a component that is used at a place. */
internal fun describeShared(document: JsonObject, node: JsonObject): JsonObject? {
    val id = SharedParts.idOf(node) ?: return null; val part = library[id]; val with = (node["props"] as? JsonObject)?.get("with") as? JsonObject ?: JsonObject(emptyMap())
    return buildJsonObject {
        put("id", id); put("name", part?.name ?: id); put("known", part != null); put("version", part?.version ?: 0)
        put("stale", part != null && document.up() != document)
        putJsonArray("fields") {
            (part?.fields ?: with.keys.map { SharedField(it, it, JsonPrimitive("")) }).forEach { f -> addJsonObject { put("name", f.name); put("label", f.label); put("value", with[f.name] ?: f.default); put("default", f.default) } }
        }
    }
}

/** The part at [place] for the library, with its texts, so someone can say which of them differ between screens. Null for the whole screen. */
fun shareOf(document: JsonObject, place: String, open: String?): JsonObject? {
    if (open == null && parentOf(place) == null) return null
    val clip = copyOf(document, place)?.let { Json.parseToJsonElement(it).jsonObject } ?: return null
    val fields = open?.let { library[it]?.fields }.orEmpty().map { "{{${it.name}}}" }; val count = mutableMapOf<String, Int>(); val texts = mutableListOf<JsonObject>()
    fun visit(n: JsonObject, at: String) {
        val props = (n["props"] as? JsonObject).orEmpty(); val type = type(n)
        if (type != "use") catalog.components[type]?.props?.filter { it.type.removeSuffix("!") == "text" || it.name == "url" }?.forEach { p ->
            val v = (props[p.name] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content ?: return@forEach; if (v.trim() in fields) return@forEach
            val word = when { p.name == "url" -> "Picture"; type == "text" -> if (HEADS.any { (props["style"] as? JsonPrimitive)?.contentOrNull.orEmpty().startsWith(it) }) "Title" else "Text"; type == "button" -> "Button"; p.name == "text" -> type.replaceFirstChar(Char::uppercase); else -> p.name.replaceFirstChar(Char::uppercase) }
            val i = (count[word] ?: 0) + 1; count[word] = i
            texts += buildJsonObject { put("at", at); put("prop", p.name); put("label", if (i == 1) word else "$word $i"); put("value", v) }
        }
        (n["slots"] as? JsonObject)?.forEach { (k, v) -> if (v is JsonObject) visit(v, "$at/@$k") }
        (n["children"] as? JsonArray)?.forEachIndexed { i, v -> if (v is JsonObject) visit(v, "$at/$i") }
        (n["fallback"] as? JsonObject)?.let { visit(it, "$at/fallback") }
    }
    visit(clip.getValue("node").jsonObject, "")
    val name = (clip.getValue("node").jsonObject["editor"] as? JsonObject)?.get("name") ?: JsonPrimitive("")
    return buildJsonObject { put("clip", clip); put("texts", JsonArray(texts)); put("name", name) }
}
private val HEADS = listOf("headline", "title", "display")
