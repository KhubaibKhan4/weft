package playground

import dev.weft.core.*
import dev.weft.server.*

/**
 * A component as it lands on the screen: with enough content to see it and to pass the linter.
 * [state] holds the values it needs; [build] receives a function that turns those names, and ids, into ones the screen does not use yet.
 * [animation] is the Lottie JSON of a part that plays one, under the name "animation".
 */
class Starter(val group: String, val label: String, val state: Map<String, Any?>, val animation: String? = null, private val build: NodesBuilder.((String) -> String) -> Unit) {
    fun node(name: (String) -> String): Node = document("starter") { content { build(name) } }.root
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
    add("row", "Layout", "Row") { row(spacing = 12) { text("Left"); text("Right") } }
    add("card", "Layout", "Card") { card(spacing = 8) { modifier("fillWidth" to true); text("Card title", "titleMedium"); text("Card text") } }
    add("box", "Layout", "Box") { box("center") { modifier("fillWidth" to true, "height" to 120, "radius" to 16, "background" to "secondaryContainer"); text("On top") } }
    add("flowRow", "Layout", "Wrapping row") { flowRow(8) { sizes.forEach { node("badge", "text" to it) } } }
    add("accordion", "Layout", "Accordion") { node("accordion", "title" to "Tap to open") { text("Hidden until then") } }
    add("tabs", "Layout", "Tabs", mapOf("tab" to 0)) { name -> tabs(name("tab"), listOf("One", "Two")) { text("First tab"); text("Second tab") } }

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
