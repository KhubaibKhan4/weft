package playground

import dev.weft.core.*
import dev.weft.server.*

/** What the shop sells. The live demo changes these the way a real server would. */
internal data class Product(val id: String, val name: String, val price: Double, val likes: Int, val left: Int, val kind: String)

internal val STOCK = listOf(
    Product("tea", "Sencha tea", 14.0, 128, 24, "Tea"),
    Product("cup", "Stoneware cup", 32.0, 64, 9, "Home"),
    Product("pot", "Iron teapot", 89.0, 301, 12, "Home"),
    Product("plant", "Tea plant", 26.0, 97, 18, "Tea"),
)

internal fun shop(items: List<Product> = STOCK, sale: Int = 0) = document("tea-shop") {
    theme = themeFrom("#0B6E4F", 16f)
    state("products", items.map { mapOf("id" to it.id, "name" to it.name, "price" to it.price * (100 - sale) / 100, "was" to if (sale > 0) it.price else null, "likes" to it.likes, "left" to it.left, "kind" to it.kind) })
    state("cart", emptyMap<String, Int>(), undoable = true)
    state("kind", "All")
    computed("shown", "products |> filter(kind == 'All' || it.kind == kind)")
    computed("count", "sum(products, cart[it.id] ?? 0)")
    computed("total", "sum(products, it.price * (cart[it.id] ?? 0))")
    content {
        scaffold {
            slot("topBar") { node("topBar", "title" to "Kettle & Leaf", "subtitle" to "Free delivery over $50") { slot("actions") { iconButton("undo", "Undo") { prop("enabled", "{{canUndo}}"); onClick { undo() } } } } }
            slot("bottomBar") {
                row(spacing = 12, arrange = "spaceBetween") {
                    modifier("fillWidth" to true, "padding" to 16, "background" to "surfaceContainer")
                    column { text("{{count == 0 ? 'Your cart is empty' : count + ' in your cart'}}", "bodyMedium", "onSurfaceVariant"); node("animatedNumber", "value" to "{{total}}", "format" to "currency", "style" to "titleLarge") }
                    button("Check out", icon = "cart") { prop("enabled", "{{count > 0}}"); onClick { request("/orders", "POST", mapOf("cart" to "{{cart}}"), then = { set("cart", emptyMap<String, Int>()); toast("Ordered. Thank you!") }) } }
                }
            }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                box(align = "bottomStart") {
                    id = "hero"; modifier("fillWidth" to true, "height" to 140, "radius" to "large")
                    image("picture:hills", "") { modifier("fill" to true) }
                    column(spacing = 2) {
                        modifier("padding" to 20)
                        text(if (sale > 0) "$sale% off today" else "First harvest", "headlineMedium", "#FFFFFF")
                        text(if (sale > 0) "Everything in the shop, until midnight" else "Fresh from the spring hills", "bodyMedium", "#E8F3EE")
                    }
                }
                chips("kind", listOf("All", "Tea", "Home"))
                grid(minCell = 150, spacing = 12) {
                    column(spacing = 6) {
                        repeat("shown", "p", "p.id"); modifier("fillWidth" to true, "background" to "surfaceContainerLow", "radius" to "medium", "padding" to mapOf("bottom" to 12))
                        image("picture:{{p.id}}", "{{p.name}}") { modifier("fillWidth" to true, "height" to 118) }
                        column(spacing = 2) {
                            modifier("padding" to mapOf("horizontal" to 12), "fillWidth" to true)
                            text("{{p.name}}", "titleSmall") { prop("maxLines", 1) }
                            row(spacing = 6) {
                                text("{{currency(p.price)}}", "titleMedium", "primary")
                                text("{{currency(p.was ?? 0)}}", "bodySmall", "onSurfaceVariant") { prop("strike", true); visibleIf = "p.was != null" }
                            }
                            text("Only {{p.left}} left", "labelMedium", "error") { visibleIf = "p.left < 5"; animate = Motion() }
                        }
                        row(arrange = "spaceBetween") {
                            modifier("fillWidth" to true, "padding" to mapOf("start" to 4, "end" to 12))
                            button("{{p.likes}}", "text", "heart") { a11y = Accessibility("Like {{p.name}}, {{p.likes}} likes"); onClick { increment("products[{{indexOf(products, it.id == p.id)}}].likes") } }
                            iconButton("add", "Add {{p.name}} to the cart") { prop("style", "filled"); onClick { increment("cart.{{p.id}}"); haptic() } }
                        }
                    }
                }
            }
        }
    }
}

internal fun trip() = document("trip") {
    theme = themeFrom("#1F5FA8", 20f)
    state("packed", listOf("Passport")); state("people", 2)
    state("list", listOf("Passport", "Rain jacket", "Walking shoes", "Camera"))
    content {
        column(scroll = true) {
            modifier("fillWidth" to true)
            box(align = "bottomStart") {
                modifier("fillWidth" to true, "height" to 230)
                image("picture:mountain", "Mountains above a lake at dawn") { modifier("fill" to true) }
                column(spacing = 2) { modifier("padding" to 20); text("Hunza Valley", "headlineLarge", "#FFFFFF"); text("14 to 18 May, 4 nights", "bodyLarge", "#E6EEF8") }
            }
            column(spacing = 20) {
                modifier("padding" to 20, "fillWidth" to true)
                row(spacing = 12) {
                    listOf(Triple("Morning", "9°", "lightMode"), Triple("Noon", "18°", "lightMode"), Triple("Night", "4°", "darkMode")).forEach { (time, degrees, icon) ->
                        column(spacing = 4, align = "center") { modifier("weight" to 1, "padding" to 12, "background" to "secondaryContainer", "radius" to "medium"); text(time, "labelMedium"); icon(icon, "primary"); text(degrees, "titleMedium") }
                    }
                }
                row(arrange = "spaceBetween") { modifier("fillWidth" to true); text("Travellers", "titleMedium"); node("quantity", "bind" to "people", "min" to 1, "max" to 6) }
                text("Your plan", "titleMedium")
                node("timeline", "items" to listOf(
                    mapOf("title" to "Flight to Gilgit", "text" to "Window seats, {{people}} tickets", "time" to "08:20", "done" to true),
                    mapOf("title" to "Drive to Karimabad", "text" to "Two hours along the river", "time" to "11:00"),
                    mapOf("title" to "Baltit Fort at sunset", "text" to "Tickets are in your wallet", "time" to "17:30"),
                ))
                card("outlined", 8) {
                    modifier("fillWidth" to true)
                    row(arrange = "spaceBetween") { modifier("fillWidth" to true); text("Packing", "titleMedium"); text("{{size(packed)}} of {{size(list)}}", "labelLarge", "onSurfaceVariant") }
                    node("progress", "value" to "{{size(packed) / size(list)}}", "style" to "linear") { modifier("fillWidth" to true) }
                    chips("packed", emptyList(), multiple = true) { prop("options", "{{list}}") }
                    text("All packed. Have a great trip!", "bodyMedium", "primary") { visibleIf = "size(packed) == size(list)"; animate = Motion() }
                }
            }
        }
    }
}
