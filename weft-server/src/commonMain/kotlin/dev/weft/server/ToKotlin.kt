package dev.weft.server

import dev.weft.core.*
import kotlinx.serialization.json.*

/**
 * This document as Kotlin code for the server DSL, for a screen that was drawn in the playground or written as JSON.
 * Running the code gives a document that means the same.
 */
public fun Document.toKotlin(function: String = functionName(id)): String = KotlinWriter().file(this, function)

internal fun functionName(id: String): String {
    val words = id.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }
    val name = words.mapIndexed { i, w -> if (i == 0) w.replaceFirstChar(Char::lowercase) else w.replaceFirstChar(Char::uppercase) }.joinToString("")
    return if (name.isEmpty() || name[0].isDigit() || name in KEYWORDS) "screen" + name.replaceFirstChar(Char::uppercase) else name
}

// `document` is not a keyword, but a function with that name would call itself.
private val KEYWORDS = setOf("as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is", "null", "object", "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof", "val", "var", "when", "while", "document")

private const val WIDTH = 120
private const val INDENT = "    "

/** A parameter of a DSL helper. [kind] is what its Kotlin type accepts: `S`tring, `N`umber, `I`nt, `B`oolean, `L`ist of strings or `A`ny list. */
private class Param(val name: String, val kind: Char, val required: Boolean = false)
private enum class Body { None, Optional, Required }
private class Helper(val params: List<Param>, val body: Body)

private fun helper(params: String, body: Body) = Helper(params.split(' ').filter { it.isNotEmpty() }.map { Param(it.substringBefore(':'), it.substringAfter(':')[0], it.endsWith("!")) }, body)

/** The DSL functions in `NodesBuilder` that only pass their parameters on. */
private val HELPERS = mapOf(
    "column" to helper("spacing:N align:S scroll:B", Body.Required), "box" to helper("align:S", Body.Required),
    "lazyColumn" to helper("spacing:N padding:N", Body.Required), "grid" to helper("columns:I minCell:N spacing:N", Body.Required),
    "scaffold" to helper("", Body.Required), "topBar" to helper("title:S!", Body.Optional), "card" to helper("style:S spacing:N", Body.Required),
    "tabs" to helper("bind:S! labels:L!", Body.Required), "text" to helper("text:S! style:S color:S", Body.Optional), "markdown" to helper("text:S!", Body.Optional),
    "image" to helper("url:S! alt:S!", Body.Optional), "icon" to helper("name:S! color:S", Body.Optional), "spacer" to helper("size:N", Body.None), "divider" to helper("", Body.None),
    "button" to helper("text:S! style:S icon:S", Body.Required), "iconButton" to helper("icon:S! alt:S!", Body.Required),
    "textField" to helper("bind:S! label:S! kind:S", Body.Optional), "toggle" to helper("bind:S! label:S!", Body.Optional), "chips" to helper("bind:S! options:A! multiple:B", Body.Optional),
    "sections" to helper("spacing:N", Body.Required), "section" to helper("title:S!", Body.Required), "reorderable" to helper("bind:S! spacing:N", Body.Required),
    "qrCode" to helper("text:S! alt:S size:N", Body.None),
)

private class KotlinWriter {
    fun file(d: Document, function: String): String {
        val lines = block("fun $function() = document(${listOfNotNull(text(d.id), "revision = ${d.revision}".takeIf { d.revision != 0L }).joinToString()})", document(d), inline = false)
        return "import dev.weft.core.*\nimport dev.weft.server.*\n\n" + lines.joinToString("\n") + "\n"
    }

    // ---- Text ----

    private fun text(s: String) = buildString {
        append('"')
        for (c in s) when (c) {
            '\\' -> append("\\\\"); '"' -> append("\\\""); '$' -> append("\\$"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c < ' ' || c == '\u007f') append("\\u" + c.code.toString(16).padStart(4, '0')) else append(c)
        }
        append('"')
    }

    /** A Kotlin value, on one line if it fits. */
    private fun value(e: JsonElement, room: Int = WIDTH): String {
        val short = flat(e)
        if (short.length <= room || e is JsonPrimitive) return short
        val parts = when (e) {
            is JsonObject -> e.map { (k, v) -> text(k) + " to " + value(v, room - 4 - k.length - 8) }
            is JsonArray -> e.map { value(it, room - 5) }
            is JsonPrimitive -> return short
        }
        return (if (e is JsonObject) "mapOf(" else "listOf(") + "\n" + parts.joinToString("") { it.prependIndent(INDENT) + ",\n" } + ")"
    }

    private fun flat(e: JsonElement): String = when (e) {
        JsonNull -> "null"
        is JsonPrimitive -> if (e.isString) text(e.content) else if (e.booleanOrNull != null || e.longOrNull != null) e.content else (e.doubleOrNull ?: 0.0).toString().let { if ('.' in it || 'E' in it || 'e' in it) it else "$it.0" }
        is JsonArray -> if (e.isEmpty()) "emptyList<Any?>()" else e.joinToString(", ", "listOf(", ")") { flat(it) }
        is JsonObject -> if (e.isEmpty()) "emptyMap<String, Any?>()" else e.entries.joinToString(", ", "mapOf(", ")") { (k, v) -> text(k) + " to " + flat(v) }
    }

    private fun pairs(o: Map<String, JsonElement>): List<String> = o.filterValues { it != JsonNull }.map { (k, v) -> text(k) + " to " + value(v, 80) }
    private fun strings(o: Map<String, String>): String = o.entries.joinToString(", ", "mapOf(", ")") { (k, v) -> text(k) + " to " + text(v) }
    private fun numbers(o: Map<String, Float>): String = o.entries.joinToString(", ", "mapOf(", ")") { (k, v) -> text(k) + " to ${v}f" }

    /** `head(args)`, with the arguments under each other when they do not fit. */
    private fun call(head: String, args: List<String>): List<String> {
        val line = args.joinToString(", ", "$head(", ")")
        if (line.length <= WIDTH - 20 && '\n' !in line) return listOf(line)
        return listOf("$head(") + args.flatMap { "$it,".prependIndent(INDENT).lines() } + ")"
    }

    /** `head { body }`, on one line when there is little in it. */
    private fun block(head: String, body: List<String>, tail: String = "", inline: Boolean = true): List<String> = when {
        body.isEmpty() -> listOf("$head { }$tail")
        inline && body.size == 1 && head.length + body[0].length < WIDTH - 24 -> listOf("$head { ${body[0]} }$tail")
        else -> listOf("$head {") + body.map { INDENT + it } + "}$tail"
    }

    private fun List<String>.then(body: List<String>, inline: Boolean = true): List<String> = dropLast(1) + block(last(), body, inline = inline)

    // ---- Document ----

    private fun document(d: Document): List<String> = buildList {
        d.expiresAt?.let { add("expiresAt = ${it}L") }
        if (d.requires != Requirements()) add("requires = Requirements(protocol = ${d.requires.protocol}, components = ${list(d.requires.components)}, actions = ${list(d.requires.actions)}, functions = ${list(d.requires.functions)})")
        d.theme?.let { t ->
            addAll(call("theme = ThemeSpec", listOfNotNull(
                "light = ${strings(t.light)}".takeIf { t.light.isNotEmpty() }, "dark = ${strings(t.dark)}".takeIf { t.dark.isNotEmpty() },
                "spacing = ${numbers(t.spacing)}".takeIf { t.spacing.isNotEmpty() }, "radius = ${numbers(t.radius)}".takeIf { t.radius.isNotEmpty() }, "fontScale = ${t.fontScale}f".takeIf { t.fontScale != 1f }, "dynamic = true".takeIf { t.dynamic },
            )))
        }
        d.state.forEach { (k, v) ->
            // A dot or bracket in a name would otherwise read as a path.
            val path = if (StatePath.parse(k).segments == listOf(k)) k else "/" + k.replace("~", "~0").replace("/", "~1")
            val flags = listOf("persist" to d.persist, "undoable" to d.undoable, "sensitive" to d.sensitive, "secure" to d.secure).filter { path in it.second }.map { "${it.first} = true" }
            addAll(call("state", listOf(text(path), value(v, 90)) + flags))
        }
        listOf("persist" to d.persist, "undoable" to d.undoable, "sensitive" to d.sensitive, "secure" to d.secure).forEach { (name, paths) -> (paths - d.state.keys).takeIf { it.isNotEmpty() }?.let { add("$name(${it.joinToString { p -> text(p) }})") } }
        d.computed.forEach { (k, v) -> add("computed(${text(k)}, ${text(v)})") }
        d.experiments.forEach { (k, e) -> if (e.salt.isEmpty()) addAll(call("experiment", listOf(text(k)) + e.variants.map { (v, w) -> "${text(v)} to $w" })) else add("experiment(${text(k)}, Experiment(mapOf(${e.variants.entries.joinToString { (v, w) -> "${text(v)} to $w" }}), salt = ${text(e.salt)}))") }
        d.sources.forEach { (k, s) -> addAll(source(k, s)) }
        d.icons.forEach { (k, v) -> add("icon(${text(k)}, ${text(v)})") }
        d.animations.forEach { (k, v) -> add("animation(${text(k)}, ${text(v)})") }
        d.strings.forEach { (locale, table) -> addAll(call("strings", listOf(text(locale)) + table.map { (k, v) -> "${text(k)} to ${text(v)}" })) }
        if (d.meta.isNotEmpty()) addAll(call("meta", pairs(d.meta)))
        d.timers.forEach { (k, t) -> addAll(block("timer(${listOfNotNull(text(k), "everyMs = ${t.everyMs}", t.times?.let { "times = $it" }, "autoStart = false".takeIf { !t.autoStart }).joinToString()})", actions(t.actions))) }
        d.watch.forEach { w -> addAll(block("watch(${text(w.expression)})", actions(w.actions))) }
        d.machines.forEach { (k, m) -> addAll(block("machine(${text(k)}, ${text(m.initial)})", m.states.flatMap { (name, s) -> state(name, s) }, inline = false)) }
        if (d.onLoad.isNotEmpty()) addAll(block("onLoad", actions(d.onLoad)))
        d.templates.forEach { (k, n) -> addAll(block("template(${text(k)})", node(n), inline = false)) }
        addAll(block("content", node(d.root), inline = false))
    }

    private fun list(items: List<String>) = if (items.isEmpty()) "emptyList()" else items.joinToString(", ", "listOf(", ")") { text(it) }

    private fun source(name: String, s: DataSource): List<String> {
        val simple = s.copy(url = "", into = null, refreshMs = null, condition = null, cacheMs = null) == DataSource("")
        val shared = listOfNotNull(s.into?.let { "into = ${text(it)}" }, s.refreshMs?.let { "refreshMs = $it" }, s.condition?.let { "condition = ${text(it)}" }, s.cacheMs?.let { "cacheMs = $it" })
        if (simple) return call("source", listOf(text(name), text(s.url)) + shared)
        val all = listOf(text(s.url), "method = ${text(s.method)}") + listOfNotNull("headers = ${strings(s.headers)}".takeIf { s.headers.isNotEmpty() }, s.body?.let { "body = ${value(it)}.toJson()" }) + shared + listOfNotNull("auto = false".takeIf { !s.auto })
        return listOf("source(${text(name)}, DataSource(${all.joinToString()}))").flatMap { it.lines() }
    }

    private fun state(name: String, s: MachineState): List<String> {
        val body = buildList {
            s.on.forEach { (event, all) -> all.forEach { t ->
                val head = "on(${listOfNotNull(text(event), text(t.target), t.condition?.let { "condition = ${text(it)}" }).joinToString()})"
                if (t.actions.isEmpty()) add(head) else addAll(block(head, actions(t.actions)))
            } }
            if (s.entry.isNotEmpty()) addAll(block("entry", actions(s.entry)))
            if (s.exit.isNotEmpty()) addAll(block("exit", actions(s.exit)))
            s.after?.let { add("after(${it.ms}, ${text(it.target)})") }
        }
        return if (body.isEmpty()) listOf("state(${text(name)})") else block("state(${text(name)})", body)
    }

    // ---- Nodes ----

    private fun fits(kind: Char, e: JsonElement): Boolean = when (kind) {
        'S' -> e is JsonPrimitive && e.isString
        'N' -> e is JsonPrimitive && !e.isString && e.doubleOrNull != null
        'I' -> e is JsonPrimitive && !e.isString && e.intOrNull != null
        'B' -> e is JsonPrimitive && !e.isString && e.booleanOrNull != null
        'L' -> e is JsonArray && e.isNotEmpty() && e.all { it is JsonPrimitive && it.isString }
        else -> e is JsonArray
    }

    private fun node(n: Node): List<String> {
        val props = n.props.filterValues { it != JsonNull }
        val body = body(n)
        special(n, props, body)?.let { return it }
        val h = HELPERS[n.type]
        if (h != null && h.params.all { p -> props[p.name]?.let { fits(p.kind, it) } ?: !p.required }) {
            val extra = props.filterKeys { k -> h.params.none { it.name == k } }
            val inside = extras(extra) + body
            if (h.body != Body.None || inside.isEmpty()) {
                val args = h.params.mapNotNull { p -> props[p.name]?.let { if (p.required) value(it, 80) else "${p.name} = ${value(it, 80)}" } }
                val head = if (args.isEmpty() && h.body == Body.Required) listOf(n.type) else call(n.type, args)
                return if (inside.isEmpty() && h.body != Body.Required) head else head.then(inside, n.children.isEmpty())
            }
        }
        val head = call("node", listOf(text(n.type)) + pairs(props - "rules"))
        val inside = extras(props.filterKeys { it == "rules" }) + body
        return if (inside.isEmpty()) head else head.then(inside, n.children.isEmpty())
    }

    /** Helpers that do more than pass their parameters on. */
    private fun special(n: Node, props: Map<String, JsonElement>, body: List<String>): List<String>? = when (n.type) {
        "row" -> if (listOf("spacing" to 'N', "align" to 'S', "arrange" to 'S').all { (k, t) -> props[k]?.let { fits(t, it) } ?: true }) {
            val align = props["align"]?.let(::flat) ?: "null"
            val args = listOfNotNull(props["spacing"]?.let { "spacing = ${flat(it)}" }, "align = $align".takeIf { align != "\"center\"" }, props["arrange"]?.let { "arrange = ${flat(it)}" })
            block(if (args.isEmpty()) "row" else "row(${args.joinToString()})", extras(props - setOf("spacing", "align", "arrange")) + body, inline = n.children.isEmpty())
        } else null
        "flowRow" -> if (props["spacing"]?.let { fits('N', it) } == true && props["spacing"] == props["runSpacing"]) block("flowRow(spacing = ${flat(props.getValue("spacing"))})", extras(props - setOf("spacing", "runSpacing")) + body, inline = false) else null
        "form" -> if (n.id != null && props["spacing"]?.let { fits('N', it) } != false) {
            val spacing = props["spacing"]?.let(::flat) ?: "null"
            block("form(${text(n.id!!)}${if (spacing == "12") "" else ", spacing = $spacing"})", extras(props - "spacing") + body(n.copy(id = null)), inline = false)
        } else null
        "use" -> (props["with"] as? JsonObject)?.takeIf { it.isNotEmpty() && props.size == 2 && props["template"]?.let { t -> fits('S', t) } == true }?.let { with ->
            val head = call("use", listOf(flat(props.getValue("template"))) + with.map { (k, v) -> text(k) + " to " + value(v, 80) })
            if (body.isEmpty()) head else head.then(body)
        }
        else -> null
    }

    private fun extras(props: Map<String, JsonElement>): List<String> = props.flatMap { (k, v) -> (if (k == "rules") rules(v) else null) ?: call("prop", listOf(text(k), value(v, 90))) }

    private fun rules(e: JsonElement): List<String>? {
        val all = (e as? JsonArray)?.map { it as? JsonObject ?: return null } ?: return null
        return call("rules", all.map { r ->
            fun s(name: String) = (r[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
            when {
                r.keys == setOf("expr", "message") && s("expr") != null && s("message") != null -> "check(${text(s("expr")!!)}, ${text(s("message")!!)})"
                s("rule") != null && r.keys.all { it in setOf("rule", "message", "value") } && (r["message"] == null || s("message") != null) ->
                    "rule(${listOfNotNull(text(s("rule")!!), s("message")?.let { text(it) }, r["value"]?.let { "value = ${value(it)}" }).joinToString()})"
                else -> value(r)
            }
        })
    }

    private fun body(n: Node): List<String> = buildList {
        n.id?.let { add("id = ${text(it)}") }
        n.condition?.let { add("visibleIf = ${text(it)}") }
        n.repeat?.let { r -> add("repeat(${listOfNotNull(text(r.items), text(r.name).takeIf { r.name != "item" || r.key != null }, r.key?.let(::text)).joinToString()})") }
        if (n.modifier.isNotEmpty()) addAll(call("modifier", pairs(n.modifier)))
        n.adaptive.forEach { (width, o) -> addAll(call("at", listOfNotNull(text(width), "props = ${value(o.props)}".takeIf { o.props.isNotEmpty() }, "modifier = ${value(o.modifier)}".takeIf { o.modifier.isNotEmpty() }))) }
        n.animate?.let { a -> add("animate = Motion(enter = ${text(a.enter)}, exit = ${text(a.exit)}, durationMs = ${a.durationMs}, spring = ${a.spring}${a.loop?.let { ", loop = ${text(it)}" }.orEmpty()})") }
        n.a11y?.let { a -> add("a11y = Accessibility(${listOfNotNull(a.label?.let { "label = ${text(it)}" }, a.role?.let { "role = ${text(it)}" }, "heading = true".takeIf { a.heading }, "hidden = true".takeIf { a.hidden }, a.live?.let { "live = ${text(it)}" }, a.state?.let { "state = ${text(it)}" }).joinToString()})") }
        n.track?.let { t -> add("track = Tracking(${text(t.event)}, params = ${if (t.params.isEmpty()) "kotlinx.serialization.json.JsonObject(emptyMap())" else flat(t.params) + ".toJson() as kotlinx.serialization.json.JsonObject"}, threshold = ${t.threshold}f, dwellMs = ${t.dwellMs}, once = ${t.once})") }
        n.on.forEach { (event, all) -> addAll(block(if (event == "click") "onClick" else "on(${text(event)})", actions(all))) }
        n.slots.forEach { (name, s) -> addAll(block("slot(${text(name)})", node(s))) }
        n.children.forEach { addAll(node(it)) }
        n.fallback?.let { addAll(block("fallback", node(it))) }
    }.flatMap { it.lines() }

    // ---- Actions ----

    private fun actions(all: List<Action>): List<String> = all.flatMap(::action).flatMap { it.lines() }

    /** The actions in an argument, if writing them back gives the same JSON. */
    private fun nested(e: JsonElement?): List<Action>? = (e as? JsonArray)?.let { a ->
        runCatching { a.map { WeftJson.decodeFromJsonElement(Action.serializer(), it) } }.getOrNull()?.takeIf { d -> JsonArray(d.map { WeftJson.encodeToJsonElement(Action.serializer(), it) }) == a }
    }

    private fun action(a: Action): List<String> {
        val args = a.args.filterValues { it != JsonNull }
        fun s(name: String): String? = (args[name] as? JsonPrimitive)?.takeIf { it.isString }?.let(::flat)
        fun only(vararg names: String) = args.keys.all { it in names }
        val plain = a.condition == null && a.then.isEmpty() && a.catch.isEmpty() && a.finally.isEmpty()
        fun params(name: String) = args[name].let { if (it == null) emptyList() else (it as? JsonObject)?.let(::pairs) }

        if (plain) when (a.type) {
            "set", "append" -> if (args.keys == setOf("path", "value")) s("path")?.let { return call(a.type, listOf(it, value(args.getValue("value"), 90))) }
            "toggle" -> if (only("path")) s("path")?.let { return listOf("toggle($it)") }
            "increment" -> if (only("path", "by") && args["by"]?.let { fits('N', it) } != false) s("path")?.let { p -> return listOf("increment($p${args["by"]?.let(::flat)?.takeIf { it != "1" }?.let { ", $it" }.orEmpty()})") }
            "remove" -> if (args.keys == setOf("path", "where")) { val p = s("path"); val w = s("where"); if (p != null && w != null) return listOf("removeWhere($p, $w)") }
            "send" -> if (args.keys == setOf("machine", "event")) { val m = s("machine"); val e = s("event"); if (m != null && e != null) return listOf("send($m, $e)") }
            "back", "undo", "redo", "reload", "dismiss" -> if (args.isEmpty()) return listOf("${a.type}()")
            "navigate" -> if (only("route", "params")) { val r = s("route"); val p = params("params"); if (r != null && p != null) return call("navigate", listOf(r) + p) }
            "track" -> if (only("event", "params")) { val e = s("event"); val p = params("params"); if (e != null && p != null) return call("track", listOf(e) + p) }
            "openUrl" -> if (only("url")) s("url")?.let { return listOf("openUrl($it)") }
            "toast", "copy", "share", "announce" -> if (only("text")) s("text")?.let { return listOf("${a.type}($it)") }
            "scrollTo", "focus" -> if (only("id")) s("id")?.let { return listOf("${a.type}($it)") }
            "load" -> if (only("source")) s("source")?.let { return listOf("load($it)") }
            "setTheme" -> if (only("mode")) s("mode")?.let { return listOf("setTheme($it)") }
            "delay" -> if (only("ms") && args["ms"]?.let { it is JsonPrimitive && !it.isString && it.longOrNull != null } == true) return listOf("delay(${flat(args.getValue("ms"))})")
            "when" -> if (only("test", "do", "else")) {
                val test = s("test"); val yes = nested(args["do"]); val no = args["else"]?.let { nested(it) ?: return generic(a, args) }
                if (test != null && yes != null) return if (no == null) block("whenever($test)", actions(yes)) else lambdas("whenever", listOf(test), listOf("otherwise" to no, "then" to yes))
            }
        }
        if (a.condition == null && a.finally.isEmpty()) when (a.type) {
            "validate" -> if (only("form") && (args["form"] == null || s("form") != null)) {
                val head = s("form")
                return if (a.catch.isEmpty()) block(if (head == null) "validate" else "validate($head)", actions(a.then)) else lambdas("validate", listOfNotNull(head), listOf("invalid" to a.catch, "valid" to a.then))
            }
            "request" -> if (only("url", "method", "body", "into", "retry", "offline") && (args["offline"] == null || s("offline") == "\"queue\"") && args["retry"]?.let { fits('I', it) } != false && (args["into"] == null || s("into") != null) && (args["method"] == null || s("method") != null)) s("url")?.let { url ->
                val list = listOfNotNull(url, s("method")?.takeIf { it != "\"GET\"" }, args["body"]?.let { "body = ${value(it, 90)}" }, s("into")?.let { "into = $it" }, args["retry"]?.let { "retry = ${flat(it)}" }, "queueOffline = true".takeIf { "offline" in args })
                return lambdas("request", list, listOf("then" to a.then, "catch" to a.catch).filter { it.second.isNotEmpty() })
            }
            "optimistic" -> if (a.then.isEmpty() && args.keys == setOf("apply", "commit")) {
                val apply = nested(args["apply"]); val commit = nested(args["commit"])
                if (apply != null && commit != null) return lambdas("optimistic", emptyList(), listOf("apply" to apply, "commit" to commit) + listOf("catch" to a.catch).filter { it.second.isNotEmpty() })
            }
        }
        return generic(a, args)
    }

    private fun generic(a: Action, args: Map<String, JsonElement>) = lambdas("action", listOf(text(a.type)) + pairs(args) + listOfNotNull(a.condition?.let { "condition = ${text(it)}" }), listOf("then" to a.then, "catch" to a.catch, "finally" to a.finally).filter { it.second.isNotEmpty() })

    /** A call with lambdas as named arguments. */
    private fun lambdas(head: String, args: List<String>, bodies: List<Pair<String, List<Action>>>): List<String> {
        if (bodies.isEmpty()) return call(head, args)
        return listOf("$head(") + args.flatMap { "$it,".lines() }.map { INDENT + it } + bodies.flatMap { (name, all) -> block("$name =", actions(all), ",") }.map { INDENT + it } + ")"
    }
}
