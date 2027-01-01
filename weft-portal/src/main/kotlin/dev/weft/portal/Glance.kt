package dev.weft.portal

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

/** What the list of projects says about [app]: how it looks, how much it is used, and whether something waits for the team. */
internal suspend fun Portal.glance(app: App): JsonObject {
    val r = running(app.id); val drafts = r.screens.drafts(); val saved = r.screens.versions().keys; val ids = (saved + drafts.map { it.screen }).sorted()
    val running = saved.mapNotNull { r.rollouts.status(it) }; val (days, counts) = events(app.id, 14); val opened = counts.filter { it.name == Portal.OPENED }
    val start = app.start?.takeIf { it in ids } ?: ids.firstOrNull { it == "home" } ?: ids.firstOrNull { it in saved } ?: ids.firstOrNull()
    // What people see. A draft only stands in while nothing is released.
    val look = start?.let { id -> r.screens.load(id)?.published ?: drafts.find { it.screen == id }?.let { try { Document.decode(it.text) } catch (_: WeftException) { null } } }
    return buildJsonObject {
        put("live", saved.size); put("drafts", drafts.size); put("tests", running.count { it.test != null }); put("rollouts", running.count { it.test == null }); put("problems", troubles.of(app.id).size)
        put("changed", listOfNotNull(app.at, r.screens.recent(1).firstOrNull()?.at, drafts.maxOfOrNull { it.at }).max())
        putJsonArray("opened") { days.forEach { d -> add(opened.filter { it.day == d }.sumOf { it.count }) } }
        look?.let { d -> put("start", start); put("sketch", Sketch(d).draw()); d.theme?.light?.get("primary")?.let { put("light", it) }; d.theme?.dark?.get("primary")?.let { put("dark", it) } }
    }
}

/** How each shared component of [app] looks, in the same few boxes. */
internal suspend fun Portal.sketches(app: App): JsonObject {
    val parts = shared(app); val library = parts.associateBy { it.id }
    return buildJsonObject { putJsonObject("sketches") { parts.forEach { p ->
        val look = SharedParts.refresh(buildJsonObject { put("id", p.id); put("root", SharedParts.use(p)) }, library)
        put(p.id, try { Sketch(Document.decode(look.toString())).draw() } catch (_: WeftException) { JsonArray(emptyList()) })
    } } }
}
internal suspend fun Portal.shared(app: App): List<SharedPart> = store.get("workspace", "${app.id}/shared")?.let { WeftJson.decodeFromString(ListSerializer(SharedPart.serializer()), it.data) }.orEmpty()

/** A screen in a few boxes and words, small enough for a card. Each box has a kind `k`, maybe words `t`, and maybe boxes inside, `c`. */
internal class Sketch(private val document: Document) {
    private var left = 28

    fun draw(): JsonArray = JsonArray(boxes(document.root))

    private fun boxes(n: Node, depth: Int = 0): List<JsonObject> {
        // What only shows at times would say something wrong here.
        if (left <= 0 || depth > 12 || n.condition != null && n.repeat == null) return emptyList()
        fun inside() = (n.slots.values + n.children).flatMap { boxes(it, depth + 1) }
        val one: List<JsonObject> = when (n.type) {
            "text", "markdown", "typewriter" -> listOf(box(if (n.word("style").orEmpty().let { s -> HEADS.any { s.startsWith(it) } }) "title" else "text", n.word("text")))
            "button", "fab" -> listOf(box(if (n.word("variant").orEmpty() in QUIET) "quiet" else "button", n.word("text") ?: n.word("label")))
            "image", "video", "lottie", "beforeAfter", "map", "pager" -> listOf(box("picture"))
            "textField", "search", "dropdown", "datePicker", "maskedField", "chatInput", "otp" -> listOf(box("field", n.word("label") ?: n.word("placeholder")))
            "listItem", "chatRow", "post", "profileHeader", "toggle", "checkbox", "accordion" -> listOf(box("item", n.word("title") ?: n.word("name") ?: n.word("label") ?: n.word("text")))
            "topBar" -> listOf(box("bar", n.word("title")))
            "bottomBar" -> listOf(box("tabs", null, List(((n.props["items"] as? JsonArray)?.size ?: 3).coerceIn(2, 5)) { box("tab") }))
            "chart", "sparkline", "heatmap", "gauge", "radar", "comparisonBars", "stat" -> listOf(box("chart"))
            "chips", "segmented", "tabs", "storyRow" -> listOf(box("chips"))
            "card" -> inside().let { if (it.isEmpty()) it else listOf(box("card", null, it)) }
            "row", "lazyRow", "grid", "flowRow" -> inside().let { if (it.isEmpty()) it else listOf(box("side", null, it.take(3))) }
            // The words a screen gave its copy go where the component reads them.
            "use" -> document.templates[(n.props["template"] as? JsonPrimitive)?.contentOrNull]?.let { t ->
                boxes(WeftJson.decodeFromJsonElement(Node.serializer(), SharedParts.detach(WeftJson.encodeToJsonElement(Node.serializer(), t).jsonObject, n.props["with"] as? JsonObject ?: JsonObject(emptyMap()))), depth + 1)
            }.orEmpty()
            "spacer", "divider" -> emptyList()
            else -> inside().ifEmpty { if (n.children.isEmpty() && n.slots.isEmpty()) listOf(box("block")) else emptyList() }
        }
        return if (n.repeat != null) one + one else one
    }

    private fun box(kind: String, words: String? = null, inside: List<JsonObject> = emptyList()): JsonObject {
        left--; return buildJsonObject { put("k", kind); words?.trim()?.take(40)?.takeIf { it.isNotEmpty() }?.let { put("t", it) }; if (inside.isNotEmpty()) put("c", JsonArray(inside)) }
    }
    /** The words of a prop, with plain values from the state. Null if they need more than that. */
    private fun Node.word(prop: String): String? {
        val raw = (props[prop] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val full = VALUE.replace(raw) { m -> (document.state[m.groupValues[1]] as? JsonPrimitive)?.contentOrNull ?: m.value }
        return full.takeIf { "{{" !in it }
    }
    private companion object { val HEADS = listOf("headline", "title", "display"); val QUIET = setOf("outlined", "text", "tonal"); val VALUE = Regex("\\{\\{\\s*(\\w+)\\s*\\}\\}") }
}
