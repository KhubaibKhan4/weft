package playground

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.json.*

/**
 * A component as it lands on the screen: with enough content to see it and to pass the linter.
 * [state] holds the values it needs; [build] receives a function that turns those names, and ids, into ones the screen does not use yet.
 * [animation] is the Lottie JSON of a part that plays one, under the name "animation".
 */
class Starter(val group: String, val label: String, val state: Map<String, Any?>, val animation: String? = null, private val build: NodesBuilder.((String) -> String) -> Unit) {
    internal var example: Boolean = false

    fun node(name: (String) -> String): Node {
        val root = document("starter") { content { build(name) } }.root
        if (!example) return root
        // Samples in the component gallery have fixed binding names. Rebase them on insertion.
        val keys = state.keys.associateWith(name)
        fun replace(e: JsonElement, field: String = ""): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.mapValues { replace(it.value, it.key) })
            is JsonArray -> JsonArray(e.map { replace(it, field) })
            is JsonPrimitive -> if (!e.isString) e else {
                val key = e.content
                when {
                    field in setOf("bind", "openBind", "path", "items") && key in keys -> JsonPrimitive(keys.getValue(key))
                    "{{" in key -> JsonPrimitive(keys.entries.fold(key) { v, (k, mapped) -> v.replace("{{$k}}", "{{$mapped}}") })
                    else -> e
                }
            }
        }
        val node = WeftJson.decodeFromJsonElement(Node.serializer(), replace(WeftJson.encodeToJsonElement(Node.serializer(), root)))
        return if (node.type in setOf("grid", "masonry", "sections", "scaffold", "listDetail", "drawer", "pullToRefresh", "collapsingHeader", "reorderable"))
            node.copy(modifier = JsonObject(mapOf("height" to JsonPrimitive(320)) + node.modifier)) else node
    }
}

/** What the list offers. The other components can still be written in the JSON. */
val starters: Map<String, Starter> = buildMap {
    fun add(type: String, group: String, label: String, state: Map<String, Any?> = emptyMap(), animation: String? = null, build: NodesBuilder.((String) -> String) -> Unit) = put(type, Starter(group, label, state, animation, build))
    val sizes = listOf("Small", "Medium", "Large")

    add("text", "Content", "Text") { text("New text") }
    add("button", "Content", "Button") { button("Button") { } }
    add("image", "Content", "Image") { image(SAMPLE_PICTURE, "Tea leaves") { modifier("fillWidth" to true, "height" to 160, "radius" to 16) } }
    add("lottie", "Content", "Animation", animation = sample.TICK_ANIMATION) { name -> lottie(name("animation"), alt = "Done") { modifier("size" to 120) } }
    add("icon", "Content", "Icon") { icon("star") }
    add("iconButton", "Content", "Icon button") { iconButton("heart", "Like") { } }
    add("listItem", "Content", "List row") { node("listItem", "title" to "Title", "subtitle" to "A line of detail") { slot("leading") { icon("person") } } }
    add("badge", "Content", "Badge") { node("badge", "text" to "New") }
    add("avatar", "Content", "Avatar") { node("avatar", "name" to "Ada Lovelace") }
    add("banner", "Content", "Banner") { node("banner", "text" to "Something worth knowing") }
    add("markdown", "Content", "Markdown") { markdown("## Heading\n\nText with **bold** words and a list:\n\n- One\n- Two") }
    add("divider", "Content", "Divider") { divider() }
    add("spacer", "Content", "Space") { spacer(24) }

    add("column", "Layout", "Column") { column(spacing = 12) { modifier("fillWidth" to true); text("First"); text("Second") } }
    add("lazyColumn", "Layout", "Lazy Column") {
        lazyColumn(spacing = 8) {
            modifier("fillWidth" to true, "height" to 280)
            repeat(10) { i -> node("listItem", "title" to "Item ${i + 1}", "subtitle" to "Scroll for more") }
        }
    }
    add("row", "Layout", "Row") { row(spacing = 12) { text("Left"); text("Right") } }
    add("card", "Layout", "Card") { card(spacing = 8) { modifier("fillWidth" to true); text("Card title", "titleMedium"); text("Card text") } }
    add("box", "Layout", "Box") { box("center") { modifier("fillWidth" to true, "height" to 120, "radius" to 16, "background" to "secondaryContainer"); text("On top") } }
    add("flowRow", "Layout", "Wrapping row") { flowRow(8) { sizes.forEach { node("badge", "text" to it) } } }
    add("accordion", "Layout", "Accordion") { node("accordion", "title" to "Tap to open") { text("Hidden until then") } }
    add("tabs", "Layout", "Tabs", mapOf("tab" to 0)) { name -> tabs(name("tab"), listOf("One", "Two")) { text("First tab"); text("Second tab") } }

    // These belong to the frame around the screen: see [insert].
    val pages = listOf(mapOf("label" to "Home", "icon" to "home", "value" to "home"), mapOf("label" to "Search", "icon" to "search", "value" to "search"), mapOf("label" to "Profile", "icon" to "person", "value" to "profile"))
    add("topBar", "Navigation", "Top bar") { topBar("Title") { slot("leading") { iconButton("back", "Back") { onClick { back() } } }; slot("actions") { iconButton("search", "Search") { } } } }
    add("bottomBar", "Navigation", "Bottom navigation", mapOf("page" to "home")) { name -> node("bottomBar", "bind" to name("page"), "items" to pages) }
    add("floatingBar", "Navigation", "Floating navigation", mapOf("page" to "home")) { name -> node("bottomBar", "bind" to name("page"), "items" to pages, "style" to "floating") }
    add("fab", "Navigation", "Floating button") { node("fab", "icon" to "add", "alt" to "Add") }

    add("textField", "Input", "Text field", mapOf("text" to "")) { name -> textField(name("text"), "Label") }
    add("search", "Input", "Search", mapOf("query" to "")) { name -> node("search", "bind" to name("query"), "placeholder" to "Search") }
    add("checkbox", "Input", "Checkbox", mapOf("checked" to false)) { name -> node("checkbox", "bind" to name("checked"), "label" to "I agree") }
    add("toggle", "Input", "Switch", mapOf("on" to true)) { name -> toggle(name("on"), "Notifications") }
    add("radioGroup", "Input", "Radio buttons", mapOf("choice" to "Small")) { name -> node("radioGroup", "bind" to name("choice"), "label" to "Size", "options" to sizes) }
    add("chips", "Input", "Chips", mapOf("size" to "Medium")) { name -> chips(name("size"), sizes) }
    add("dropdown", "Input", "Dropdown", mapOf("picked" to "Small")) { name -> node("dropdown", "bind" to name("picked"), "label" to "Size", "options" to sizes) }
    add("segmented", "Input", "Segments", mapOf("segment" to "Small")) { name -> node("segmented", "bind" to name("segment"), "options" to sizes) }
    add("slider", "Input", "Slider", mapOf("amount" to 40)) { name -> node("slider", "bind" to name("amount"), "label" to "Amount", "min" to 0, "max" to 100) }
    add("quantity", "Input", "Quantity", mapOf("count" to 1)) { name -> node("quantity", "bind" to name("count"), "label" to "Quantity", "min" to 0, "max" to 9) }
    add("datePicker", "Input", "Date", mapOf("date" to "")) { name -> node("datePicker", "bind" to name("date"), "label" to "Date") }
    add("form", "Input", "Form", mapOf("email" to "")) { name ->
        val id = name("form")
        form(id) { modifier("fillWidth" to true); textField(name("email"), "Email", "email") { rules(rule("required"), rule("email")) }; button("Send") { onClick { validate(id) { toast("Sent") } } } }
    }

    add("loader", "Data", "Loader") { node("loader", "style" to "dots", "text" to "One moment") }
    add("splash", "Layout", "Splash screen") { node("splash", "title" to "Your app", "subtitle" to "A few words about it", "icon" to "star", "color" to "primary", "loader" to "dots", "durationMs" to 2000) { modifier("fillWidth" to true) } }
    add("post", "Social", "Post", mapOf("liked" to false)) { name -> node("post", "name" to "Ada Lovelace", "time" to "2 hours ago", "text" to "What a morning.", "image" to SAMPLE_PICTURE, "alt" to "Tea leaves", "bind" to name("liked"), "likes" to 128, "comments" to 12, "shares" to 3) { on("comment") { toast("Comments") }; on("share") { toast("Share") } } }
    add("storyRow", "Social", "Stories") { node("storyRow", "items" to listOf(mapOf("name" to "Ada"), mapOf("name" to "Grace", "live" to true), mapOf("name" to "Alan", "seen" to true))) }
    add("reels", "Social", "Short videos", mapOf("video" to 0)) { name -> node("pager", "bind" to name("video"), "vertical" to true, "indicator" to false) { modifier("fillWidth" to true, "height" to 480); listOf("First video" to "#5B2A86", "Second video" to "#0F6B78").forEach { (title, color) -> box("bottomStart") { modifier("background" to color, "padding" to 16); text(title, "titleLarge", "#FFFFFF"); box("bottomEnd") { modifier("fillWidth" to true); node("actionRail", "color" to "#FFFFFF", "items" to listOf(mapOf("icon" to "favorite", "label" to "Like", "text" to 1200), mapOf("icon" to "chat", "label" to "Comment", "text" to 48), mapOf("icon" to "send", "label" to "Share"))) } } } } }
    add("likeButton", "Social", "Like button", mapOf("liked" to false)) { name -> node("likeButton", "bind" to name("liked"), "count" to 41) }
    add("actionRail", "Social", "Side buttons") { node("actionRail", "items" to listOf(mapOf("icon" to "heart", "label" to "Like", "text" to 1200), mapOf("icon" to "chat", "label" to "Comment", "text" to 48), mapOf("icon" to "send", "label" to "Share"))) }
    add("chatRow", "Social", "Conversation") { node("chatRow", "name" to "Grace Hopper", "message" to "See you at eight", "time" to "9:41", "unread" to 2, "online" to true) }
    add("chatBubble", "Social", "Chat message") { node("chatBubble", "text" to "See you at eight", "caption" to "9:41") }
    add("chatInput", "Social", "Message field", mapOf("message" to "")) { name -> node("chatInput", "bind" to name("message"), "attach" to true, "voice" to true) }
    add("voiceNote", "Social", "Voice message", mapOf("playing" to false)) { name -> node("voiceNote", "bind" to name("playing"), "progress" to 0.4, "time" to "0:12") }
    add("reactions", "Social", "Reactions", mapOf("reaction" to null)) { name -> node("reactions", "bind" to name("reaction"), "items" to listOf(mapOf("emoji" to "👍", "count" to 12), mapOf("emoji" to "🎉", "count" to 4))) }
    add("photoGrid", "Social", "Photo grid") { node("photoGrid", "items" to List(6) { mapOf("url" to SAMPLE_PICTURE, "alt" to "Photo ${it + 1}") }) }
    add("profileHeader", "Social", "Profile") { node("profileHeader", "name" to "Ada Lovelace", "handle" to "@ada", "about" to "Writes programs for machines that do not exist yet.", "stats" to listOf(mapOf("label" to "Posts", "value" to 54), mapOf("label" to "Followers", "value" to 1280), mapOf("label" to "Following", "value" to 96))) }
    add("progress", "Data", "Progress") { node("progress", "value" to 0.6) }
    add("filePicker", "Input", "File or photo", mapOf("photo" to null)) { name -> node("filePicker", "url" to "/photos", "bind" to name("photo"), "label" to "Photo", "text" to "Add a photo", "accept" to "image/*") }
    add("feedbackScale", "Engagement", "Feedback scale", mapOf("score" to -1)) { name ->
        node("feedbackScale", "label" to "Would you recommend us?", "bind" to name("score"), "low" to "Not likely", "high" to "Very likely")
    }
    add("checklist", "Engagement", "Checklist", mapOf("done" to emptyList<String>())) { name ->
        node("checklist", "label" to "Get started", "bind" to name("done"), "options" to listOf("Create a profile", "Pick a theme", "Invite a friend"))
    }
    add("releaseNotes", "Engagement", "Release notes") {
        node("releaseNotes", "title" to "What's new", "version" to "2.0", "preview" to 2, "items" to listOf("Fast checkout", "Saved favorites", "New themes"))
    }
    add("updateCard", "Engagement", "Update card") {
        node("updateCard", "title" to "An update is ready", "message" to "Get the latest improvements.")
    }
    add("comparisonBars", "Engagement", "Comparison bars") {
        node("comparisonBars", "items" to listOf(mapOf("label" to "Original", "value" to 18), mapOf("label" to "New version", "value" to 24)), "suffix" to "%")
    }
    add("messageList", "Engagement", "Message inbox", mapOf("read" to emptyList<String>())) { name ->
        node("messageList", "bind" to name("read"), "items" to listOf(mapOf("id" to "welcome", "title" to "Welcome", "text" to "Your account is ready.")))
    }
    add("rating", "Data", "Rating", mapOf("stars" to 4)) { name -> node("rating", "bind" to name("stars")) }
    add("barChart", "Data", "Bar chart") { node("chart", "kind" to "bar", "values" to listOf(4, 7, 5, 9), "labels" to listOf("Mon", "Tue", "Wed", "Thu")) }
    add("lineChart", "Data", "Line chart") { node("chart", "kind" to "line", "values" to listOf(3, 5, 4, 8, 7)) }
    add("qrCode", "Data", "QR code") { qrCode("https://github.com/KhubaibKhan4/weft", "Link to Weft") }
    for ((type, shot) in shots) {
        if (containsKey(type)) continue
        val label = type.replace(Regex("([a-z])([A-Z])"), "$1 $2").replaceFirstChar { it.uppercase() }
        put(type, Starter(shot.group, label, shot.state) { shot.build(this) }.also { it.example = true })
    }
    add("systemShare", "Device", "Share sheet") {
        button("Share") { onClick { action("share", "text" to "Shared from Weft") } }
    }
    for ((event, label) in mapOf("camera" to "Take photo", "scan" to "Scan a code", "biometric" to "Verify identity",
        "location" to "Choose location", "pdf" to "Open PDF", "map" to "View map")) {
        add("host_$event", "Device · host required", label) {
            button(label) { onClick { action("emit", "name" to "weft.$event") } }
        }
    }
    add("assistantReply", "AI", "Assistant response", mapOf("reply" to "Your response appears here.")) { key ->
        card(spacing = 8) { text("Assistant", "labelLarge", "primary"); markdown("{{${key("reply")}}}") }
    }
    add("composeMessage", "AI", "Prompt composer", mapOf("prompt" to "")) { key ->
        column(spacing = 8) {
            node("textField", "bind" to key("prompt"), "label" to "Ask a question", "kind" to "multiline")
            button("Send") { onClick { action("emit", "name" to "weft.prompt", "payload" to mapOf("text" to "{{${key("prompt")}}}")) } }
        }
    }
    addStudioBlocks()
    addPhaseFourParts()
    for (component in WorkflowComponent.entries) {
        val (state, defaults) = when (component.kind) {
            WorkflowKind.Metric -> emptyMap<String, Any?>() to arrayOf("value" to "42", "detail" to "This week")
            WorkflowKind.Record -> emptyMap<String, Any?>() to arrayOf("title" to "Reference #1042", "detail" to "Updated today")
            WorkflowKind.Action -> emptyMap<String, Any?>() to emptyArray()
            WorkflowKind.Field -> mapOf("value" to "") to emptyArray()
            WorkflowKind.Progress -> emptyMap<String, Any?>() to arrayOf("value" to 0.65)
            WorkflowKind.Notice -> emptyMap<String, Any?>() to arrayOf("message" to "Review the details in your account.")
        }
        add(component.type, component.category, component.label, state) { key ->
            if (component.kind == WorkflowKind.Field) node(component.type, "bind" to key("value"))
            else node(component.type, *defaults)
        }
    }
}

private val slots = mapOf(
    "topBar" to Starter("", "", emptyMap()) { topBar("Title") },
    "bottomBar" to Starter("", "", mapOf("page" to "home")) { name -> node("bottomBar", "bind" to name("page"), "items" to listOf(mapOf("label" to "Home", "icon" to "home", "value" to "home"), mapOf("label" to "Profile", "icon" to "person", "value" to "profile"))) },
    "fab" to Starter("", "", emptyMap()) { node("fab", "icon" to "add", "alt" to "Add") },
    "leading" to Starter("", "", emptyMap()) { icon("person") },
    "trailing" to Starter("", "", emptyMap()) { icon("chevron") },
    "actions" to Starter("", "", emptyMap()) { iconButton("search", "Search") { } },
    "header" to Starter("", "", emptyMap()) { text("Header", "titleMedium") },
)

/** Something visible for [slot]. A slot this list does not know gets a layout to fill. */
fun slotStarter(slot: String): Starter = slots[slot] ?: Starter("", "", emptyMap()) { column(spacing = 12) { text(slot.replaceFirstChar(Char::uppercase)) } }
