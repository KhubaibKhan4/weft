@file:Suppress("RedundantVisibilityModifier")

package playground.generated

import dev.weft.core.*
import dev.weft.server.*

// Written by KotlinSourceTest. Do not edit.

private fun screen0() = document("tea-shop") {
    theme = ThemeSpec(
        light = mapOf("primary" to "#0B6F50", "primaryContainer" to "#D1EFE6", "secondaryContainer" to "#E5F0ED", "surface" to "#FAFCFC", "background" to "#F4F8F7", "surfaceContainerLow" to "#F1F6F5", "surfaceContainer" to "#ECF3F1", "surfaceContainerHighest" to "#E9F1EF"),
        dark = mapOf("primary" to "#6BF0C6", "primaryContainer" to "#214F41", "secondaryContainer" to "#283934", "surface" to "#111716", "background" to "#0D1210", "surfaceContainerLow" to "#18201E", "surfaceContainer" to "#1C2623", "surfaceContainerHighest" to "#25322E"),
        radius = mapOf("small" to 8.0f, "medium" to 16.0f, "large" to 24.0f),
    )
    state(
        "products",
        listOf(
            mapOf(
                "id" to "tea",
                "name" to "Sencha tea",
                "price" to 14,
                "was" to null,
                "likes" to 128,
                "left" to 24,
                "kind" to "Tea",
            ),
            mapOf(
                "id" to "cup",
                "name" to "Stoneware cup",
                "price" to 32,
                "was" to null,
                "likes" to 64,
                "left" to 9,
                "kind" to "Home",
            ),
            mapOf(
                "id" to "pot",
                "name" to "Iron teapot",
                "price" to 89,
                "was" to null,
                "likes" to 301,
                "left" to 12,
                "kind" to "Home",
            ),
            mapOf(
                "id" to "plant",
                "name" to "Tea plant",
                "price" to 26,
                "was" to null,
                "likes" to 97,
                "left" to 18,
                "kind" to "Tea",
            ),
        ),
    )
    state("cart", emptyMap<String, Any?>(), undoable = true)
    state("kind", "All")
    computed("shown", "products |> filter(kind == 'All' || it.kind == kind)")
    computed("count", "sum(products, cart[it.id] ?? 0)")
    computed("total", "sum(products, it.price * (cart[it.id] ?? 0))")
    content {
        scaffold {
            slot("topBar") {
                topBar("Kettle & Leaf") {
                    prop("subtitle", "Free delivery over \$50")
                    slot("actions") {
                        iconButton("undo", "Undo") {
                            prop("enabled", "{{canUndo}}")
                            onClick { undo() }
                        }
                    }
                }
            }
            slot("bottomBar") {
                row(spacing = 12, arrange = "spaceBetween") {
                    modifier("fillWidth" to true, "padding" to 16, "background" to "surfaceContainer")
                    column {
                        text(
                            "{{count == 0 ? 'Your cart is empty' : count + ' in your cart'}}",
                            style = "bodyMedium",
                            color = "onSurfaceVariant",
                        )
                        node("animatedNumber", "value" to "{{total}}", "format" to "currency", "style" to "titleLarge")
                    }
                    button("Check out", icon = "cart") {
                        prop("enabled", "{{count > 0}}")
                        onClick {
                            request(
                                "/orders",
                                "POST",
                                body = mapOf("cart" to "{{cart}}"),
                                then = {
                                    set("cart", emptyMap<String, Any?>())
                                    toast("Ordered. Thank you!")
                                },
                            )
                        }
                    }
                }
            }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                box(align = "bottomStart") {
                    id = "hero"
                    modifier("fillWidth" to true, "height" to 140, "radius" to "large")
                    image("picture:hills", "") { modifier("fill" to true) }
                    column(spacing = 2) {
                        modifier("padding" to 20)
                        text("First harvest", style = "headlineMedium", color = "#FFFFFF")
                        text("Fresh from the spring hills", style = "bodyMedium", color = "#E8F3EE")
                    }
                }
                chips("kind", listOf("All", "Tea", "Home"))
                grid(minCell = 150, spacing = 12) {
                    column(spacing = 6) {
                        repeat("shown", "p", "p.id")
                        modifier(
                            "fillWidth" to true,
                            "background" to "surfaceContainerLow",
                            "radius" to "medium",
                            "padding" to mapOf("bottom" to 12),
                        )
                        image("picture:{{p.id}}", "{{p.name}}") { modifier("fillWidth" to true, "height" to 118) }
                        column(spacing = 2) {
                            modifier("padding" to mapOf("horizontal" to 12), "fillWidth" to true)
                            text("{{p.name}}", style = "titleSmall") { prop("maxLines", 1) }
                            row(spacing = 6) {
                                text("{{currency(p.price)}}", style = "titleMedium", color = "primary")
                                text("{{currency(p.was ?? 0)}}", style = "bodySmall", color = "onSurfaceVariant") {
                                    prop("strike", true)
                                    visibleIf = "p.was != null"
                                }
                            }
                            text("Only {{p.left}} left", style = "labelMedium", color = "error") {
                                visibleIf = "p.left < 5"
                                animate = Motion(enter = "fade+expand", exit = "fade+expand", durationMs = 300, spring = false)
                            }
                        }
                        row(arrange = "spaceBetween") {
                            modifier("fillWidth" to true, "padding" to mapOf("start" to 4, "end" to 12))
                            button("{{p.likes}}", style = "text", icon = "heart") {
                                a11y = Accessibility(label = "Like {{p.name}}, {{p.likes}} likes")
                                onClick { increment("products[{{indexOf(products, it.id == p.id)}}].likes") }
                            }
                            iconButton("add", "Add {{p.name}} to the cart") {
                                prop("style", "filled")
                                onClick {
                                    increment("cart.{{p.id}}")
                                    action("haptic", "kind" to "tap")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun screen1() = document("trip") {
    theme = ThemeSpec(
        light = mapOf("primary" to "#2061AC", "primaryContainer" to "#D4E0ED", "secondaryContainer" to "#E6EAF0", "surface" to "#FAFBFC", "background" to "#F5F6F8", "surfaceContainerLow" to "#F1F3F6", "surfaceContainer" to "#EDF0F3", "surfaceContainerHighest" to "#EAEDF0"),
        dark = mapOf("primary" to "#8FBAEA", "primaryContainer" to "#25374B", "secondaryContainer" to "#293038", "surface" to "#121417", "background" to "#0D0F11", "surfaceContainerLow" to "#191C20", "surfaceContainer" to "#1D2125", "surfaceContainerHighest" to "#262B31"),
        radius = mapOf("small" to 10.0f, "medium" to 20.0f, "large" to 30.0f),
    )
    state("packed", listOf("Passport"))
    state("people", 2)
    state("list", listOf("Passport", "Rain jacket", "Walking shoes", "Camera"))
    content {
        column(scroll = true) {
            modifier("fillWidth" to true)
            box(align = "bottomStart") {
                modifier("fillWidth" to true, "height" to 230)
                image("picture:mountain", "Mountains above a lake at dawn") { modifier("fill" to true) }
                column(spacing = 2) {
                    modifier("padding" to 20)
                    text("Hunza Valley", style = "headlineLarge", color = "#FFFFFF")
                    text("14 to 18 May, 4 nights", style = "bodyLarge", color = "#E6EEF8")
                }
            }
            column(spacing = 20) {
                modifier("padding" to 20, "fillWidth" to true)
                row(spacing = 12) {
                    column(spacing = 4, align = "center") {
                        modifier("weight" to 1, "padding" to 12, "background" to "secondaryContainer", "radius" to "medium")
                        text("Morning", style = "labelMedium")
                        icon("lightMode", color = "primary")
                        text("9°", style = "titleMedium")
                    }
                    column(spacing = 4, align = "center") {
                        modifier("weight" to 1, "padding" to 12, "background" to "secondaryContainer", "radius" to "medium")
                        text("Noon", style = "labelMedium")
                        icon("lightMode", color = "primary")
                        text("18°", style = "titleMedium")
                    }
                    column(spacing = 4, align = "center") {
                        modifier("weight" to 1, "padding" to 12, "background" to "secondaryContainer", "radius" to "medium")
                        text("Night", style = "labelMedium")
                        icon("darkMode", color = "primary")
                        text("4°", style = "titleMedium")
                    }
                }
                row(arrange = "spaceBetween") {
                    modifier("fillWidth" to true)
                    text("Travellers", style = "titleMedium")
                    node("quantity", "bind" to "people", "min" to 1, "max" to 6)
                }
                text("Your plan", style = "titleMedium")
                node(
                    "timeline",
                    "items" to listOf(
                        mapOf(
                            "title" to "Flight to Gilgit",
                            "text" to "Window seats, {{people}} tickets",
                            "time" to "08:20",
                            "done" to true,
                        ),
                        mapOf(
                            "title" to "Drive to Karimabad",
                            "text" to "Two hours along the river",
                            "time" to "11:00",
                        ),
                        mapOf(
                            "title" to "Baltit Fort at sunset",
                            "text" to "Tickets are in your wallet",
                            "time" to "17:30",
                        ),
                    ),
                )
                card(style = "outlined", spacing = 8) {
                    modifier("fillWidth" to true)
                    row(arrange = "spaceBetween") {
                        modifier("fillWidth" to true)
                        text("Packing", style = "titleMedium")
                        text("{{size(packed)}} of {{size(list)}}", style = "labelLarge", color = "onSurfaceVariant")
                    }
                    node("progress", "value" to "{{size(packed) / size(list)}}", "style" to "linear") {
                        modifier("fillWidth" to true)
                    }
                    node("chips", "bind" to "packed", "options" to "{{list}}", "multiple" to true)
                    text("All packed. Have a great trip!", style = "bodyMedium", color = "primary") {
                        visibleIf = "size(packed) == size(list)"
                        animate = Motion(enter = "fade+expand", exit = "fade+expand", durationMs = 300, spring = false)
                    }
                }
            }
        }
    }
}

private fun screen2() = document("dashboard", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#2E489E", "primaryContainer" to "#D6DBEA", "secondaryContainer" to "#E7E8EF", "surface" to "#FBFBFC", "background" to "#F5F5F7", "ember" to "#C4501B", "surfaceContainerLow" to "#F2F3F5", "surfaceContainer" to "#EDEEF2", "surfaceContainerHighest" to "#EBECF0"),
        dark = mapOf("primary" to "#A8B6E6", "primaryContainer" to "#293047", "secondaryContainer" to "#2B2D36", "surface" to "#121316", "background" to "#0E0E11", "ember" to "#FFB38F", "surfaceContainerLow" to "#191B1F", "surfaceContainer" to "#1E1F24", "surfaceContainerHighest" to "#272930"),
        radius = mapOf("small" to 7.0f, "medium" to 14.0f, "large" to 21.0f),
    )
    state("range", "week")
    state("sort", mapOf("key" to "sales", "desc" to true))
    state(
        "data",
        mapOf("week" to listOf(12, 18, 9, 22, 31, 28, 35), "month" to listOf(80, 95, 120, 142)),
    )
    state(
        "rows",
        listOf(
            mapOf("city" to "Lahore", "sales" to 420),
            mapOf("city" to "Berlin", "sales" to 380),
            mapOf("city" to "Osaka", "sales" to 510),
            mapOf("city" to "Lagos", "sales" to 295),
        ),
    )
    content {
        scaffold {
            slot("topBar") {
                topBar("Dashboard") {
                    prop("subtitle", "Demo figures")
                    slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                }
            }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                node(
                    "segmented",
                    "bind" to "range",
                    "options" to listOf(
                        mapOf("label" to "Week", "value" to "week"),
                        mapOf("label" to "Month", "value" to "month"),
                    ),
                ) { modifier("maxWidth" to 320) }
                grid(minCell = 150, spacing = 12) {
                    card {
                        modifier("fillWidth" to true)
                        node("stat", "label" to "Orders", "value" to "{{sum(data[range])}}", "delta" to 0.124)
                    }
                    card {
                        modifier("fillWidth" to true)
                        node("stat", "label" to "Average", "value" to "{{round(avg(data[range]), 1)}}", "delta" to -0.031)
                    }
                    card {
                        modifier("fillWidth" to true)
                        node("gauge", "value" to 72, "label" to "Goal", "size" to 110)
                    }
                    card {
                        modifier("fillWidth" to true)
                        node(
                            "stat",
                            "label" to "Best",
                            "value" to "{{max(data[range])}}",
                            "caption" to "So far this {{range}}",
                        )
                    }
                }
                card(style = "outlined", spacing = 8) {
                    modifier("fillWidth" to true)
                    text("Orders", style = "titleMedium")
                    node(
                        "chart",
                        "kind" to "area",
                        "series" to listOf(
                            mapOf(
                                "name" to "Orders",
                                "values" to "{{data[range]}}",
                                "color" to "primary",
                            ),
                        ),
                        "labels" to "{{range == 'week' ? ['Mon','Tue','Wed','Thu','Fri','Sat','Sun'] : ['W1','W2','W3','W4']}}",
                        "height" to 180,
                    )
                }
                card(style = "outlined", spacing = 8) {
                    modifier("fillWidth" to true)
                    text("Share by city", style = "titleMedium")
                    node(
                        "chart",
                        "kind" to "donut",
                        "values" to "{{map(rows, it.sales)}}",
                        "labels" to "{{map(rows, it.city)}}",
                        "height" to 160,
                    )
                }
                node(
                    "table",
                    "columns" to listOf(
                        mapOf("key" to "city", "label" to "City", "sortable" to true),
                        mapOf(
                            "key" to "sales",
                            "label" to "Sales",
                            "align" to "end",
                            "sortable" to true,
                        ),
                    ),
                    "rows" to "{{rows}}",
                    "sortBind" to "sort",
                    "striped" to true,
                )
            }
        }
    }
}

private fun screen3() = document("signup", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#0E6E80", "primaryContainer" to "#D2EAEF", "secondaryContainer" to "#E5EEF0", "surface" to "#FAFCFC", "background" to "#F4F7F8", "ember" to "#C4501B", "surfaceContainerLow" to "#F1F5F6", "surfaceContainer" to "#ECF2F3", "surfaceContainerHighest" to "#EAF0F1"),
        dark = mapOf("primary" to "#6CDAEE", "primaryContainer" to "#22474E", "secondaryContainer" to "#283639", "surface" to "#111617", "background" to "#0D1112", "ember" to "#FFB38F", "surfaceContainerLow" to "#181F20", "surfaceContainer" to "#1C2426", "surfaceContainerHighest" to "#253032"),
        radius = mapOf("small" to 7.0f, "medium" to 14.0f, "large" to 21.0f),
    )
    state("form", mapOf("email" to "", "password" to "", "plan" to "free", "terms" to false))
    sensitive("form.password")
    machine("signup", "editing") {
        state("editing") { on("SUBMIT", "sending") }
        state("sending") {
            on("OK", "done")
            on("FAIL", "editing")
            entry {
                request(
                    "/signup",
                    "POST",
                    body = mapOf("email" to "{{form.email}}"),
                    then = { send("signup", "OK") },
                    catch = {
                        send("signup", "FAIL")
                        toast("Could not sign up: {{error.message}}")
                    },
                )
            }
        }
        state("done") { on("RESTART", "editing") }
    }
    content {
        scaffold {
            slot("topBar") {
                topBar("Sign up") {
                    prop("subtitle", "{{machine.signup}}")
                    slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                }
            }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                node(
                    "stepper",
                    "steps" to listOf("Details", "Sending", "Done"),
                    "current" to "{{machine.signup == 'done' ? 3 : machine.signup == 'sending' ? 1 : 0}}",
                )
                node("switch", "value" to "{{machine.signup}}") {
                    slot("done") {
                        node("emptyState", "title" to "Welcome, {{form.email}}", "icon" to "success") {
                            button("Start again", style = "tonal") { onClick { send("signup", "RESTART") } }
                        }
                    }
                    slot("default") {
                        form("details") {
                            modifier("fillWidth" to true, "maxWidth" to 480)
                            textField("form.email", "Email", kind = "email") {
                                rules(rule("required"), rule("email"))
                                modifier("fillWidth" to true)
                            }
                            textField("form.password", "Password", kind = "password") {
                                prop("helper", "{{size(form.password)}} of at least 8 characters")
                                rules(rule("required"), rule("minLength", "Use at least 8 characters", value = 8))
                                modifier("fillWidth" to true)
                            }
                            node(
                                "segmented",
                                "bind" to "form.plan",
                                "label" to "Plan",
                                "options" to listOf(
                                    mapOf("label" to "Free", "value" to "free"),
                                    mapOf("label" to "Pro", "value" to "pro"),
                                ),
                            )
                            node("banner", "text" to "Pro is billed yearly at {{currency(96)}}", "kind" to "info") {
                                visibleIf = "form.plan == 'pro'"
                                animate = Motion(enter = "fade+expand", exit = "fade+expand", durationMs = 300, spring = false)
                            }
                            node("checkbox", "bind" to "form.terms", "label" to "I accept the terms") {
                                rules(rule("required", "Please accept the terms"))
                            }
                            button("Create account") {
                                prop("loading", "{{machine.signup == 'sending'}}")
                                modifier("fillWidth" to true)
                                onClick { validate("details") { send("signup", "SUBMIT") } }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun screen4() = document("gallery", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#A02C54", "primaryContainer" to "#EBD6DD", "secondaryContainer" to "#EFE7E9", "surface" to "#FCFBFB", "background" to "#F7F5F6", "ember" to "#C4501B", "surfaceContainerLow" to "#F5F2F3", "surfaceContainer" to "#F2EDEF", "surfaceContainerHighest" to "#F0EBEC"),
        dark = mapOf("primary" to "#E7A7BD", "primaryContainer" to "#482833", "secondaryContainer" to "#372A2F", "surface" to "#161214", "background" to "#110E0F", "ember" to "#FFB38F", "surfaceContainerLow" to "#1F191B", "surfaceContainer" to "#251E20", "surfaceContainerHighest" to "#30272A"),
        radius = mapOf("small" to 7.0f, "medium" to 14.0f, "large" to 21.0f),
    )
    state("tab", 0)
    state("day", "2026-05-14")
    state("order", listOf("Espresso", "Flat white", "Cortado"), undoable = true)
    state("vote", null)
    state("plan", "pro")
    state("phone", "")
    state("tags", listOf("kotlin", "ui"))
    state("photo", null)
    state("range", emptyList<Any?>())
    state("answers", emptyMap<String, Any?>())
    state("sold", 1280)
    state("party", 0)
    state("tint", "#2A9D74")
    state("secret", "", sensitive = true)
    animation("tick", "{\"v\":\"5.7.4\",\"fr\":30,\"ip\":0,\"op\":90,\"w\":200,\"h\":200,\"nm\":\"Done\",\"ddd\":0,\"assets\":[],\"layers\":[{\"ty\":4,\"ind\":1,\"nm\":\"Tick\",\"ip\":0,\"op\":90,\"st\":0,\"ks\":{\"o\":{\"a\":0,\"k\":100},\"r\":{\"a\":0,\"k\":0},\"p\":{\"a\":0,\"k\":[100,100,0]},\"a\":{\"a\":0,\"k\":[0,0,0]},\"s\":{\"a\":0,\"k\":[100,100,100]}},\"shapes\":[{\"ty\":\"gr\",\"it\":[{\"ty\":\"sh\",\"ks\":{\"a\":0,\"k\":{\"c\":false,\"v\":[[-32,2],[-10,24],[34,-22]],\"i\":[[0,0],[0,0],[0,0]],\"o\":[[0,0],[0,0],[0,0]]}}},{\"ty\":\"st\",\"c\":{\"a\":0,\"k\":[1,1,1,1]},\"o\":{\"a\":0,\"k\":100},\"w\":{\"a\":0,\"k\":14},\"lc\":2,\"lj\":2},{\"ty\":\"tm\",\"s\":{\"a\":0,\"k\":0},\"e\":{\"a\":1,\"k\":[{\"t\":16,\"s\":[0],\"i\":{\"x\":[0.3],\"y\":[1]},\"o\":{\"x\":[0.4],\"y\":[0]}},{\"t\":34,\"s\":[100]}]},\"o\":{\"a\":0,\"k\":0},\"m\":1},{\"ty\":\"tr\",\"p\":{\"a\":0,\"k\":[0,0]},\"a\":{\"a\":0,\"k\":[0,0]},\"s\":{\"a\":0,\"k\":[100,100]},\"r\":{\"a\":0,\"k\":0},\"o\":{\"a\":0,\"k\":100}}]}]},{\"ty\":4,\"ind\":2,\"nm\":\"Disc\",\"ip\":0,\"op\":90,\"st\":0,\"ks\":{\"o\":{\"a\":0,\"k\":100},\"r\":{\"a\":0,\"k\":0},\"p\":{\"a\":0,\"k\":[100,100,0]},\"a\":{\"a\":0,\"k\":[0,0,0]},\"s\":{\"a\":1,\"k\":[{\"t\":0,\"s\":[0,0,100],\"i\":{\"x\":[0.3,0.3,0.3],\"y\":[1,1,1]},\"o\":{\"x\":[0.4,0.4,0.4],\"y\":[0,0,0]}},{\"t\":14,\"s\":[112,112,100],\"i\":{\"x\":[0.3,0.3,0.3],\"y\":[1,1,1]},\"o\":{\"x\":[0.4,0.4,0.4],\"y\":[0,0,0]}},{\"t\":22,\"s\":[100,100,100]}]}},\"shapes\":[{\"ty\":\"gr\",\"it\":[{\"ty\":\"el\",\"p\":{\"a\":0,\"k\":[0,0]},\"s\":{\"a\":0,\"k\":[150,150]}},{\"ty\":\"fl\",\"c\":{\"a\":0,\"k\":[0.165,0.616,0.455,1]},\"o\":{\"a\":0,\"k\":100},\"r\":1},{\"ty\":\"tr\",\"p\":{\"a\":0,\"k\":[0,0]},\"a\":{\"a\":0,\"k\":[0,0]},\"s\":{\"a\":0,\"k\":[100,100]},\"r\":{\"a\":0,\"k\":0},\"o\":{\"a\":0,\"k\":100}}]}]}]}")
    content {
        scaffold {
            slot("topBar") {
                topBar("Component gallery") {
                    prop("subtitle", "A sample of the 109 components")
                    slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                }
            }
            tabs("tab", listOf("Input", "Show", "Charts")) {
                column(spacing = 20, scroll = true) {
                    modifier("padding" to 16, "fillWidth" to true)
                    node(
                        "calendar",
                        "bind" to "day",
                        "marks" to listOf("2026-05-03", mapOf("date" to "2026-05-20", "color" to "ember")),
                    )
                    text("Hold and drag to reorder", style = "titleSmall")
                    reorderable("order", spacing = 8) {
                        row(arrange = "spaceBetween") {
                            repeat("order", "item", "item")
                            modifier("fillWidth" to true, "padding" to 12, "background" to "secondaryContainer", "radius" to 12)
                            text("{{index + 1}}. {{item}}")
                            icon("drag")
                        }
                    }
                    node(
                        "poll",
                        "bind" to "vote",
                        "label" to "Best brew?",
                        "options" to listOf(
                            mapOf("label" to "Filter", "votes" to 41),
                            mapOf("label" to "Espresso", "votes" to 58),
                        ),
                    )
                    node(
                        "choiceCards",
                        "bind" to "plan",
                        "label" to "Plan",
                        "options" to listOf(
                            mapOf(
                                "label" to "Free",
                                "value" to "free",
                                "description" to "For trying things out",
                                "trailing" to "\$0",
                            ),
                            mapOf(
                                "label" to "Pro",
                                "value" to "pro",
                                "description" to "For teams",
                                "icon" to "trophy",
                                "trailing" to "\$12",
                            ),
                        ),
                    )
                    node("maskedField", "bind" to "phone", "label" to "Phone", "mask" to "(###) ###-####") {
                        modifier("fillWidth" to true)
                    }
                    node("tagsInput", "bind" to "tags", "label" to "Tags")
                    node(
                        "filePicker",
                        "url" to "/photos",
                        "bind" to "photo",
                        "label" to "Photo",
                        "text" to "Add a photo",
                        "accept" to "image/*",
                        "maxBytes" to 5000000,
                        "offline" to true,
                    ) {
                        modifier("fillWidth" to true)
                        on("change") { whenever("value.name") { toast("Received {{value.name}}") } }
                    }
                    node("dateRange", "bind" to "range", "label" to "Stay") { modifier("fillWidth" to true) }
                    node("colorPicker", "bind" to "tint", "label" to "Color", "custom" to true)
                    textField("secret", "Password", kind = "password") { modifier("fillWidth" to true) }
                    node("passwordStrength", "bind" to "secret") { modifier("fillWidth" to true) }
                    node(
                        "matrix",
                        "bind" to "answers",
                        "label" to "How was it?",
                        "rows" to listOf("Speed", "Taste"),
                        "options" to listOf("Poor", "Fine", "Great"),
                    ) { modifier("fillWidth" to true) }
                    node("slideToConfirm", "text" to "Slide to order") {
                        on("confirm") {
                            increment("party")
                            toast("Ordered")
                        }
                    }
                    node("holdButton", "text" to "Hold to clear") {
                        on("confirm") {
                            action(
                                "confirm",
                                "title" to "Clear the tags?",
                                "text" to "You cannot undo this.",
                                "ok" to "Clear",
                                "danger" to true,
                                "do" to listOf(
                                    mapOf(
                                        "do" to "set",
                                        "args" to mapOf("path" to "tags", "value" to emptyList<Any?>()),
                                    ),
                                ),
                            )
                        }
                    }
                    node("confetti", "trigger" to "{{party}}", "height" to 160)
                    node("lottie", "name" to "tick", "alt" to "Done") {
                        modifier("size" to 120)
                        fallback { icon("check", color = "Done") }
                    }
                }
                column(spacing = 20, scroll = true) {
                    modifier("padding" to 16, "fillWidth" to true)
                    row(spacing = 16) {
                        node("animatedNumber", "value" to "{{sold}}", "format" to "currency", "decimals" to 0)
                        button("Sell") { onClick { increment("sold", 250) } }
                        node(
                            "menu",
                            "alt" to "More",
                            "items" to listOf(
                                mapOf("label" to "Share", "value" to "share", "icon" to "share"),
                                mapOf("divider" to true),
                                mapOf(
                                    "label" to "Reset",
                                    "value" to "reset",
                                    "icon" to "refresh",
                                    "danger" to true,
                                ),
                            ),
                        ) {
                            on("select") {
                                whenever(
                                    "value == 'reset'",
                                    otherwise = { share("Weft gallery") },
                                    then = { set("sold", 1280) },
                                )
                            }
                        }
                    }
                    row(spacing = 16) {
                        qrCode("https://a2ui.org", alt = "Link to a2ui.org", size = 120)
                        column(spacing = 8) {
                            node("status", "text" to "All systems normal", "kind" to "success")
                            node(
                                "avatarGroup",
                                "items" to listOf(
                                    "Ada Lovelace",
                                    "Alan Turing",
                                    "Grace Hopper",
                                    "Edsger D",
                                    "Barbara L",
                                    "Ken T",
                                ),
                            )
                            node("tooltip", "text" to "Hello from the server") {
                                text("Hold me for a tip", color = "primary")
                            }
                        }
                    }
                    node("chatBubble", "text" to "Is the table still free?", "name" to "Sam", "caption" to "09:41")
                    node("chatBubble", "text" to "Yes, until eight.", "mine" to true, "caption" to "Read")
                    node("flipCard") {
                        modifier("fillWidth" to true)
                        slot("front") {
                            box(align = "center") {
                                modifier("fillWidth" to true, "height" to 90, "background" to "primaryContainer")
                                text("Tap to flip", style = "titleMedium")
                            }
                        }
                        slot("back") {
                            box(align = "center") {
                                modifier("fillWidth" to true, "height" to 90, "background" to "secondaryContainer")
                                text("The other side", style = "titleMedium")
                            }
                        }
                    }
                    node(
                        "quote",
                        "text" to "Simple things should be simple, complex things should be possible.",
                        "author" to "Alan Kay",
                    )
                    node(
                        "keyValues",
                        "items" to listOf(
                            mapOf("label" to "Subtotal", "value" to "\$46.50"),
                            mapOf("label" to "Total", "value" to "\$51.15", "bold" to true),
                        ),
                    )
                    node(
                        "tree",
                        "items" to listOf(
                            mapOf(
                                "label" to "src",
                                "icon" to "folder",
                                "children" to listOf(
                                    mapOf("label" to "Main.kt"),
                                    mapOf(
                                        "label" to "ui",
                                        "icon" to "folder",
                                        "children" to listOf(
                                            mapOf(
                                                "label" to "App.kt",
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                            mapOf("label" to "README.md"),
                        ),
                    )
                    node("bulletList", "icon" to "check", "items" to listOf("Works offline", "Signed screens"))
                    node("video", "url" to "https://example.com/tour.mp4", "title" to "Product tour")
                    node("typewriter", "text" to "Typed one character at a time.")
                }
                column(spacing = 24, scroll = true) {
                    modifier("padding" to 16, "fillWidth" to true)
                    node(
                        "heatmap",
                        "rows" to listOf("Mon", "Tue", "Wed"),
                        "columns" to listOf("6", "9", "12", "15", "18"),
                        "values" to listOf(listOf(1, 4, 9, 6, 2), listOf(2, 7, 8, 5, 3), listOf(0, 3, 10, 9, 4)),
                    )
                    node(
                        "radar",
                        "labels" to listOf("Speed", "Range", "Comfort", "Price", "Safety"),
                        "series" to listOf(
                            mapOf("name" to "A", "values" to listOf(8, 6, 7, 5, 9)),
                            mapOf("name" to "B", "values" to listOf(5, 9, 6, 8, 6)),
                        ),
                    )
                    node(
                        "candlestick",
                        "height" to 160,
                        "items" to listOf(
                            mapOf("open" to 20, "high" to 24, "low" to 19, "close" to 23),
                            mapOf("open" to 23, "high" to 25, "low" to 21, "close" to 22),
                            mapOf("open" to 22, "high" to 28, "low" to 22, "close" to 27),
                            mapOf("open" to 27, "high" to 29, "low" to 24, "close" to 25),
                            mapOf("open" to 25, "high" to 31, "low" to 25, "close" to 30),
                        ),
                    )
                    node(
                        "scatter",
                        "xLabel" to "Price",
                        "yLabel" to "Rating",
                        "points" to listOf(
                            mapOf("x" to 0, "y" to 0, "size" to 4),
                            mapOf("x" to 7, "y" to 11, "size" to 5),
                            mapOf("x" to 14, "y" to 5, "size" to 6),
                            mapOf("x" to 21, "y" to 16, "size" to 7),
                            mapOf("x" to 5, "y" to 10, "size" to 8),
                            mapOf("x" to 12, "y" to 4, "size" to 9),
                            mapOf("x" to 19, "y" to 15, "size" to 10),
                            mapOf("x" to 3, "y" to 9, "size" to 4),
                            mapOf("x" to 10, "y" to 3, "size" to 5),
                            mapOf("x" to 17, "y" to 14, "size" to 6),
                            mapOf("x" to 1, "y" to 8, "size" to 7),
                            mapOf("x" to 8, "y" to 2, "size" to 8),
                            mapOf("x" to 15, "y" to 13, "size" to 9),
                            mapOf("x" to 22, "y" to 7, "size" to 10),
                            mapOf("x" to 6, "y" to 1, "size" to 4),
                            mapOf("x" to 13, "y" to 12, "size" to 5),
                            mapOf("x" to 20, "y" to 6, "size" to 6),
                            mapOf("x" to 4, "y" to 0, "size" to 7),
                            mapOf("x" to 11, "y" to 11, "size" to 8),
                            mapOf("x" to 18, "y" to 5, "size" to 9),
                            mapOf("x" to 2, "y" to 16, "size" to 10),
                            mapOf("x" to 9, "y" to 10, "size" to 4),
                            mapOf("x" to 16, "y" to 4, "size" to 5),
                            mapOf("x" to 0, "y" to 15, "size" to 6),
                        ),
                    )
                    node("funnel", "labels" to listOf("Visited", "Added", "Paid"), "values" to listOf(1200, 430, 180))
                }
            }
        }
    }
}

private fun screen5() = document("server") {
    theme = ThemeSpec(
        light = mapOf("primary" to "#AF461D", "primaryContainer" to "#EEDBD3", "secondaryContainer" to "#F0E8E6", "surface" to "#FCFBFA", "background" to "#F8F5F4", "surfaceContainerLow" to "#F6F2F1", "surfaceContainer" to "#F3EEED", "surfaceContainerHighest" to "#F0ECEA"),
        dark = mapOf("primary" to "#ECA88D", "primaryContainer" to "#4C2F24", "secondaryContainer" to "#382D29", "surface" to "#171312", "background" to "#110E0D", "surfaceContainerLow" to "#201A18", "surfaceContainer" to "#251F1D", "surfaceContainerHighest" to "#312926"),
        radius = mapOf("small" to 7.0f, "medium" to 14.0f, "large" to 21.0f),
    )
    source("tasks", "/tasks")
    meta(
        "replies" to mapOf(
            "GET /tasks" to listOf(
                mapOf("id" to 1, "title" to "Water the plants"),
                mapOf("id" to 2, "title" to "Call the bank"),
            ),
            "POST /done" to mapOf("ok" to true),
        ),
    )
    content {
        column(spacing = 12, scroll = true) {
            modifier("padding" to 24, "fillWidth" to true)
            text("Tasks", style = "headlineMedium")
            text(
                "The playground never uses the network. It answers with \"replies\" from \"meta\".",
                style = "bodyMedium",
            )
            node("progress") { visibleIf = "source.tasks.loading" }
            card(style = "outlined") {
                repeat("tasks", "task", "task.id")
                row(arrange = "spaceBetween") {
                    modifier("fillWidth" to true)
                    text("{{task.title}}")
                    button("Done", style = "text") {
                        onClick {
                            request(
                                "/done",
                                "POST",
                                body = mapOf("id" to "{{task.id}}"),
                                then = {
                                    removeWhere("tasks", "it.id == task.id")
                                    toast("Well done")
                                },
                            )
                        }
                    }
                }
            }
            text("All done") { visibleIf = "source.tasks.loaded && tasks.size == 0" }
        }
    }
}

private fun screen6() = document("hello") {
    theme = ThemeSpec(
        light = mapOf("primary" to "#703A92", "primaryContainer" to "#E2D8E8", "secondaryContainer" to "#EBE7EE", "surface" to "#FBFBFC", "background" to "#F6F5F7", "surfaceContainerLow" to "#F4F2F5", "surfaceContainer" to "#F0EEF2", "surfaceContainerHighest" to "#EEEBEF"),
        dark = mapOf("primary" to "#CCAEDF", "primaryContainer" to "#3B2C44", "secondaryContainer" to "#312C35", "surface" to "#151316", "background" to "#100E11", "surfaceContainerLow" to "#1D1A1E", "surfaceContainer" to "#221F24", "surfaceContainerHighest" to "#2C282F"),
        radius = mapOf("small" to 6.0f, "medium" to 12.0f, "large" to 18.0f),
    )
    state("name", "")
    state("likes", 128)
    content {
        column(spacing = 16, scroll = true) {
            modifier("padding" to 24, "fillWidth" to true)
            text("Hello{{name ? ', ' + name : ''}}", style = "headlineMedium")
            text("This whole screen is JSON. Change something in the editor and watch.")
            textField("name", "Your name")
            row(spacing = 12) {
                button("Like", icon = "heart") { onClick { increment("likes") } }
                text("{{likes |> compact}} likes")
            }
            card(spacing = 8) {
                visibleIf = "likes > 130"
                text("Popular!", style = "titleMedium")
                text("This card appears after three likes, with no code in the app.")
            }
        }
    }
}

private fun screen7() = document("home", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#0B6E4F", "primaryContainer" to "#CDEFE0", "secondaryContainer" to "#E3EFE9", "surface" to "#FBFDFB", "background" to "#F4F8F5", "ember" to "#C4501B"),
        dark = mapOf("primary" to "#7FDBB6", "primaryContainer" to "#0B4A36", "secondaryContainer" to "#24352D", "surface" to "#101613", "background" to "#0B100E", "ember" to "#FFB38F"),
    )
    state(
        "demos",
        listOf(
            mapOf(
                "route" to "shop",
                "title" to "Shop",
                "text" to "Optimistic updates, undo, offline queue",
                "icon" to "cart",
            ),
            mapOf(
                "route" to "signup",
                "title" to "Sign up",
                "text" to "Validation, state machine, sensitive data",
                "icon" to "person",
            ),
            mapOf(
                "route" to "dashboard",
                "title" to "Dashboard",
                "text" to "Charts, adaptive grid, sortable table",
                "icon" to "star",
            ),
            mapOf(
                "route" to "gallery",
                "title" to "Component gallery",
                "text" to "Calendar, reordering, polls, charts and more",
                "icon" to "palette",
            ),
            mapOf(
                "route" to "agent",
                "title" to "AI agent form",
                "text" to "An A2UI 1.0 surface with live checks",
                "icon" to "chat",
            ),
            mapOf(
                "route" to "stream",
                "title" to "Live stream",
                "text" to "A screen that builds itself token by token",
                "icon" to "forward",
            ),
        ),
    )
    experiment("greeting", "plain" to 50, "warm" to 50)
    strings(
        "en",
        "demos.one" to "{count} demo, all sent by the server",
        "demos.other" to "{count} demos, all sent by the server",
    )
    content {
        scaffold {
            slot("topBar") {
                topBar("Weft") {
                    slot("actions") {
                        iconButton("darkMode", "Switch between light and dark") {
                            onClick { setTheme("{{env.dark ? 'light' : 'dark'}}") }
                        }
                    }
                }
            }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                box(align = "bottomStart") {
                    modifier(
                        "fillWidth" to true,
                        "height" to 150,
                        "radius" to 24,
                        "padding" to 20,
                        "background" to mapOf("colors" to listOf("#0B6E4F", "#12324A"), "angle" to 25),
                    )
                    column(spacing = 4) {
                        text(
                            "{{exp.greeting == 'warm' ? 'Good to see you' : 'Hello'}}",
                            style = "headlineMedium",
                            color = "#FFFFFF",
                        )
                        text("{{t('demos', {count: demos.size})}}", style = "bodyLarge", color = "#D8F0E6")
                    }
                }
                grid(minCell = 280, spacing = 12) {
                    card(style = "outlined") {
                        id = "card"
                        repeat("demos", "demo", "demo.route")
                        onClick { navigate("{{demo.route}}") }
                        node("listItem", "title" to "{{demo.title}}", "subtitle" to "{{demo.text}}") {
                            slot("leading") { icon("{{demo.icon}}", color = "primary") }
                            slot("trailing") { icon("chevron") }
                        }
                    }
                }
            }
        }
    }
}

private fun screen8() = document("shop", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#0B6E4F", "primaryContainer" to "#CDEFE0", "secondaryContainer" to "#E3EFE9", "surface" to "#FBFDFB", "background" to "#F4F8F5", "ember" to "#C4501B"),
        dark = mapOf("primary" to "#7FDBB6", "primaryContainer" to "#0B4A36", "secondaryContainer" to "#24352D", "surface" to "#101613", "background" to "#0B100E", "ember" to "#FFB38F"),
    )
    state(
        "items",
        listOf(
            mapOf("id" to "tea", "name" to "Sencha tea", "price" to 14.5, "likes" to 128),
            mapOf("id" to "cup", "name" to "Stoneware cup", "price" to 32, "likes" to 64),
            mapOf("id" to "pot", "name" to "Cast iron pot", "price" to 89, "likes" to 301),
        ),
    )
    state("cart", mapOf("tea" to 1, "cup" to 0, "pot" to 0), persist = true, undoable = true)
    state("query", "")
    computed("visible", "items |> filter(contains(it.name, query))")
    computed("total", "sum(items, it.price * (cart[it.id] ?? 0))")
    content {
        scaffold {
            slot("topBar") {
                topBar("Shop") {
                    prop("subtitle", "{{currency(total)}}")
                    slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                    slot("actions") {
                        row {
                            iconButton("undo", "Undo") {
                                prop("enabled", "{{canUndo}}")
                                onClick { undo() }
                            }
                            iconButton("redo", "Redo") {
                                prop("enabled", "{{canRedo}}")
                                onClick { redo() }
                            }
                        }
                    }
                }
            }
            column(spacing = 12, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                node("search", "bind" to "query", "placeholder" to "Search items") { modifier("fillWidth" to true) }
                card(style = "outlined", spacing = 8) {
                    repeat("visible", "product", "product.id")
                    modifier("fillWidth" to true)
                    row(spacing = 12) {
                        node("avatar", "name" to "{{product.name}}")
                        column {
                            modifier("weight" to 1)
                            text("{{product.name}}", style = "titleMedium")
                            text("{{currency(product.price)}}", color = "onSurfaceVariant")
                        }
                        node("quantity", "bind" to "cart.{{product.id}}", "max" to 9)
                    }
                    row(spacing = 8) {
                        button("{{product.likes}} likes", style = "tonal", icon = "heart") {
                            onClick {
                                optimistic(
                                    apply = { increment("items[{{indexOf(items, it.id == product.id)}}].likes") },
                                    commit = { request("/like/{{product.id}}", "POST", queueOffline = true) },
                                )
                            }
                        }
                        button("Like, then fail", style = "text") {
                            onClick {
                                optimistic(
                                    apply = { increment("items[{{indexOf(items, it.id == product.id)}}].likes") },
                                    commit = { request("/fail", "POST") },
                                    catch = { toast("The server said no, so the like was taken back") },
                                )
                            }
                        }
                    }
                }
                button("Order for {{currency(total)}}", icon = "cart") {
                    prop("enabled", "{{total > 0}}")
                    modifier("fillWidth" to true)
                    onClick {
                        request(
                            "/orders",
                            "POST",
                            body = mapOf("cart" to "{{cart}}"),
                            queueOffline = true,
                            then = {
                                toast("{{result.queued ? 'Saved. It will be sent when you are online.' : 'Ordered. Thank you!'}}")
                            },
                            catch = { toast("The order did not go through") },
                        )
                    }
                }
                node("emptyState", "title" to "Nothing matches", "text" to "Try another word", "icon" to "search") {
                    visibleIf = "isEmpty(visible)"
                }
            }
        }
    }
}

private fun screen9() = document("signup", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#0B6E4F", "primaryContainer" to "#CDEFE0", "secondaryContainer" to "#E3EFE9", "surface" to "#FBFDFB", "background" to "#F4F8F5", "ember" to "#C4501B"),
        dark = mapOf("primary" to "#7FDBB6", "primaryContainer" to "#0B4A36", "secondaryContainer" to "#24352D", "surface" to "#101613", "background" to "#0B100E", "ember" to "#FFB38F"),
    )
    state("form", mapOf("email" to "", "password" to "", "plan" to "free", "terms" to false))
    sensitive("form.password")
    machine("signup", "editing") {
        state("editing") { on("SUBMIT", "sending") }
        state("sending") {
            on("OK", "done")
            on("FAIL", "editing")
            entry {
                request(
                    "/signup",
                    "POST",
                    body = mapOf("email" to "{{form.email}}"),
                    then = { send("signup", "OK") },
                    catch = {
                        send("signup", "FAIL")
                        toast("Could not sign up: {{error.message}}")
                    },
                )
            }
        }
        state("done") { on("RESTART", "editing") }
    }
    content {
        scaffold {
            slot("topBar") {
                topBar("Sign up") {
                    prop("subtitle", "{{machine.signup}}")
                    slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                }
            }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                node(
                    "stepper",
                    "steps" to listOf("Details", "Sending", "Done"),
                    "current" to "{{machine.signup == 'done' ? 3 : machine.signup == 'sending' ? 1 : 0}}",
                )
                node("switch", "value" to "{{machine.signup}}") {
                    slot("done") {
                        node("emptyState", "title" to "Welcome, {{form.email}}", "icon" to "success") {
                            button("Start again", style = "tonal") { onClick { send("signup", "RESTART") } }
                        }
                    }
                    slot("default") {
                        form("details") {
                            modifier("fillWidth" to true, "maxWidth" to 480)
                            textField("form.email", "Email", kind = "email") {
                                rules(rule("required"), rule("email"))
                                modifier("fillWidth" to true)
                            }
                            textField("form.password", "Password", kind = "password") {
                                prop("helper", "{{size(form.password)}} of at least 8 characters")
                                rules(rule("required"), rule("minLength", "Use at least 8 characters", value = 8))
                                modifier("fillWidth" to true)
                            }
                            node(
                                "segmented",
                                "bind" to "form.plan",
                                "label" to "Plan",
                                "options" to listOf(
                                    mapOf("label" to "Free", "value" to "free"),
                                    mapOf("label" to "Pro", "value" to "pro"),
                                ),
                            )
                            node("banner", "text" to "Pro is billed yearly at {{currency(96)}}", "kind" to "info") {
                                visibleIf = "form.plan == 'pro'"
                                animate = Motion(enter = "fade+expand", exit = "fade+expand", durationMs = 300, spring = false)
                            }
                            node("checkbox", "bind" to "form.terms", "label" to "I accept the terms") {
                                rules(rule("required", "Please accept the terms"))
                            }
                            button("Create account") {
                                prop("loading", "{{machine.signup == 'sending'}}")
                                modifier("fillWidth" to true)
                                onClick { validate("details") { send("signup", "SUBMIT") } }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun screen10() = document("dashboard", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#0B6E4F", "primaryContainer" to "#CDEFE0", "secondaryContainer" to "#E3EFE9", "surface" to "#FBFDFB", "background" to "#F4F8F5", "ember" to "#C4501B"),
        dark = mapOf("primary" to "#7FDBB6", "primaryContainer" to "#0B4A36", "secondaryContainer" to "#24352D", "surface" to "#101613", "background" to "#0B100E", "ember" to "#FFB38F"),
    )
    state("range", "week")
    state("sort", mapOf("key" to "sales", "desc" to true))
    state(
        "data",
        mapOf("week" to listOf(12, 18, 9, 22, 31, 28, 35), "month" to listOf(80, 95, 120, 142)),
    )
    state(
        "rows",
        listOf(
            mapOf("city" to "Lahore", "sales" to 420),
            mapOf("city" to "Berlin", "sales" to 380),
            mapOf("city" to "Osaka", "sales" to 510),
            mapOf("city" to "Lagos", "sales" to 295),
        ),
    )
    content {
        scaffold {
            slot("topBar") {
                topBar("Dashboard") {
                    prop("subtitle", "Demo figures")
                    slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                }
            }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                node(
                    "segmented",
                    "bind" to "range",
                    "options" to listOf(
                        mapOf("label" to "Week", "value" to "week"),
                        mapOf("label" to "Month", "value" to "month"),
                    ),
                ) { modifier("maxWidth" to 320) }
                grid(minCell = 150, spacing = 12) {
                    card {
                        modifier("fillWidth" to true)
                        node("stat", "label" to "Orders", "value" to "{{sum(data[range])}}", "delta" to 0.124)
                    }
                    card {
                        modifier("fillWidth" to true)
                        node("stat", "label" to "Average", "value" to "{{round(avg(data[range]), 1)}}", "delta" to -0.031)
                    }
                    card {
                        modifier("fillWidth" to true)
                        node("gauge", "value" to 72, "label" to "Goal", "size" to 110)
                    }
                    card {
                        modifier("fillWidth" to true)
                        node(
                            "stat",
                            "label" to "Best",
                            "value" to "{{max(data[range])}}",
                            "caption" to "So far this {{range}}",
                        )
                    }
                }
                card(style = "outlined", spacing = 8) {
                    modifier("fillWidth" to true)
                    text("Orders", style = "titleMedium")
                    node(
                        "chart",
                        "kind" to "area",
                        "series" to listOf(
                            mapOf(
                                "name" to "Orders",
                                "values" to "{{data[range]}}",
                                "color" to "primary",
                            ),
                        ),
                        "labels" to "{{range == 'week' ? ['Mon','Tue','Wed','Thu','Fri','Sat','Sun'] : ['W1','W2','W3','W4']}}",
                        "height" to 180,
                    )
                }
                card(style = "outlined", spacing = 8) {
                    modifier("fillWidth" to true)
                    text("Share by city", style = "titleMedium")
                    node(
                        "chart",
                        "kind" to "donut",
                        "values" to "{{map(rows, it.sales)}}",
                        "labels" to "{{map(rows, it.city)}}",
                        "height" to 160,
                    )
                }
                node(
                    "table",
                    "columns" to listOf(
                        mapOf("key" to "city", "label" to "City", "sortable" to true),
                        mapOf(
                            "key" to "sales",
                            "label" to "Sales",
                            "align" to "end",
                            "sortable" to true,
                        ),
                    ),
                    "rows" to "{{rows}}",
                    "sortBind" to "sort",
                    "striped" to true,
                )
            }
        }
    }
}

private fun screen11() = document("gallery", revision = 1) {
    theme = ThemeSpec(
        light = mapOf("primary" to "#0B6E4F", "primaryContainer" to "#CDEFE0", "secondaryContainer" to "#E3EFE9", "surface" to "#FBFDFB", "background" to "#F4F8F5", "ember" to "#C4501B"),
        dark = mapOf("primary" to "#7FDBB6", "primaryContainer" to "#0B4A36", "secondaryContainer" to "#24352D", "surface" to "#101613", "background" to "#0B100E", "ember" to "#FFB38F"),
    )
    state("tab", 0)
    state("day", "2026-05-14")
    state("order", listOf("Espresso", "Flat white", "Cortado"), undoable = true)
    state("vote", null)
    state("plan", "pro")
    state("phone", "")
    state("tags", listOf("kotlin", "ui"))
    state("photo", null)
    state("range", emptyList<Any?>())
    state("answers", emptyMap<String, Any?>())
    state("sold", 1280)
    state("party", 0)
    state("tint", "#2A9D74")
    state("secret", "", sensitive = true)
    animation("tick", "{\"v\":\"5.7.4\",\"fr\":30,\"ip\":0,\"op\":90,\"w\":200,\"h\":200,\"nm\":\"Done\",\"ddd\":0,\"assets\":[],\"layers\":[{\"ty\":4,\"ind\":1,\"nm\":\"Tick\",\"ip\":0,\"op\":90,\"st\":0,\"ks\":{\"o\":{\"a\":0,\"k\":100},\"r\":{\"a\":0,\"k\":0},\"p\":{\"a\":0,\"k\":[100,100,0]},\"a\":{\"a\":0,\"k\":[0,0,0]},\"s\":{\"a\":0,\"k\":[100,100,100]}},\"shapes\":[{\"ty\":\"gr\",\"it\":[{\"ty\":\"sh\",\"ks\":{\"a\":0,\"k\":{\"c\":false,\"v\":[[-32,2],[-10,24],[34,-22]],\"i\":[[0,0],[0,0],[0,0]],\"o\":[[0,0],[0,0],[0,0]]}}},{\"ty\":\"st\",\"c\":{\"a\":0,\"k\":[1,1,1,1]},\"o\":{\"a\":0,\"k\":100},\"w\":{\"a\":0,\"k\":14},\"lc\":2,\"lj\":2},{\"ty\":\"tm\",\"s\":{\"a\":0,\"k\":0},\"e\":{\"a\":1,\"k\":[{\"t\":16,\"s\":[0],\"i\":{\"x\":[0.3],\"y\":[1]},\"o\":{\"x\":[0.4],\"y\":[0]}},{\"t\":34,\"s\":[100]}]},\"o\":{\"a\":0,\"k\":0},\"m\":1},{\"ty\":\"tr\",\"p\":{\"a\":0,\"k\":[0,0]},\"a\":{\"a\":0,\"k\":[0,0]},\"s\":{\"a\":0,\"k\":[100,100]},\"r\":{\"a\":0,\"k\":0},\"o\":{\"a\":0,\"k\":100}}]}]},{\"ty\":4,\"ind\":2,\"nm\":\"Disc\",\"ip\":0,\"op\":90,\"st\":0,\"ks\":{\"o\":{\"a\":0,\"k\":100},\"r\":{\"a\":0,\"k\":0},\"p\":{\"a\":0,\"k\":[100,100,0]},\"a\":{\"a\":0,\"k\":[0,0,0]},\"s\":{\"a\":1,\"k\":[{\"t\":0,\"s\":[0,0,100],\"i\":{\"x\":[0.3,0.3,0.3],\"y\":[1,1,1]},\"o\":{\"x\":[0.4,0.4,0.4],\"y\":[0,0,0]}},{\"t\":14,\"s\":[112,112,100],\"i\":{\"x\":[0.3,0.3,0.3],\"y\":[1,1,1]},\"o\":{\"x\":[0.4,0.4,0.4],\"y\":[0,0,0]}},{\"t\":22,\"s\":[100,100,100]}]}},\"shapes\":[{\"ty\":\"gr\",\"it\":[{\"ty\":\"el\",\"p\":{\"a\":0,\"k\":[0,0]},\"s\":{\"a\":0,\"k\":[150,150]}},{\"ty\":\"fl\",\"c\":{\"a\":0,\"k\":[0.165,0.616,0.455,1]},\"o\":{\"a\":0,\"k\":100},\"r\":1},{\"ty\":\"tr\",\"p\":{\"a\":0,\"k\":[0,0]},\"a\":{\"a\":0,\"k\":[0,0]},\"s\":{\"a\":0,\"k\":[100,100]},\"r\":{\"a\":0,\"k\":0},\"o\":{\"a\":0,\"k\":100}}]}]}]}")
    content {
        scaffold {
            slot("topBar") {
                topBar("Component gallery") {
                    prop("subtitle", "A sample of the 109 components")
                    slot("leading") { iconButton("back", "Back") { onClick { back() } } }
                }
            }
            tabs("tab", listOf("Input", "Show", "Charts")) {
                column(spacing = 20, scroll = true) {
                    modifier("padding" to 16, "fillWidth" to true)
                    node(
                        "calendar",
                        "bind" to "day",
                        "marks" to listOf("2026-05-03", mapOf("date" to "2026-05-20", "color" to "ember")),
                    )
                    text("Hold and drag to reorder", style = "titleSmall")
                    reorderable("order", spacing = 8) {
                        row(arrange = "spaceBetween") {
                            repeat("order", "item", "item")
                            modifier("fillWidth" to true, "padding" to 12, "background" to "secondaryContainer", "radius" to 12)
                            text("{{index + 1}}. {{item}}")
                            icon("drag")
                        }
                    }
                    node(
                        "poll",
                        "bind" to "vote",
                        "label" to "Best brew?",
                        "options" to listOf(
                            mapOf("label" to "Filter", "votes" to 41),
                            mapOf("label" to "Espresso", "votes" to 58),
                        ),
                    )
                    node(
                        "choiceCards",
                        "bind" to "plan",
                        "label" to "Plan",
                        "options" to listOf(
                            mapOf(
                                "label" to "Free",
                                "value" to "free",
                                "description" to "For trying things out",
                                "trailing" to "\$0",
                            ),
                            mapOf(
                                "label" to "Pro",
                                "value" to "pro",
                                "description" to "For teams",
                                "icon" to "trophy",
                                "trailing" to "\$12",
                            ),
                        ),
                    )
                    node("maskedField", "bind" to "phone", "label" to "Phone", "mask" to "(###) ###-####") {
                        modifier("fillWidth" to true)
                    }
                    node("tagsInput", "bind" to "tags", "label" to "Tags")
                    node(
                        "filePicker",
                        "url" to "/photos",
                        "bind" to "photo",
                        "label" to "Photo",
                        "text" to "Add a photo",
                        "accept" to "image/*",
                        "maxBytes" to 5000000,
                        "offline" to true,
                    ) {
                        modifier("fillWidth" to true)
                        on("change") { whenever("value.name") { toast("Received {{value.name}}") } }
                    }
                    node("dateRange", "bind" to "range", "label" to "Stay") { modifier("fillWidth" to true) }
                    node("colorPicker", "bind" to "tint", "label" to "Color", "custom" to true)
                    textField("secret", "Password", kind = "password") { modifier("fillWidth" to true) }
                    node("passwordStrength", "bind" to "secret") { modifier("fillWidth" to true) }
                    node(
                        "matrix",
                        "bind" to "answers",
                        "label" to "How was it?",
                        "rows" to listOf("Speed", "Taste"),
                        "options" to listOf("Poor", "Fine", "Great"),
                    ) { modifier("fillWidth" to true) }
                    node("slideToConfirm", "text" to "Slide to order") {
                        on("confirm") {
                            increment("party")
                            toast("Ordered")
                        }
                    }
                    node("holdButton", "text" to "Hold to clear") {
                        on("confirm") {
                            action(
                                "confirm",
                                "title" to "Clear the tags?",
                                "text" to "You cannot undo this.",
                                "ok" to "Clear",
                                "danger" to true,
                                "do" to listOf(
                                    mapOf(
                                        "do" to "set",
                                        "args" to mapOf("path" to "tags", "value" to emptyList<Any?>()),
                                    ),
                                ),
                            )
                        }
                    }
                    node("confetti", "trigger" to "{{party}}", "height" to 160)
                    node("lottie", "name" to "tick", "alt" to "Done") {
                        modifier("size" to 120)
                        fallback { icon("check", color = "Done") }
                    }
                }
                column(spacing = 20, scroll = true) {
                    modifier("padding" to 16, "fillWidth" to true)
                    row(spacing = 16) {
                        node("animatedNumber", "value" to "{{sold}}", "format" to "currency", "decimals" to 0)
                        button("Sell") { onClick { increment("sold", 250) } }
                        node(
                            "menu",
                            "alt" to "More",
                            "items" to listOf(
                                mapOf("label" to "Share", "value" to "share", "icon" to "share"),
                                mapOf("divider" to true),
                                mapOf(
                                    "label" to "Reset",
                                    "value" to "reset",
                                    "icon" to "refresh",
                                    "danger" to true,
                                ),
                            ),
                        ) {
                            on("select") {
                                whenever(
                                    "value == 'reset'",
                                    otherwise = { share("Weft gallery") },
                                    then = { set("sold", 1280) },
                                )
                            }
                        }
                    }
                    row(spacing = 16) {
                        qrCode("https://a2ui.org", alt = "Link to a2ui.org", size = 120)
                        column(spacing = 8) {
                            node("status", "text" to "All systems normal", "kind" to "success")
                            node(
                                "avatarGroup",
                                "items" to listOf(
                                    "Ada Lovelace",
                                    "Alan Turing",
                                    "Grace Hopper",
                                    "Edsger D",
                                    "Barbara L",
                                    "Ken T",
                                ),
                            )
                            node("tooltip", "text" to "Hello from the server") {
                                text("Hold me for a tip", color = "primary")
                            }
                        }
                    }
                    node("chatBubble", "text" to "Is the table still free?", "name" to "Sam", "caption" to "09:41")
                    node("chatBubble", "text" to "Yes, until eight.", "mine" to true, "caption" to "Read")
                    node("flipCard") {
                        modifier("fillWidth" to true)
                        slot("front") {
                            box(align = "center") {
                                modifier("fillWidth" to true, "height" to 90, "background" to "primaryContainer")
                                text("Tap to flip", style = "titleMedium")
                            }
                        }
                        slot("back") {
                            box(align = "center") {
                                modifier("fillWidth" to true, "height" to 90, "background" to "secondaryContainer")
                                text("The other side", style = "titleMedium")
                            }
                        }
                    }
                    node(
                        "quote",
                        "text" to "Simple things should be simple, complex things should be possible.",
                        "author" to "Alan Kay",
                    )
                    node(
                        "keyValues",
                        "items" to listOf(
                            mapOf("label" to "Subtotal", "value" to "\$46.50"),
                            mapOf("label" to "Total", "value" to "\$51.15", "bold" to true),
                        ),
                    )
                    node(
                        "tree",
                        "items" to listOf(
                            mapOf(
                                "label" to "src",
                                "icon" to "folder",
                                "children" to listOf(
                                    mapOf("label" to "Main.kt"),
                                    mapOf(
                                        "label" to "ui",
                                        "icon" to "folder",
                                        "children" to listOf(
                                            mapOf(
                                                "label" to "App.kt",
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                            mapOf("label" to "README.md"),
                        ),
                    )
                    node("bulletList", "icon" to "check", "items" to listOf("Works offline", "Signed screens"))
                    node("video", "url" to "https://example.com/tour.mp4", "title" to "Product tour")
                    node("typewriter", "text" to "Typed one character at a time.")
                }
                column(spacing = 24, scroll = true) {
                    modifier("padding" to 16, "fillWidth" to true)
                    node(
                        "heatmap",
                        "rows" to listOf("Mon", "Tue", "Wed"),
                        "columns" to listOf("6", "9", "12", "15", "18"),
                        "values" to listOf(listOf(1, 4, 9, 6, 2), listOf(2, 7, 8, 5, 3), listOf(0, 3, 10, 9, 4)),
                    )
                    node(
                        "radar",
                        "labels" to listOf("Speed", "Range", "Comfort", "Price", "Safety"),
                        "series" to listOf(
                            mapOf("name" to "A", "values" to listOf(8, 6, 7, 5, 9)),
                            mapOf("name" to "B", "values" to listOf(5, 9, 6, 8, 6)),
                        ),
                    )
                    node(
                        "candlestick",
                        "height" to 160,
                        "items" to listOf(
                            mapOf("open" to 20, "high" to 24, "low" to 19, "close" to 23),
                            mapOf("open" to 23, "high" to 25, "low" to 21, "close" to 22),
                            mapOf("open" to 22, "high" to 28, "low" to 22, "close" to 27),
                            mapOf("open" to 27, "high" to 29, "low" to 24, "close" to 25),
                            mapOf("open" to 25, "high" to 31, "low" to 25, "close" to 30),
                        ),
                    )
                    node(
                        "scatter",
                        "xLabel" to "Price",
                        "yLabel" to "Rating",
                        "points" to listOf(
                            mapOf("x" to 0, "y" to 0, "size" to 4),
                            mapOf("x" to 7, "y" to 11, "size" to 5),
                            mapOf("x" to 14, "y" to 5, "size" to 6),
                            mapOf("x" to 21, "y" to 16, "size" to 7),
                            mapOf("x" to 5, "y" to 10, "size" to 8),
                            mapOf("x" to 12, "y" to 4, "size" to 9),
                            mapOf("x" to 19, "y" to 15, "size" to 10),
                            mapOf("x" to 3, "y" to 9, "size" to 4),
                            mapOf("x" to 10, "y" to 3, "size" to 5),
                            mapOf("x" to 17, "y" to 14, "size" to 6),
                            mapOf("x" to 1, "y" to 8, "size" to 7),
                            mapOf("x" to 8, "y" to 2, "size" to 8),
                            mapOf("x" to 15, "y" to 13, "size" to 9),
                            mapOf("x" to 22, "y" to 7, "size" to 10),
                            mapOf("x" to 6, "y" to 1, "size" to 4),
                            mapOf("x" to 13, "y" to 12, "size" to 5),
                            mapOf("x" to 20, "y" to 6, "size" to 6),
                            mapOf("x" to 4, "y" to 0, "size" to 7),
                            mapOf("x" to 11, "y" to 11, "size" to 8),
                            mapOf("x" to 18, "y" to 5, "size" to 9),
                            mapOf("x" to 2, "y" to 16, "size" to 10),
                            mapOf("x" to 9, "y" to 10, "size" to 4),
                            mapOf("x" to 16, "y" to 4, "size" to 5),
                            mapOf("x" to 0, "y" to 15, "size" to 6),
                        ),
                    )
                    node("funnel", "labels" to listOf("Visited", "Added", "Paid"), "values" to listOf(1200, 430, 180))
                }
            }
        }
    }
}

private fun screen12() = document("all things", revision = 4) {
    expiresAt = 99L
    requires = Requirements(protocol = 1, components = listOf("text"), actions = emptyList(), functions = emptyList())
    theme = ThemeSpec(
        light = mapOf("primary" to "#112233"),
        spacing = mapOf("big" to 20.0f),
        fontScale = 1.25f,
    )
    state("/a.b", 1)
    state("o", mapOf("x" to listOf(1, 2.5, null, "\${no} \"q\" \\ \n")), undoable = true)
    state("f", false, persist = true)
    state("e", emptyList<Any?>())
    state("m", emptyMap<String, Any?>())
    persist("o.x")
    sensitive("m.secret")
    computed("d", "o.x[0] * 2")
    experiment("x", "a" to 1, "b" to 2)
    experiment("y", Experiment(mapOf("a" to 1), salt = "s"))
    source("s", "/s")
    source("p", DataSource("/p", method = "POST", headers = mapOf("A" to "b"), body = mapOf("q" to "{{d}}").toJson(), auto = false))
    icon("dot", "M0,0h1z")
    strings("en", "k" to "v")
    meta("note" to mapOf("n" to 1))
    timer("t", everyMs = 1000, times = 3, autoStart = false) { increment("f", 2) }
    watch("d > 1") { action("log", "message" to "hi") }
    machine("pay", "idle") {
        state("idle") { on("GO", "busy", condition = "d > 1") { toggle("f") } }
        state("busy") {
            entry { back() }
            after(500, "idle")
        }
    }
    onLoad { track("open") }
    template("line") {
        text("{{item}}")
    }
    content {
        node("column", "spacing" to "big") {
            id = "r"
            visibleIf = "d > 0"
            modifier("padding" to mapOf("top" to 4))
            at("medium", props = mapOf("spacing" to 9), modifier = mapOf("padding" to 1))
            animate = Motion(enter = "fade", exit = "fade+expand", durationMs = 300, spring = false, loop = "pulse")
            a11y = Accessibility(label = "L", heading = true)
            track = Tracking("seen", params = mapOf("a" to 1).toJson() as kotlinx.serialization.json.JsonObject, threshold = 0.5f, dwellMs = 5, once = true)
            node("map", "lat" to 1.5) { fallback { text("No map") } }
            row(align = null) { }
            row(align = "top") { }
            node("flowRow", "spacing" to 4)
            form("f", spacing = null) {
                textField("t", "T") { rules(rule("min", "M", value = 3), check("value > 1", "E"), rule("email")) }
            }
            use("line", "item" to 1) { repeat("e", "x", "x.id") }
            node("spacer") { id = "s" }
            column { repeat("e") }
            button("Go") {
                prop("enabled", "{{d > 1}}")
                on("longPress") { dismiss() }
                onClick {
                    validate(
                        "f",
                        invalid = { toast("No") },
                        valid = { back() },
                    )
                    request(
                        "/go",
                        "POST",
                        body = mapOf("a" to listOf(1)),
                        into = "o.y",
                        retry = 2,
                        queueOffline = true,
                        then = { action("set", "path" to "f") },
                    )
                    optimistic(
                        apply = { append("e", 1) },
                        commit = { request("/x") },
                    )
                    whenever(
                        "d > 1",
                        otherwise = { reload() },
                        then = { navigate("a", "id" to 1) },
                    )
                    removeWhere("e", "it == 1")
                    action(
                        "emit",
                        "name" to "n",
                        condition = "f",
                        finally = { undo() },
                    )
                }
            }
        }
    }
}

val generatedScreens = listOf(screen0(), screen1(), screen2(), screen3(), screen4(), screen5(), screen6(), screen7(), screen8(), screen9(), screen10(), screen11(), screen12())
