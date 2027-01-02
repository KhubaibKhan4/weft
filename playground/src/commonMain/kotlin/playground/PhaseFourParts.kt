package playground

/** Compositions remain editable and use the same renderer on every supported platform. */
internal fun MutableMap<String, Starter>.addPhaseFourParts() {
    fun add(id: String, group: String, label: String, state: Map<String, Any?> = emptyMap(),
        build: dev.weft.server.NodesBuilder.((String) -> String) -> Unit,
    ) {
        put(id, Starter(group, label, state, build = build))
    }

    add("phaseAdaptiveGrid", "Layout", "Adaptive grid") {
        node("grid", "minCell" to 140, "spacing" to 12) {
            modifier("height" to 240)
            for (title in listOf("Overview", "Activity", "Reports", "Settings")) {
                card { modifier("padding" to 16); text(title, "titleMedium") }
            }
        }
    }
    add("phaseSplitPane", "Layout", "Responsive split pane", mapOf("detail" to false)) { key ->
        node("listDetail", "bind" to key("detail"), "breakpoint" to 600) {
            modifier("height" to 280)
            slot("list") {
                button("Open details") { onClick { action("set", "path" to key("detail"), "value" to true) } }
            }
            slot("detail") {
                column(spacing = 12) {
                    text("Details", "titleLarge")
                    button("Back to list") { onClick { action("set", "path" to key("detail"), "value" to false) } }
                }
            }
            slot("empty") { text("Select an item") }
        }
    }
    add("phaseNestedTabs", "Navigation", "Nested navigation tabs", mapOf("page" to 0, "section" to 0)) { key ->
        node("tabs", "bind" to key("page"), "labels" to listOf("Home", "Account")) {
            node("tabs", "bind" to key("section"), "labels" to listOf("Overview", "Activity")) {
                text("Overview")
                text("Recent activity")
            }
            text("Account settings")
        }
    }
    add("phaseFloatingTabs", "Navigation", "Floating navigation", mapOf("destination" to "home")) { key ->
        node("bottomBar", "bind" to key("destination"), "style" to "floating", "items" to listOf(
            mapOf("label" to "Home", "icon" to "home", "value" to "home"),
            mapOf("label" to "Profile", "icon" to "person", "value" to "profile"),
        ))
    }
    add("phaseCarousel", "Media", "Image carousel", mapOf("page" to 0)) { key ->
        node("pager", "bind" to key("page"), "indicator" to true) {
            modifier("height" to 210)
            for (caption in listOf("Tea harvest", "Tasting notes", "Brewing guide")) {
                column(spacing = 4) {
                    image(SAMPLE_PICTURE, caption) { modifier("fillWidth" to true, "height" to 150) }
                    text(caption, "labelLarge")
                }
            }
        }
    }
    add("phaseProduct", "Commerce", "Product card", mapOf("quantity" to 1)) { key ->
        card(spacing = 8) {
            image(SAMPLE_PICTURE, "Tea leaves") { modifier("fillWidth" to true, "height" to 140) }
            text("Loose leaf tea", "titleLarge")
            text("USD 12")
            node("quantity", "bind" to key("quantity"), "label" to "Quantity", "min" to 1, "max" to 20)
            button("Add to cart") {
                onClick { action("emit", "name" to "weft.cart.add", "payload" to mapOf(
                    "sku" to "tea", "quantity" to "{{${key("quantity")}}}",
                )) }
            }
        }
    }
    add("phaseCart", "Commerce", "Cart summary", mapOf("subtotal" to 24, "shipping" to 5)) { key ->
        card(spacing = 8) {
            text("Cart summary", "titleLarge")
            text("Subtotal · USD {{${key("subtotal")}}}")
            text("Shipping · USD {{${key("shipping")}}}")
            divider()
            text("Total · USD {{${key("subtotal")} + ${key("shipping")}}}", "titleMedium")
        }
    }
    add("phaseCheckout", "Commerce · host required", "Checkout handoff", mapOf("orderId" to "order-1042")) { key ->
        card(spacing = 8) {
            text("Secure checkout", "titleLarge")
            text("Order {{${key("orderId")}}}")
            button("Continue to payment") {
                onClick { action("emit", "name" to "weft.checkout", "payload" to mapOf("orderId" to "{{${key("orderId")}}}")) }
            }
        }
    }
    add("phaseOrderTracker", "Commerce", "Order tracker", mapOf("stage" to 1)) { key ->
        card(spacing = 8) {
            text("Order progress", "titleLarge")
            node("stepper", "steps" to listOf("Placed", "Packed", "Shipped", "Delivered"), "current" to "{{${key("stage")}}}")
        }
    }
    add("phaseTransactions", "Finance", "Transaction list", mapOf("transactions" to listOf(
        mapOf("title" to "Coffee shop", "amount" to "−USD 4.50"),
        mapOf("title" to "Refund", "amount" to "+USD 18.00"),
    ))) { key ->
        node("lazyColumn", "spacing" to 4) {
            modifier("height" to 180)
            node("listItem", "title" to "{{transaction.title}}", "subtitle" to "{{transaction.amount}}") {
                repeat(key("transactions"), "transaction")
            }
        }
    }
    add("phaseWallet", "Finance", "Wallet card", mapOf("balance" to "USD 245.00", "lastFour" to "1842")) { key ->
        card(spacing = 12) {
            modifier("padding" to 16)
            text("Available balance", "labelLarge")
            text("{{${key("balance")}}}", "headlineMedium")
            text("Card ending in {{${key("lastFour")}}}")
        }
    }
    add("phasePhone", "Forms", "International phone input", mapOf("dialCode" to "+1", "number" to "")) { key ->
        column(spacing = 8) {
            node("dropdown", "bind" to key("dialCode"), "label" to "Dialing code", "options" to listOf("+1", "+33", "+44", "+49", "+61", "+81", "+91"))
            node("textField", "bind" to key("number"), "label" to "National phone number", "kind" to "phone")
        }
    }
    add("phaseAddress", "Forms", "Address suggestions", mapOf("address" to "", "suggestions" to listOf("12 Oak Street", "18 Oak Street"))) { key ->
        node("autocomplete", "bind" to key("address"), "label" to "Address", "options" to "{{${key("suggestions")}}}")
    }
    add("phaseDocument", "Forms", "Document upload", mapOf("document" to null)) { key ->
        node("filePicker", "bind" to key("document"), "url" to "/documents", "label" to "Document",
            "text" to "Choose document", "accept" to "application/pdf,image/jpeg,image/png", "maxBytes" to 10_485_760)
    }
    add("phaseComments", "Social", "Comment thread", mapOf("comment" to "", "comments" to listOf(
        mapOf("author" to "Maya", "message" to "Thanks for sharing!"),
    ))) { key ->
        column(spacing = 8) {
            text("Comments", "titleLarge")
            node("listItem", "title" to "{{comment.author}}", "subtitle" to "{{comment.message}}") {
                repeat(key("comments"), "comment")
            }
            node("chatInput", "bind" to key("comment"), "placeholder" to "Write a comment") {
                on("send") { action("emit", "name" to "weft.comment", "payload" to mapOf("text" to "{{${key("comment")}}}")) }
            }
        }
    }
    add("phaseStreamingChat", "AI · host required", "Streaming chat", mapOf("prompt" to "", "reply" to "Connect a live feed to this response.")) { key ->
        column(spacing = 12) {
            markdown("{{${key("reply")}}}")
            node("chatInput", "bind" to key("prompt"), "placeholder" to "Ask a question") {
                on("send") { action("emit", "name" to "weft.prompt", "payload" to mapOf("text" to "{{${key("prompt")}}}")) }
            }
        }
    }

    add("tiledMap", "Maps", "Tiled map and GPS", mapOf("position" to null)) { key ->
        node("tiledMap", "gps" to true, "bind" to key("position"))
    }
    add("embeddedMap", "Maps", "Embedded area map") {
        node("embeddedMap", "label" to "Add a georeferenced map image", "position" to mapOf("latitude" to 0, "longitude" to 0))
    }
    add("locationPicker", "Maps", "Location picker", mapOf("location" to null)) { key ->
        node("locationPicker", "bind" to key("location"))
    }
    add("routeMap", "Maps", "Route tracking", mapOf("position" to mapOf("latitude" to 51.51, "longitude" to -0.12))) { key ->
        node("routeMap", "north" to 51.55, "south" to 51.48, "east" to -0.06, "west" to -0.18,
            "position" to "{{${key("position")}}}",
            "route" to listOf(
                mapOf("latitude" to 51.5, "longitude" to -0.15),
                mapOf("latitude" to 51.51, "longitude" to -0.12),
                mapOf("latitude" to 51.53, "longitude" to -0.09),
            ))
    }
    add("pdfViewer", "Media", "PDF viewer") { node("pdfViewer") }

    add("cameraCapture", "Native", "Camera") { node("cameraCapture") }
    add("barcodeScanner", "Native", "Barcode scanner", mapOf("barcode" to "")) { key ->
        column(spacing = 8) {
            node("barcodeScanner", "bind" to key("barcode"))
            text("{{${key("barcode")}}}")
        }
    }
    add("biometricPrompt", "Native", "Biometric verification") { node("biometricPrompt") }
    add("shareSheet", "Native", "Share sheet") { node("shareSheet", "text" to "Shared from Weft") }
}
