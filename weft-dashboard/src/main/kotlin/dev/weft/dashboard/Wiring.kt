package dev.weft.dashboard

import dev.weft.core.*
import kotlinx.serialization.json.*

/**
 * Connects what a design leaves open: buttons that send a form, cards that come from a list, and checks on fields. It reads and writes the
 * document's JSON, so everything it makes can be changed in the builder or by hand afterwards.
 */
internal object Wiring {
    // ---- What can be connected ----

    fun parts(document: JsonObject): JsonObject = buildJsonObject {
        val root = document.node("root") ?: return@buildJsonObject
        val all = walk(root)
        putJsonArray("buttons") { all.filter { it.type in BUTTONS && !retries(it) }.forEach { add(button(document, it, all)) } }
        // Whatever else can lead to another screen: a tapped card or row, and the end of a splash screen.
        putJsonArray("others") { all.filter { it.type in OTHERS }.forEach { add(button(document, it, all)) } }
        putJsonArray("fields") { fields(all).filter { it.type in CHECKED }.forEach { add(field(it)) } }
        putJsonArray("lists") { lists(all).forEach { add(describe(it)) } }
        // A heading above a form is not an item.
        single(all).let { shown -> if (shown.size > 1 || shown.isNotEmpty() && fields(all).isEmpty()) putJsonObject("item") {
            putJsonArray("shows") { shown.forEach { (l, name) -> addJsonObject { put("picture", l.prop == "url"); put("sample", if (l.prop == "url") "" else l.value); put("name", name) } } }
        } }
        putJsonArray("connected") { document.node("sources")?.forEach { (name, s) -> val url = (s as? JsonObject)?.text("url").orEmpty(); addJsonObject { put("source", name); put("url", url.replace(ID, "{id}")); put("example", (document.node("meta")?.get(REPLIES) as? JsonObject)?.get("GET $url")?.let(PRETTY::encodeToString)) } } }
    }

    private class Part(val place: String, val node: JsonObject, val repeats: List<JsonObject>) { val type = node.text("type"); val props = node.node("props") ?: NONE; val repeat = node.node("repeat"); val children = (node["children"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>() }

    private fun walk(root: JsonObject): List<Part> = buildList {
        fun visit(node: JsonObject, place: String, repeats: List<JsonObject>) {
            val part = Part(place, node, repeats + listOfNotNull(node.node("repeat"))); add(part)
            part.children.forEachIndexed { i, c -> visit(c, "$place/$i", part.repeats) }
            node.node("slots")?.forEach { (name, c) -> if (c is JsonObject) visit(c, "$place/@$name", part.repeats) }
        }
        visit(root, "root", emptyList())
    }

    private fun fields(all: List<Part>) = all.filter { it.type in INPUTS && it.repeats.isEmpty() && it.props.text("bind").let { b -> b.isNotEmpty() && "{{" !in b } }

    // ---- Buttons ----

    /** The "Try again" of a connected list needs no attention. */
    private fun retries(p: Part) = (p.node.node("on")?.get("click") as? JsonArray)?.singleOrNull()?.let { (it as? JsonObject)?.text("do") == "load" } == true

    private fun button(document: JsonObject, part: Part, all: List<Part>) = buildJsonObject {
        put("at", part.place); put("text", part.props.text("text").ifEmpty { part.props.text("alt") }.ifEmpty { if (part.type in OTHERS) named(part) else "Button" })
        val click = (part.node.node("on")?.get(event(part.type)) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val send = sending(click)
        val one = click.singleOrNull(); val args = one?.node("args") ?: NONE
        when {
            click.isEmpty() -> put("does", "nothing")
            send != null -> { put("does", "send"); put("url", send.url); put("method", send.method); put("message", send.message); put("failed", send.failed); after(send.then) }
            one?.text("do") == "back" && one.keys == setOf("do") -> put("does", "back")
            one?.text("do") == "navigate" && one.keys == setOf("do", "args") && args.keys - "replace" == setOf("route") -> { put("does", "open"); put("route", args.text("route")) }
            else -> put("does", "custom")
        }
        val body = send?.body
        putJsonArray("values") {
            fun value(label: String, from: String, name: String) = addJsonObject { put("label", label); put("from", from); put("name", if (body != null) body.entries.firstOrNull { it.value == JsonPrimitive("{{$from}}") }?.key.orEmpty() else name) }
            val inputs = fields(all)
            inputs.forEach { f -> val bind = f.props.text("bind"); value(label(f), bind, if (f.type == "search") "" else bind.substringAfterLast('.')) }
            part.repeats.lastOrNull()?.text("key")?.takeIf { it.isNotEmpty() }?.let { value("This item's id", it, "id") }
                ?: value("The id this screen was opened with", "env.params.id", if (inputs.none { it.type in TYPED }) "id" else "")
        }
    }
    private fun event(type: String) = if (type == "splash") "finish" else "click"
    private fun named(part: Part): String {
        fun first(n: JsonObject): String? = listOf("title", "name", "text", "label", "alt").firstNotNullOfOrNull { n.node("props")?.text(it)?.ifEmpty { null } } ?: (n["children"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.let(::first) }
        return if (part.type == "splash") "The splash screen ends" else first(part.node)?.take(60) ?: if (part.type == "card") "Card" else "Row"
    }
    private fun JsonObjectBuilder.after(then: List<JsonObject>) {
        val one = then.singleOrNull()
        when { then.isEmpty() -> put("then", "stay"); one?.text("do") == "back" -> put("then", "back"); one?.text("do") == "navigate" -> { put("then", "open"); put("route", one.node("args")?.text("route")) }; else -> put("then", "custom") }
    }

    private class Sending(val url: String, val method: String, val body: JsonObject, val message: String, val failed: String, val then: List<JsonObject>)

    private fun actions(s: Sending, busy: String, on: JsonElement): JsonArray {
        fun action(name: String, args: JsonObject? = null, more: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject { put("do", name); args?.let { put("args", it) }; more() }
        val marks = JsonObject(s.body.entries.mapNotNull { (name, v) -> PATH.matchEntire(v.jsonPrimitive.content)?.groupValues?.get(1)?.takeIf { !it.startsWith("env.") && v != on }?.let { it to JsonPrimitive("{{error.body.errors.$name}}") } }.toMap())
        val request = action("request", buildJsonObject { put("url", s.url); put("method", s.method); if (s.body.isNotEmpty()) put("body", s.body) }) {
            // An empty list would be dropped when the screen is saved, and the button not recognised after that.
            if (s.message.isNotEmpty() || s.then.isNotEmpty()) putJsonArray("then") { if (s.message.isNotEmpty()) add(action("toast", buildJsonObject { put("text", s.message) })); s.then.forEach { add(it) } }
            putJsonArray("catch") {
                if (marks.isNotEmpty()) add(action("setErrors", buildJsonObject { put("errors", marks) }) { put("if", "error.body.errors") })
                add(action("toast", buildJsonObject { put("text", s.failed) }))
            }
            putJsonArray("finally") { add(action("set", buildJsonObject { put("path", busy); put("value", false) })) }
        }
        return JsonArray(listOf(action("validate") {
            putJsonArray("then") { add(action("set", buildJsonObject { put("path", busy); put("value", on) })); add(request) }
            // The fields show what is wrong. Without this, it would count as a problem with the screen.
            putJsonArray("catch") { add(action("announce", buildJsonObject { put("text", "Some fields need attention") })) }
        }))
    }

    /** Reads actions back, only if this object made them: made again from what was read, they have to be the same. */
    private fun sending(click: List<JsonObject>): Sending? {
        val inner = (click.singleOrNull()?.get("then") as? JsonArray)?.filterIsInstance<JsonObject>()?.takeIf { it.size == 2 } ?: return null
        val busy = inner[0].node("args") ?: return null; val request = inner[1]; val args = request.node("args") ?: return null
        val then = (request["then"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>(); val toast = then.firstOrNull()?.takeIf { it.text("do") == "toast" }
        val failed = (request["catch"] as? JsonArray)?.lastOrNull() as? JsonObject ?: return null
        val body = args.node("body") ?: NONE
        if (body.values.any { it !is JsonPrimitive }) return null
        val s = Sending(args.text("url"), args.text("method"), body, toast?.node("args")?.text("text").orEmpty(), failed.node("args")?.text("text").orEmpty(), if (toast == null) then else then.drop(1))
        return s.takeIf { actions(it, busy.text("path"), busy["value"] ?: return null) == JsonArray(click) }
    }

    private fun rule(
        document: JsonObject,
        step: JsonObject,
        writeAllowed: Boolean,
        onOpen: Boolean,
        open: (String) -> JsonObject,
    ): JsonArray {
        val mode = step.text("mode")
        fun yes() = open(step.text("route"))
        fun otherwise() = step.text("fallback").takeIf { it.isNotBlank() }?.let(open)
        fun branch(path: String, expression: Boolean = false): JsonArray {
            if (expression) {
                if (path.length !in 1..512 || runCatching { Expressions.parse(path) }.isFailure)
                    refuse(422, "Enter a valid condition expression.")
            } else if (!NAMES.matches(path) || path.length > 128) refuse(422, "Choose a boolean field.")
            val condition = if (expression) "($path) == true" else "$path == true"
            return JsonArray(listOfNotNull(JsonObject(yes() + ("if" to JsonPrimitive(condition))),
                otherwise()?.let { JsonObject(it + ("if" to JsonPrimitive("!($condition)"))) }))
        }
        val actions = when (mode) {
            "condition" -> branch(step.text("field"))
            "expression" -> branch(step.text("field"), expression = true)
            "direct" -> JsonArray(listOf(yes()))
            "auth" -> branch("env.params." + step.text("field"))
            "link" -> {
                if (onOpen) refuse(422, "Choose a tap to open an external link.")
                val url = step.text("url").trim()
                val uri = runCatching { java.net.URI(url) }.getOrNull()
                if (uri?.scheme != "https" || uri.host == null || uri.userInfo != null || url.length > 2048)
                    refuse(422, "Use an HTTPS app link.")
                buildJsonArray { addJsonObject { put("do","openUrl"); putJsonObject("args") { put("url",url) } } }
            }
            "validation", "api" -> buildJsonArray {
                addJsonObject {
                    put("do", if (mode == "validation") "validate" else "request")
                    if (mode == "validation" && step.text("form").isNotEmpty()) {
                        val id = step.text("form")
                        if (walk(document.node("root")!!).none { it.type == "form" && it.node.text("id") == id })
                            refuse(422, "Choose a form on this screen.")
                        putJsonObject("args") { put("form", id) }
                    }
                    if (mode == "api") putJsonObject("args") {
                        val name = step.text("copySource")
                        val source = if (name.isEmpty()) step else document.node("sources")?.node(name)
                            ?: refuse(422, "Select an existing request.")
                        val method = if (name.isEmpty()) "GET" else source.text("method").ifEmpty { "GET" }
                        if (method != "GET" && (method !in METHODS || !writeAllowed))
                            refuse(422, "Choose a button to trigger a write.")
                        put("method", method)
                        put("url", address(source.text("url")))
                        if (name.isNotEmpty()) {
                            source["headers"]?.let { put("headers", it) }
                            if (method != "GET") source["body"]?.let { put("body", it) }
                        }
                    }
                    val path = step.text("field")
                    put("then", if (mode == "api" && path.isNotBlank()) branch("result.$path") else JsonArray(listOf(yes())))
                    putJsonArray("catch") {
                        add(otherwise() ?: buildJsonObject {
                            put("do", "announce")
                            putJsonObject("args") { put("text", "Navigation could not continue.") }
                        })
                    }
                }
            }
            else -> refuse(422, "Unknown flow rule.")
        }
        return actions
    }

    private fun tap(document: JsonObject, step: JsonObject): JsonObject {
        if (step.text("does") == "rule" && step.text("at") == "@open") {
            val actions = rule(document, step, writeAllowed = false, onOpen = true) { route ->
                if (route == document.text("id")) refuse(422, "An on-open rule cannot reopen its own screen.")
                buildJsonObject {
                    put("do", "navigate")
                    putJsonObject("args") {
                        put("route", route.ifBlank { refuse(422, "Choose the screen to open.") })
                        put("replace", true)
                    }
                }
            }
            return JsonObject(document + ("onLoad" to actions))
        }
        val place = step.text("at"); val part = walk(document.node("root")!!).firstOrNull { it.place == place && it.type in BUTTONS + OTHERS } ?: refuse(409, MOVED); val event = event(part.type)
        fun open(route: String) = buildJsonObject { put("do", "navigate"); putJsonObject("args") { put("route", route.ifBlank { refuse(422, "Choose the screen to open.") }); if (part.type == "splash") put("replace", true) } } // Going back should not show the splash screen again.
        val back = buildJsonObject { put("do", "back") }; val does = step.text("does")
        val old = (part.node.node("on")?.get(event) as? JsonArray).orEmpty().filterIsInstance<JsonObject>(); val before = sending(old)
        fun set(click: JsonArray?, busy: JsonObject.() -> JsonObject) = document.change(place) { n ->
            val on = JsonObject(n.node("on").orEmpty() - event + (click?.let { mapOf(event to it) }.orEmpty()))
            JsonObject(n - "on" + (if (on.isEmpty()) emptyMap() else mapOf("on" to on)) + ("props" to (n.node("props") ?: NONE).busy()))
        }
        // Only take away what an earlier connection added.
        val calm: JsonObject.() -> JsonObject = { if (before != null) JsonObject(this - "loading") else this }
        val flag = ((old.singleOrNull()?.get("then") as? JsonArray)?.firstOrNull() as? JsonObject)?.node("args")?.text("path")?.takeIf { before != null }
        fun quiet(click: JsonArray?): JsonObject {
            val next = set(click, calm); val state = next.node("state") ?: return next
            if (flag == null || flag !in state || Regex("\\b${Regex.escape(flag)}\\b").containsMatchIn(JsonObject(next - "state").toString())) return next
            return JsonObject(next + ("state" to JsonObject(state - flag)))
        }
        when (does) {
            "nothing" -> return quiet(null)
            "back" -> return quiet(JsonArray(listOf(back)))
            "open" -> return quiet(JsonArray(listOf(open(step.text("route")))))
            "rule" -> {
                return quiet(rule(document, step, part.type in BUTTONS, onOpen = false, ::open))
            }
            "send" -> if (part.type in OTHERS) refuse(400, "Only a button can send something.")
            else -> refuse(400, "Choose what the button does.")
        }
        val method = step.text("method").ifEmpty { "POST" }; if (method !in METHODS) refuse(400, "This method is not known.")
        val body = JsonObject((step["values"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().filter { it.text("name").isNotBlank() }.also { v ->
            v.groupBy { it.text("name").trim() }.forEach { (name, same) -> if (same.size > 1) refuse(422, "Two values are named \"$name\".") }
            v.forEach { if (!NAME.matches(it.text("name").trim())) refuse(422, "\"${it.text("name")}\" cannot be a name. Use letters, digits and underscores, and start with a letter."); if (!PLACE.matches(it.text("from"))) refuse(400, "This value is not known.") }
        }.associate { it.text("name").trim() to JsonPrimitive("{{${it.text("from")}}}") })
        val then = when (step.text("then")) { "stay", "" -> emptyList(); "back" -> listOf(back); "open" -> listOf(open(step.text("route"))); "custom" -> before?.then.orEmpty(); else -> refuse(400, "Choose what happens next.") }
        val made = Sending(address(step.text("url")), method, body, step.text("message").trim(), step.text("failed").trim().ifEmpty { FAILED }, then)
        // In a list, only the button that was tapped should look busy.
        val key = part.repeats.lastOrNull()?.text("key")?.ifEmpty { null }
        val busy = flag ?: free(document, "sending")
        val next = set(actions(made, busy, key?.let { JsonPrimitive("{{$it}}") } ?: JsonPrimitive(true))) { if (part.type == "button") JsonObject(this + ("loading" to JsonPrimitive(if (key == null) "{{$busy}}" else "{{$busy == $key}}"))) else this }
        val secret = fields(walk(next.node("root")!!)).filter { it.props.text("kind") == "password" }.map { JsonPrimitive(it.props.text("bind")) }
        val sensitive = ((next["sensitive"] as? JsonArray).orEmpty() + secret).distinct()
        return JsonObject(next + ("state" to JsonObject(next.node("state").orEmpty() + (busy to JsonPrimitive(false)))) + (if (sensitive.isEmpty()) emptyMap() else mapOf("sensitive" to JsonArray(sensitive))))
    }

    // ---- Fields ----

    private fun label(p: Part) = p.props.text("label").ifEmpty { p.props.text("placeholder") }.ifEmpty { p.props.text("bind").substringAfterLast('.') }

    private fun field(p: Part) = buildJsonObject {
        val rules = (p.props["rules"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>(); fun rule(name: String) = rules.firstOrNull { it.text("rule") == name }
        put("at", p.place); put("label", label(p)); put("type", p.type)
        put("required", rule("required") != null); put("message", rule("required")?.text("message").orEmpty())
        put("format", rules.firstOrNull { it.text("rule") in FORMATS }?.text("rule").orEmpty()); put("min", rule("minLength")?.text("value").orEmpty())
        put("more", rules.count { !ours(it) })
        val kind = p.props.text("kind")
        // A suggestion, for the page to offer while there are no rules.
        if (rules.isEmpty() && p.type == "textField" && kind != "multiline") putJsonObject("suggested") { put("required", true); put("format", kind.takeIf { it in FORMATS }.orEmpty()); put("min", if (kind == "password") "8" else "") }
    }
    private fun ours(rule: JsonObject) = rule.text("rule") in FORMATS + "required" + "minLength"

    private fun check(document: JsonObject, step: JsonObject): JsonObject {
        val part = walk(document.node("root")!!).firstOrNull { it.place == step.text("at") && it.type in CHECKED } ?: refuse(409, MOVED)
        val min = step.text("min").trim(); if (min.isNotEmpty() && min.toIntOrNull()?.let { it in 1..10_000 } != true) refuse(422, "The shortest length is a whole number.")
        val format = step.text("format"); if (format.isNotEmpty() && format !in FORMATS) refuse(400, "This format is not known.")
        val rules = buildList {
            if (step.flag("required")) add(buildJsonObject { put("rule", "required"); step.text("message").trim().ifEmpty { null }?.let { put("message", it) } })
            if (format.isNotEmpty()) add(buildJsonObject { put("rule", format) })
            if (min.isNotEmpty()) add(buildJsonObject { put("rule", "minLength"); put("value", min.toInt()); put("message", "Use at least $min characters") })
            addAll((part.props["rules"] as? JsonArray).orEmpty().filter { it !is JsonObject || !ours(it) })
        }
        // The app scrolls to the first field with a problem, and finds it by its id.
        val ids = walk(document.node("root")!!).map { it.node.text("id") }.toSet(); val base = camel(part.props.text("bind").substringAfterLast('.')).ifEmpty { "field" }
        val id = part.node.text("id").ifEmpty { generateSequence(2) { it + 1 }.map { "$base$it" }.let { sequenceOf(base) + it }.first { it !in ids } }
        return document.change(part.place) { n -> JsonObject(n + (if (rules.isEmpty()) emptyMap() else mapOf("id" to JsonPrimitive(id))) + ("props" to JsonObject(n.node("props").orEmpty() - "rules" + if (rules.isEmpty()) emptyMap() else mapOf("rules" to JsonArray(rules))))) }
    }

    // ---- Lists ----

    /** Neighbors that look alike. In a grid they are the cells of [columns]-wide rows, and [from] and [count] count the rows. */
    private class Alike(val parent: Part, val from: Int, val count: Int, val items: List<JsonObject>, val columns: Int)

    private fun lists(all: List<Part>): List<Alike> {
        val found = mutableListOf<Alike>()
        for (p in all) {
            if (p.repeats.isNotEmpty() || found.any { f -> (f.from until f.from + f.count).any { p.place == "${f.parent.place}/$it" || p.place.startsWith("${f.parent.place}/$it/") } }) continue
            val kids = (p.node["children"] as? JsonArray).orEmpty().map { it as? JsonObject ?: NONE }
            var i = 0
            while (i < kids.size) {
                val cells = cells(kids[i])
                var end = i + 1
                if (cells != null) {
                    val shape = shape(cells[0]); while (end < kids.size && (cells(kids[end]) ?: lastRow(kids[end], cells.size))?.let { it.size <= cells.size && shape(it[0]) == shape } == true) end++
                    val items = (i until end).flatMap { cells(kids[it]) ?: lastRow(kids[it], cells.size)!! }
                    if (varies(items)) { found += Alike(p, i, end - i, items, cells.size); i = end; continue }
                }
                end = i + 1
                if (item(kids[i])) {
                    val shape = shape(kids[i]); while (end < kids.size && shape(kids[end]) == shape) end++
                    if (end - i > 1 && varies(kids.subList(i, end))) found += Alike(p, i, end - i, kids.subList(i, end), 0)
                }
                i = end
            }
        }
        return found.sortedByDescending { it.items.sumOf { i -> leaves(i).size } }
    }
    /** The cells of a row in which everything shares the width. */
    private fun cells(row: JsonObject): List<JsonObject>? {
        val kids = (row["children"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        return kids.takeIf { row.text("type") == "row" && "repeat" !in row && it.size > 1 && it.all { c -> item(c) && c.node("modifier")?.get("weight") != null } && it.map(::shape).distinct().size == 1 }
    }
    /** A last row that is filled up with empty space. */
    private fun lastRow(row: JsonObject, columns: Int): List<JsonObject>? {
        val kids = (row["children"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>(); val real = kids.dropLastWhile { it.text("type") == "spacer" }
        return real.takeIf { row.text("type") == "row" && "repeat" !in row && kids.size == columns && it.isNotEmpty() && it.all(::item) && it.map(::shape).distinct().size == 1 }
    }
    private fun item(n: JsonObject): Boolean = "repeat" !in n && "if" !in n && ((n["children"] as? JsonArray).orEmpty().isNotEmpty() || n.text("type") in ROWS) && !holdsInput(n) && leaves(n).isNotEmpty()
    private fun holdsInput(n: JsonObject): Boolean = n.node("props")?.containsKey("bind") == true || inside(n).any { holdsInput(it.second) }
    private fun inside(n: JsonObject): List<Pair<String, JsonObject>> = (n["children"] as? JsonArray).orEmpty().mapIndexedNotNull { i, c -> (c as? JsonObject)?.let { "$i" to it } } + n.node("slots").orEmpty().mapNotNull { (k, c) -> (c as? JsonObject)?.let { "@$k" to it } }
    private fun shape(n: JsonObject): String = n.text("type") + n.node("props").orEmpty().keys.filter { it in SHOWN }.sorted() + inside(n).joinToString(",", "(", ")") { it.first + shape(it.second) }
    private fun varies(items: List<JsonObject>) = items.size > 1 && items.map { i -> leaves(i).map { it.value } }.distinct().size > 1

    private class Leaf(val at: String, val prop: String, val value: String, val size: Double)
    private fun leaves(n: JsonObject, at: String = ""): List<Leaf> = own(n, at) + inside(n).flatMap { (k, c) -> leaves(c, "$at/$k") }
    private fun own(n: JsonObject, at: String): List<Leaf> = (n.node("props") ?: NONE).let { props ->
        SHOWN.mapNotNull { p -> props.text(p).takeIf { p in props && "{{" !in it && (p != "text" || n.text("type") != "button") }?.let { Leaf(at, p, it, props.text("size").toDoubleOrNull() ?: 0.0) } }
    }

    private class Column(val leaf: Leaf, val values: List<String>, val name: String)
    /** What each item shows, with a guess at what the server calls it. Parts that are the same everywhere get no name, and stay as they are. */
    private fun columns(items: List<JsonObject>): List<Column> {
        val all = items.map { i -> leaves(i).associate { "${it.at} ${it.prop}" to it.value } }; val first = leaves(items[0]).filter { it.prop != "alt" }
        val taken = mutableSetOf("id"); fun name(base: String): String { var n = base; var i = 2; while (!taken.add(n)) n = base + i++; return n }
        val columns = first.map { l -> l to all.map { it["${l.at} ${l.prop}"].orEmpty() } }
        val title = columns.filter { (l, v) -> l.prop != "url" && v.distinct().size > 1 && v.none { MONEY.containsMatchIn(it) } }.let { c -> c.firstOrNull { it.first.prop == "title" } ?: c.maxByOrNull { it.first.size } }?.first
        return columns.map { (l, v) ->
            Column(l, v, when {
                l.prop == "url" -> name("image")
                v.distinct().size < 2 -> ""
                l === title -> name("title")
                v.all { MONEY.containsMatchIn(it) } -> name("price")
                v.all { it.toDoubleOrNull()?.let { n -> n in 0.0..5.0 && "." in it } == true } -> name("rating")
                v.sumOf { it.length } / v.size > 40 -> name("description")
                else -> name("subtitle")
            })
        }
    }

    private fun describe(a: Alike) = buildJsonObject {
        put("at", a.parent.place); put("from", a.from); put("count", a.items.size)
        val columns = columns(a.items); put("text", (columns.firstOrNull { it.name == "title" } ?: columns.firstOrNull { it.leaf.prop != "url" })?.values?.distinct()?.take(3)?.joinToString().orEmpty())
        putJsonArray("shows") { columns.forEach { c -> addJsonObject { put("at", "${c.leaf.at} ${c.leaf.prop}"); put("picture", c.leaf.prop == "url"); put("sample", if (c.leaf.prop == "url") "" else c.values.first()); put("name", c.name) } } }
    }

    /** Looks at an answer from the server: where its list is, and which of its names fit. */
    fun match(document: JsonObject, step: JsonObject): JsonObject {
        val answer = answer(step) ?: refuse(422, "Paste an example answer first."); val at = step.text("path").trim().ifEmpty { null }
        val item = step.flag("item"); val (path, first) = if (item) item(answer, at) else rows(answer, at).let { it.first to it.second.first() }
        val shown = if (item) single(walk(document.node("root")!!)) else columns(found(document, step).items).map { it.leaf to it.name }
        val names = names(first); val left = names.toMutableList(); val given = mutableMapOf<String, String>()
        return buildJsonObject {
            put("path", path); putJsonArray("names") { names.forEach { add(it) } }
            putJsonArray("shows") {
                shown.map { (leaf, guess) -> given[guess]?.let { return@map it }
                    val wanted = ALSO.entries.firstOrNull { guess.trimEnd { d -> d.isDigit() } == it.key }?.value.orEmpty()
                    val name = if (guess.isEmpty()) "" else left.firstOrNull { it.equals(guess, true) } ?: wanted.firstNotNullOfOrNull { w -> left.firstOrNull { it.substringAfterLast('.').equals(w, true) } }
                        ?: left.firstOrNull { leaf.prop == "url" && PICTURE.containsMatchIn(it) } ?: ""
                    left -= name; if (guess.isNotEmpty()) given[guess] = name; name
                }.forEach { add(it) }
            }
            put("id", if ("id" in names) "id" else names.firstOrNull { it.endsWith("id", true) }.orEmpty())
        }
    }
    private fun answer(step: JsonObject): JsonElement? = step.text("answer").trim().ifEmpty { null }?.let { try { Json.parseToJsonElement(it) } catch (_: IllegalArgumentException) { refuse(422, "The example answer is not valid JSON.") } }
    private fun rows(answer: JsonElement, path: String?): Pair<String, List<JsonObject>> {
        fun list(e: JsonElement?) = (e as? JsonArray)?.takeIf { a -> a.isNotEmpty() && a.all { it is JsonObject } }?.map { it as JsonObject }
        if (path != null) return path to (list(path.split('.').fold(answer as JsonElement?) { e, k -> (e as? JsonObject)?.get(k) }) ?: refuse(422, "The example answer has no list at \"$path\"."))
        list(answer)?.let { return "" to it }
        var level = listOf("" to answer)
        repeat(3) { level = level.flatMap { (at, e) -> (e as? JsonObject).orEmpty().map { (k, v) -> (if (at.isEmpty()) k else "$at.$k") to v } }; level.forEach { (at, e) -> if (NAMES.matches(at)) list(e)?.let { return at to it } } }
        refuse(422, "The example answer has no list of items.")
    }
    private fun names(o: JsonObject, at: String = ""): List<String> = o.flatMap { (k, v) -> if (!NAME.matches(k)) emptyList() else if (v is JsonObject && at.count { it == '.' } < 2) names(v, "$at$k.") else if (v is JsonPrimitive) listOf(at + k) else emptyList() }

    private fun found(document: JsonObject, step: JsonObject) = lists(walk(document.node("root")!!)).firstOrNull { it.parent.place == step.text("at") && it.from.toString() == step.text("from") } ?: refuse(409, MOVED)

    private fun list(document: JsonObject, step: JsonObject): JsonObject {
        val list = found(document, step); val columns = columns(list.items); val url = address(step.text("url"))
        val names = (step["shows"] as? JsonArray).orEmpty().map { named((it as? JsonPrimitive)?.contentOrNull.orEmpty()) }
        if (names.size != columns.size) refuse(409, MOVED); if (names.all { it.isEmpty() }) refuse(422, "Name at least one value, or every item will look the same.")
        val path = named(step.text("path")); val id = named(step.text("id")); val given = answer(step); val records = given?.let { rows(it, path.ifEmpty { null }.takeIf { _ -> path.isNotEmpty() || it !is JsonArray }).second }
        if (records != null && path.isEmpty() && given !is JsonArray) refuse(422, "Say where the list is in the answer, or leave the example out.")

        val source = free(document, sourceName(url).ifEmpty { "items" })
        val one = singular(source).let { if (it in TAKEN || it.isEmpty() || taken(document, it)) "item" else it }
        val items = if (path.isEmpty()) source else "$source.$path"
        val values = columns.zip(names).filter { it.second.isNotEmpty() }.associate { (c, n) -> "${c.leaf.at} ${c.leaf.prop}" to value(c.leaf, one, n, records?.first()) }
        val title = columns.zip(names).firstOrNull { (c, n) -> n.isNotEmpty() && c.name == "title" }?.first?.leaf
        fun fill(n: JsonObject) = fill(n, "", values, title, if (id.isEmpty()) null else "$one.$id")
        fun repeated(items: String, name: String, key: String?) = "repeat" to buildJsonObject { put("items", items); put("as", name); key?.let { put("key", it) } }
        val kids = list.parent.node["children"] as JsonArray; val key = if (id.isEmpty()) null else "$one.$id"
        // The space between two items is on the second one. The first may stand further from what is above it.
        val spaced = kids[minOf(list.from + 1, list.from + list.count - 1)] as JsonObject
        val shown = if (list.columns == 0) JsonObject(fill(list.items[0]).let { n -> spaced.node("modifier")?.get("margin")?.let { m -> JsonObject(n + ("modifier" to JsonObject(n.node("modifier").orEmpty() + ("margin" to m)))) } ?: n } + repeated(items, one, key))
        else JsonObject((kids[list.from] as JsonObject) + repeated("chunk($items, ${list.columns})", "group", null) + ("children" to JsonArray(listOf(JsonObject(fill(list.items[0]) + repeated("group", one, key))) + (1 until list.columns).map { n -> buildJsonObject { put("type", "spacer"); put("if", "size(group) <= $n"); putJsonObject("modifier") { put("weight", 1) } } })))
        val around = buildJsonObject { put("fillWidth", true); (spaced.node("modifier")?.get("margin") ?: NONE).let { if (it != NONE) put("margin", it) } }.takeIf { list.parent.type != "row" }
        val states = waiting(source, around, step.text("failed")) + buildJsonObject {
            put("type", "text"); put("if", "source.$source.loaded && size($items) == 0"); putJsonObject("props") { put("text", step.text("empty").trim().ifEmpty { "Nothing here yet." }) }; around?.let { put("modifier", it) }
        }
        val changed = document.change(list.parent.place) { n -> JsonObject(n + ("children" to JsonArray(kids.take(list.from) + shown + states + kids.drop(list.from + list.count)))) }

        // The preview does not use the network. It shows the example, or else the items that were in the design.
        val drawn = JsonArray(list.items.indices.map { i -> columns.zip(names).filter { it.second.isNotEmpty() }.fold(if (id.isEmpty()) NONE else NONE.put(id, JsonPrimitive(i + 1))) { o, (c, n) -> o.put(n, JsonPrimitive(c.values[i])) } })
        val reply = given ?: if (path.isEmpty()) drawn else NONE.put(path, drawn)
        return changed.loading(source, url, reply)
    }

    // ---- One item, for a screen that shows its details ----

    /** What the screen shows once, with a guess at what the server calls it. Links, buttons and lists are not part of the item. */
    private fun single(all: List<Part>): List<Pair<Leaf, String>> {
        val lists = lists(all).flatMap { l -> (l.from until l.from + l.count).map { "${l.parent.place}/$it" } }
        // Messages that wait for another answer are not part of it either.
        val waits = all.filter { "source." in it.node.text("if") }.map { it.place }
        val leaves = all.filter { p -> waits.none { p.place == it || p.place.startsWith("$it/") } && p.repeats.isEmpty() && "on" !in p.node && p.type !in BUTTONS && p.type !in INPUTS && lists.none { p.place == it || p.place.startsWith("$it/") } }.flatMap { p -> own(p.node, p.place) }.filter { it.prop != "alt" && it.value.isNotBlank() }
        val title = leaves.filter { it.prop != "url" && !MONEY.containsMatchIn(it.value) }.maxByOrNull { it.size }?.value
        val taken = mutableSetOf<String>()
        return leaves.map { l -> l to when {
            l.prop == "url" -> "image"; l.value == title -> "title"; MONEY.containsMatchIn(l.value) -> "price"
            l.value.length > 30 -> "description"; else -> ""
        }.let { if (it == "title" || it.isEmpty() || taken.add(it)) it else "" } }
    }

    /** Follows [path], or goes into an answer such as `{"data": {...}}` that only wraps the item. */
    private fun item(answer: JsonElement, path: String?): Pair<String, JsonObject> {
        if (path != null) return path to (path.split('.').fold(answer as JsonElement?) { e, k -> (e as? JsonObject)?.get(k) } as? JsonObject ?: refuse(422, "The example answer has no item at \"$path\"."))
        var at = ""; var now = answer as? JsonObject ?: refuse(422, "The example answer has to be one item, in { }.")
        while (true) { val (k, v) = now.entries.singleOrNull() ?: break; if (v !is JsonObject || !NAME.matches(k)) break; at = if (at.isEmpty()) k else "$at.$k"; now = v }
        return at to now
    }

    private fun one(document: JsonObject, step: JsonObject): JsonObject {
        val root = document.node("root")!!; val shown = single(walk(root))
        // The id is part of the address, so it must not be able to change the rest of it.
        val url = address(step.text("url").replace("{id}", ID))
        val names = (step["shows"] as? JsonArray).orEmpty().map { named((it as? JsonPrimitive)?.contentOrNull.orEmpty()) }
        if (shown.isEmpty() || names.size != shown.size) refuse(409, MOVED); if (names.all { it.isEmpty() }) refuse(422, "Name at least one value.")
        val path = named(step.text("path")); val given = answer(step); val record = given?.let { item(it, path.ifEmpty { null }.takeIf { _ -> path.isNotEmpty() }).also { (at, _) -> if (at != path) refuse(422, "In the example, the item is at \"$at\".") }.second }
        val source = free(document, singular(sourceName(url)).ifEmpty { sourceName(url) }.ifEmpty { "item" }); val base = if (path.isEmpty()) source else "$source.$path"
        val used = shown.zip(names).filter { it.second.isNotEmpty() }
        val values = used.associate { (s, n) -> "${s.first.at} ${s.first.prop}" to value(s.first, base, n, record) }
        val filled = JsonObject(document + ("root" to fill(root, "root", values, used.firstOrNull { it.first.second == "title" }?.first?.first, null)))

        // What waits for the answer: the parts next to each other, inside the innermost column around all of them. Slots, such as a top bar, stay.
        val places = used.map { it.first.first.at.split('/') }.filter { p -> p.none { it.startsWith("@") } }
        val changed = if (places.isEmpty()) filled else {
            val types = walk(root).associate { it.place to it.type }
            var depth = places.minOf { it.size } - 1; while (places.any { it.take(depth) != places[0].take(depth) }) depth--
            while (depth > 1 && types[places[0].take(depth).joinToString("/")] !in COLUMNS) depth--
            if (depth < 1) refuse(422, "Put what the screen shows inside a column first.")
            val spots = places.map { it[depth].toInt() }; val range = spots.min()..spots.max(); val loaded = "source.$source.loaded"
            val waiting = waiting(source, buildJsonObject { put("fillWidth", true) }, step.text("failed"))
            filled.change(places[0].take(depth).joinToString("/")) { n ->
                val kids = n["children"] as JsonArray
                JsonObject(n + ("children" to JsonArray(kids.take(range.first) + waiting + kids.slice(range).map { k -> if (k is JsonObject) JsonObject(k + ("if" to JsonPrimitive(k.text("if").let { if (it.isEmpty()) loaded else "$loaded && ($it)" }))) else k } + kids.drop(range.last + 1))))
            }
        }
        val drawn = used.fold(NONE) { o, (s, n) -> o.put(n, JsonPrimitive(s.first.value)) }
        return changed.loading(source, url, given ?: if (path.isEmpty()) drawn else NONE.put(path, drawn))
    }

    // ---- Shared by lists and items ----

    private fun named(text: String) = text.trim().also { if (it.isNotEmpty() && !NAMES.matches(it)) refuse(422, "\"$it\" cannot be a name. Use letters, digits and underscores, with dots for nested values.") }

    /** What to call the answer from [url]: the last part of it that is a word. */
    private fun sourceName(url: String) = camel(url.substringBefore('?').split('/').lastOrNull { it.isNotBlank() && "{{" !in it && !it.startsWith("https:") && "." !in it }.orEmpty())
    private fun singular(name: String) = if (name.endsWith("ies")) name.dropLast(3) + "y" else if (name.endsWith("s") && !name.endsWith("ss")) name.dropLast(1) else ""

    private fun value(leaf: Leaf, one: String, name: String, record: JsonObject?): String {
        val sample = record?.let { r -> name.split('.').fold(r as JsonElement?) { e, k -> (e as? JsonObject)?.get(k) } } as? JsonPrimitive
        // The design says "$4.50" and the server says 4.5.
        val code = MONEY.find(leaf.value)?.value?.let { CODES[it.first { s -> !s.isDigit() && !s.isWhitespace() }] }
        return if (sample != null && !sample.isString && sample.doubleOrNull != null && code != null) "{{currency($one.$name, '$code')}}" else "{{$one.$name}}"
    }

    /** Puts [values], by place and prop, into a node and what is inside it. [title] also replaces its text in picture descriptions. */
    private fun fill(n: JsonObject, at: String, values: Map<String, String>, title: Leaf?, id: String?): JsonObject {
        val props = n.node("props")?.let { p -> JsonObject(p.mapValues { (k, v) ->
            values["$at $k"]?.let(::JsonPrimitive) ?: if (k == "alt" && title != null) p.text("alt").let { a -> if (title.value.isNotEmpty() && title.value in a) JsonPrimitive(a.replace(title.value, values.getValue("${title.at} ${title.prop}"))) else v } else v
        }) }
        // The next screen has to know which item was tapped.
        val on = n.node("on")?.let { o -> JsonObject(o.mapValues { (_, chain) -> if (chain is JsonArray && id != null) JsonArray(chain.map { a -> if (a is JsonObject && a.text("do") == "navigate" && a.node("args")?.containsKey("params") == false) JsonObject(a + ("args" to JsonObject(a.node("args")!! + ("params" to buildJsonObject { put("id", "{{$id}}") })))) else a }) else chain }) }
        return JsonObject(n + listOfNotNull(props?.let { "props" to it }, on?.let { "on" to it }) + listOfNotNull(
            (n["children"] as? JsonArray)?.let { kids -> "children" to JsonArray(kids.mapIndexed { i, c -> if (c is JsonObject) fill(c, "$at/$i", values, title, id) else c }) },
            n.node("slots")?.let { slots -> "slots" to JsonObject(slots.mapValues { (k, c) -> if (c is JsonObject) fill(c, "$at/@$k", values, title, id) else c }) }))
    }

    /** A placeholder while [source] loads, and a message with "Try again" when it could not. */
    private fun waiting(source: String, around: JsonObject?, failed: String) = listOf(
        buildJsonObject { put("type", "skeleton"); put("if", "!source.$source.loaded && !source.$source.error"); putJsonObject("props") { put("lines", 3) }; around?.let { put("modifier", it) } },
        buildJsonObject {
            put("type", "column"); put("if", "source.$source.error && !source.$source.loaded"); putJsonObject("props") { put("spacing", 8) }; around?.let { put("modifier", it) }
            putJsonArray("children") {
                addJsonObject { put("type", "text"); putJsonObject("props") { put("text", failed.trim().ifEmpty { "This could not be loaded." }); put("color", "error") } }
                addJsonObject { put("type", "button"); putJsonObject("props") { put("text", "Try again"); put("style", "outlined") }; putJsonObject("on") { putJsonArray("click") { addJsonObject { put("do", "load"); putJsonObject("args") { put("source", source) } } } } }
            }
        })

    /** Loads [url] into [source]. The preview does not use the network, and shows [reply]. */
    private fun JsonObject.loading(source: String, url: String, reply: JsonElement): JsonObject {
        val meta = node("meta").orEmpty()
        return JsonObject(this + ("sources" to JsonObject(node("sources").orEmpty() + (source to buildJsonObject { put("url", url) }))) + ("meta" to JsonObject(meta + (REPLIES to JsonObject((meta[REPLIES] as? JsonObject).orEmpty() + ("GET $url" to reply))))))
    }

    private fun JsonObject.put(path: String, value: JsonElement): JsonObject { val k = path.substringBefore('.'); return JsonObject(this + (k to if ('.' in path) (node(k) ?: NONE).put(path.substringAfter('.'), value) else value)) }

    // ---- Changing the document ----

    fun connect(document: JsonObject, step: JsonObject): JsonObject = if (document.node("root") == null) refuse(422, "Fix the JSON first.") else when (step.text("do")) { "tap" -> tap(document, step); "check" -> check(document, step); "list" -> list(document, step); "item" -> one(document, step); "example" -> example(document, step); else -> refuse(400, "This step is not known.") }

    private fun JsonObject.change(place: String, work: (JsonObject) -> JsonObject): JsonObject {
        fun go(n: JsonObject, rest: List<String>): JsonObject {
            val k = rest.firstOrNull() ?: return work(n)
            return if (k.startsWith("@")) JsonObject(n + ("slots" to n.node("slots")!!.let { JsonObject(it + (k.drop(1) to go(it.node(k.drop(1))!!, rest.drop(1)))) }))
            else JsonObject(n + ("children" to JsonArray((n["children"] as JsonArray).mapIndexed { i, c -> if (i == k.toInt()) go(c as JsonObject, rest.drop(1)) else c })))
        }
        return JsonObject(this + ("root" to go(node("root")!!, place.split('/').drop(1))))
    }

    private fun address(text: String): String {
        val url = text.trim()
        if (url.isEmpty()) refuse(422, "Enter the address, such as /teas.")
        if (!(url.startsWith("/") && !url.startsWith("//") || url.startsWith("https://") && url.length > 8) || url.any { it.isWhitespace() } && "{{" !in url) refuse(422, "Start the address with / for your own server, or with https://.")
        return url
    }
    private fun taken(document: JsonObject, name: String) = listOf("state", "computed", "sources", "machines").any { document.node(it)?.containsKey(name) == true } || document.node("sources").orEmpty().values.any { (it as? JsonObject)?.text("into")?.substringBefore('.') == name }
    private fun free(document: JsonObject, base: String): String { var n = if (base in TAKEN) "items" else base; val start = n; var i = 2; while (taken(document, n)) n = start + i++; return n }
    private fun camel(text: String) = text.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }.mapIndexed { i, w -> if (i == 0) w.replaceFirstChar { it.lowercase() } else w.replaceFirstChar { it.uppercase() } }.joinToString("").let { if (it.firstOrNull()?.isLetter() == true) it else "" }

    private fun JsonObject.node(name: String) = this[name] as? JsonObject
    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.flag(name: String) = (this[name] as? JsonPrimitive)?.booleanOrNull == true

    /** Another example for something that is connected already. A release takes the first one out. */
    private fun example(document: JsonObject, step: JsonObject): JsonObject {
        val source = document.node("sources")?.get(step.text("source")) as? JsonObject ?: refuse(409, MOVED)
        val meta = document.node("meta").orEmpty(); val key = "GET " + source.text("url"); val answer = answer(step)
        val replies = (meta[REPLIES] as? JsonObject).orEmpty().let { if (answer == null) it - key else it + (key to answer) }
        return JsonObject(document + ("meta" to JsonObject(meta + (REPLIES to JsonObject(replies)))))
    }

    /** Example answers in `meta`. The preview uses them; apps never see them. */
    const val REPLIES = "replies"
    private const val FAILED = "That did not work. Try again."
    private const val MOVED = "The screen changed in the meantime. Close this and try again."
    private val NONE = JsonObject(emptyMap())
    private const val ID = "{{urlEncode(env.params.id)}}"
    private val PRETTY = Json { prettyPrint = true }
    private val BUTTONS = setOf("button", "iconButton", "fab")
    private val OTHERS = setOf("card", "listItem", "chatRow", "splash")
    private val TYPED = setOf("textField", "checkbox", "dropdown", "radioGroup", "datePicker", "timePicker", "dateRange", "dateTimePicker", "chips", "autocomplete", "tagsInput", "maskedField", "choiceList", "choiceCards", "otp")
    private val INPUTS = TYPED + setOf("search", "toggle", "slider", "rangeSlider", "quantity", "rating", "filePicker", "segmented", "colorPicker", "signature")
    // A switch or a slider always has a value, and has no place for a message.
    private val CHECKED = setOf("textField", "checkbox", "dropdown", "radioGroup", "datePicker", "timePicker")
    private val FORMATS = setOf("email", "url", "number")
    private val METHODS = setOf("POST", "PUT", "PATCH", "DELETE")
    private val COLUMNS = setOf("column", "lazyColumn", "form", "section")
    private val ROWS = setOf("listItem", "card")
    private val SHOWN = listOf("title", "text", "overline", "subtitle", "url", "alt")
    private val NAME = Regex("[A-Za-z][A-Za-z0-9_]*"); private val NAMES = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")
    private val PLACE = Regex("[A-Za-z_][A-Za-z0-9_.\\[\\]]*"); private val PATH = Regex("\\{\\{([A-Za-z0-9_.]+)}}")
    private val MONEY = Regex("^\\s*[$€£¥₹]\\s?\\d|\\d\\s?[€£]\\s*$"); private val CODES = mapOf('$' to "USD", '€' to "EUR", '£' to "GBP", '¥' to "JPY", '₹' to "INR")
    private val PICTURE = Regex("image|photo|picture|thumb|img", RegexOption.IGNORE_CASE)
    private val TAKEN = setOf("state", "env", "machine", "errors", "source", "uploads", "exp", "now", "canUndo", "canRedo", "it", "index", "value", "event", "result", "error", "tick", "group", "true", "false", "null")
    private val ALSO = mapOf("title" to listOf("title", "name", "label", "heading"), "image" to listOf("image", "photo", "picture", "thumbnail", "img"), "price" to listOf("price", "amount", "cost", "total"), "rating" to listOf("rating", "stars", "score"), "description" to listOf("description", "summary", "text", "body"), "subtitle" to listOf("subtitle", "description", "category", "type", "summary"))
}
