package dev.weft.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*

/** Delivers a message to the agent. [dataModel] is set when the surface asked for it; send it as transport metadata. */
public fun interface A2uiSender {
    public fun send(message: JsonObject, dataModel: JsonObject?)
}

/**
 * Renders A2UI 1.0 surfaces with Weft: all 18 components and 15 functions of the basic catalog, templates, bindings,
 * checks, and messages in both directions.
 *
 * Two parts of the protocol are left to you or unsupported: the transport, and values computed by agent functions
 * inside a component (agent functions work as button actions). Use it from one thread, normally the main thread.
 */
public class A2uiAdapter(
    private val sender: A2uiSender = A2uiSender { _, _ -> },
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    private class Surface(val sendData: Boolean) {
        val components = linkedMapOf<String, JsonObject>()
        var data: Any? = emptyMap<String, Any?>()
        var revision = 1L
        var session: WeftSession? = null
    }

    /** Where a component sits inside list templates. [item] is the variable that holds the current element. */
    private class Place(val item: String?, val pointer: String, val keyText: String, val keyExpr: String)

    private val surfaces = linkedMapOf<String, Surface>()
    private val calls = mutableMapOf<String, CompletableDeferred<Any?>>()
    private var generation = 0L
    private val openFlow = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Open surfaces. The number changes when a surface is deleted and created again. */
    public val open: StateFlow<Map<String, Long>> get() = openFlow

    // ---- From the agent ----

    /** Returns the id of the surface that changed, or null. Protocol mistakes are reported to the agent, not thrown. */
    public fun accept(message: JsonObject): String? {
        for ((kind, raw) in message) {
            val body = raw as? JsonObject ?: continue
            val id = body.string("surfaceId").orEmpty()
            when (kind) {
                "createSurface" -> {
                    if (id.isEmpty() || id in surfaces) { error("INTEGRITY_ERROR", if (id.isEmpty()) "surfaceId is missing" else "Surface '$id' already exists", id); return null }
                    surfaces[id] = Surface((body["sendDataModel"] as? JsonPrimitive)?.booleanOrNull == true).also { it.data = body["dataModel"]?.toValue().asMap(); it.add(body) }
                    openFlow.value += id to ++generation
                }
                "updateComponents" -> { val s = known(id) ?: return null; s.add(body); s.revision++; refresh(id, s) }
                "updateDataModel" -> {
                    val s = known(id) ?: return null
                    val path = StatePath.parse(body.string("path") ?: "/"); val value = body["value"]?.toValue()
                    try {
                        val now = data(id)
                        s.data = if (path.segments.isEmpty()) value.asMap() else if (value == null) now.without(path.segments) else now.withPath(path, value)
                    } catch (e: WeftException) { error("DATA_ERROR", e.message.orEmpty(), id); return null }
                    s.revision++
                    s.session?.let { it.replaceData(s.data.asMap() + it.state.value.data.filterKeys { k -> k == LOCAL }) }
                }
                "deleteSurface" -> { if (surfaces.remove(id) == null) return null; openFlow.value -= id }
                "callRendererFunction" -> { respond(body, id); return null }
                "agentFunctionResponse" -> {
                    val call = calls.remove(body.string("functionCallId")) ?: return null
                    val failure = body["error"] as? JsonObject
                    if (failure != null) call.completeExceptionally(WeftException(failure.string("message") ?: "The agent reported an error")) else call.complete(body["value"]?.toValue())
                    return null
                }
                else -> continue
            }
            return id
        }
        return null
    }

    private fun known(id: String) = surfaces[id] ?: null.also { error("INTEGRITY_ERROR", "Unknown surface '$id'", id) }

    private fun Surface.add(body: JsonObject) = (body["components"] as? JsonArray).orEmpty().forEach { c -> (c as? JsonObject)?.string("id")?.let { components[it] = c } }

    private fun refresh(id: String, s: Surface) {
        val session = s.session ?: return
        try { document(id)?.let(session::replace) } catch (e: WeftException) { error("VALIDATION_FAILED", e.message.orEmpty(), id) }
    }

    private fun respond(body: JsonObject, id: String) {
        val callId = body.string("functionCallId") ?: return
        val call = body["callFunction"] as? JsonObject
        val name = call?.string("@call").orEmpty()
        val result = when {
            name == "openUrl" -> failure("INVALID_FUNCTION_CALL", "openUrl needs a user action")
            name !in FUNCTIONS -> failure("UNKNOWN_FUNCTION", "Unknown function '$name'")
            else -> try {
                val root = data(id)
                "value" to MapScope(mapOf("state" to root, "env" to mapOf("locale" to (surfaces[id]?.session?.env?.value?.get("locale") ?: "en")))).eval(expr(call ?: JsonNull, ROOT)).toJson()
            } catch (e: WeftException) { failure("EXECUTION_ERROR", e.message.orEmpty()) }
        }
        post("rendererFunctionResponse", null, buildJsonObject { put("functionCallId", callId); put(result.first, result.second) })
    }
    private fun failure(code: String, message: String): Pair<String, JsonElement> = "error" to buildJsonObject { put("code", code); put("message", message) }

    /** The surface's data, including what the user typed. */
    public fun data(surfaceId: String): Map<String, Any?> = surfaces[surfaceId]?.let { it.session?.state?.value?.data ?: it.data.asMap() }.orEmpty() - LOCAL

    /** Connects a running session, so agent updates reach the screen and user input reaches the agent. */
    public fun attach(surfaceId: String, session: WeftSession) { surfaces[surfaceId]?.session = session }
    public fun detach(surfaceId: String, session: WeftSession) { surfaces[surfaceId]?.let { if (it.session === session) { it.data = data(surfaceId); it.session = null } } }

    // ---- To the agent ----

    /** Wrap your host with this in the [WeftConfig] of an A2UI surface. It turns user actions into protocol messages. */
    public fun host(next: HostBridge = HostBridge.None): HostBridge = HostBridge { effect ->
        val payload = (effect as? Effect.Emit)?.payload.orEmpty()
        val surface = payload["surfaceId"].asText()
        when ((effect as? Effect.Emit)?.name) {
            ACTION -> {
                post("action", surface, JsonObject(mapOf(
                    "name" to payload["name"].toJson(), "surfaceId" to JsonPrimitive(surface), "sourceComponentId" to payload["source"].toJson(),
                    "timestamp" to JsonPrimitive(kotlin.time.Instant.fromEpochMilliseconds(clock()).toString()), "context" to payload["context"].asMap().toJson(),
                ) + listOfNotNull(payload["userMessage"]?.let { "userMessage" to JsonPrimitive(it.asText()) })))
                null
            }
            CALL -> {
                val id = randomId(); val reply = CompletableDeferred<Any?>()
                calls[id] = reply
                post("callAgentFunction", surface, buildJsonObject {
                    put("surfaceId", surface); put("functionCallId", id)
                    putJsonObject("callFunction") { put("@call", payload["call"].asText()); payload["catalogId"]?.let { put("catalogId", it.asText()) }; put("args", payload["args"].asMap().toJson()) }
                })
                try { reply.await() } finally { calls.remove(id) }
            }
            else -> next.handle(effect)
        }
    }

    private fun post(kind: String, surfaceId: String?, body: JsonObject) {
        val data = surfaceId?.takeIf { surfaces[it]?.sendData == true }?.let { JsonObject(mapOf(it to data(it).toJson())) }
        sender.send(JsonObject(mapOf("version" to JsonPrimitive("1.0"), kind to body)), data)
    }

    private fun error(code: String, message: String, surfaceId: String) = post("error", null, buildJsonObject {
        put("code", code); put("message", message); put("surfaceId", surfaceId); if (code == "VALIDATION_FAILED") put("path", "/")
    })

    // ---- Components ----

    /** The surface as a document. Throws when components form a loop or expand beyond the node limit. */
    public fun document(surfaceId: String): Document? {
        val s = surfaces[surfaceId] ?: return null
        val build = Build(surfaceId, s)
        val root = if ("root" in s.components) build.convert("root", emptySet(), ROOT, true) else Node("column")
        val state = data(surfaceId) + if (build.seeds.isEmpty()) emptyMap() else mapOf(LOCAL to mapOf("v" to build.seeds))
        return Document(surfaceId, root, revision = s.revision, state = state.toJson() as JsonObject, icons = build.icons)
    }

    private inner class Build(private val surfaceId: String, private val s: Surface) {
        val seeds = linkedMapOf<String, Any?>()
        val icons = linkedMapOf<String, String>()
        private var count = 0

        /** [wide] says the parent has a definite width to fill, which is what A2UI's default `stretch` means. */
        fun convert(id: String, trail: Set<String>, at: Place, wide: Boolean): Node {
            // A component may be used many times, and a small message could otherwise expand to millions of nodes.
            if (++count > MAX_NODES) throw LimitException("A2UI surface has more than $MAX_NODES nodes")
            // The protocol asks renderers to show a placeholder for references that have not arrived.
            val c = s.components[id] ?: return Node("skeleton", id, props(mapOf("height" to 20)))
            if (id in trail) throw WeftException("A2UI components refer to each other in a loop at '$id'")
            val next = trail + id
            val type = c.string("component").orEmpty()
            fun v(name: String) = c[name]?.let { bindable(it, at) }
            fun plain(name: String) = c.string(name)
            fun child(name: String, w: Boolean = wide) = plain(name)?.let { convert(it, next, at, w) }
            fun kids(w: (String) -> Boolean): List<Node> = when (val k = c["children"]) {
                is JsonArray -> k.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.map { convert(it, next, at, w(it)) }
                is JsonObject -> listOfNotNull(k.string("componentId")?.let { template ->
                    val list = k.string("path").orEmpty(); val name = "a2" + next.size
                    val inner = Place(name, pointer(list, at) + "/{{${name}Index}}", at.keyText + "-{{${name}Index}}", "${at.keyExpr} + '-' + ${name}Index")
                    convert(template, next, inner, w(template)).copy(repeat = Repeat(ref(list, at), name))
                })
                else -> emptyList()
            }
            val local = "/$LOCAL/v/" + escape(encode(id)) + at.keyText
            fun bind(name: String): String {
                val value = c[name]
                (value as? JsonObject)?.string("@path")?.let { return pointer(it, at) }
                if (value != null && value !is JsonObject && at.item == null) seeds[id] = value.toValue()
                return local
            }
            val fill = if (wide) mapOf("fillWidth" to true) else emptyMap()
            var modifier: Map<String, Any?> = emptyMap()
            var node = when (type) {
                "Text" -> {
                    val value = v("text")
                    val rich = value is String && c["text"].let { it is JsonPrimitive || (it as? JsonObject)?.string("@call") == "formatString" } && value.replace(EXPRESSION, "").any { it in "#*`[_" }
                    if (rich && plain("variant") != "caption") Node("markdown", id, props(mapOf("text" to value)))
                    else Node("text", id, props(mapOf("text" to value, "style" to if (plain("variant") == "caption") "bodySmall" else "bodyLarge")))
                }
                "Row" -> {
                    val justify = arrange(plain("justify"))
                    Node("row", id, props(mapOf("spacing" to 8, "align" to when (plain("align")) { "start" -> "top"; "end" -> "bottom"; else -> "center" }, "arrange" to justify)), children = kids { s.components[it]?.get("weight") != null }).also { modifier = fill }
                }
                "Column" -> Node("column", id, props(mapOf("spacing" to 8, "arrange" to arrange(plain("justify")), "align" to edge(plain("align")))), children = kids { wide && plain("align") in setOf(null, "stretch") }).also { modifier = fill }
                "List" -> if (plain("direction") == "horizontal") Node("lazyRow", id, props(mapOf("spacing" to 8)), children = kids { false })
                    else Node("lazyColumn", id, props(mapOf("spacing" to 8)), children = kids { wide }).also { modifier = fill }
                "Card" -> Node("card", id, children = listOfNotNull(child("child"))).also { modifier = fill }
                "Button" -> {
                    val label = plain("child")?.let { s.components[it] }
                    val checks = checks(c, at)
                    Node("button", id, props(mapOf(
                        "text" to (label?.get("text")?.let { bindable(it, at) } ?: if (label?.string("component") == "Icon") "" else label?.let { "…" }),
                        "icon" to label?.takeIf { it.string("component") == "Icon" }?.let { icon(it, plain("child").orEmpty(), at) },
                        "style" to when (plain("variant")) { "borderless" -> "text"; "primary" -> "filled"; else -> "tonal" },
                        "enabled" to if (checks.isEmpty()) null else "{{" + checks.joinToString(" && ") { it.first } + "}}",
                    )), on = action(c, id, at)?.let { mapOf("click" to listOf(it)) }.orEmpty(), a11y = label?.takeIf { it.string("component") == "Icon" }?.let(::accessibility))
                }
                "Image" -> {
                    modifier = when (plain("variant")) {
                        "icon" -> mapOf("size" to 24); "avatar" -> mapOf("size" to 40, "radius" to "full"); "smallFeature" -> mapOf("size" to 100)
                        "largeFeature" -> mapOf("height" to 400) + fill; "header" -> mapOf("height" to 240) + fill; else -> mapOf("height" to 200) + fill
                    }
                    Node("image", id, props(mapOf("url" to v("url"), "alt" to (v("description") ?: ""), "fit" to when (plain("fit")) { "contain", "scaleDown" -> "contain"; "cover" -> "cover"; "none" -> "none"; else -> "fill" })))
                }
                "Icon" -> Node("icon", id, props(mapOf("name" to icon(c, id, at))))
                "Video" -> Node("video", id, props(mapOf("url" to v("url"), "poster" to v("posterUrl")))).also { modifier = fill }
                "AudioPlayer" -> Node("audio", id, props(mapOf("url" to v("url"), "title" to v("description")))).also { modifier = fill }
                "Divider" -> Node("divider", id, props(mapOf("vertical" to (plain("axis") == "vertical"))))
                "Modal" -> {
                    val content = child("content", true)
                    val trigger = child("trigger", false) ?: Node("button", props = props(mapOf("text" to "Open")))
                    val open = Action("sheet", JsonObject(mapOf("content" to WeftJson.encodeToJsonElement(Node.serializer(), content ?: Node("column")))))
                    trigger.copy(on = trigger.on + ("click" to trigger.on["click"].orEmpty() + open), a11y = trigger.a11y ?: Accessibility(role = "button"))
                }
                "Tabs" -> {
                    val tabs = (c["tabs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                    Node("tabs", id, props(mapOf("bind" to local, "labels" to tabs.map { t -> t["title"]?.let { bindable(it, at) } })), children = tabs.mapNotNull { t -> t.string("child")?.let { convert(it, next, at, wide) } }).also { modifier = fill }
                }
                "TextField" -> Node("textField", id, props(mapOf("bind" to bind("value"), "label" to v("label"), "placeholder" to v("placeholder"), "kind" to when (plain("variant")) { "longText" -> "multiline"; "number" -> "number"; "obscured" -> "password"; else -> "text" }))).also { modifier = fill }
                "CheckBox" -> Node("checkbox", id, props(mapOf("bind" to bind("value"), "label" to v("label"))))
                "Slider" -> Node("slider", id, props(mapOf("bind" to bind("value"), "label" to v("label"), "min" to v("min"), "max" to v("max"), "showValue" to true, "steps" to (c["steps"] as? JsonPrimitive)?.intOrNull?.let { (it - 1).coerceAtLeast(0) }))).also { modifier = fill }
                "ChoicePicker" -> Node("choiceList", id, props(mapOf("bind" to bind("value"), "label" to v("label"), "options" to v("options"), "multiple" to (plain("variant") == "multipleSelection"), "style" to if (plain("displayStyle") == "chips") "chips" else "list", "filterable" to v("filterable"))))
                "DateTimeInput" -> {
                    val date = (c["enableDate"] as? JsonPrimitive)?.booleanOrNull == true; val time = (c["enableTime"] as? JsonPrimitive)?.booleanOrNull == true
                    Node(if (date && time) "dateTimePicker" else if (time) "timePicker" else "datePicker", id, props(mapOf("bind" to bind("value"), "label" to v("label")) + if (time && !date) emptyMap() else mapOf("min" to v("min"), "max" to v("max")))).also { modifier = fill }
                }
                else -> { this@A2uiAdapter.error("VALIDATION_FAILED", "Unknown component '$type'", surfaceId); Node("banner", id, props(mapOf("text" to "Unsupported component '${escape(type)}'", "kind" to "warning"))) }
            }
            node = node.copy(a11y = accessibility(c, at) ?: node.a11y, modifier = props(node.modifier.toValue().asMap() + modifier))
            if (type in INPUTS) checks(c, at).takeIf { it.isNotEmpty() }?.let { node = withChecks(node, id, it, at, modifier) }
            (c["weight"] as? JsonPrimitive)?.doubleOrNull?.let { node = node.copy(modifier = props(node.modifier.toValue().asMap() + ("weight" to it))) }
            return node
        }

        /** Shows the first failing check under the input, once the user has touched it. */
        private fun withChecks(node: Node, id: String, checks: List<Pair<String, String>>, at: Place, modifier: Map<String, Any?>): Node {
            val touched = "state[${quote(LOCAL)}]['t'][${quote(id)}${if (at.item == null) "" else " + " + at.keyExpr}]"
            val touch = Action("set", props(mapOf("path" to "/$LOCAL/t/" + escape(encode(id)) + at.keyText, "value" to true)))
            val message = checks.foldRight("''") { (test, text), rest -> "($test ? $rest : $text)" }
            return Node("column", props = props(mapOf("spacing" to 4)), modifier = props(modifier), children = listOf(
                node.copy(on = node.on + ("change" to listOf(touch))),
                Node("text", props = props(mapOf("text" to "{{$message}}", "color" to "error", "style" to "bodySmall")), condition = "$touched && !(${checks.joinToString(" && ") { it.first }})", a11y = Accessibility(live = "polite")),
            ))
        }

        private fun checks(c: JsonObject, at: Place): List<Pair<String, String>> = (c["@checks"] as? JsonArray).orEmpty().mapNotNull { raw ->
            val check = raw as? JsonObject ?: return@mapNotNull null
            "(" + expr(check["condition"] ?: return@mapNotNull null, at) + ")" to quote(check.string("message") ?: "Invalid value")
        }

        private fun accessibility(c: JsonObject, at: Place = ROOT): Accessibility? = (c["@accessibility"] as? JsonObject)?.let { a ->
            Accessibility(a["label"]?.let { bindable(it, at).asText() }, hidden = (a["hidden"] as? JsonPrimitive)?.booleanOrNull == true, live = a.string("live")?.takeIf { it != "off" }, state = a["description"]?.let { bindable(it, at).asText() })
        }

        private fun icon(c: JsonObject, id: String, at: Place): Any? {
            val path = (c["name"] as? JsonObject)?.get("svgPath") ?: return c["name"]?.let { bindable(it, at) }
            val name = "a2ui:$id"
            (path as? JsonPrimitive)?.contentOrNull?.let { icons[name] = it }
            return name
        }

        private fun action(c: JsonObject, id: String, at: Place): Action? {
            val action = c["action"] as? JsonObject ?: return null
            (action["event"] as? JsonObject)?.let { e ->
                return Action("emit", props(mapOf("name" to ACTION, "payload" to mapOf("surfaceId" to escape(surfaceId), "source" to escape(id), "name" to e["name"]?.let { bindable(it, at) }, "userMessage" to e["userMessage"]?.let { bindable(it, at) }, "context" to (e["context"] as? JsonObject)?.mapValues { bindable(it.value, at) }).filterValues { it != null })))
            }
            val call = action["functionCall"] as? JsonObject ?: return null
            val args = (call["args"] as? JsonObject).orEmpty().mapValues { bindable(it.value, at) }
            val name = call.string("@call").orEmpty()
            return if (name == "openUrl") Action("openUrl", props(mapOf("url" to args["url"])))
            else Action("emit", props(mapOf("name" to CALL, "payload" to mapOf("surfaceId" to escape(surfaceId), "call" to escape(name), "catalogId" to call.string("catalogId")?.let(::escape), "args" to args).filterValues { it != null })))
        }
    }

    private fun arrange(justify: String?) = justify?.takeIf { it in setOf("center", "end", "spaceBetween", "spaceAround", "spaceEvenly") } ?: "start"
    private fun edge(align: String?) = align?.takeIf { it == "center" || it == "end" } ?: "start"
    private fun props(values: Map<String, Any?>) = values.filterValues { it != null }.toJson() as JsonObject

    // ---- Dynamic values ----

    /** A property value: literals stay data, and bindings and calls become one Weft expression. */
    private fun bindable(e: JsonElement, at: Place): Any? = when {
        e is JsonArray -> e.map { bindable(it, at) }
        e is JsonPrimitive -> if (e.isString) escape(e.content) else e.toValue()
        e is JsonObject && ("@path" in e || "@call" in e) -> "{{" + expr(e, at) + "}}"
        else -> (e as JsonObject).entries.associate { (k, v) -> k.replace("@@", "@") to bindable(v, at) }
    }

    private fun expr(e: JsonElement, at: Place): String = when (e) {
        is JsonNull -> "null"
        is JsonPrimitive -> if (e.isString) quote(e.content) else e.booleanOrNull?.toString() ?: e.doubleOrNull?.let { d -> "(" + decimal(d) + ")" } ?: "null"
        is JsonArray -> e.joinToString(", ", "[", "]") { expr(it, at) }
        is JsonObject -> when {
            "@path" in e -> ref(e.string("@path").orEmpty(), at)
            "@call" in e -> {
                val name = e.string("@call").orEmpty(); val args = (e["args"] as? JsonObject).orEmpty()
                val text = args["value"] as? JsonPrimitive
                if (name == "formatString" && text?.isString == true) interpolate(text.content, at) else call(name, args.mapValues { expr(it.value, at) }, at)
            }
            else -> e.entries.joinToString(", ", "{", "}") { (k, v) -> quote(k) + ": " + expr(v, at) }
        }
    }

    // The expression language has no exponent syntax.
    private fun decimal(d: Double) = if (kotlin.math.abs(d) < 1e15 && d == kotlin.math.floor(d)) d.toLong().toString() else d.toString().let { if ('E' in it || 'e' in it) "number('$it')" else it }

    private fun call(name: String, args: Map<String, String>, at: Place): String {
        fun a(n: String) = args[n] ?: "null"
        fun within(value: String) = "(" + (listOf("$value != null") + listOfNotNull(args["min"]?.let { "$value >= $it" }, args["max"]?.let { "$value <= $it" })).joinToString(" && ") + ")"
        return when (name) {
            "required" -> "!isEmpty(${a("value")})"
            "regex" -> "matches(${a("value")}, ${a("pattern")})"
            "length" -> within("size(${a("value")})")
            "numeric" -> within("number(${a("value")})")
            "email" -> "isEmail(${a("value")})"
            "formatString" -> "string(${a("value")})"
            "formatNumber" -> "formatNumber(${a("value")}, ${a("decimals")}, ${args["grouping"] ?: "true"})"
            "formatCurrency" -> "currency(${a("value")}, ${a("currency")}, ${a("decimals")}, ${args["grouping"] ?: "true"})"
            "formatDate" -> "formatDate(${a("value")}, ${a("format")})"
            "pluralize" -> "plural(${a("value")}, {" + args.filterKeys { it in setOf("zero", "one", "two", "few", "many", "other") }.entries.joinToString(", ") { "${it.key}: ${it.value}" } + "})"
            "and" -> "all(${args["values"] ?: "[]"}, it)"
            "or" -> "any(${args["values"] ?: "[]"}, it)"
            "not" -> "!(${a("value")})"
            "@index" -> if (at.item == null) "0" else "(${at.item}Index + ${args["offset"] ?: "0"})"
            else -> "null"
        }
    }

    private fun ref(path: String, at: Place): String {
        val base = if (path.startsWith("/") || at.item == null) "state" else at.item
        val segments = if (path.startsWith("/")) StatePath.parse(path).segments else if (path == "." || path.isEmpty()) emptyList() else StatePath.parse("/$path").segments
        return base + segments.joinToString("") { "[" + quote(it) + "]" }
    }

    /** The same location as [ref], for writing. */
    private fun pointer(path: String, at: Place): String = when {
        path.startsWith("/") -> escape(path.trimEnd('/'))
        path.isEmpty() || path == "." -> at.pointer
        else -> at.pointer + "/" + escape(path)
    }

    /** `Hi ${/user/name}, ${formatNumber(value: ${count})}` as an expression that builds the text. */
    private fun interpolate(text: String, at: Place): String {
        val parts = mutableListOf("''"); val plain = StringBuilder(); var i = 0
        fun flush() { if (plain.isNotEmpty()) { parts += quote(plain.toString()); plain.clear() } }
        while (i < text.length) {
            if (text.startsWith("\\\${", i)) { plain.append("\${"); i += 3 }
            else if (text.startsWith("\${", i)) { flush(); val r = Interpolation(text, i + 2, at); parts += "string(" + r.value() + ")"; r.close('}'); i = r.at }
            else plain.append(text[i++])
        }
        flush()
        return "(" + parts.joinToString(" + ") + ")"
    }

    private inner class Interpolation(private val text: String, var at: Int, private val place: Place) {
        private var depth = 0
        private fun space() { while (text.getOrNull(at)?.isWhitespace() == true) at++ }
        fun close(c: Char) { space(); if (text.getOrNull(at) != c) throw WeftException("Expected '$c' in \"${text.take(80)}\""); at++ }
        fun value(): String {
            if (++depth > 20) throw WeftException("formatString is nested too deeply")
            space()
            val c = text.getOrNull(at)
            val out = when {
                text.startsWith("\${", at) -> { at += 2; value().also { close('}') } }
                c == '\'' || c == '"' -> {
                    val sb = StringBuilder(); at++
                    while (true) { val x = text.getOrNull(at++) ?: throw WeftException("Unclosed text in formatString"); if (x == c) break; sb.append(if (x == '\\') text.getOrNull(at++) ?: ' ' else x) }
                    quote(sb.toString())
                }
                else -> {
                    val start = at
                    while (text.getOrNull(at).let { it != null && it !in "(),}" && !it.isWhitespace() }) at++
                    val word = text.substring(start, at)
                    if (text.getOrNull(at) == '(') {
                        at++; val args = linkedMapOf<String, String>(); space()
                        while (text.getOrNull(at) != ')') {
                            val from = at; while (text.getOrNull(at)?.let { it.isLetterOrDigit() || it == '_' } == true) at++
                            val name = text.substring(from, at); close(':'); args[name] = value(); space()
                            if (text.getOrNull(at) == ',') { at++; space() } else if (text.getOrNull(at) != ')') throw WeftException("Expected ')' in formatString")
                        }
                        at++; call(word, args, place)
                    } else if (word == "true" || word == "false" || word == "null") word else word.toDoubleOrNull()?.let { "(" + decimal(it) + ")" } ?: ref(word, place)
                }
            }
            depth--
            return out
        }
    }

    private companion object {
        /** Tab positions, touched inputs and unbound inputs live here. The agent never sees them. */
        const val LOCAL = "\$a2ui"
        const val ACTION = "a2ui.action"
        const val CALL = "a2ui.call"
        const val MAX_NODES = 5_000
        val ROOT = Place(null, "", "", "''")
        val INPUTS = setOf("TextField", "CheckBox", "ChoicePicker", "Slider", "DateTimeInput")
        val FUNCTIONS = setOf("required", "regex", "length", "numeric", "email", "formatString", "formatNumber", "formatCurrency", "formatDate", "pluralize", "openUrl", "and", "or", "not")
        val EXPRESSION = Regex("\\{\\{.*?\\}\\}")

        fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** Agent text is data. Without this, `{{...}}` inside it would run as an expression. */
        fun escape(text: String) = text.replace("{{", "{\u200B{")
        fun quote(text: String) = "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'"
        fun encode(segment: String) = segment.replace("~", "~0").replace("/", "~1")

        fun Any?.without(path: List<String>): Any? = when {
            path.isEmpty() -> null
            this is Map<*, *> -> if (path.size == 1) asMap() - path[0] else if (path[0] in this) asMap() + (path[0] to this[path[0]].without(path.drop(1))) else this
            this is List<*> -> path[0].toIntOrNull()?.takeIf { it in indices }?.let { i -> if (path.size == 1) filterIndexed { n, _ -> n != i } else mapIndexed { n, v -> if (n == i) v.without(path.drop(1)) else v } } ?: this
            else -> this
        }
    }
}
