package playground

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import dev.weft.core.*
import kotlinx.serialization.json.*

/*
 * The builder's edits. They work on the JSON text's own tree, so everything a visitor wrote that the builder does not know stays.
 * A place in the tree is written as the linter writes it: `root/0/@topBar`, `template:line/2`.
 */

/** The text after an edit, and the place to select in it. */
data class Edited(val json: JsonObject, val selected: String?) { val text: String get() = pretty.encodeToString(JsonElement.serializer(), json) }

private const val AT = "@at"
private const val OLD = "@old"
internal const val NEW = "@new"
internal val YES = JsonPrimitive(true)

/** Copies [document] with each node's place written into its modifiers, where the renderer ignores it. */
fun mark(document: Document, open: String? = null): Document {
    fun visit(n: Node, at: String): Node = n.copy(
        modifier = JsonObject(n.modifier + (AT to JsonPrimitive(at))),
        children = n.children.mapIndexed { i, c -> visit(c, "$at/$i") },
        slots = n.slots.mapValues { (name, c) -> visit(c, "$at/@$name") },
        fallback = n.fallback?.let { visit(it, "$at/fallback") },
    )
    return document.copy(root = visit(document.root, "root"), templates = document.templates.mapValues { (name, n) -> if (closed(name, open)) n else visit(n, "template:$name") }).whole(open)
}

internal fun placed(node: Node, at: String): Node = node.copy(modifier = JsonObject(node.modifier + (AT to JsonPrimitive(at))))
fun placeOf(node: Node): String? = (node.modifier[AT] as? JsonPrimitive)?.content

fun parentOf(place: String): String? = place.substringBeforeLast('/', "").ifEmpty { null }
fun isUnder(place: String, parent: String): Boolean = place == parent || place.startsWith("$parent/")

// ---- Reading and changing the tree ----

private fun start(place: String): Pair<String, String?> = place.substringBefore('/').let { if (it.startsWith("template:")) "templates" to it.removePrefix("template:") else "root" to null }

/** The node at [place], or null when there is none. */
fun JsonObject.node(place: String): JsonObject? {
    val (key, name) = start(place)
    val first = if (name == null) this[key] else (this[key] as? JsonObject)?.get(name)
    return place.split('/').drop(1).fold(first as? JsonObject) { n, step ->
        when {
            n == null -> null
            step == "fallback" -> n["fallback"] as? JsonObject
            step.startsWith("@") -> (n["slots"] as? JsonObject)?.get(step.drop(1)) as? JsonObject
            else -> step.toIntOrNull()?.let { (n["children"] as? JsonArray)?.getOrNull(it) } as? JsonObject
        }
    }
}

internal fun JsonObject.with(key: String, value: JsonElement?): JsonObject = JsonObject(if (value == null) this - key else this + (key to value))

/** Replaces the node at [place], or removes it when [change] returns null. */
internal fun JsonObject.edit(place: String, change: (JsonObject) -> JsonObject?): JsonObject {
    fun walk(n: JsonObject, steps: List<String>): JsonObject? {
        val step = steps.firstOrNull() ?: return change(n)
        val rest = steps.drop(1)
        fun into(e: JsonElement?) = (e as? JsonObject)?.let { walk(it, rest) }
        return when {
            step == "fallback" -> n.with("fallback", into(n["fallback"]))
            step.startsWith("@") -> (n["slots"] as? JsonObject).orEmpty().let { slots -> n.with("slots", JsonObject(slots).with(step.drop(1), into(slots[step.drop(1)])).takeIf { it.isNotEmpty() }) }
            else -> {
                val i = step.toInt(); val children = (n["children"] as? JsonArray).orEmpty()
                n.with("children", JsonArray(children.flatMapIndexed { at, c -> if (at == i) listOfNotNull(into(c)) else listOf(c) }).takeIf { it.isNotEmpty() })
            }
        }
    }
    val (key, name) = start(place); val steps = place.split('/').drop(1)
    if (name == null) return with(key, (this[key] as? JsonObject)?.let { walk(it, steps) } ?: this[key])
    val templates = (this[key] as? JsonObject) ?: return this
    return with(key, templates.with(name, (templates[name] as? JsonObject)?.let { walk(it, steps) } ?: templates[name]))
}

internal fun type(node: JsonObject?): String = (node?.get("type") as? JsonPrimitive)?.contentOrNull.orEmpty()
fun holdsChildren(type: String): Boolean = type == "fragment" || catalog.components[type]?.container == true
/** Frames that show one child. A second one would cover it. */
private val FRAMES = setOf("scaffold", "pullToRefresh")

/** Where something aimed at [place] really goes: a frame passes it on to the layout inside. */
private fun JsonObject.inside(place: String): String {
    var at = place
    while (type(node(at)) in FRAMES) { val only = (node(at)?.get("children") as? JsonArray)?.singleOrNull() as? JsonObject ?: break; if (!holdsChildren(type(only))) break; at = "$at/0" }
    return at
}

/** Removes the moved original, finds the new node, and takes the marks out again. */
internal fun JsonObject.finish(): Edited {
    var found: String? = null
    fun visit(n: JsonObject, at: String): JsonObject {
        if (n[NEW] != null) found = at
        var out = JsonObject(n - NEW)
        (n["children"] as? JsonArray)?.let { all ->
            val kept = all.filter { (it as? JsonObject)?.get(OLD) == null }
            out = out.with("children", JsonArray(kept.mapIndexed { i, c -> if (c is JsonObject) visit(c, "$at/$i") else c }).takeIf { it.isNotEmpty() || all.isEmpty() })
        }
        (n["slots"] as? JsonObject)?.let { all ->
            val kept = all.filterValues { (it as? JsonObject)?.get(OLD) == null }
            out = out.with("slots", JsonObject(kept.mapValues { (name, c) -> if (c is JsonObject) visit(c, "$at/@$name") else c }).takeIf { it.isNotEmpty() || all.isEmpty() })
        }
        (n["fallback"] as? JsonObject)?.let { out = out.with("fallback", if (it[OLD] != null) null else visit(it, "$at/fallback")) }
        return out
    }
    var out = with("root", (this["root"] as? JsonObject)?.let { visit(it, "root") })
    (this["templates"] as? JsonObject)?.let { t -> out = out.with("templates", JsonObject(t.mapValues { (name, n) -> if (n is JsonObject) visit(n, "template:$name") else n })) }
    return Edited(out, found)
}

internal fun JsonObject.put(parent: String, index: Int, node: JsonObject): JsonObject {
    val fresh = node.with(NEW, YES)
    return edit(parent) { p ->
        // Only the root can be asked to hold a child without being able to.
        if (!holdsChildren(type(p))) return@edit JsonObject(mapOf("type" to JsonPrimitive("column"), "props" to JsonObject(mapOf("spacing" to JsonPrimitive(12))), "children" to JsonArray(if (index == 0) listOf(fresh, p) else listOf(p, fresh))))
        val children = (p["children"] as? JsonArray).orEmpty(); val at = index.coerceIn(0, children.size)
        p.with("children", JsonArray(children.take(at) + fresh + children.drop(at)))
    }
}

/** Parts with one place on a screen, wherever they are dropped. */
internal val BARS = setOf("topBar", "bottomBar", "fab")
/** The document with a frame around its root, which holds the [BARS]. */
internal fun JsonObject.framed(): JsonObject = (this["root"] as? JsonObject).let { root ->
    if (type(root) == "scaffold") this else with("root", JsonObject(mapOf("type" to JsonPrimitive("scaffold"), "children" to JsonArray(listOfNotNull(root)))))
}

/** Adds a [starter] with its own state, under names the screen does not use yet. */
fun insert(document: JsonObject, parent: String, index: Int, starter: Starter): Edited {
    val (node, ready) = document.prepare(starter)
    val type = type(node)
    if (type in BARS) return ready.framed().edit("root") { n -> n.with("slots", JsonObject((n["slots"] as? JsonObject).orEmpty() + (type to node.with(NEW, YES)))) }.finish()
    return ready.put(parent, index, node).finish()
}

fun insertSlot(document: JsonObject, place: String, slot: String): Edited? {
    val starter = slotStarter(slot)
    val (node, ready) = document.prepare(starter)
    return ready.edit(place) { n -> n.with("slots", JsonObject((n["slots"] as? JsonObject).orEmpty() + (slot to node.with(NEW, YES)))) }.finish()
}

private fun JsonObject.prepare(starter: Starter): Pair<JsonObject, JsonObject> {
    val taken = names()
    val names = starter.state.keys.associateWith { unique(it, taken) }
    val (animation, ready) = starter.animation?.let { withAnimation("animation", it) } ?: (null to this)
    val node = WeftJson.encodeToJsonElement(Node.serializer(), starter.node { names[it] ?: animation?.takeIf { _ -> it == "animation" } ?: unique(it, ids()) }).jsonObject
    if (names.isEmpty()) return node to ready
    val state = JsonObject((this["state"] as? JsonObject).orEmpty() + starter.state.map { (k, v) -> names.getValue(k) to v.toJson() })
    // State goes in front of the tree, where people look for it.
    return node to if ("state" in this) with("state", state) else JsonObject(buildMap { this@prepare.forEach { (k, v) -> if (k == "root") put("state", state); put(k, v) } })
}

/** Adds an animation, and tells the name it got. The same animation is kept once. */
private fun JsonObject.withAnimation(name: String, lottie: String): Pair<String, JsonObject> {
    val all = (this["animations"] as? JsonObject).orEmpty()
    all.entries.firstOrNull { (it.value as? JsonPrimitive)?.contentOrNull == lottie }?.let { return it.key to this }
    val free = unique(name, all.keys)
    return free to with("animations", JsonObject(all + (free to JsonPrimitive(lottie))))
}

/** Plays an imported animation in the selected `lottie`, or in a new one [at] a place. What nothing plays any more is dropped. */
fun animate(document: JsonObject, selected: String?, at: Pair<String, Int>?, name: String, lottie: String): Edited? {
    if (at != null || selected == null || document.node(selected)?.let(::type) != "lottie") {
        val (parent, index) = at ?: afterSelection(document, selected)
        return insert(document, parent, index, Starter("", "", emptyMap()) { lottie(NEW_ANIMATION, alt = name.replace('-', ' ')) { modifier("size" to 200) } }).let { e ->
            val (free, ready) = e.json.withAnimation(name, lottie)
            Edited(ready.edit(e.selected!!) { n -> n.with("props", JsonObject(n["props"]!!.jsonObject + ("name" to JsonPrimitive(free)))) }, e.selected)
        }
    }
    val old = ((document.node(selected)!!["props"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
    val (free, ready) = document.withAnimation(name, lottie)
    // Its description belongs to the animation, unless someone wrote their own.
    val before = (document["animations"] as? JsonObject)?.get(old) as? JsonPrimitive
    fun describes(alt: String) = alt == old?.trimEnd { it.isDigit() }?.replace('-', ' ') || alt == "Done" && before?.contentOrNull == sample.TICK_ANIMATION
    var out = ready.edit(selected) { n ->
        val props = (n["props"] as? JsonObject).orEmpty(); val alt = (props["alt"] as? JsonPrimitive)?.contentOrNull
        n.with("props", JsonObject(props - "url" + ("name" to JsonPrimitive(free)) + if (alt != null && describes(alt)) mapOf("alt" to JsonPrimitive(name.replace('-', ' '))) else emptyMap()))
    }
    // A name can also come from an expression, so only a plain mention elsewhere counts, and any expression keeps everything.
    fun played(e: JsonElement): Boolean = when (e) {
        is JsonObject -> (if ("type" in e && type(e) == "lottie") ((e["props"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull.let { it == old || it != null && "{{" in it } else false) || e.values.any(::played)
        is JsonArray -> e.any(::played)
        else -> false
    }
    if (old != null && old != free && !played(out)) out = out.with("animations", JsonObject((out["animations"] as? JsonObject).orEmpty() - old))
    return Edited(out, selected)
}
private const val NEW_ANIMATION = "new"

/** Shows the picture at [url] in the selected `image` or `avatar`, or in a new image [at] a place. */
fun picture(document: JsonObject, selected: String?, at: Pair<String, Int>?, name: String, url: String): Edited {
    if (at == null && selected != null && document.node(selected)?.let(::type) in PICTURES)
        return Edited(document.edit(selected) { n ->
            val old = (n["props"] as? JsonObject).orEmpty(); val alt = JsonPrimitive(name.replace('-', ' '))
            // The description of the sample picture does not fit another one. One that somebody wrote stays.
            n.with("props", JsonObject(old + ("url" to JsonPrimitive(url)) + if (old["url"] == JsonPrimitive(SAMPLE_PICTURE)) mapOf("alt" to alt) else emptyMap()))
        }, selected)
    val (parent, index) = at ?: afterSelection(document, selected)
    return insert(document, parent, index, Starter("", "", emptyMap()) { image(url, alt = name.replace('-', ' ')) { modifier("fillWidth" to true) } })
}
private val PICTURES = setOf("image", "avatar")
internal const val SAMPLE_PICTURE = "picture:tea"

private fun JsonObject.names(): Set<String> = listOf("state", "computed", "sources").flatMapTo(mutableSetOf()) { (this[it] as? JsonObject)?.keys.orEmpty() }
private fun JsonObject.ids(): Set<String> = buildSet { fun visit(e: JsonElement) { when (e) { is JsonObject -> { if ("type" in e) (e["id"] as? JsonPrimitive)?.contentOrNull?.let(::add); e.values.forEach(::visit) }; is JsonArray -> e.forEach(::visit); else -> Unit } }; visit(this@ids) }
internal fun unique(name: String, taken: Set<String>): String = if (name !in taken) name else generateSequence(2) { it + 1 }.map { "$name$it" }.first { it !in taken }

fun move(document: JsonObject, from: String, parent: String, index: Int): Edited? {
    val node = document.node(from) ?: return null
    if (parentOf(from) == null || isUnder(parent, from)) return null
    return document.edit(from) { it.with(OLD, YES) }.put(parent, index, node).finish()
}

/** Moves a node [by] places among its siblings. */
fun nudge(document: JsonObject, place: String, by: Int): Edited? {
    val parent = parentOf(place) ?: return null
    val i = place.substringAfterLast('/').toIntOrNull() ?: return null
    val size = (document.node(parent)?.get("children") as? JsonArray)?.size ?: return null
    if (i + by !in 0 until size) return null
    return move(document, place, parent, if (by > 0) i + by + 1 else i + by)
}

fun remove(document: JsonObject, place: String): Edited? {
    val parent = parentOf(place) ?: return null
    if (document.node(place) == null) return null
    return Edited(document.edit(place) { null }, parent)
}

fun duplicate(document: JsonObject, place: String): Edited? {
    val node = document.node(place) ?: return null
    val parent = parentOf(place) ?: return null
    val i = place.substringAfterLast('/').toIntOrNull() ?: return null
    return document.put(parent, i + 1, document.ownIds(node)).finish()
}

/** A copy of [node] whose ids this document does not use yet. */
internal fun JsonObject.ownIds(node: JsonObject): JsonObject {
    val taken = ids().toMutableSet(); val renamed = mutableMapOf<String, String>()
    fun collect(e: JsonElement) { when (e) { is JsonObject -> { if ("type" in e) (e["id"] as? JsonPrimitive)?.contentOrNull?.let { id -> renamed[id] = unique(id, taken).also(taken::add) }; e.values.forEach(::collect) }; is JsonArray -> e.forEach(::collect); else -> Unit } }
    collect(node)
    // An id has to stay unique, and the copy's own actions should reach the copy.
    fun copy(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { (k, v) -> if ((k == "id" || k == "form") && v is JsonPrimitive && v.isString) JsonPrimitive(renamed[v.content] ?: v.content) else copy(v) })
        is JsonArray -> JsonArray(e.map(::copy))
        else -> e
    }
    return copy(node).jsonObject
}

/** Sets one entry of `props` or `modifier`, or the `id`. A null [value] removes it. */
fun change(document: JsonObject, place: String, group: String, name: String, value: JsonElement?): Edited? {
    if (document.node(place) == null) return null
    return Edited(document.edit(place) { n ->
        if (group == "node") n.with(name, value) else n.with(group, JsonObject((n[group] as? JsonObject).orEmpty()).with(name, value).takeIf { it.isNotEmpty() })
    }, place)
}

/** Adds the drawings in [added] to the document's `icons`, and drops those that only [before] still mentions. */
fun withIcons(document: JsonObject, before: JsonObject, added: JsonObject): JsonObject {
    fun mentions(e: JsonElement, name: String): Boolean = when (e) {
        is JsonObject -> e.values.any { mentions(it, name) }
        is JsonArray -> e.any { mentions(it, name) }
        // A name can be part of an expression.
        is JsonPrimitive -> e.isString && name in e.content
    }
    val all = (document["icons"] as? JsonObject).orEmpty() + added; val was = JsonObject(before - "icons"); val now = JsonObject(document - "icons")
    return document.with("icons", JsonObject(all.filterKeys { it in added || mentions(now, it) || !mentions(was, it) }).takeIf { it.isNotEmpty() })
}

/** Where a tap in the list puts something: inside the selected layout, after the selected part, or at the end of the screen. */
fun afterSelection(document: JsonObject, selected: String?): Pair<String, Int> {
    fun end(at: String) = at to ((document.node(at)?.get("children") as? JsonArray)?.size ?: 0).let { if (holdsChildren(type(document.node(at)))) it else 1 }
    if (selected == null || document.node(selected) == null) return end(document.inside("root"))
    if (holdsChildren(type(document.node(selected)))) return end(document.inside(selected))
    var at: String = selected
    while (true) {
        val parent = parentOf(at) ?: return end(document.inside(at))
        val i = at.substringAfterLast('/').toIntOrNull()
        if (i != null && holdsChildren(type(document.node(parent)))) return parent to i + 1
        at = parent
    }
}

// ---- Pointing at the picture ----

/** One drawn copy of the node at [place]. */
data class Spot(val place: String, val area: Rect)

/** Where a dragged part would land. [line] is a thin area between two children, or the whole layout when it is [empty]. */
data class Drop(val parent: String, val index: Int, val line: Rect, val empty: Boolean)

/** The innermost part under [point]. */
fun pick(spots: Collection<Spot>, point: Offset): String? =
    spots.filter { it.area.contains(point) }.minWithOrNull(compareBy<Spot> { it.area.width * it.area.height }.thenByDescending { it.place.count { c -> c == '/' } })?.place

private val ACROSS = setOf("row", "lazyRow")
private val WRAPS = setOf("flowRow", "flowColumn", "grid")
/** These show one child at a time or on top of each other, so a line between children would mean nothing. */
private val STACKS = setOf("box", "tabs", "pager", "scaffold", "pullToRefresh")

/** Finds where something dropped at [point] goes. [moving] is the part being dragged, which cannot hold itself. [dp] is the size of one dp. */
fun dropAt(document: JsonObject, spots: Collection<Spot>, point: Offset, dp: Float = 1f, moving: String? = null): Drop? {
    val open = spots.filter { moving == null || !isUnder(it.place, moving) }
    fun area(place: String) = open.filter { isUnder(it.place, place) }.map { it.area }.filter { it.width > 0 || it.height > 0 }.reduceOrNull { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
    fun own(place: String) = open.filter { it.place == place }.map { it.area }.let { all -> all.firstOrNull { it.contains(point) } ?: all.firstOrNull() }

    var at: String? = pick(open, point) ?: "root"
    while (at != null) {
        val here = document.node(at); val parent = parentOf(at)
        if (here != null && holdsChildren(type(here))) {
            // Close to its edge means next to a layout, not in it. Otherwise nothing could go between two that touch.
            val edge = own(at); val outer = parent?.let { document.node(it) }
            val beside = edge != null && outer != null && holdsChildren(type(outer)) && type(outer) !in STACKS && !at.substringAfterLast('/').startsWith("@") &&
                if (type(outer) in ACROSS) edge.width > 48 * dp && (point.x - edge.left < 8 * dp || edge.right - point.x < 8 * dp)
                else edge.height > 48 * dp && (point.y - edge.top < 8 * dp || edge.bottom - point.y < 8 * dp)
            if (!beside) break
        }
        if (parent == null) { if (at != "root") return null; break }
        at = parent
    }
    val target = document.inside(at ?: "root")
    if (moving != null && isUnder(target, moving)) return null
    val node = document.node(target) ?: return null
    val frame = own(target) ?: area(target) ?: Rect(point, 1f)
    if (!holdsChildren(type(node))) { val before = point.y < frame.center.y; return Drop(target, if (before) 0 else 1, across(frame, if (before) frame.top else frame.bottom), false) }

    val kind = type(node); val size = (node["children"] as? JsonArray)?.size ?: 0
    val shown = (0 until size).mapNotNull { i -> area("$target/$i")?.let { i to it } }
    if (shown.isEmpty()) return Drop(target, size, frame, true)
    if (kind in STACKS) return Drop(target, shown.last().first + 1, frame, true)
    fun before(r: Rect) = when (kind) {
        in ACROSS -> point.x < r.center.x
        in WRAPS -> point.y < r.top || (point.y <= r.bottom && point.x < r.center.x)
        else -> point.y < r.center.y
    }
    val next = shown.indexOfFirst { before(it.second) }
    val index = if (next < 0) shown.last().first + 1 else shown[next].first
    val a = shown.getOrNull(if (next < 0) shown.size - 1 else next - 1)?.second; val b = shown.getOrNull(next)?.second
    if (kind in ACROSS || kind in WRAPS) {
        val row = b ?: a!!
        val x = if (a != null && b != null && a.right <= b.left) (a.right + b.left) / 2 else b?.left ?: a!!.right
        return Drop(target, index, Rect(x, row.top, x, row.bottom), false)
    }
    return Drop(target, index, across(frame, if (a != null && b != null) (a.bottom + b.top) / 2 else b?.top ?: a!!.bottom), false)
}

private fun across(r: Rect, y: Float) = Rect(r.left, y, r.right, y)

// ---- The form for the selected part ----

private val LAYOUT = listOf("padding" to "number", "margin" to "number", "width" to "number", "height" to "number", "fillWidth" to "bool", "weight" to "number", "background" to "color", "radius" to "number")

/** Everything the page needs to draw the form, or null when [place] is gone. */
fun describe(document: JsonObject, place: String): JsonObject? {
    val node = document.node(place) ?: return null
    val type = type(node); val spec = catalog.components[type]
    val props = (node["props"] as? JsonObject).orEmpty(); val modifier = (node["modifier"] as? JsonObject).orEmpty()
    fun field(group: String, name: String, kind: String, value: JsonElement?, required: Boolean = false, options: List<String> = emptyList()) = buildJsonObject {
        put("group", group); put("name", name); put("type", kind); put("required", required); put("options", JsonArray(options.map(::JsonPrimitive))); value?.let { put("value", it) }
    }
    val index = place.substringAfterLast('/').toIntOrNull(); val parent = parentOf(place)
    val siblings = parent?.let { (document.node(it)?.get("children") as? JsonArray)?.size } ?: 0
    return buildJsonObject {
        put("place", place); put("type", type); put("description", spec?.description ?: "")
        putJsonArray("path") { generateSequence(place) { parentOf(it) }.toList().asReversed().forEach { p -> addJsonObject { put("place", p); put("type", type(document.node(p))) } } }
        val held = isHeld(document, place); put("held", held); put("locked", isLocked(node)); put("hidden", isHidden(node))
        put("up", !held && index != null && index > 0); put("down", !held && index != null && index < siblings - 1)
        put("copy", index != null); put("remove", !held && parent != null)
        put("repeats", node["repeat"] != null); put("template", place.startsWith("template:"))
        val shared = describeShared(document, node); shared?.let { put("shared", it) }
        if (shared != null) { putJsonArray("fields") {}; putJsonArray("layout") {}; putJsonArray("slots") {}; return@buildJsonObject }
        putJsonArray("fields") {
            spec?.props?.sortedByDescending { it.required }?.forEach { p -> add(field("props", p.name, p.type, props[p.name], p.required, p.options)) }
            val known = spec?.props?.map { it.name }.orEmpty()
            props.filterKeys { it !in known }.forEach { (k, v) -> add(field("props", k, "any", v)) }
        }
        putJsonArray("layout") { LAYOUT.forEach { (name, kind) -> add(field("modifier", name, kind, modifier[name])) } }
        putJsonArray("slots") { spec?.slots?.forEach { s -> addJsonObject { put("name", s); put("filled", (node["slots"] as? JsonObject)?.get(s) != null) } } }
    }
}
