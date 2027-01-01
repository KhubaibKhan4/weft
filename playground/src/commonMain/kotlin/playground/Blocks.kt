package playground

/** Editable compositions of existing renderer primitives. No custom registry required. */
internal fun MutableMap<String, Starter>.addStudioBlocks() {
    val groups = listOf(
        "Store" to "Canvas tote|Studio lamp|Ceramic mug|Linen shirt|Alpine flask|Wool scarf|Travel case|Trail shoes|Desk clock|Oak tray",
        "Reservations" to "Museum entry|City tour|Cinema tickets|Kayak hire|Concert seats|Guest passes|Lunch covers|Rail tickets|Workshop seats|Bike rental",
        "Finance" to "Cash balance|Monthly spend|Total savings|Travel budget|Revenue|Dividends|Refunds|Card payments|Subscriptions|Deposits",
        "Analytics" to "Visits|Orders|Activations|Renewals|Conversion|Retention|Downloads|Referrals|Signups|Daily users",
        "Goals" to "Steps|Hydration|Focus time|Reading|Sleep|Mobility|Training|Practice|Meditation|Cycling",
        "Delivery" to "Parcel|Groceries|Flowers|Furniture|Prescription|Documents|Equipment|Laundry|Takeaway|Gift box",
        "Account" to "Email updates|Quiet hours|Weekly recap|Personalization|Auto play|Reduced motion|Compact lists|Large text|Data saver|Private profile",
        "Forms" to "Display name|Company|Department|Street address|City|Region|Country|Job title|Delivery note|Special requests",
        "Selection" to "Plan:Free,Pro,Team|Shipping:Ground,Express,Pickup|Theme:Light,Dark,System|Language:English,French,Spanish|Payment:Card,Cash,Wallet|Period:Day,Week,Month|Distance:Near,Local,Anywhere|Sort:Recent,Popular,Price|Size:Small,Medium,Large|Format:PDF,CSV,JSON",
        "Social" to "Book club|Morning runners|Design circle|Film society|Art class|Founders group|Garden club|Photo walk|Chess team|Cycling club",
        "Messages" to "Welcome aboard|Your order is ready|Meeting moved to noon|New project invite|Your report is ready|Thanks for the feedback|Payment received|See you tomorrow|Draft saved|Ticket confirmed",
        "Reviews" to "Product rating|Delivery feedback|Hotel review|Support score|Class rating|Driver review|Meal score|Course feedback|Service rating|App review",
        "Tasks" to "Pack for travel|Verify email|Upload receipt|Review changes|Confirm address|Read terms|Prepare equipment|Book tickets|Check inventory|Plan meals",
        "Alerts" to "Connection lost|Storage almost full|Payment declined|Update available|Sync complete|Invitation expired|Session ended|Draft restored|Delivery delayed|New message",
        "Reports" to "Traffic share|Device split|Plan mix|Regional orders|Campaign reach|Product mix|Channel share|Usage split|Budget mix|Lead sources",
        "Comparison" to "Sales target|Weekly output|Ticket volume|Read time|New members|Visitors|Cart value|Total miles|Work hours|Energy use",
        "Travel" to "Lisbon|Copenhagen|Florence|Istanbul|Kyoto|Lima|Mumbai|Melbourne|Oslo|Seoul",
        "Learning" to "Color theory|Photography|Public speaking|Algebra|Kotlin|Creative writing|Illustration|Piano|Spanish|Robotics",
        "Contacts" to "Maya Chen|Eli Stone|Avery Brooks|Aria Bell|Leila Ali|Kai Park|Noah Lane|Milo West|Jules Cruz|Rae Green",
        "Status" to "Build pipeline|API gateway|Payment service|Database|Cloud storage|Message queue|Search index|Delivery network|Webhooks|Identity service",
    )
    groups.forEach { (family, entries) ->
        entries.split('|').forEachIndexed { i, entry ->
            val title = entry.substringBefore(':')
            val options = entry.substringAfter(':').split(',')
            val initial: Any? = when (family) {
                "Store", "Reservations" -> 1
                "Account", "Tasks" -> false
                "Selection" -> options.first()
                "Forms" -> ""
                "Reviews" -> 4
                else -> null
            }
            val key = family.lowercase() + (i + 1)
            val state = if (initial != null) mapOf(key to initial) else emptyMap()
            put("block$key", Starter(family, title, state) { name ->
                val data = listOf(4 + i, 9, 6, 8 + i, 7, 13, 11 + i)
                card(spacing = 10) {
                    modifier("fillWidth" to true, "padding" to 16)
                    when (family) {
                        "Store", "Reservations" -> {
                            text(title, "titleLarge")
                            val price = 12 + i * 7
                            text("USD $price each", "bodyMedium")
                            node("quantity", "bind" to name(key), "label" to if (family == "Store") "Items" else "Guests", "min" to 1, "max" to 10)
                            text("Total · USD {{${name(key)} * $price}}", "titleMedium", "primary")
                        }
                        "Finance" -> {
                            node("stat", "label" to title, "value" to "USD ${240 + 127 * i}", "delta" to i + 1)
                            node("sparkline", "values" to data)
                        }
                        "Analytics", "Reports" -> {
                            text(title, "titleMedium")
                            if (family == "Reports") node("chart", "kind" to if (i % 2 == 0) "donut" else "pie", "values" to listOf(20 + i, 30, 50 - i), "labels" to listOf("A","B","C"))
                            else node("chart", "kind" to listOf("area","line","bar")[i % 3], "series" to listOf(mapOf("name" to title, "values" to data)), "height" to 144)
                        }
                        "Goals", "Learning" -> {
                            text(title, "titleLarge")
                            text(if (family == "Goals") "${(i + 1) * 10}% of goal" else "Lesson ${i + 1} of 10")
                            node("progress", "value" to (i + 1) / 10.0)
                        }
                        "Delivery" -> {
                            text(title, "titleMedium")
                            node("stepper", "steps" to listOf("Received","In transit","Delivered"), "current" to i % 3)
                        }
                        "Account" -> toggle(name(key), title)
                        "Forms" -> node("textField", "bind" to name(key), "label" to title, "placeholder" to "Enter ${title.lowercase()}")
                        "Selection" -> node(if (i % 2 == 0) "dropdown" else "radioGroup", "bind" to name(key), "label" to title, "options" to options)
                        "Social" -> {
                            text(title, "titleMedium")
                            node("avatarGroup", "items" to listOf("Lina","Eli","Alex","Jules","Sam").map { mapOf("name" to it) })
                            text("${i + 12} members")
                        }
                        "Messages" -> node("chatBubble", "text" to title, "name" to "Alex", "caption" to "10:0$i", "mine" to (i % 2 == 0))
                        "Reviews" -> { text(title, "titleMedium"); node("rating", "bind" to name(key)) }
                        "Tasks" -> node("checkbox", "label" to title, "bind" to name(key))
                        "Alerts" -> node("banner", "kind" to listOf("error","warning","error","info","success","warning","warning","success","warning","info")[i], "text" to title, "dismissible" to true)
                        "Comparison" -> {
                            text(title, "titleMedium")
                            node("comparisonBars", "items" to listOf(mapOf("label" to "Previous", "value" to 32), mapOf("label" to "Current", "value" to 26 + i * 3)))
                        }
                        "Travel" -> { text(title, "headlineMedium"); text("${2+i} nights · Two guests"); node("badge", "text" to "From USD ${120 + 20*i}") }
                        "Contacts" -> node("listItem", "title" to title, "subtitle" to title.substringBefore(' ').lowercase()+"@example.com") { slot("leading") { node("avatar","name" to title) } }
                        "Status" -> { node("status","text" to title,"kind" to "success"); text("Operational · ${32+3*i} ms"); node("sparkline","values" to data) }
                    }
                }
            })
        }
    }
}
