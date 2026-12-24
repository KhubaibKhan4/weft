package sample

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.delay

/** Where `:sample-server` listens. */
const val SAMPLE_PORT = 8787

/** Trusts the demo key of `:sample-server`. Anyone can sign with that key, so never copy it into a real app. */
val SAMPLE_KEYS: Map<String, ByteArray> = mapOf("demo" to "53d4668dd926bddff18cfd3144b96aa13f3b54ce826db46dbde1ecd46a0b7928".hexToByteArray())

/** Stands in for a real backend, so the sample runs on its own. See `sample-server` for the real thing. */
class FakeServer {
    /** The switch in the demo. The real network is watched as well. */
    val up = kotlinx.coroutines.flow.MutableStateFlow(true)
    var online: Boolean
        get() = up.value
        set(value) { up.value = value }
    val received = mutableListOf<String>()

    val loader = DocumentLoader { route, _ ->
        delay(250)
        if (!online) throw OfflineException()
        (screens().find { it.id == route } ?: throw HttpException(404, "")).encode()
    }
    val transport = object : Transport {
        override suspend fun send(request: HttpRequest): HttpResponse {
            delay(700)
            if (!online) throw OfflineException()
            received += "${request.method} ${request.url}"
            return if (request.url.endsWith("/fail")) HttpResponse(500) else HttpResponse(200, """{"ok":true}""")
        }
        override suspend fun upload(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit): HttpResponse {
            for (i in 1..10) { delay(120); if (!online) throw OfflineException(); onProgress(i / 10f) }
            received += "${request.method} ${request.url}"
            return HttpResponse(200, mapOf("name" to file.name, "size" to file.size).toJson().toString())
        }
    }
}

private val brand = ThemeSpec(
    light = mapOf("primary" to "#0B6E4F", "primaryContainer" to "#CDEFE0", "secondaryContainer" to "#E3EFE9", "surface" to "#FBFDFB", "background" to "#F4F8F5", "ember" to "#C4501B"),
    dark = mapOf("primary" to "#7FDBB6", "primaryContainer" to "#0B4A36", "secondaryContainer" to "#24352D", "surface" to "#101613", "background" to "#0B100E", "ember" to "#FFB38F"),
)

private fun NodesBuilder.back(title: String, subtitle: String) = node("topBar", "title" to title, "subtitle" to subtitle) { slot("leading") { iconButton("back", "Back") { onClick { back() } } } }

private fun home() = document("home", 1) {
    theme = brand
    experiment("greeting", "plain" to 50, "warm" to 50)
    strings("en", "demos.one" to "{count} demo, all sent by the server", "demos.other" to "{count} demos, all sent by the server")
    state("demos", listOf(
        mapOf("route" to "shop", "title" to "Shop", "text" to "Optimistic updates, undo, offline queue", "icon" to "cart"),
        mapOf("route" to "signup", "title" to "Sign up", "text" to "Validation, state machine, sensitive data", "icon" to "person"),
        mapOf("route" to "dashboard", "title" to "Dashboard", "text" to "Charts, adaptive grid, sortable table", "icon" to "star"),
        mapOf("route" to "gallery", "title" to "Component gallery", "text" to "Calendar, reordering, polls, charts and more", "icon" to "palette"),
        mapOf("route" to "agent", "title" to "AI agent form", "text" to "An A2UI 1.0 surface with live checks", "icon" to "chat"),
        mapOf("route" to "stream", "title" to "Live stream", "text" to "A screen that builds itself token by token", "icon" to "forward"),
    ))
    content {
        scaffold {
            slot("topBar") { topBar("Weft") { slot("actions") { iconButton("darkMode", "Switch between light and dark") { onClick { setTheme("{{env.dark ? 'light' : 'dark'}}") } } } } }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                box(align = "bottomStart") {
                    modifier("fillWidth" to true, "height" to 150, "radius" to 24, "padding" to 20, "background" to mapOf("colors" to listOf("#0B6E4F", "#12324A"), "angle" to 25))
                    column(spacing = 4) {
                        text("{{exp.greeting == 'warm' ? 'Good to see you' : 'Hello'}}", "headlineMedium", "#FFFFFF")
                        text("{{t('demos', {count: demos.size})}}", "bodyLarge", "#D8F0E6")
                    }
                }
                node("grid", "minCell" to 280, "spacing" to 12) {
                    card("outlined") {
                        repeat("demos", "demo", "demo.route"); id = "card"
                        onClick { navigate("{{demo.route}}") }
                        node("listItem", "title" to "{{demo.title}}", "subtitle" to "{{demo.text}}") { slot("leading") { icon("{{demo.icon}}", "primary") }; slot("trailing") { icon("chevron") } }
                    }
                }
            }
        }
    }
}

data class Item(val id: String, val name: String, val price: Double, val likes: Int)
val STOCK = listOf(Item("tea", "Sencha tea", 14.5, 128), Item("cup", "Stoneware cup", 32.0, 64), Item("pot", "Cast iron pot", 89.0, 301))

/** Every screen the server sends. [sale] is a percentage off, or 0. */
fun screens(items: List<Item> = STOCK, sale: Int = 0): List<Document> = listOf(home(), shop(items, sale), signup(), dashboard(), gallery())

private fun shop(items: List<Item>, sale: Int) = document("shop", 1) {
    theme = brand
    state("items", items.map { mapOf("id" to it.id, "name" to it.name, "price" to it.price * (100 - sale) / 100, "likes" to it.likes) })
    state("cart", mapOf("tea" to 1, "cup" to 0, "pot" to 0), undoable = true, persist = true)
    state("query", "")
    computed("visible", "items |> filter(contains(it.name, query))")
    computed("total", "sum(items, it.price * (cart[it.id] ?? 0))")
    content {
        scaffold {
            slot("topBar") { node("topBar", "title" to "Shop", "subtitle" to "{{currency(total)}}") {
                slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                slot("actions") { row { iconButton("undo", "Undo") { prop("enabled", "{{canUndo}}"); onClick { undo() } }; iconButton("redo", "Redo") { prop("enabled", "{{canRedo}}"); onClick { redo() } } } }
            } }
            column(spacing = 12, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                if (sale > 0) node("banner", "text" to "$sale% off everything today", "kind" to "success") { id = "sale"; modifier("fillWidth" to true); animate = Motion() }
                node("search", "bind" to "query", "placeholder" to "Search items") { modifier("fillWidth" to true) }
                card("outlined", spacing = 8) {
                    repeat("visible", "product", "product.id"); modifier("fillWidth" to true)
                    row(spacing = 12) {
                        node("avatar", "name" to "{{product.name}}")
                        column { modifier("weight" to 1); text("{{product.name}}", "titleMedium"); text("{{currency(product.price)}}", color = "onSurfaceVariant") }
                        node("quantity", "bind" to "cart.{{product.id}}", "max" to 9)
                    }
                    row(spacing = 8) {
                        button("{{product.likes}} likes", "tonal", "heart") { onClick { optimistic({ increment("items[{{indexOf(items, it.id == product.id)}}].likes") }, { request("/like/{{product.id}}", "POST", queueOffline = true) }) } }
                        button("Like, then fail", "text") { onClick { optimistic({ increment("items[{{indexOf(items, it.id == product.id)}}].likes") }, { request("/fail", "POST") }) { toast("The server said no, so the like was taken back") } } }
                    }
                }
                button("Order for {{currency(total)}}", icon = "cart") {
                    modifier("fillWidth" to true); prop("enabled", "{{total > 0}}")
                    onClick { request("/orders", "POST", mapOf("cart" to "{{cart}}"), queueOffline = true, then = { toast("{{result.queued ? 'Saved. It will be sent when you are online.' : 'Ordered. Thank you!'}}") }, catch = { toast("The order did not go through") }) }
                }
                node("emptyState", "title" to "Nothing matches", "text" to "Try another word", "icon" to "search") { visibleIf = "isEmpty(visible)" }
            }
        }
    }
}

private fun signup() = document("signup", 1) {
    theme = brand
    state("form.email", ""); state("form.password", "", sensitive = true); state("form.plan", "free"); state("form.terms", false)
    machine("signup", "editing") {
        state("editing") { on("SUBMIT", "sending") }
        state("sending") { entry { request("/signup", "POST", mapOf("email" to "{{form.email}}"), then = { send("signup", "OK") }, catch = { send("signup", "FAIL"); toast("Could not sign up: {{error.message}}") }) }; on("OK", "done"); on("FAIL", "editing") }
        state("done") { on("RESTART", "editing") }
    }
    content {
        scaffold {
            slot("topBar") { back("Sign up", "{{machine.signup}}") }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                node("stepper", "steps" to listOf("Details", "Sending", "Done"), "current" to "{{machine.signup == 'done' ? 3 : machine.signup == 'sending' ? 1 : 0}}")
                node("switch", "value" to "{{machine.signup}}") {
                    slot("done") { node("emptyState", "title" to "Welcome, {{form.email}}", "icon" to "success") { button("Start again", "tonal") { onClick { send("signup", "RESTART") } } } }
                    slot("default") { form("details") {
                        modifier("fillWidth" to true, "maxWidth" to 480)
                        textField("form.email", "Email", "email") { modifier("fillWidth" to true); rules(rule("required"), rule("email")) }
                        textField("form.password", "Password", "password") { modifier("fillWidth" to true); prop("helper", "{{size(form.password)}} of at least 8 characters"); rules(rule("required"), rule("minLength", "Use at least 8 characters", 8)) }
                        node("segmented", "bind" to "form.plan", "label" to "Plan", "options" to listOf(mapOf("label" to "Free", "value" to "free"), mapOf("label" to "Pro", "value" to "pro")))
                        node("banner", "text" to "Pro is billed yearly at {{currency(96)}}", "kind" to "info") { visibleIf = "form.plan == 'pro'"; animate = Motion() }
                        node("checkbox", "bind" to "form.terms", "label" to "I accept the terms") { rules(rule("required", "Please accept the terms")) }
                        button("Create account") { modifier("fillWidth" to true); prop("loading", "{{machine.signup == 'sending'}}"); onClick { validate("details") { send("signup", "SUBMIT") } } }
                    } }
                }
            }
        }
    }
}

private fun dashboard() = document("dashboard", 1) {
    theme = brand
    state("range", "week"); state("sort", mapOf("key" to "sales", "desc" to true))
    state("data", mapOf("week" to listOf(12, 18, 9, 22, 31, 28, 35), "month" to listOf(80, 95, 120, 142)))
    state("rows", listOf(mapOf("city" to "Lahore", "sales" to 420), mapOf("city" to "Berlin", "sales" to 380), mapOf("city" to "Osaka", "sales" to 510), mapOf("city" to "Lagos", "sales" to 295)))
    content {
        scaffold {
            slot("topBar") { back("Dashboard", "Demo figures") }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                node("segmented", "bind" to "range", "options" to listOf(mapOf("label" to "Week", "value" to "week"), mapOf("label" to "Month", "value" to "month"))) { modifier("maxWidth" to 320) }
                node("grid", "minCell" to 150, "spacing" to 12) {
                    card { modifier("fillWidth" to true); node("stat", "label" to "Orders", "value" to "{{sum(data[range])}}", "delta" to 0.124) }
                    card { modifier("fillWidth" to true); node("stat", "label" to "Average", "value" to "{{round(avg(data[range]), 1)}}", "delta" to -0.031) }
                    card { modifier("fillWidth" to true); node("gauge", "value" to 72, "label" to "Goal", "size" to 110) }
                    card { modifier("fillWidth" to true); node("stat", "label" to "Best", "value" to "{{max(data[range])}}", "caption" to "So far this {{range}}") }
                }
                card("outlined", 8) { modifier("fillWidth" to true); text("Orders", "titleMedium"); node("chart", "kind" to "area", "series" to listOf(mapOf("name" to "Orders", "values" to "{{data[range]}}", "color" to "primary")), "labels" to "{{range == 'week' ? ['Mon','Tue','Wed','Thu','Fri','Sat','Sun'] : ['W1','W2','W3','W4']}}", "height" to 180) }
                card("outlined", 8) { modifier("fillWidth" to true); text("Share by city", "titleMedium"); node("chart", "kind" to "donut", "values" to "{{map(rows, it.sales)}}", "labels" to "{{map(rows, it.city)}}", "height" to 160) }
                node("table", "columns" to listOf(mapOf("key" to "city", "label" to "City", "sortable" to true), mapOf("key" to "sales", "label" to "Sales", "align" to "end", "sortable" to true)), "rows" to "{{rows}}", "sortBind" to "sort", "striped" to true)
            }
        }
    }
}

/** What a language model might send back, one token at a time. */
const val STREAM = """{"id":"stream","state":{"done":[]},"root":{"type":"column","props":{"spacing":16,"scroll":true},"modifier":{"padding":16,"fillWidth":true},"children":[{"type":"text","props":{"text":"A weekend in Kyoto","style":"headlineMedium"}},{"type":"markdown","props":{"text":"Here is a **relaxed plan** with time for tea. Tick things off as you go."}},{"type":"timeline","props":{"items":[{"title":"Fushimi Inari at dawn","text":"Go early, before the crowds","time":"06:30","done":true},{"title":"Nishiki Market","text":"Lunch, one stall at a time","time":"12:00"},{"title":"Tea in Gion","time":"16:00"}]}},{"type":"chips","props":{"bind":"done","label":"Done so far","multiple":true,"options":["Inari","Nishiki","Gion"]}},{"type":"progress","props":{"value":"{{size(done) / 3}}"}},{"type":"button","props":{"text":"Mark everything done"},"on":{"click":[{"do":"set","args":{"path":"done","value":["Inari","Nishiki","Gion"]}}]}}]}}"""

private fun gallery() = document("gallery", 1) {
    animation("tick", TICK_ANIMATION)
    theme = brand
    state("tab", 0); state("day", "2026-05-14"); state("order", listOf("Espresso", "Flat white", "Cortado"), undoable = true); state("vote", null); state("plan", "pro"); state("phone", ""); state("tags", listOf("kotlin", "ui")); state("photo", null)
    state("range", emptyList<Any>()); state("answers", emptyMap<String, Any>()); state("sold", 1280); state("party", 0); state("tint", "#2A9D74"); state("secret", "", sensitive = true)
    content { scaffold {
        slot("topBar") { back("Component gallery", "A sample of the 109 components") }
        tabs("tab", listOf("Input", "Show", "Charts")) {
            column(spacing = 20, scroll = true) { modifier("padding" to 16, "fillWidth" to true)
                calendar("day", marks = listOf("2026-05-03", mapOf("date" to "2026-05-20", "color" to "ember")))
                text("Hold and drag to reorder", "titleSmall"); reorderable("order", 8) { row(arrange = "spaceBetween") { repeat("order", key = "item"); modifier("fillWidth" to true, "padding" to 12, "background" to "secondaryContainer", "radius" to 12); text("{{index + 1}}. {{item}}"); icon("drag") } }
                node("poll", "bind" to "vote", "label" to "Best brew?", "options" to listOf(mapOf("label" to "Filter", "votes" to 41), mapOf("label" to "Espresso", "votes" to 58)))
                node("choiceCards", "bind" to "plan", "label" to "Plan", "options" to listOf(mapOf("label" to "Free", "value" to "free", "description" to "For trying things out", "trailing" to "$0"), mapOf("label" to "Pro", "value" to "pro", "description" to "For teams", "icon" to "trophy", "trailing" to "$12")))
                node("maskedField", "bind" to "phone", "label" to "Phone", "mask" to "(###) ###-####") { modifier("fillWidth" to true) }; node("tagsInput", "bind" to "tags", "label" to "Tags")
                node("filePicker", "url" to "/photos", "bind" to "photo", "label" to "Photo", "text" to "Add a photo", "accept" to "image/*", "maxBytes" to 5_000_000, "offline" to true) { modifier("fillWidth" to true); on("change") { whenever("value.name") { toast("Received {{value.name}}") } } }
                node("dateRange", "bind" to "range", "label" to "Stay") { modifier("fillWidth" to true) }; node("colorPicker", "bind" to "tint", "label" to "Color", "custom" to true)
                textField("secret", "Password", "password") { modifier("fillWidth" to true) }; node("passwordStrength", "bind" to "secret") { modifier("fillWidth" to true) }
                node("matrix", "bind" to "answers", "label" to "How was it?", "rows" to listOf("Speed", "Taste"), "options" to listOf("Poor", "Fine", "Great")) { modifier("fillWidth" to true) }
                node("slideToConfirm", "text" to "Slide to order") { on("confirm") { increment("party"); toast("Ordered") } }; node("holdButton", "text" to "Hold to clear") { on("confirm") { confirm("Clear the tags?", "You cannot undo this.", "Clear", danger = true) { set("tags", emptyList<Any>()) } } }
                node("confetti", "trigger" to "{{party}}", "height" to 160)
                lottie("tick", alt = "Done") { modifier("size" to 120); fallback { icon("check", "Done") } }
            }
            column(spacing = 20, scroll = true) { modifier("padding" to 16, "fillWidth" to true)
                row(16) { node("animatedNumber", "value" to "{{sold}}", "format" to "currency", "decimals" to 0); button("Sell") { onClick { increment("sold", 250) } }; node("menu", "alt" to "More", "items" to listOf(mapOf("label" to "Share", "value" to "share", "icon" to "share"), mapOf("divider" to true), mapOf("label" to "Reset", "value" to "reset", "icon" to "refresh", "danger" to true))) { on("select") { whenever("value == 'reset'", { share("Weft gallery") }) { set("sold", 1280) } } } }
                row(16) { qrCode("https://a2ui.org", "Link to a2ui.org", 120); column(8) { node("status", "text" to "All systems normal", "kind" to "success"); node("avatarGroup", "items" to listOf("Ada Lovelace", "Alan Turing", "Grace Hopper", "Edsger D", "Barbara L", "Ken T")) ; node("tooltip", "text" to "Hello from the server") { text("Hold me for a tip", color = "primary") } } }
                node("chatBubble", "text" to "Is the table still free?", "name" to "Sam", "caption" to "09:41"); node("chatBubble", "text" to "Yes, until eight.", "mine" to true, "caption" to "Read")
                node("flipCard") { modifier("fillWidth" to true); slot("front") { box("center") { modifier("fillWidth" to true, "height" to 90, "background" to "primaryContainer"); text("Tap to flip", "titleMedium") } }; slot("back") { box("center") { modifier("fillWidth" to true, "height" to 90, "background" to "secondaryContainer"); text("The other side", "titleMedium") } } }
                node("quote", "text" to "Simple things should be simple, complex things should be possible.", "author" to "Alan Kay"); node("keyValues", "items" to listOf(mapOf("label" to "Subtotal", "value" to "$46.50"), mapOf("label" to "Total", "value" to "$51.15", "bold" to true)))
                node("tree", "items" to listOf(mapOf("label" to "src", "icon" to "folder", "children" to listOf(mapOf("label" to "Main.kt"), mapOf("label" to "ui", "icon" to "folder", "children" to listOf(mapOf("label" to "App.kt"))))), mapOf("label" to "README.md")))
                node("bulletList", "icon" to "check", "items" to listOf("Works offline", "Signed screens")); node("video", "url" to "https://example.com/tour.mp4", "title" to "Product tour"); node("typewriter", "text" to "Typed one character at a time.")
            }
            column(spacing = 24, scroll = true) { modifier("padding" to 16, "fillWidth" to true)
                node("heatmap", "rows" to listOf("Mon", "Tue", "Wed"), "columns" to listOf("6", "9", "12", "15", "18"), "values" to listOf(listOf(1, 4, 9, 6, 2), listOf(2, 7, 8, 5, 3), listOf(0, 3, 10, 9, 4)))
                node("radar", "labels" to listOf("Speed", "Range", "Comfort", "Price", "Safety"), "series" to listOf(mapOf("name" to "A", "values" to listOf(8, 6, 7, 5, 9)), mapOf("name" to "B", "values" to listOf(5, 9, 6, 8, 6))))
                node("candlestick", "height" to 160, "items" to listOf(listOf(20, 24, 19, 23), listOf(23, 25, 21, 22), listOf(22, 28, 22, 27), listOf(27, 29, 24, 25), listOf(25, 31, 25, 30)).map { (o, h, l, c) -> mapOf("open" to o, "high" to h, "low" to l, "close" to c) })
                node("scatter", "xLabel" to "Price", "yLabel" to "Rating", "points" to List(24) { mapOf("x" to it * 7 % 23, "y" to it * 11 % 17, "size" to 4 + it % 7) }); node("funnel", "labels" to listOf("Visited", "Added", "Paid"), "values" to listOf(1200, 430, 180))
            }
        }
    } }
}

/** What an agent would send, as A2UI 1.0 messages. */
val AGENT_MESSAGES = listOf("""{"version":"1.0","createSurface":{"surfaceId":"trip","catalogId":"https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json","sendDataModel":true,"dataModel":{"name":"","when":"","people":2,"extras":["breakfast"],"stops":[{"city":"Lahore","nights":2},{"city":"Hunza","nights":4}]},"components":[
 {"id":"root","component":"List","children":["title","stops","name","when","people","extras","go"]},{"id":"title","component":"Text","text":"## Your trip"},
 {"id":"stops","component":"Column","children":{"componentId":"stop","path":"/stops"}},{"id":"stop","component":"Row","justify":"spaceBetween","children":["city","nights"]},{"id":"city","component":"Text","text":{"@call":"formatString","args":{"value":"${'$'}{@index(offset: 1)}. ${'$'}{city}"}}},{"id":"nights","component":"Text","text":{"@call":"pluralize","args":{"value":{"@path":"nights"},"one":"# night","other":"# nights"}}},
 {"id":"name","component":"TextField","label":"Name on the booking","value":{"@path":"/name"},"@checks":[{"condition":{"@call":"required","args":{"value":{"@path":"/name"}}},"message":"Please enter a name"}]},
 {"id":"when","component":"DateTimeInput","label":"Start date","enableDate":true,"value":{"@path":"/when"}},{"id":"people","component":"Slider","label":"Travellers","min":1,"max":6,"steps":5,"value":{"@path":"/people"}},
 {"id":"extras","component":"ChoicePicker","label":"Extras","variant":"multipleSelection","displayStyle":"chips","options":[{"label":"Breakfast","value":"breakfast"},{"label":"Guide","value":"guide"}],"value":{"@path":"/extras"}},
 {"id":"go","component":"Button","child":"goText","variant":"primary","@checks":[{"condition":{"@call":"required","args":{"value":{"@path":"/name"}}}}],"action":{"event":{"name":"book","context":{"name":{"@path":"/name"}}}}},{"id":"goText","component":"Text","text":"Book"}]}}""")
