package dev.weft.server

import dev.weft.core.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** Something each screen can say for itself, such as the title of a shared header. Inside the component it is read as `{{name}}`. */
@Serializable
public data class SharedField(val name: String, val label: String, val default: JsonElement)

/**
 * A component that many screens use. Every screen has its own copy in `templates`, and shows it with `use`, so released versions never change
 * by themselves and older apps need nothing new. [SharedParts.refresh] brings the copies up to date.
 */
@Serializable
public data class SharedPart(
    val id: String,
    val name: String,
    val node: JsonObject,
    val fields: List<SharedField> = emptyList(),
    /** What the component takes along: `state`, `icons` and the like, by the same names as in a document. */
    val needs: Map<String, JsonObject> = emptyMap(),
    /** Marks of earlier values, to tell what a screen got from this component from what someone changed there. */
    val before: Map<String, List<Long>> = emptyMap(),
    val version: Long = 1,
    val by: String = "",
    val at: Long = 0,
)

/** Works on the JSON of documents, so it keeps what people wrote, and works with a half finished draft too. */
public object SharedParts {
    /** What the names of shared templates start with. */
    public const val PREFIX: String = "shared:"
    /** These belong to the component alone, under names that start with its own. */
    private val OWN = setOf("templates", "animations", "strings")
    /** These can also be the screen's. Parts that use the same state share its value. */
    private val COMMON = setOf("state", "computed", "sources", "machines", "icons")
    private val BRACES = Regex("\\{\\{([\\s\\S]*?)\\}\\}")
    private val CALL = Regex("(\\bt\\(\\s*)(['\"])(.+?)\\2")

    /** The component that [node] shows, or null. */
    public fun idOf(node: JsonObject?): String? = if (node?.word("type") == "use") (node["props"] as? JsonObject)?.word("template")?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX) else null

    /** A node that shows [part]. */
    public fun use(part: SharedPart): JsonObject = buildJsonObject {
        put("type", "use"); putJsonObject("props") { put("template", PREFIX + part.id); if (part.fields.isNotEmpty()) putJsonObject("with") { part.fields.forEach { put(it.name, it.default) } } }
    }

    /** Every component that [document] shows, also inside others. */
    public fun used(document: JsonObject, library: Map<String, SharedPart>): Set<String> {
        val templates = document.part("templates")
        return closure(refs(document["root"]) + templates.filterKeys { !it.startsWith(PREFIX) }.values.flatMap(::refs)) { library[it]?.node ?: templates[PREFIX + it] }
    }

    /** Whether [id] shows [other], directly or inside a third one. */
    public fun contains(id: String, other: String, library: Map<String, SharedPart>): Boolean = other in closure(refs(library[id]?.node)) { library[it]?.node }

    /** [document] with the newest version of each component it shows. What people set for one screen stays. */
    public fun refresh(document: JsonObject, library: Map<String, SharedPart>): JsonObject {
        val used = used(document, library).mapNotNull { library[it] }; var out = document
        fun mine(key: String) = library.keys.any { key == PREFIX + it || key.startsWith("$PREFIX$it.") }
        fun set(kind: String, value: JsonObject) { out = when {
            value.isEmpty() -> JsonObject(out - kind)
            kind in out || "root" !in out -> JsonObject(out + (kind to value))
            // What a screen has goes in front of the tree, where people look for it.
            else -> JsonObject(buildMap { out.forEach { (k, v) -> if (k == "root") put(kind, value); put(k, v) } })
        } }
        fun change(kind: String, next: Map<String, JsonElement>) { if (next != out.part(kind)) set(kind, JsonObject(next)) }
        change("templates", keep(out.part("templates"), ::mine, used.associate { PREFIX + it.id to it.node } + used.flatMap { it.needs["templates"].orEmpty().entries }.associate { it.key to it.value }))
        change("animations", keep(out.part("animations"), ::mine, used.flatMap { it.needs["animations"].orEmpty().entries }.associate { it.key to it.value }))
        val texts = out.part("strings"); val languages = texts.keys + used.flatMap { it.needs["strings"].orEmpty().keys }
        change("strings", languages.associateWith { l -> JsonObject(keep(texts.part(l), ::mine, used.flatMap { it.needs["strings"]?.part(l).orEmpty().entries }.associate { it.key to it.value })) }.filter { (l, t) -> t.isNotEmpty() || l in texts && texts.part(l).isEmpty() })
        for (kind in COMMON) {
            val all = out.part(kind).toMutableMap()
            for (p in used) p.needs[kind]?.forEach { (k, v) -> val old = all[k]; if (old == null || old != v && p.had("$kind:$k", old)) all[k] = v }
            change(kind, all)
        }
        val byId = used.associateBy { it.id }
        fun fill(e: JsonElement): JsonElement = when (e) {
            is JsonArray -> JsonArray(e.map(::fill))
            is JsonObject -> JsonObject(e.mapValues { fill(it.value) }).let { n ->
                val p = idOf(n)?.let(byId::get) ?: return@let n; val props = n.getValue("props").jsonObject; val now = props["with"] as? JsonObject ?: JsonObject(emptyMap())
                val next = JsonObject(p.fields.associate { f -> f.name to (now[f.name]?.takeUnless { p.had("with:${f.name}", it) } ?: f.default) })
                if (next == now) n else JsonObject(n + ("props" to JsonObject(if (next.isEmpty()) props - "with" else props + ("with" to next))))
            }
            else -> e
        }
        out["root"]?.let { r -> fill(r).let { if (it != r) out = JsonObject(out + ("root" to it)) } }
        out.part("templates").let { t -> val next = JsonObject(t.mapValues { (k, v) -> if (k.startsWith(PREFIX)) v else fill(v) }); if (next != t) set("templates", next) }
        return out
    }

    /** One text of a component that screens may change. [at] leads to its node, such as `/0/@topBar`, and is empty for the component itself. */
    public class Pick(public val at: String, public val prop: String, public val label: String)

    /**
     * Makes a component of [clip], a part that the builder copied. Each of [picks] becomes a field, and [keep] names the fields of [old] that stay.
     * An [IllegalArgumentException] says what is wrong, in words for the person who saves it.
     */
    public fun pack(id: String, name: String, clip: JsonObject, picks: List<Pick>, keep: Set<String>, old: SharedPart?, by: String, at: Long): SharedPart {
        require(clip.word("weft") == "part") { "This is not a part of a screen." }
        var node = clip["node"] as? JsonObject ?: throw IllegalArgumentException("This is not a part of a screen."); val own = "$PREFIX$id."
        fun ours(key: String) = if (key.startsWith(own)) key else own + key
        // Components inside this one come from the library, so their copies stay behind.
        val rest = clip.filterKeys { it in OWN || it in COMMON }.mapValues { (k, v) -> JsonObject((v as? JsonObject).orEmpty().filterKeys { k !in OWN || k == "strings" || !it.startsWith(PREFIX) || it.startsWith(own) }) }
        val names = rest.filterKeys { it == "templates" || it == "animations" }.mapValues { it.value.keys }; val texts = rest["strings"].orEmpty().values.flatMap { (it as? JsonObject)?.keys.orEmpty() }.filter { !it.startsWith(PREFIX) || it.startsWith(own) }.toSet()
        val ids = buildSet { fun visit(e: JsonElement) { when (e) { is JsonObject -> { if ("type" in e) e.word("id")?.let(::add); e.values.forEach(::visit) }; is JsonArray -> e.forEach(::visit); else -> Unit } }; visit(node); rest["templates"]?.let(::visit) }
        fun rename(e: JsonElement, type: String? = null, key: String? = null): JsonElement = when (e) {
            is JsonArray -> JsonArray(e.map { rename(it, type) })
            is JsonObject -> { val t = e.word("type") ?: type; JsonObject(e.mapValues { (k, v) -> rename(v, t, k) }) }
            is JsonPrimitive -> if (!e.isString) e else JsonPrimitive(when {
                key == "template" && e.content in names["templates"].orEmpty() -> ours(e.content)
                key == "name" && type == "lottie" && e.content in names["animations"].orEmpty() -> ours(e.content)
                // An id may exist once on a screen, so the component's own say where they belong.
                (key == "id" || key == "form") && e.content in ids && !e.content.startsWith("$id-") -> "$id-${e.content}"
                else -> CALL.replace(e.content) { m -> if (texts.any { t -> t == m.groupValues[3] || t.startsWith(m.groupValues[3] + ".") }) m.groupValues[1] + m.groupValues[2] + ours(m.groupValues[3]) + m.groupValues[2] else m.value }
            })
        }
        node = JsonObject(rename(node).jsonObject.minus("editor")); val fields = mutableListOf<SharedField>()
        for (f in old?.fields.orEmpty()) if (f.name in keep && reads(node, f.name)) fields += f else node = fill(node, mapOf(f.name to f.default))
        val taken = (clip.toString().let { WORD.findAll(it).map { m -> m.value }.toMutableSet() } + fields.map { it.name }).toMutableSet()
        for (p in picks.distinctBy { it.at to it.prop }) node = edit(node, p.at.split('/').filter { it.isNotEmpty() }) { n ->
            val props = n["props"] as? JsonObject; val now = props?.get(p.prop) as? JsonPrimitive ?: throw IllegalArgumentException("A chosen text is no longer there.")
            val field = generateSequence(1) { it + 1 }.map { i -> camel(p.label).ifEmpty { p.prop } + if (i == 1) "" else i }.first { it !in taken && it !in RESERVED }; taken += field
            fields += SharedField(field, p.label.trim().take(60).ifEmpty { p.prop }, now); JsonObject(n + ("props" to JsonObject(props + (p.prop to JsonPrimitive("{{$field}}")))))
        }
        val needs = buildMap { rest.forEach { (kind, all) -> put(kind, when (kind) {
            "templates" -> JsonObject(all.map { (k, v) -> ours(k) to rename(v) }.toMap())
            "animations" -> JsonObject(all.mapKeys { ours(it.key) })
            "strings" -> JsonObject(all.mapValues { (_, t) -> JsonObject((t as? JsonObject).orEmpty().filterKeys { it in texts }.mapKeys { ours(it.key) }) })
            else -> JsonObject(all.filterKeys { k -> fields.none { it.name == k } })
        }) } }.filterValues { it.isNotEmpty() }
        val before = old?.before.orEmpty().toMutableMap(); fun was(key: String, value: JsonElement, now: JsonElement?) { if (value != now) before[key] = (before[key].orEmpty() - mark(value) + mark(value)).takeLast(20) }
        for (kind in COMMON) old?.needs?.get(kind)?.forEach { (k, v) -> was("$kind:$k", v, needs[kind]?.get(k)) }
        old?.fields?.forEach { f -> was("with:${f.name}", f.default, fields.firstOrNull { it.name == f.name }?.default) }
        // A value that came back is the newest again.
        for (kind in COMMON) needs[kind]?.forEach { (k, v) -> before["$kind:$k"]?.let { before["$kind:$k"] = it - mark(v) } }
        return SharedPart(id, name, node, fields, needs, before.filterValues { it.isNotEmpty() }, (old?.version ?: 0) + 1, by, at)
    }

    /** What [node], the inside of a component, looks like with the values of one screen. It no longer needs the component. */
    public fun detach(node: JsonObject, with: JsonObject): JsonObject = fill(node, with)

    private fun reads(e: JsonElement, name: String): Boolean = when (e) {
        is JsonObject -> e.any { (k, v) -> k == "if" && v is JsonPrimitive && word(name).containsMatchIn(v.content) || reads(v, name) }
        is JsonArray -> e.any { reads(it, name) }
        is JsonPrimitive -> e.isString && BRACES.findAll(e.content).any { word(name).containsMatchIn(it.groupValues[1]) }
    }

    /** Puts [values] where they are read. */
    private fun fill(node: JsonObject, values: Map<String, JsonElement>): JsonObject {
        fun literal(v: JsonElement): String {
            val p = v as? JsonPrimitive ?: return "null"; if (!p.isString) return p.content
            BRACES.matchEntire(p.content)?.let { if ("{{" !in it.groupValues[1]) return "(${it.groupValues[1].trim()})" }
            return "'" + p.content.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n") + "'"
        }
        fun inside(code: String): String = values.entries.fold(code) { c, (k, v) -> word(k).replace(c) { literal(v) } }
        fun visit(e: JsonElement, key: String? = null): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.mapValues { (k, v) -> visit(v, k) })
            is JsonArray -> JsonArray(e.map { visit(it) })
            is JsonPrimitive -> when {
                !e.isString || values.isEmpty() -> e
                key == "if" && "{{" !in e.content -> JsonPrimitive(inside(e.content))
                else -> BRACES.matchEntire(e.content)?.let { values[it.groupValues[1].trim()] }
                    ?: JsonPrimitive(BRACES.replace(e.content) { m -> (values[m.groupValues[1].trim()] as? JsonPrimitive)?.content ?: "{{${inside(m.groupValues[1])}}}" })
            }
        }
        return visit(node).jsonObject
    }

    private fun edit(n: JsonObject, steps: List<String>, change: (JsonObject) -> JsonObject): JsonObject {
        val step = steps.firstOrNull() ?: return change(n); val rest = steps.drop(1); fun gone(): Nothing = throw IllegalArgumentException("A chosen text is no longer there.")
        return when {
            step == "fallback" -> JsonObject(n + ("fallback" to edit(n["fallback"] as? JsonObject ?: gone(), rest, change)))
            step.startsWith("@") -> (n["slots"] as? JsonObject ?: gone()).let { s -> JsonObject(n + ("slots" to JsonObject(s + (step.drop(1) to edit(s[step.drop(1)] as? JsonObject ?: gone(), rest, change))))) }
            else -> (n["children"] as? JsonArray ?: gone()).let { c -> val i = step.toIntOrNull(); if (i == null || i !in c.indices) gone(); JsonObject(n + ("children" to JsonArray(c.mapIndexed { at, x -> if (at == i) edit(x as? JsonObject ?: gone(), rest, change) else x }))) }
        }
    }

    private fun refs(e: JsonElement?): Set<String> = buildSet { fun visit(x: JsonElement) { when (x) {
        is JsonObject -> x.forEach { (k, v) -> if (k == "template" && v is JsonPrimitive && v.isString && v.content.startsWith(PREFIX)) v.content.removePrefix(PREFIX).takeIf { '.' !in it }?.let(::add); visit(v) }
        is JsonArray -> x.forEach(::visit)
        else -> Unit
    } }; e?.let(::visit) }
    private fun closure(from: Collection<String>, node: (String) -> JsonElement?): Set<String> { val seen = linkedSetOf<String>(); val open = ArrayDeque(from); while (open.isNotEmpty()) { val id = open.removeFirst(); if (seen.add(id)) open += refs(node(id)) }; return seen }
    /** [now] without what belongs to components, and with [theirs]. What stays keeps its place. */
    private fun keep(now: JsonObject, mine: (String) -> Boolean, theirs: Map<String, JsonElement>): Map<String, JsonElement> = now.filterKeys { !mine(it) || it in theirs } + theirs
    private fun SharedPart.had(key: String, value: JsonElement) = mark(value) in before[key].orEmpty()
    /** Two values with the same mark are the same, for all that matters here. */
    private fun mark(e: JsonElement): Long = e.toString().fold(-3750763034362895579L) { h, c -> (h xor c.code.toLong()) * 1099511628211L }
    private fun JsonObject.part(name: String): JsonObject = this[name] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.word(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun word(name: String) = Regex("(?<![\\w.'\"])" + Regex.escape(name) + "(?![\\w'\"])")
    private fun camel(label: String) = label.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }.take(3).mapIndexed { i, w -> if (i == 0) w.lowercase() else w.lowercase().replaceFirstChar(Char::uppercase) }.joinToString("").trimStart { it.isDigit() }.take(30)
    private val WORD = Regex("\\w+")
    private val RESERVED = setOf("it", "index", "value", "event", "result", "error", "tick", "item", "true", "false", "null", "and", "or", "not", "in", "t", "device", "theme", "locale", "env", "user", "app", "form", "route", "params")
}
