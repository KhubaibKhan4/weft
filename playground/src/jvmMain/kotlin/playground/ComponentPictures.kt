package playground

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.*
import dev.weft.compose.*
import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Part of a recording: a finger that goes [from] one place [to] another, as shares of the picture, [at] a time and [during] some milliseconds. */
class Touch(val at: Int, val from: Pair<Double, Double>, val to: Pair<Double, Double> = from, val during: Int = 90)

/**
 * How a component is shown on the website. [full] fills the picture, as a screen would. [zoom] below 1 shows more of it.
 * [before] happens before the picture is taken. With [film], there is also a recording of so many milliseconds in which [touches] happen.
 */
class Shot(val group: String, val state: Map<String, Any?>, val full: Boolean, val zoom: Float, val before: List<Touch>, val film: Int, val touches: List<Touch>, val build: NodesBuilder.() -> Unit)

private fun items(vararg names: String, icons: List<String> = emptyList()) = names.mapIndexed { i, n -> buildMap { put("label", n); put("value", n.lowercase()); icons.getOrNull(i)?.let { put("icon", it) } } }

val shots: Map<String, Shot> = buildMap {
    fun add(type: String, group: String, state: Map<String, Any?> = emptyMap(), full: Boolean = false, zoom: Float = 1f, before: List<Touch> = emptyList(), film: Int = 0, touches: List<Touch> = emptyList(), build: NodesBuilder.() -> Unit) =
        put(type, Shot(group, state, full, zoom, before, film, touches, build))
    fun NodeBuilder.wide() = modifier("fillWidth" to true)
    fun NodesBuilder.tile(text: String, height: Int = 48, color: String = "primaryContainer", width: Int? = null) =
        box("center") { modifier("height" to height, "radius" to 12, "background" to color, if (width == null) "fillWidth" to true else "width" to width); text(text, "titleSmall") }
    fun NodesBuilder.square(text: String, color: String = "primaryContainer") = tile(text, 60, color, 60)
    val sizes = listOf("Small", "Medium", "Large"); val layout = "Layout"; val nav = "Navigation"; val content = "Text and media"; val buttons = "Buttons"; val input = "Input"; val data = "Charts and data"; val feedback = "Feedback"

    // ---- Layout ----
    add("column", layout) { column(10) { wide(); tile("One"); tile("Two", color = "secondaryContainer"); tile("Three") } }
    add("row", layout) { row(12) { square("One"); square("Two", "secondaryContainer"); square("Three") } }
    add("box", layout) { box("bottomEnd") { modifier("fillWidth" to true, "height" to 150, "radius" to 16, "background" to "primaryContainer", "padding" to 14); node("badge", "text" to "On top") } }
    add("flowRow", layout) { flowRow(8) { listOf("Green tea", "Oolong", "Black", "White", "Matcha", "Herbal", "Chai").forEach { tile(it, 40, "primaryContainer", 60 + it.length * 5) } } }
    add("flowColumn", layout) { node("flowColumn", "spacing" to 8, "runSpacing" to 8) { modifier("height" to 156); (1..9).forEach { tile("$it", 46, if (it % 2 == 0) "secondaryContainer" else "primaryContainer", 84) } } }
    add("lazyColumn", layout, full = true, zoom = .8f, film = 2600, touches = listOf(Touch(500, .5 to .85, .5 to .15, 420), Touch(1500, .5 to .15, .5 to .85, 420))) { node("lazyColumn", "spacing" to 8, "padding" to 14) { listOf("Sencha", "Assam", "Oolong", "Darjeeling", "Matcha", "Rooibos", "Earl Grey", "Chai", "Jasmine").forEach { n -> node("listItem", "title" to n, "subtitle" to "Loose leaf, 100 g") { slot("leading") { node("avatar", "name" to n, "size" to 36) } } } } }
    add("lazyRow", layout, full = true, film = 2600, touches = listOf(Touch(500, .85 to .5, .15 to .5, 420), Touch(1500, .15 to .5, .85 to .5, 420))) { node("lazyRow", "spacing" to 12, "padding" to 20) { listOf("tea", "cup", "pot", "plant", "tea", "cup").forEach { image("picture:$it", it) { modifier("width" to 120, "height" to 156, "radius" to 16) } } } }
    add("grid", layout, full = true) { node("grid", "columns" to 3, "spacing" to 10, "padding" to 16) { (1..6).forEach { tile("$it", 78, if (it % 2 == 0) "secondaryContainer" else "primaryContainer") } } }
    add("masonry", layout, full = true) { node("masonry", "columns" to 3, "spacing" to 10, "padding" to 16) { listOf(96, 54, 74, 60, 102, 82).forEachIndexed { i, h -> tile("${i + 1}", h, if (i % 2 == 0) "primaryContainer" else "secondaryContainer") } } }
    add("card", layout) { card("elevated", spacing = 6) { wide(); text("Afternoon tea", "titleMedium"); text("Two cups, a pot and something sweet.", "bodyMedium", "onSurfaceVariant"); button("Book a table", "tonal") { } } }
    add("section", layout) { node("section", "title" to "Popular this week", "spacing" to 8) { wide(); listOf("Sencha tea" to "$14.50", "Stoneware cup" to "$32").forEach { (a, b) -> node("listItem", "title" to a) { slot("trailing") { text(b) } } } } }
    add("sections", layout, full = true, zoom = .8f, film = 2600, touches = listOf(Touch(500, .5 to .85, .5 to .2, 600), Touch(1600, .5 to .2, .5 to .9, 420))) { node("sections", "spacing" to 6, "padding" to 14) { mapOf("Green" to listOf("Sencha", "Matcha", "Gyokuro"), "Black" to listOf("Assam", "Darjeeling", "Keemun"), "Herbal" to listOf("Rooibos", "Mint", "Ginger")).forEach { (t, all) -> node("section", "title" to t) { all.forEach { tile(it, 40, "secondaryContainer") } } } } }
    add("form", layout, mapOf("email" to "ada@example.com")) { form("f") { wide(); textField("email", "Email", "email") { wide() }; button("Send") { wide() } } }
    add("scaffold", layout, mapOf("page" to "home"), full = true, zoom = .62f) { scaffold { slot("topBar") { topBar("Tea shop") }; slot("bottomBar") { node("bottomBar", "bind" to "page", "items" to items("Home", "Basket", "You", icons = listOf("home", "cart", "person"))) }; slot("fab") { node("fab", "icon" to "add", "alt" to "Add") }; column(10) { modifier("padding" to 16, "fillWidth" to true); tile("Your content"); } } }
    add("spacer", layout) { column { wide(); tile("Above", 52); spacer(44); tile("Below", 52) } }
    add("divider", layout) { column(14) { wide(); text("Before", "titleMedium"); divider(); text("After", "titleMedium") } }
    add("accordion", layout, mapOf("open" to true), film = 2600, touches = listOf(Touch(500, .5 to .3), Touch(1600, .5 to .3))) { box("topStart") { modifier("fillWidth" to true, "height" to 150); node("accordion", "title" to "How long does delivery take?", "bind" to "open") { wide(); text("Two working days. We send you a link to follow it.") } } }
    add("listDetail", layout, mapOf("open" to true), full = true, zoom = .5f) { node("listDetail", "bind" to "open", "breakpoint" to 500, "listWidth" to 230) { slot("list") { column { listOf("Order 1042", "Order 1041", "Order 1040", "Order 1039").forEach { node("listItem", "title" to it, "subtitle" to "Paid") } } }; slot("detail") { column(12) { modifier("padding" to 24, "fillWidth" to true); text("Order 1042", "headlineSmall"); node("keyValues", "items" to listOf(mapOf("label" to "Sencha tea", "value" to "$14.50"), mapOf("label" to "Cup", "value" to "$32.00"), mapOf("label" to "Total", "value" to "$46.50", "bold" to true))) } } } }
    add("reorderable", layout, mapOf("order" to listOf("Espresso", "Flat white", "Cortado")), film = 3200, touches = listOf(Touch(500, .5 to .2, .5 to .85, 1900))) { reorderable("order", 8) { wide(); row(arrange = "spaceBetween") { repeat("order", key = "item"); modifier("fillWidth" to true, "padding" to 13, "background" to "secondaryContainer", "radius" to 12); text("{{item}}"); icon("drag") } } }
    add("swipe", layout, film = 2600, touches = listOf(Touch(600, .8 to .5, .3 to .5, 900)), before = listOf(Touch(0, .8 to .5, .45 to .5, -1))) { node("swipe", "endLabel" to "Archive", "endIcon" to "folder", "endColor" to "primary") { wide(); on("swipeEnd") { haptic() }; card("outlined") { wide(); node("listItem", "title" to "Your order is on its way", "subtitle" to "It arrives on Thursday") } } }
    add("zoomable", layout, film = 2600, touches = listOf(Touch(500, .5 to .5), Touch(660, .5 to .5), Touch(1700, .5 to .5), Touch(1860, .5 to .5))) { node("zoomable", "max" to 3) { modifier("fillWidth" to true, "height" to 156, "radius" to 16); image("picture:mountain", "A mountain") { modifier("fillWidth" to true, "height" to 156) } } }
    add("pullToRefresh", layout, mapOf("busy" to true), full = true, zoom = .8f, film = 1600) { node("pullToRefresh", "refreshing" to "{{busy}}") { column(10, scroll = true) { modifier("padding" to 16, "fillWidth" to true); listOf("Sencha", "Assam", "Oolong", "Matcha").forEach { tile(it, 52, "secondaryContainer") } } } }

    // ---- Navigation ----
    add("topBar", nav, full = true) { column { wide(); node("topBar", "title" to "Tea shop", "subtitle" to "3 in your basket") { slot("leading") { iconButton("back", "Back") { } }; slot("actions") { iconButton("search", "Search") { } } }; column(10) { modifier("padding" to 16, "fillWidth" to true); tile("Your content", 90, "secondaryContainer") } } }
    add("collapsingHeader", nav, full = true, zoom = .8f, film = 2600, touches = listOf(Touch(500, .5 to .85, .5 to .3, 600), Touch(1600, .5 to .3, .5 to .95, 500))) { node("collapsingHeader", "title" to "Good morning") { column(10, scroll = true) { modifier("padding" to 16, "fillWidth" to true); (1..7).forEach { tile("Row $it", 52, "secondaryContainer") } } } }
    add("bottomBar", nav, mapOf("page" to "home"), film = 2800, touches = listOf(Touch(500, .5 to .5), Touch(1200, .84 to .5), Touch(2000, .16 to .5))) { node("bottomBar", "bind" to "page", "items" to listOf(mapOf("label" to "Home", "icon" to "home", "value" to "home"), mapOf("label" to "Basket", "icon" to "cart", "value" to "basket", "badge" to "2"), mapOf("label" to "You", "icon" to "person", "value" to "you"))) }
    add("navigationRail", nav, mapOf("page" to "home"), full = true, zoom = .7f) { row(0) { modifier("fillWidth" to true); node("navigationRail", "bind" to "page", "items" to items("Home", "Orders", "You", icons = listOf("home", "list", "person"))); column(10) { modifier("weight" to 1, "padding" to 16); tile("Your content", 210, "secondaryContainer") } } }
    add("drawer", nav, mapOf("page" to "home", "open" to true), full = true, zoom = .7f) { node("drawer", "bind" to "page", "openBind" to "open", "items" to items("Home", "Orders", "Favorites", icons = listOf("home", "list", "heart"))) { slot("header") { text("Tea shop", "titleLarge") }; column(10) { modifier("padding" to 16, "fillWidth" to true); (1..5).forEach { tile("Row $it", 52, "secondaryContainer") } } } }
    add("tabs", nav, mapOf("tab" to 0), film = 2800, touches = listOf(Touch(500, .5 to .27), Touch(1300, .82 to .27), Touch(2100, .18 to .27))) { tabs("tab", listOf("Teas", "Cups", "Pots")) { wide(); listOf("tea", "cup", "pot").forEach { p -> image("picture:$p", p) { modifier("fillWidth" to true, "height" to 104) } } } }
    add("pager", nav, mapOf("page" to 0), film = 3000, touches = listOf(Touch(500, .8 to .5, .2 to .5, 260), Touch(1400, .8 to .5, .2 to .5, 260))) { node("pager", "bind" to "page", "indicator" to true, "spacing" to 12) { wide(); listOf("hills", "tea", "mountain").forEach { p -> image("picture:$p", p) { modifier("fillWidth" to true, "height" to 134, "radius" to 16) } } } }
    add("stepper", nav) { node("stepper", "steps" to listOf("Basket", "Address", "Pay"), "current" to 1) { wide() } }
    add("tree", nav, zoom = .85f) { node("tree", "expanded" to true, "items" to listOf(mapOf("label" to "Teas", "icon" to "folder", "children" to listOf(mapOf("label" to "Green"), mapOf("label" to "Black"))), mapOf("label" to "Cups", "icon" to "folder"))) { wide() } }
    add("menu", nav, before = listOf(Touch(0, .5 to .16)), full = true, film = 2200, touches = listOf(Touch(500, .5 to .16), Touch(1600, .9 to .9))) { box("topCenter") { modifier("fillWidth" to true, "padding" to 8); node("menu", "text" to "Actions", "items" to listOf(mapOf("label" to "Share", "value" to "s", "icon" to "share"), mapOf("divider" to true), mapOf("label" to "Delete", "value" to "d", "icon" to "delete", "danger" to true))) } }

    // ---- Text and media ----
    add("text", content) { column(4) { text("Headline", "headlineMedium"); text("A title", "titleMedium", "primary"); text("And the words that people came to read.", "bodyMedium") } }
    add("richText", content) { node("richText", "style" to "titleLarge", "spans" to listOf(mapOf("text" to "Now "), mapOf("text" to "$29 ", "strike" to true, "color" to "outline"), mapOf("text" to "$19", "bold" to true, "color" to "primary"), mapOf("text" to ", only "), mapOf("text" to "today", "italic" to true, "underline" to true))) }
    add("markdown", content) { markdown("## Your visit\n\nBring **a friend**, and we will:\n\n- Warm the pot\n- Pick a *quiet* table") }
    add("codeBlock", content) { node("codeBlock", "language" to "kotlin", "text" to "column(spacing = 12) {\n    text(\"Hello\")\n    button(\"Go\") { }\n}") { wide() } }
    add("quote", content) { node("quote", "text" to "Simple things should be simple, complex things should be possible.", "author" to "Alan Kay") }
    add("bulletList", content) { node("bulletList", "icon" to "check", "items" to listOf("Works offline", "Signed screens", "Four platforms")) }
    add("image", content) { image("picture:hills", "Green hills") { modifier("fillWidth" to true, "height" to 156, "radius" to 16) } }
    add("video", content) { node("video", "url" to "https://example.com/tour.mp4", "title" to "How we pick tea", "poster" to "picture:mountain", "ratio" to 1.8) { wide() } }
    add("audio", content) { node("audio", "url" to "https://example.com/rain.mp3", "title" to "Rain on the roof") { wide() } }
    add("lottie", content, film = 2000) { lottie("tick", alt = "Done") { modifier("size" to 150) } }
    add("canvas", content) { node("canvas", "width" to 100, "height" to 50, "ops" to listOf(mapOf("op" to "rect", "x" to 0, "y" to 0, "width" to 100, "height" to 50, "fill" to "primaryContainer"), mapOf("op" to "circle", "x" to 74, "y" to 17, "r" to 8, "fill" to "#F2B544"), mapOf("op" to "path", "d" to "M0 50 L28 18 L48 38 L62 26 L100 50 Z", "fill" to "primary"))) { modifier("fillWidth" to true, "radius" to 14) } }
    add("icon", content) { row(20) { listOf("heart" to "error", "star" to "#E0A100", "cart" to "primary", "calendar" to "secondary").forEach { (n, c) -> icon(n, c) { prop("size", 40) } } } }
    add("avatar", content) { row(16) { node("avatar", "name" to "Ada Lovelace", "size" to 64); node("avatar", "name" to "A cup", "url" to "picture:cup", "size" to 64); node("avatar", "name" to "Grace Hopper", "size" to 64, "color" to "secondaryContainer") } }
    add("avatarGroup", content) { node("avatarGroup", "size" to 48, "max" to 4, "items" to listOf("Ada Lovelace", "Alan Turing", "Grace Hopper", "Edsger D", "Barbara L", "Ken T")) }
    add("qrCode", content) { qrCode("https://github.com/KhubaibKhan4/weft", "Link to Weft", 150) }
    add("beforeAfter", content, film = 2800, touches = listOf(Touch(500, .5 to .5, .2 to .5, 700), Touch(1500, .2 to .5, .75 to .5, 800))) { node("beforeAfter", "before" to "picture:hills", "after" to "picture:mountain", "alt" to "Two places", "ratio" to 1.8) { wide() } }
    add("chatBubble", content) { column(8) { wide(); node("chatBubble", "text" to "Is the table still free?", "name" to "Sam"); node("chatBubble", "text" to "Yes, until eight.", "mine" to true, "caption" to "Read") } }
    add("listItem", content, zoom = .88f) { card("outlined") { wide(); node("listItem", "title" to "Stoneware cup", "subtitle" to "Holds 250 ml", "overline" to "NEW") { slot("leading") { node("avatar", "name" to "Cup", "url" to "picture:cup") }; slot("trailing") { icon("chevron") } } } }
    add("flipCard", content, film = 3000, touches = listOf(Touch(500, .5 to .5), Touch(1800, .5 to .5))) { node("flipCard") { wide(); slot("front") { box("center") { modifier("fillWidth" to true, "height" to 140, "background" to "primaryContainer"); text("Tap to flip", "titleMedium") } }; slot("back") { box("center") { modifier("fillWidth" to true, "height" to 140, "background" to "secondaryContainer"); text("The other side", "titleMedium") } } } }
    add("typewriter", content, film = 2600) { box("centerStart") { modifier("fillWidth" to true, "height" to 80); node("typewriter", "text" to "Good things take their time, tea too.", "charMs" to 50, "style" to "titleLarge") } }
    add("marquee", content, film = 3200) { node("marquee", "text" to "Free delivery this week on every order over twenty dollars, everywhere we ship", "style" to "titleLarge", "speed" to 90) { wide() } }
    add("animatedNumber", content, mapOf("sold" to 1280), film = 2600, touches = listOf(Touch(500, .5 to .68), Touch(1500, .5 to .68))) { column(14, "center") { wide(); node("animatedNumber", "value" to "{{sold}}", "format" to "currency", "decimals" to 0, "style" to "displaySmall", "durationMs" to 700); button("Sell") { onClick { increment("sold", 250) } } } }
    add("countdown", content, film = 3000) { node("countdown", "until" to System.currentTimeMillis() + 9_257_000, "style" to "displaySmall", "color" to "primary") }

    // ---- Social ----
    val social = "Social"
    add("post", social, mapOf("liked" to false), zoom = .62f, full = true, film = 2400, touches = listOf(Touch(700, .1 to .87))) { node("post", "name" to "Ada Lovelace", "time" to "2 hours ago", "text" to "Found this path today.", "image" to "picture:hills", "alt" to "Green hills", "ratio" to 2.4, "bind" to "liked", "likes" to 1284, "comments" to 42, "shares" to 7) { wide(); on("comment") { haptic() }; on("share") { haptic() }; on("more") { haptic() } } }
    add("storyRow", social) { node("storyRow", "items" to listOf(mapOf("name" to "Ada", "url" to "picture:hills"), mapOf("name" to "Grace", "url" to "picture:tea", "live" to true), mapOf("name" to "Alan", "url" to "picture:mountain"), mapOf("name" to "Edsger", "seen" to true))) { wide() } }
    add("likeButton", social, mapOf("liked" to false), film = 2400, touches = listOf(Touch(600, .5 to .5), Touch(1700, .5 to .5))) { node("likeButton", "bind" to "liked", "count" to 41, "size" to 44) }
    add("actionRail", social) { node("actionRail", "size" to 26, "items" to listOf(mapOf("icon" to "favorite", "label" to "Like", "text" to 12400, "color" to "#E5304F"), mapOf("icon" to "chat", "label" to "Comment", "text" to 318), mapOf("icon" to "send", "label" to "Share", "text" to 96))) }
    add("chatRow", social, zoom = .85f) { column(0) { wide(); node("chatRow", "name" to "Grace Hopper", "message" to "See you at eight", "time" to "9:41", "unread" to 2, "online" to true); node("chatRow", "name" to "Alan Turing", "message" to "Solved it", "time" to "Tue", "receipt" to "read") } }
    add("chatInput", social, mapOf("m" to "")) { node("chatInput", "bind" to "m", "attach" to true, "voice" to true) { wide() } }
    add("photoGrid", social, zoom = .8f) { node("photoGrid", "radius" to 10, "spacing" to 6, "items" to listOf(mapOf("url" to "picture:hills", "text" to 12400), mapOf("url" to "picture:tea", "icon" to "play"), mapOf("url" to "picture:mountain"))) { wide() } }
    add("profileHeader", social, zoom = .8f) { node("profileHeader", "name" to "Ada Lovelace", "handle" to "@ada", "avatar" to "picture:hills", "verified" to true, "about" to "Programs for machines to come.", "stats" to listOf(mapOf("label" to "Posts", "value" to 54), mapOf("label" to "Followers", "value" to 12800), mapOf("label" to "Following", "value" to 96))) { wide() } }
    add("voiceNote", social, mapOf("on" to true)) { node("voiceNote", "bind" to "on", "progress" to 0.4, "time" to "0:12") }
    add("reactions", social, mapOf("r" to "🎉"), film = 2200, touches = listOf(Touch(700, .2 to .5))) { node("reactions", "bind" to "r", "add" to true, "items" to listOf(mapOf("emoji" to "👍", "count" to 12), mapOf("emoji" to "🎉", "count" to 4), mapOf("emoji" to "😂", "count" to 9))) }

    // ---- Buttons ----
    add("button", buttons) { flowRow(10) { button("Order", icon = "cart") { }; button("Save", "tonal") { }; button("Share", "outlined") { }; button("Later", "text") { } } }
    add("iconButton", buttons) { row(14) { listOf("filled" to "heart", "tonal" to "share", "outlined" to "edit", "standard" to "more").forEach { (s, i) -> node("iconButton", "icon" to i, "alt" to i, "style" to s) } } }
    add("fab", buttons) { row(20) { node("fab", "icon" to "add", "alt" to "Add"); node("fab", "icon" to "edit", "alt" to "Write", "text" to "Write") } }
    add("holdButton", buttons, film = 2600, touches = listOf(Touch(500, .5 to .5, during = 1500))) { node("holdButton", "text" to "Hold to delete", "holdMs" to 1200) { wide(); on("confirm") { haptic() } } }
    add("slideToConfirm", buttons, film = 2800, touches = listOf(Touch(500, .13 to .5, .92 to .5, 1000))) { node("slideToConfirm", "text" to "Slide to order") { wide(); on("confirm") { haptic() } } }

    // ---- Input ----
    add("textField", input, mapOf("name" to "Ada Lovelace")) { textField("name", "Name") { wide(); prop("icon", "person"); prop("helper", "As it should be on the parcel") } }
    add("search", input, mapOf("q" to "sencha")) { node("search", "bind" to "q", "placeholder" to "Search teas") { wide() } }
    add("autocomplete", input, mapOf("city" to "La")) { node("autocomplete", "bind" to "city", "label" to "City", "options" to listOf("Lahore", "Lagos", "Las Vegas", "Berlin")) { wide(); prop("helper", "Suggests as you type") } }
    add("maskedField", input, mapOf("phone" to "2125550")) { node("maskedField", "bind" to "phone", "label" to "Phone", "mask" to "(###) ###-####") { wide() } }
    add("otp", input, mapOf("code" to "4821"), zoom = .82f) { node("otp", "bind" to "code", "length" to 6) }
    add("passwordStrength", input, mapOf("p" to "tea and biscuits")) { column(10) { wide(); textField("p", "Password", "password") { wide() }; node("passwordStrength", "bind" to "p") { wide() } } }
    add("tagsInput", input, mapOf("tags" to listOf("kotlin", "ui", "tea"))) { node("tagsInput", "bind" to "tags", "label" to "Tags") { wide() } }
    add("checkbox", input, mapOf("a" to true, "b" to false), film = 2400, touches = listOf(Touch(500, .12 to .63), Touch(1300, .12 to .37), Touch(1900, .12 to .63))) { column { wide(); node("checkbox", "bind" to "a", "label" to "Send me a receipt"); node("checkbox", "bind" to "b", "label" to "Wrap it as a gift") } }
    add("toggle", input, mapOf("a" to true, "b" to false), film = 2400, touches = listOf(Touch(500, .43 to .65), Touch(1200, .53 to .37), Touch(1800, .53 to .37))) { column(6) { wide(); node("toggle", "bind" to "a", "label" to "Notifications") { wide() }; node("toggle", "bind" to "b", "label" to "Dark colors") { wide() } } }
    add("radioGroup", input, mapOf("size" to "Medium")) { node("radioGroup", "bind" to "size", "options" to sizes) { wide() } }
    add("dropdown", input, mapOf("size" to "Medium")) { node("dropdown", "bind" to "size", "label" to "Size", "options" to sizes) { wide() } }
    add("segmented", input, mapOf("size" to "Medium"), film = 2600, touches = listOf(Touch(500, .82 to .5), Touch(1200, .18 to .5), Touch(1900, .5 to .5))) { node("segmented", "bind" to "size", "options" to sizes) { wide() } }
    add("chips", input, mapOf("size" to listOf("Green", "Herbal"))) { node("chips", "bind" to "size", "label" to "What do you like?", "multiple" to true, "options" to listOf("Green", "Black", "Oolong", "Herbal", "White")) }
    add("choiceCards", input, mapOf("plan" to "pro"), zoom = .85f) { node("choiceCards", "bind" to "plan", "options" to listOf(mapOf("label" to "Free", "value" to "free", "description" to "For trying things out", "trailing" to "$0"), mapOf("label" to "Pro", "value" to "pro", "description" to "For teams", "icon" to "trophy", "trailing" to "$12"))) { wide() } }
    add("choiceList", input, mapOf("extras" to listOf("Milk")), zoom = .9f) { node("choiceList", "bind" to "extras", "label" to "Extras", "multiple" to true, "options" to listOf("Milk", "Lemon", "Honey")) { wide() } }
    add("matrix", input, mapOf("m" to mapOf("Speed" to "Fine", "Taste" to "Great")), zoom = .85f) { node("matrix", "bind" to "m", "label" to "How was it?", "rows" to listOf("Speed", "Taste"), "options" to listOf("Poor", "Fine", "Great")) { wide() } }
    add("slider", input, mapOf("n" to 40), film = 2800, touches = listOf(Touch(500, .39 to .58, .7 to .58, 700), Touch(1600, .7 to .58, .3 to .58, 700))) { node("slider", "bind" to "n", "label" to "Sweetness", "min" to 0, "max" to 100, "steps" to 19, "showValue" to true) { wide() } }
    add("rangeSlider", input, mapOf("n" to listOf(20, 70))) { node("rangeSlider", "bind" to "n", "label" to "Price", "min" to 0, "max" to 100) { wide() } }
    add("quantity", input, mapOf("n" to 2)) { node("quantity", "bind" to "n", "label" to "Cups", "min" to 0, "max" to 9) }
    add("datePicker", input, mapOf("d" to "2026-05-14")) { node("datePicker", "bind" to "d", "label" to "Delivery date") { wide() } }
    add("dateRange", input, mapOf("d" to listOf("2026-05-14", "2026-05-18"))) { node("dateRange", "bind" to "d", "label" to "Your stay") { wide() } }
    add("dateTimePicker", input, mapOf("d" to "2026-05-14T16:30")) { node("dateTimePicker", "bind" to "d", "label" to "Table for two") { wide() } }
    add("timePicker", input, mapOf("t" to "16:30")) { node("timePicker", "bind" to "t", "label" to "Pick-up time") { wide() } }
    add("calendar", input, mapOf("day" to "2026-05-14"), full = true, zoom = .56f) { box("center") { modifier("fillWidth" to true, "padding" to 4); calendar("day", marks = listOf("2026-05-03", mapOf("date" to "2026-05-20", "color" to "error"))) } }
    add("colorPicker", input, mapOf("c" to "#2A9D74")) { node("colorPicker", "bind" to "c", "label" to "Color", "custom" to true) { wide() } }
    add("filePicker", input, mapOf("f" to null)) { node("filePicker", "url" to "/photos", "bind" to "f", "label" to "Photo", "text" to "Add a photo", "accept" to "image/*") { wide() } }
    add("signature", input, mapOf("s" to "M20 70 C40 10 60 10 55 60 C52 90 80 40 95 50 C110 60 100 80 120 60 C140 40 150 70 170 55 C190 42 200 66 235 48")) { node("signature", "bind" to "s", "label" to "Sign here", "height" to 110) { wide() } }

    // ---- Charts and data ----
    add("chart", data, film = 1800) { node("chart", "kind" to "area", "values" to listOf(12, 18, 9, 22, 31, 28, 35), "labels" to listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), "height" to 150) { wide() } }
    add("sparkline", data) { node("sparkline", "values" to listOf(4, 6, 5, 9, 7, 12, 11, 15), "height" to 70) { wide() } }
    add("comparisonBars", data) { node("comparisonBars", "suffix" to "%", "items" to listOf(mapOf("label" to "Original", "value" to 18), mapOf("label" to "New version", "value" to 24))) { wide() } }
    add("gauge", data) { node("gauge", "value" to 72, "label" to "Goal", "size" to 150) }
    add("radar", data) { node("radar", "size" to 176, "labels" to listOf("Speed", "Range", "Comfort", "Price", "Safety"), "series" to listOf(mapOf("name" to "A", "values" to listOf(8, 6, 7, 5, 9)), mapOf("name" to "B", "values" to listOf(5, 9, 6, 8, 6)))) }
    add("heatmap", data) { node("heatmap", "rows" to listOf("Mon", "Tue", "Wed"), "columns" to listOf("6", "9", "12", "15", "18"), "values" to listOf(listOf(1, 4, 9, 6, 2), listOf(2, 7, 8, 5, 3), listOf(0, 3, 10, 9, 4))) { wide() } }
    add("candlestick", data) { node("candlestick", "height" to 150, "items" to listOf(listOf(20, 24, 19, 23), listOf(23, 25, 21, 22), listOf(22, 28, 22, 27), listOf(27, 29, 24, 25), listOf(25, 31, 25, 30), listOf(30, 32, 27, 28), listOf(28, 35, 28, 34)).map { (o, h, l, c) -> mapOf("open" to o, "high" to h, "low" to l, "close" to c) }) { wide() } }
    add("scatter", data) { node("scatter", "height" to 150, "xLabel" to "Price", "points" to List(24) { mapOf("x" to it * 7 % 23, "y" to it * 11 % 17, "size" to 4 + it % 7) }) { wide() } }
    add("funnel", data) { node("funnel", "labels" to listOf("Visited", "Added", "Paid"), "values" to listOf(1200, 430, 180)) { wide() } }
    add("stat", data, zoom = .82f) { row(28) { node("stat", "label" to "Orders", "value" to "1,284", "delta" to 0.124); node("stat", "label" to "Returns", "value" to "2.1%", "delta" to -0.031) } }
    add("table", data, zoom = .9f) { node("table", "striped" to true, "columns" to listOf(mapOf("key" to "city", "label" to "City"), mapOf("key" to "sales", "label" to "Sales", "align" to "end")), "rows" to listOf(mapOf("city" to "Lahore", "sales" to 420), mapOf("city" to "Berlin", "sales" to 380), mapOf("city" to "Osaka", "sales" to 510))) { wide() } }
    add("keyValues", data) { node("keyValues", "items" to listOf(mapOf("label" to "Subtotal", "value" to "$46.50"), mapOf("label" to "Delivery", "value" to "$4.65"), mapOf("label" to "Total", "value" to "$51.15", "bold" to true))) { wide() } }
    add("timeline", data, zoom = .85f) { node("timeline", "items" to listOf(mapOf("title" to "Ordered", "time" to "09:12", "done" to true), mapOf("title" to "On its way", "time" to "11:40", "done" to true), mapOf("title" to "Delivered", "text" to "Expected today"))) { wide() } }

    // ---- Feedback ----
    add("banner", feedback) { column(10) { wide(); node("banner", "text" to "Your order is on its way", "kind" to "success") { wide() }; node("banner", "text" to "The shop closes at five today", "kind" to "warning") { wide() } } }
    add("badge", feedback, zoom = 1.8f) { row(16) { node("badge", "text" to "New"); node("badge", "text" to "12"); node("badge", "text" to "Sale", "color" to "error", "contentColor" to "onError") } }
    add("status", feedback) { column(10) { node("status", "text" to "All systems normal", "kind" to "success"); node("status", "text" to "Slow in Asia", "kind" to "warning"); node("status", "text" to "Payments are down", "kind" to "error") } }
    add("progress", feedback, film = 2000) { column(22) { wide(); node("progress", "value" to 0.6) { wide() }; node("progress") { wide() }; node("progress", "style" to "circular", "size" to 40) } }
    add("loader", feedback, film = 2400) { column(20, "center") { listOf(listOf("spinner", "ring", "dots", "bounce", "bars"), listOf("pulse", "ripple", "orbit", "grid")).forEach { line -> row(22, "center") { line.forEach { node("loader", "style" to it, "size" to 42) } } } } }
    add("splash", nav, full = true, zoom = .62f, film = 2600) { node("splash", "title" to "Kettle & Leaf", "subtitle" to "Good tea, every day", "icon" to "star", "imageSize" to 72, "color" to "#0B6E4F", "endColor" to "#12324A", "loader" to "dots", "durationMs" to 0) { modifier("fillWidth" to true) } }
    add("skeleton", feedback, film = 1600) { row(14) { wide(); node("skeleton", "width" to 64, "height" to 64, "radius" to 32); column { modifier("weight" to 1); node("skeleton", "lines" to 3) } } }
    add("emptyState", feedback) { node("emptyState", "title" to "Your basket is empty", "text" to "Add something you like", "icon" to "cart") }
    add("tooltip", feedback, before = listOf(Touch(0, .5 to .6, during = -1)), film = 2600, touches = listOf(Touch(500, .5 to .6, during = 1300))) { box("bottomCenter") { modifier("fillWidth" to true, "height" to 90, "padding" to 12); node("tooltip", "text" to "Saved for later") { icon("bookmark", "primary") { prop("size", 40) } } } }
    add("rating", feedback, mapOf("n" to 4), film = 2400, touches = listOf(Touch(500, .39 to .5), Touch(1200, .72 to .5))) { node("rating", "bind" to "n", "size" to 36) }
    add("feedbackScale", feedback, mapOf("n" to 8), zoom = .85f) { node("feedbackScale", "label" to "Would you recommend us?", "bind" to "n", "low" to "Not likely", "high" to "Very likely") { wide() } }
    add("poll", feedback, mapOf("v" to null), zoom = .9f, before = listOf(Touch(0, .4 to .72)), film = 2400, touches = listOf(Touch(600, .4 to .72))) { node("poll", "bind" to "v", "label" to "Best brew?", "options" to listOf(mapOf("label" to "Filter", "votes" to 41), mapOf("label" to "Espresso", "votes" to 58))) { wide() } }
    add("checklist", feedback, mapOf("done" to listOf("Create a profile")), zoom = .85f) { node("checklist", "label" to "Get started", "bind" to "done", "options" to listOf("Create a profile", "Pick a theme", "Invite a friend")) { wide() } }
    add("messageList", feedback, mapOf("read" to listOf("b")), zoom = .85f) { node("messageList", "bind" to "read", "items" to listOf(mapOf("id" to "a", "title" to "Your tea has shipped", "text" to "It arrives on Thursday."), mapOf("id" to "b", "title" to "Welcome", "text" to "Your account is ready."))) { wide() } }
    add("releaseNotes", feedback, zoom = .85f) { node("releaseNotes", "title" to "What's new", "version" to "2.0", "preview" to 2, "items" to listOf("Fast checkout", "Saved favorites", "New themes")) { wide() } }
    add("updateCard", feedback) { node("updateCard", "title" to "An update is ready", "message" to "Get the latest improvements.") { wide() } }
    add("confetti", feedback, mapOf("n" to 0), film = 2600, before = listOf(Touch(0, .5 to .85)), touches = listOf(Touch(300, .5 to .85))) { column(0, "center") { wide(); node("confetti", "trigger" to "{{n}}", "height" to 110, "count" to 90) { wide() }; button("Celebrate", "tonal") { onClick { increment("n") } } } }
}

private val BRAND = themeFrom("#0B6E4F", 14f)
private const val WIDE = 320; private const val TALL = 200; internal const val FRAME = 80

private fun document(type: String, shot: Shot) = document("shot-$type") {
    theme = BRAND; shot.state.forEach { (k, v) -> state(k, v) }; if (type == "lottie") animation("tick", sample.TICK_ANIMATION)
    content { shot.build(this) }
}

@OptIn(ExperimentalMaterial3Api::class)
internal class Stage(document: Document, private val shot: Shot, private val density: Float, dark: Boolean, private val width: Int = WIDE, private val height: Int = TALL) : AutoCloseable {
    lateinit var session: WeftSession; private set
    private var finger by mutableStateOf<Offset?>(null); private var time = 0L; private var down = false
    private val scene = ImageComposeScene((width * density).toInt(), (height * density).toInt(), Density(density), Dispatchers.Unconfined) {
        MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
            val back = Color(if (dark) 0xFF141B1D else 0xFFF8FBF9)
            Surface(Modifier.fillMaxSize(), color = back, contentColor = MaterialTheme.colorScheme.onSurface) { Box(Modifier.fillMaxSize(), Alignment.Center) {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(density * shot.zoom), LocalFilePicker provides FilePicker { _, _ -> null }, LocalRippleConfiguration provides null) {
                    WeftView(rememberWeftSession(document, remember { WeftConfig() }).also { session = it }, if (shot.full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().padding(horizontal = 24.dp).wrapContentSize(), COMPONENTS, images = remember { pictureLoader(null) }, dark = dark)
                }
                finger?.let { at -> Box(Modifier.align(Alignment.TopStart).offset((at.x / density - 13).dp, (at.y / density - 13).dp).size(26.dp).background(Color(0x665B7F95), CircleShape).border(1.5.dp, Color(0xCCFFFFFF), CircleShape)) }
            } }
        }
    }

    private fun place(p: Pair<Double, Double>) = Offset((p.first * width * density).toFloat(), (p.second * height * density).toFloat())
    private fun send(type: PointerEventType, at: Offset) = scene.sendPointerEvent(type, at, timeMillis = time / 1_000_000, type = androidx.compose.ui.input.pointer.PointerType.Touch)
    fun step(ms: Int): org.jetbrains.skia.Image { Thread.sleep(ms.toLong()); time += ms * 1_000_000L; return scene.render(time) }
    fun settle(ms: Int) { repeat(ms / 40) { step(40) } }

    /** Moves the finger to where it is after [ms] of [touches]. */
    fun touch(touches: List<Touch>, ms: Int) {
        val now = touches.find { ms >= it.at && ms < it.at + maxOf(it.during, FRAME) }
        if (now == null) { finger?.let { if (down) { send(PointerEventType.Release, it); down = false } }; finger = null; return }
        val share = ((ms - now.at).toFloat() / now.during).coerceIn(0f, 1f); val at = androidx.compose.ui.geometry.lerp(place(now.from), place(now.to), share)
        if (!down) { send(PointerEventType.Press, place(now.from)); down = true } else send(PointerEventType.Move, at)
        finger = at
    }
    /** What happens before the picture is taken. A negative duration keeps the finger down. */
    fun prepare() = shot.before.forEach { t ->
        send(PointerEventType.Press, place(t.from)); if (t.during < 0) { repeat(18) { step(40); send(PointerEventType.Move, androidx.compose.ui.geometry.lerp(place(t.from), place(t.to), it / 17f)) } } else { step(60); send(PointerEventType.Release, place(t.from)) }
    }
    override fun close() = scene.close()
}

/**
 * Draws every component for the website: `<type>.webp` and `<type>-dark.webp`, and frames for a recording of those that move.
 * Run `./gradlew :playground:componentPictures`, which also turns the frames into GIFs and needs `ffmpeg`.
 */
fun main(args: Array<String>) {
    val out = File(args[0]).apply { mkdirs() }; val frames = File(args[1]); val only = args.getOrNull(2)?.split(',')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    val missing = Catalog.Default.components.keys - shots.keys; check(missing.isEmpty()) { "Add a picture for $missing" }
    val index = buildJsonObject { shots.toSortedMap().forEach { (type, shot) -> putJsonObject(type) { put("group", shot.group); if (shot.film > 0) put("film", true) } } }
    File(out, "index.json").writeText(index.toString())
    for ((type, shot) in shots) if (only.isEmpty() || type in only) for (dark in listOf(false, true)) {
        val name = if (dark) "$type-dark" else type
        Stage(document(type, shot), shot, 2f, dark).use { stage ->
            stage.settle(if (type == "typewriter") 2_600 else 1_200); stage.prepare(); stage.settle(if (type == "confetti") 900 else 600)
            File(out, "$name.webp").writeBytes(stage.step(20).encodeToData(EncodedImageFormat.WEBP, 86)!!.bytes)
        }
        if (shot.film > 0) Stage(document(type, shot), shot, 1.5f, dark).use { stage ->
            // Things that begin at once are filmed from the start; the others first come to rest.
            if (shot.touches.isNotEmpty()) stage.settle(900)
            val folder = File(frames, name).apply { deleteRecursively(); mkdirs() }
            for (i in 0 until shot.film / FRAME) { stage.touch(shot.touches, i * FRAME); File(folder, "%03d.png".format(i)).writeBytes(stage.step(FRAME).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        }
    }
    kotlin.system.exitProcess(0)
}
