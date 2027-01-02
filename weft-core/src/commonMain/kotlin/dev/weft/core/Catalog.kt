package dev.weft.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

public data class PropSpec(val name: String, val type: String, val required: Boolean, val options: List<String> = emptyList())

public data class ComponentSpec(
    val name: String,
    val description: String,
    val props: List<PropSpec>,
    val events: List<String>,
    val slots: List<String>,
    val container: Boolean,
)

/** The single description of every built-in component. The linter, schema, prompt and capability check all read it. */
public class Catalog(public val components: Map<String, ComponentSpec>) {
    public operator fun plus(spec: ComponentSpec): Catalog = Catalog(components + (spec.name to spec))

    /** JSON Schema (2020-12) for editors, CMS forms and structured LLM output. */
    public fun jsonSchema(): JsonObject = buildJsonObject {
        put("\$schema", "https://json-schema.org/draft/2020-12/schema")
        put("\$ref", "#/\$defs/node")
        putJsonObject("\$defs") {
            putJsonObject("actions") { put("type", "array"); putJsonObject("items") { put("type", "object"); putJsonArray("required") { add("do") } } }
            putJsonObject("node") {
                put("type", "object")
                putJsonArray("required") { add("type") }
                putJsonArray("oneOf") {
                    components.values.forEach { c -> addJsonObject {
                        put("title", c.name)
                        put("description", c.description)
                        putJsonObject("properties") {
                            putJsonObject("type") { put("const", c.name) }
                            putJsonObject("id") { put("type", "string") }
                            putJsonObject("if") { put("type", "string") }
                            putJsonObject("props") {
                                put("type", "object")
                                putJsonObject("properties") { c.props.forEach { p -> put(p.name, p.schema()) } }
                                val required = c.props.filter { it.required }
                                if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(it.name) } }
                            }
                            if (c.container) putJsonObject("children") { put("type", "array"); putJsonObject("items") { put("\$ref", "#/\$defs/node") } }
                            if (c.slots.isNotEmpty()) putJsonObject("slots") { put("type", "object"); putJsonObject("properties") { c.slots.forEach { putJsonObject(it) { put("\$ref", "#/\$defs/node") } } } }
                            if (c.events.isNotEmpty()) putJsonObject("on") { put("type", "object"); putJsonObject("properties") { c.events.forEach { putJsonObject(it) { put("\$ref", "#/\$defs/actions") } } } }
                        }
                    } }
                }
            }
        }
    }

    private fun PropSpec.schema() = buildJsonObject {
        // Any prop may be an expression string instead of its native type.
        putJsonArray("anyOf") {
            when (type) {
                "text", "expr", "color", "icon", "bind" -> addJsonObject { put("type", "string") }
                "number" -> { addJsonObject { put("type", "number") }; expression() }
                "bool" -> { addJsonObject { put("type", "boolean") }; expression() }
                "list" -> { addJsonObject { put("type", "array") }; expression() }
                "enum" -> { addJsonObject { putJsonArray("enum") { options.forEach { add(it) } } }; expression() }
                else -> addJsonObject { }
            }
        }
    }
    private fun JsonArrayBuilder.expression() = addJsonObject { put("type", "string"); put("pattern", "\\{\\{.*\\}\\}") }

    /** A system prompt that teaches a language model to answer with a Weft document this client can render. */
    public fun prompt(extra: String = ""): String = buildString {
        appendLine("Answer with one JSON object and nothing else: {\"id\": string, \"state\": object, \"root\": node}.")
        appendLine("A node is {\"type\", \"id\"?, \"props\"?, \"modifier\"?, \"children\"?, \"slots\"?, \"on\"?, \"if\"?, \"repeat\"?: {\"items\", \"as\"}}.")
        appendLine("Strings may contain {{expressions}} over state. Inputs write state through props.bind.")
        appendLine("Events map to actions such as [{\"do\":\"set\",\"args\":{\"path\":\"a.b\",\"value\":1}}].")
        appendLine("Use only these components:")
        components.values.forEach { c ->
            append("- ${c.name}: ${c.description}")
            if (c.props.isNotEmpty()) append(" Props: " + c.props.joinToString { p -> p.name + (if (p.required) "*" else "") + ":" + if (p.type == "enum") p.options.joinToString("|") else p.type })
            if (c.slots.isNotEmpty()) append(". Slots: " + c.slots.joinToString())
            if (c.events.isNotEmpty()) append(". Events: " + c.events.joinToString())
            appendLine()
        }
        if (extra.isNotEmpty()) appendLine(extra)
    }

    public companion object {
        /** Handled by the engine rather than by a renderer. */
        public val Structural: Set<String> = setOf("use", "slot", "fragment", "switch")

        /** [props] example: `text:text! style:enum(filled,tonal) enabled:bool`, where `!` marks a required prop. */
        public fun component(name: String, description: String, props: String = "", events: String = "", slots: String = "", container: Boolean = false): ComponentSpec =
            ComponentSpec(name, description, props.words().map { p ->
                val type = p.substringAfter(':').removeSuffix("!")
                PropSpec(p.substringBefore(':'), type.substringBefore('('), p.endsWith("!"), if ('(' in type) type.substringAfter('(').removeSuffix(")").split(',') else emptyList())
            }, events.words(), slots.words(), container)

        private fun String.words() = split(' ').filter { it.isNotEmpty() }

        private const val INPUT = "bind:bind! label:text rules:list enabled:bool"

        public val Default: Catalog = Catalog(listOf(
            component("column", "Vertical layout.", "spacing:number align:enum(start,center,end) arrange:enum(start,center,end,spaceBetween,spaceAround,spaceEvenly) scroll:bool", container = true),
            component("row", "Horizontal layout.", "spacing:number align:enum(top,center,bottom) arrange:enum(start,center,end,spaceBetween,spaceAround,spaceEvenly) scroll:bool", container = true),
            component("box", "Overlapping layers.", "align:enum(topStart,topCenter,topEnd,centerStart,center,centerEnd,bottomStart,bottomCenter,bottomEnd)", container = true),
            component("flowRow", "Row that wraps.", "spacing:number runSpacing:number", container = true),
            component("flowColumn", "Column that wraps.", "spacing:number runSpacing:number", container = true),
            component("lazyColumn", "Virtualized vertical list. Fires endReached near the end.", "spacing:number padding:number reverse:bool", "endReached", container = true),
            component("lazyRow", "Virtualized horizontal list.", "spacing:number padding:number", "endReached", container = true),
            component("grid", "Virtualized grid with fixed columns or a minimum cell width.", "columns:number minCell:number spacing:number padding:number", "endReached", container = true),
            component("pager", "Swipeable pages with dots. `vertical` pages fill the screen one at a time, as short videos do.", "bind:bind vertical:bool indicator:bool autoMs:number spacing:number peek:number", "change", container = true),
            component("tabs", "Tab bar that shows the selected child.", "bind:bind! labels:list! scrollable:bool", "change", container = true),
            component("accordion", "Expandable section.", "title:text! subtitle:text bind:bind open:bool", "change", container = true),
            component("card", "Grouped surface, optionally tappable.", "style:enum(filled,elevated,outlined) color:color spacing:number", "click longPress", container = true),
            component("form", "Groups inputs so `validate` can target them by the form's id.", "spacing:number", container = true),
            component("scaffold", "Screen frame.", "color:color", slots = "topBar bottomBar fab", container = true),
            component("topBar", "Screen title bar.", "title:text! subtitle:text size:enum(small,medium,large) centered:bool color:color contentColor:color elevation:number divider:bool", slots = "leading actions"),
            component("bottomBar", "Navigation destinations: items of {label, icon, selectedIcon, value, badge}. A `badge` of true is a dot.", "items:list! bind:bind! style:enum(bar,floating) labels:enum(always,selected,never) color:color contentColor:color selectedColor:color indicatorColor:color elevation:number divider:bool", "change"),
            component("pullToRefresh", "Pull down to refresh.", "refreshing:bool", "refresh", container = true),
            component("swipe", "Swipe a row to reveal and trigger actions.", "startLabel:text endLabel:text startColor:color endColor:color startIcon:icon endIcon:icon", "swipeStart swipeEnd", container = true),
            component("spacer", "Empty space.", "size:number"),
            component("divider", "Separator line.", "color:color thickness:number vertical:bool"),
            component("table", "Data table. Columns are {key, label, align, width, sortable}.", "columns:list! rows:list! striped:bool sortBind:bind", "rowClick"),

            component("text", "Text.", "text:text! style:enum(displayLarge,displayMedium,displaySmall,headlineLarge,headlineMedium,headlineSmall,titleLarge,titleMedium,titleSmall,bodyLarge,bodyMedium,bodySmall,labelLarge,labelMedium,labelSmall) color:color size:number weight:number align:enum(start,center,end,justify) maxLines:number italic:bool underline:bool strike:bool selectable:bool"),
            component("richText", "Styled spans of {text, bold, italic, color, size, underline, strike, code, event}. A span with an event is tappable.", "spans:list! style:text align:enum(start,center,end)", "span"),
            component("markdown", "Markdown: headings, lists, quotes, code, emphasis and links.", "text:text!", "link"),
            component("codeBlock", "Monospaced block with horizontal scrolling.", "text:text! language:text"),
            component("image", "Remote or bundled image.", "url:text! alt:text fit:enum(cover,contain,fill,none) ratio:number"),
            component("icon", "Icon by name, from the document's `icons` or the built-in set.", "name:icon! alt:text size:number color:color"),
            component("avatar", "Round image with initials as a fallback.", "name:text! url:text size:number color:color"),
            component("badge", "Small count or status.", "text:text color:color contentColor:color"),
            component("progress", "Progress. Indeterminate without a value.", "value:number style:enum(linear,circular) color:color size:number"),
            component("loader", "Animated sign that something is loading, with an optional `text`. `speed` 2 is twice as fast.", "style:enum(spinner,ring,dots,bounce,bars,pulse,ripple,orbit,grid) text:text color:color size:number speed:number"),
            component("splash", "Full-screen opening with a logo, for the first screen. `finish` fires after `durationMs`; 0 waits for a tap or your own action.", "title:text subtitle:text icon:icon image:text imageSize:number color:color endColor:color contentColor:color animation:enum(rise,scale,fade,none) loader:enum(none,spinner,ring,dots,bounce,bars,pulse,ripple,orbit,grid) durationMs:number", "finish click", container = true),
            component("gauge", "Arc gauge with a centered label.", "value:number! max:number label:text color:color size:number"),
            component("feedbackScale", "Numeric feedback from zero to a maximum of ten.", "$INPUT max:number low:text high:text", "change"),
            component("checklist", "Tasks with a completion meter. Binds a list of checked values.", "$INPUT options:list!", "change complete"),
            component("releaseNotes", "Expandable release highlights.", "title:text! version:text items:list! preview:number more:text less:text"),
            component("updateCard", "An update callout with an optional later action.", "title:text! message:text! action:text dismiss:text required:bool", "update later"),
            component("comparisonBars", "Horizontal bars relative to the largest value.", "items:list! suffix:text"),
            component("messageList", "Inbox that binds the IDs of read messages.", "bind:bind! items:list! unreadOnly:bool emptyText:text badge:text", "change open"),
            component("rating", "Star rating. Interactive when bound.", "value:number bind:bind max:number size:number color:color", "change"),
            component("stat", "Headline figure with a trend.", "label:text! value:text! delta:number caption:text"),
            component("banner", "Inline notice.", "text:text! title:text kind:enum(info,success,warning,error) dismissible:bool", "dismiss click"),
            component("emptyState", "Placeholder for empty content.", "title:text! text:text icon:icon", container = true),
            component("skeleton", "Shimmering placeholder.", "width:number height:number lines:number radius:number"),
            component("countdown", "Live countdown to an epoch-millisecond time.", "until:number! format:enum(clock,units) style:text color:color", "finish"),
            component("timeline", "Vertical events of {title, text, time, done, color}.", "items:list!"),
            component("stepper", "Progress through named steps.", "steps:list! current:number!", "change"),
            component("listItem", "Standard list row.", "title:text! subtitle:text overline:text", "click longPress", slots = "leading trailing"),
            component("chart", "Line, area, bar, pie or donut chart. Series are {name, values, color}; pie uses `values` and `labels`.", "kind:enum(line,area,bar,pie,donut)! series:list values:list labels:list height:number legend:bool colors:list"),
            component("sparkline", "Tiny trend line.", "values:list! color:color height:number"),
            component("canvas", "Vector drawing from ops {op: rect|circle|line|path|text, ...}. `width` and `height` are the viewBox; it scales to the available width.", "ops:list! width:number! height:number!"),

            component("button", "Button.", "text:text! icon:icon style:enum(filled,tonal,outlined,elevated,text) enabled:bool loading:bool color:color contentColor:color", "click"),
            component("iconButton", "Icon-only button. `alt` is its accessible name.", "icon:icon! alt:text! style:enum(standard,filled,tonal,outlined) enabled:bool color:color", "click"),
            component("fab", "Floating action button.", "icon:icon! alt:text! text:text", "click"),
            component("textField", "Text input.", "$INPUT placeholder:text helper:text kind:enum(text,email,password,number,phone,url,multiline) maxLength:number icon:icon style:enum(outlined,filled) debounceMs:number", "change submit focus blur"),
            component("search", "Search field with a clear button.", "bind:bind! placeholder:text debounceMs:number", "change submit"),
            component("otp", "One-time code input.", "$INPUT length:number", "complete"),
            component("checkbox", "Checkbox.", INPUT, "change"),
            component("toggle", "On/off switch.", INPUT, "change"),
            component("radioGroup", "One of several options: strings or {label, value, description}.", "$INPUT options:list!", "change"),
            component("dropdown", "Menu of options.", "$INPUT options:list! placeholder:text searchable:bool emptyText:text", "change"),
            component("segmented", "Segmented control.", "$INPUT options:list!", "change"),
            component("chips", "Selectable chips. Binds a value, or a list when `multiple`.", "$INPUT options:list! multiple:bool", "change"),
            component("slider", "Slider.", "$INPUT min:number max:number steps:number showValue:bool", "change"),
            component("rangeSlider", "Slider bound to [low, high].", "$INPUT min:number max:number steps:number", "change"),
            component("quantity", "Minus and plus stepper.", "$INPUT min:number max:number step:number", "change"),
            component("datePicker", "Date input bound to a yyyy-MM-dd string.", "$INPUT placeholder:text min:text max:text", "change"),
            component("timePicker", "Time input bound to an HH:mm string.", "$INPUT placeholder:text", "change"),
            component("filePicker", "Chooses a file or photo and uploads it as a form field. `bind` receives the server's answer. `accept` lists types such as image/png or image/*, separated by commas. `uploads` in expressions has the progress per path.", "url:text! $INPUT text:text accept:text maxBytes:number field:text offline:bool", "change error"),
            component("signature", "Freehand signature bound to SVG path data.", "$INPUT height:number color:color", "change"),
            component("masonry", "Grid whose cells keep their own height.", "columns:number minCell:number spacing:number padding:number", container = true),
            component("section", "Titled group. Inside `sections` its title sticks while scrolling.", "title:text! spacing:number", slots = "header", container = true),
            component("sections", "Virtualized list of `section` children with sticky titles.", "spacing:number padding:number", container = true),
            component("navigationRail", "Side navigation for wide screens: items of {label, icon, value, badge}.", "items:list! bind:bind!", "change", "header"),
            component("drawer", "Side menu over the content. `openBind` opens it; items are as in `bottomBar`.", "items:list! bind:bind! openBind:bind!", "change", "header", true),
            component("listDetail", "Two panes on wide screens, one at a time on narrow ones. `bind` is true while the detail shows.", "bind:bind! breakpoint:number listWidth:number", "change", "list detail empty"),
            component("collapsingHeader", "Large title that shrinks as the content scrolls.", "title:text!", slots = "leading actions", container = true),
            component("reorderable", "Long-press to drag rows into a new order. Bind the list the children repeat over.", "bind:bind! spacing:number", "change", container = true),
            component("zoomable", "Pinch or double-tap to zoom.", "max:number", container = true),
            component("flipCard", "Two-sided card that turns when tapped.", "bind:bind", "change", "front back"),
            component("tooltip", "Hint on hover or long press.", "text:text!", container = true),
            component("menu", "Button with a popup menu: items of {label, value, icon, danger, enabled} or {divider: true}.", "items:list! text:text icon:icon alt:text", "select"),

            component("status", "Colored dot with a label.", "text:text! kind:enum(neutral,info,success,warning,error) color:color"),
            component("avatarGroup", "Overlapping avatars of {name, url}, with a +N for the rest.", "items:list! max:number size:number"),
            component("quote", "Pull quote.", "text:text! author:text"),
            component("keyValues", "Label and value rows of {label, value, bold}.", "items:list!"),
            component("bulletList", "Bulleted, numbered or icon list.", "items:list! ordered:bool icon:icon color:color"),
            component("animatedNumber", "Number that counts to its new value.", "value:number! format:enum(number,currency,percent,compact) decimals:number currency:text durationMs:number style:text color:color"),
            component("typewriter", "Text that types itself. Growing text continues where it was.", "text:text! charMs:number style:text color:color", "finish"),
            component("marquee", "One line that scrolls sideways when it does not fit.", "text:text! speed:number style:text color:color"),
            component("calendar", "Month view. Marks are dates or {date, color}; `month` is yyyy-MM.", "bind:bind! month:text marks:list min:text max:text weekStart:enum(monday,sunday)", "change"),
            component("tree", "Expandable tree of {label, value, icon, children}.", "items:list! bind:bind expanded:bool", "select"),
            component("qrCode", "QR code drawn on the device.", "text:text! alt:text size:number color:color"),
            component("beforeAfter", "Two images with a draggable divider.", "before:text! after:text! alt:text ratio:number start:number"),
            component("chatBubble", "Chat message.", "text:text mine:bool name:text caption:text", container = true),
            component("video", "Video in the app's player, or a poster that opens the link.", "url:text! poster:text title:text ratio:number"),
            component("audio", "Audio in the app's player, or a button that opens the link.", "url:text! title:text"),
            component("confetti", "Burst of confetti when `trigger` changes to a truthy value.", "trigger:any! count:number height:number colors:list", "finish"),
            component("lottie", "Lottie animation, by its name in the document's `animations` or from a URL. Needs `weft-lottie` in the app. `progress`, from 0 to 1, shows one moment instead of playing.", "name:text url:text alt:text loop:bool playing:bool speed:number progress:number fit:enum(contain,cover,fill,none) ratio:number", "finish"),
            component("heatmap", "Grid of colored cells from rows of numbers.", "values:list! rows:list columns:list color:color cell:number"),
            component("radar", "Radar chart of series {name, values, color}.", "labels:list! series:list! max:number size:number"),
            component("candlestick", "Price chart of {open, high, low, close}.", "items:list! height:number upColor:color downColor:color"),
            component("scatter", "Scatter or bubble chart of {x, y, size, color}.", "points:list! height:number xLabel:text yLabel:text"),
            component("funnel", "Funnel of shrinking bars.", "values:list! labels:list"),

            component("autocomplete", "Text input with suggestions. With `remote`, the server supplies matching options.", "$INPUT options:list! placeholder:text helper:text remote:bool debounceMs:number", "change select"),
            component("tagsInput", "Free-form tags bound to a list.", "$INPUT placeholder:text helper:text max:number", "change"),
            component("colorPicker", "Color swatches, plus a hue slider when `custom`. Binds a hex string.", "$INPUT colors:list custom:bool", "change"),
            component("dateRange", "Date range bound to [start, end] as yyyy-MM-dd.", "$INPUT placeholder:text min:text max:text", "change"),
            component("dateTimePicker", "Date and time bound to yyyy-MM-ddTHH:mm.", "$INPUT placeholder:text min:text max:text", "change"),
            component("choiceList", "Radio, checkbox or chip choices that always bind a list. Can filter long lists.", "$INPUT options:list! multiple:bool style:enum(list,chips) filterable:bool", "change"),
            component("choiceCards", "Large selectable options of {label, value, description, icon, trailing}.", "$INPUT options:list!", "change"),
            component("maskedField", "Text in a pattern: `#` digit, `A` letter, `*` either. Binds the raw characters.", "$INPUT mask:text! placeholder:text helper:text debounceMs:number", "change complete"),
            component("passwordStrength", "Strength meter for the password at `bind`.", "bind:bind!"),
            component("slideToConfirm", "Slide to confirm something important.", "text:text! enabled:bool color:color", "confirm"),
            component("holdButton", "Hold to confirm something destructive.", "text:text! holdMs:number enabled:bool color:color", "confirm"),
            component("poll", "Poll that shows results after a vote. Options are {label, value, votes}.", "$INPUT options:list! changeable:bool", "change"),
            component("storyRow", "Round pictures in a row, with a ring around new ones: items of {name, url, value, seen, live}.", "items:list! size:number color:color", "open"),
            component("post", "A post with its author, words, picture and buttons. `bind` is whether this person likes it; `likes` counts the others.", "name:text! avatar:text time:text text:text image:text alt:text ratio:number bind:bind likes:number comments:number shares:number", "change comment share open more author", container = true),
            component("likeButton", "Heart that pops when tapped. `count` is without this person's own like.", "bind:bind! count:number alt:text vertical:bool size:number color:color", "change"),
            component("actionRail", "Column of icons with a count under each, for the edge of a video: items of {icon, label, text, value, color}.", "items:list! size:number color:color", "select"),
            component("chatRow", "A conversation in a list.", "name:text! avatar:text message:text time:text unread:number online:bool muted:bool pinned:bool receipt:enum(none,sent,delivered,read)", "click longPress"),
            component("chatInput", "Message field with a send button, and a microphone while it is empty.", "bind:bind! placeholder:text attach:bool voice:bool enabled:bool", "send attach voice change"),
            component("photoGrid", "Square pictures side by side: items of {url, alt, value, icon, text}.", "items:list! columns:number spacing:number radius:number ratio:number", "open"),
            component("profileHeader", "Picture, name, numbers and words about a person. `stats` are {label, value}.", "name:text! handle:text avatar:text cover:text about:text verified:bool centered:bool stats:list", "stat", container = true),
            component("voiceNote", "Sound message as a wave. `progress`, from 0 to 1, is how far it has played.", "bind:bind levels:list progress:number time:text mine:bool", "change"),
            component("reactions", "Small counters of {emoji, count, value}. Binds the chosen one.", "bind:bind items:list! add:bool", "change add"),
            component("tiledMap", "Zoomable raster tile map with optional foreground location tracking.",
                "tiles:text attribution:text latitude:number longitude:number zoom:number gps:bool bind:bind position:object route:list", "change"),
            component("embeddedMap", "A georeferenced raster map for an app-provided area.", "image:text north:number south:number east:number west:number height:number label:text route:list position:object"),
            component("locationPicker", "Select coordinates within a georeferenced app map.", "image:text north:number south:number east:number west:number height:number label:text route:list position:object bind:bind!", "change"),
            component("routeMap", "Map with a route polyline and a position marker. Supply new positions via a data binding.", "image:text north:number south:number east:number west:number height:number label:text route:list position:object"),
            component("pdfViewer", "Choose and read a local PDF on Android, iOS or a supported browser.", "height:number"),
            component("cameraCapture", "Take and preview a photo on the device.", "label:text", "capture open"),
            component("barcodeScanner", "Read a barcode from the live camera or a user-selected photo.", "label:text bind:bind!", "change open"),
            component("biometricPrompt", "Run the device biometric prompt after a tap.", "label:text", "verified open"),
            component("shareSheet", "Share text through the system share sheet.", "label:text text:text!"),
            component("matrix", "Survey grid. Binds a map from row to the chosen option.", "$INPUT rows:list! options:list!", "change"),
        ).associateBy { it.name } + WorkflowComponent.entries.associate { it.type to it.spec() })
    }
}

/** What a client build can render. Send it with each request so the server never ships something unsupported. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class Capabilities(
    // Always written. The reader may be another version of Weft, whose defaults are not the same.
    @EncodeDefault val protocol: Int = WEFT_PROTOCOL_VERSION,
    @EncodeDefault val components: Set<String> = Catalog.Default.components.keys + Catalog.Structural,
    @EncodeDefault val actions: Set<String> = emptySet(),
    @EncodeDefault val functions: Set<String> = emptySet(),
) {
    public fun encode(): String = WeftJson.encodeToString(serializer(), this)

    /** Everything [document] needs that this client lacks, skipping nodes that carry a usable fallback. */
    public fun missing(document: Document): List<String> {
        val out = linkedSetOf<String>()
        if (maxOf(document.requires.protocol, document.protocol) > protocol) out += "protocol ${maxOf(document.requires.protocol, document.protocol)}"
        document.requires.components.filter { it !in components }.forEach { out += "component $it" }
        fun visit(n: Node) {
            if (n.type !in components) {
                if (n.fallback != null) return visit(n.fallback)
                out += "component ${n.type}"
            }
            n.children.forEach(::visit); n.slots.values.forEach(::visit)
        }
        (listOf(document.root) + document.templates.values).forEach(::visit)
        val usage = Usage.of(document)
        (usage.actions + document.requires.actions).filter { it !in actions }.forEach { out += "action $it" }
        (usage.functions + document.requires.functions).filter { it !in functions }.forEach { out += "function $it" }
        return out.toList()
    }

    public companion object {
        /** Reads what a client sent. Throws [WeftException] when it is not valid. */
        public fun decode(text: String): Capabilities = try { WeftJson.decodeFromString(serializer(), text) }
        catch (_: IllegalArgumentException) { throw WeftException("Not valid capabilities") }
    }
}

/** Actions and expressions found anywhere in a document, including inside nested action arguments. */
public class Usage private constructor(
    public val actions: Set<String>,
    public val expressions: Set<String>,
    public val functions: Set<String>,
    public val invalid: Map<String, String>,
) {
    public companion object {
        /** Fields that hold a bare expression, without `{{ }}`. */
        private val BARE = setOf("if", "items", "key", "where", "test", "expr")
        private val CONDITIONS = setOf("if", "where", "test", "expr")

        public fun of(document: Document): Usage {
            val actions = linkedSetOf<String>(); val expressions = linkedSetOf<String>(); val invalid = linkedMapOf<String, String>()
            fun add(source: String) { expressions += source }
            fun scan(e: JsonElement, key: String?, data: Boolean) {
                when (e) {
                    is JsonObject -> {
                        (e["do"] as? JsonPrimitive)?.takeIf { it.isString && !data }?.let { actions += it.content }
                        // Outside `repeat`, a key is a name, such as the column of a table.
                        e.forEach { (k, v) -> scan(v, k.takeIf { it != "key" || key == "repeat" }, data) }
                    }
                    is JsonArray -> e.forEach { scan(it, null, data) }
                    is JsonPrimitive -> if (e.isString && !data) {
                        if ("{{" in e.content) {
                            try {
                                val parts = Expressions.template(e.content.trim())
                                parts.filter { it.isExpression }.forEach { add(it.text) }
                                if (key in CONDITIONS && parts.size > 1) invalid[e.content] = MIXED_CONDITION
                            } catch (x: ExpressionException) { invalid[e.content] = x.message.orEmpty() }
                        } else if (key in BARE) add(e.content)
                    }
                }
            }
            val json = WeftJson.encodeToJsonElement(Document.serializer(), document).jsonObject
            // User data and translations are not code.
            (json - setOf("state", "strings", "meta", "computed", "icons", "animations")).forEach { (k, v) -> scan(v, k, false) }
            document.computed.values.forEach { add(it.removeSurrounding("{{", "}}")) }
            document.watch.forEach { if ("{{" !in it.expression) add(it.expression) }
            val functions = linkedSetOf<String>()
            expressions.forEach { source ->
                try { Expressions.parse(source).walk { if (it is Expr.Call) functions += it.name } } catch (x: ExpressionException) { invalid[source] = x.message.orEmpty() }
            }
            return Usage(actions, expressions, functions, invalid)
        }
    }
}
