package dev.weft.dashboard

import kotlinx.serialization.json.*

/**
 * Moves a screen's words into `strings`, where each language has its own table, and puts `{{t('key')}}` in their place. Like [Wiring], it
 * only changes the document's JSON.
 */
internal object Languages {
    /** Every text by language, what is missing, and the words that are still in the screen itself. */
    fun parts(document: JsonObject): JsonObject = buildJsonObject {
        val tables = tables(document); val base = base(tables); val stems = tables.values.flatMap { it.keys }.map(::stem).distinct()
        put("base", base)
        putJsonArray("languages") { tables.forEach { (code, table) -> val has = table.filterValues { it.isNotBlank() }.keys.map(::stem).toSet(); addJsonObject { put("code", code); put("missing", stems.count { it !in has }) } } }
        putJsonArray("texts") {
            tables.values.flatMap { it.keys }.distinct().forEach { key -> addJsonObject { put("key", key); putJsonObject("in") { tables.forEach { (code, table) -> table[key]?.let { put(code, it) } } } } }
        }
        putJsonArray("loose") { buildList { swap(document) { add(it); it } }.distinct().forEach { add(it) } }
    }

    fun change(document: JsonObject, step: JsonObject): JsonObject {
        val tables = tables(document); val base = base(tables); val code = step.text("language").trim()
        fun known() = code.also { if (it !in tables) refuse(409, "This screen no longer has that language.") }
        return when (step.text("do")) {
            "start" -> extract(document, tables, base ?: valid(code))
            "add" -> { if (base == null) refuse(409, "Prepare the screen's own texts first."); if (valid(code) in tables) refuse(422, "This screen already has that language."); document.with(tables + (code to emptyMap())) }
            "remove" -> { if (known() == base) refuse(422, "The other languages use these texts where they have none of their own."); document.with(tables - code) }
            "write" -> {
                val new = (step["texts"] as? JsonObject).orEmpty().mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }
                if (known() == base) new.forEach { (key, text) -> if (text.isBlank()) refuse(422, "\"${tables[base]?.get(key) ?: key}\" cannot be empty here. The other languages use it where they have no text.") }
                document.with(tables + (code to (tables.getValue(code) + new).filterValues { it.isNotBlank() }))
            }
            else -> refuse(400, "This step is not known.")
        }
    }

    private fun extract(document: JsonObject, tables: Map<String, Map<String, String>>, base: String): JsonObject {
        val table = LinkedHashMap(tables[base].orEmpty()); val used = tables.values.flatMapTo(mutableSetOf()) { it.keys }; val keys = table.entries.associateTo(mutableMapOf()) { it.value to it.key }
        val changed = swap(document) { text ->
            val names = mutableMapOf<String, String>() // expression to placeholder
            val plain = EXPRESSION.replace(text) { m ->
                val source = m.groupValues[1].trim()
                "{" + names.getOrPut(source) { val wish = source.takeIf { PATH.matches(it) }?.substringAfterLast('.') ?: "value"; free(wish, names.values) } + "}"
            }
            val key = keys.getOrPut(plain) { free(slug(plain), used).also { used += it; table[it] = plain } }
            if (names.isEmpty()) "{{t('$key')}}" else "{{t('$key', {${names.entries.joinToString(", ") { "${it.value}: ${it.key}" }}})}}"
        }
        // The first table is the one the others fall back to.
        return changed.with(mapOf(base to table) + (tables - base))
    }

    /** Runs [each] on every text that people read, and puts back what it returns. */
    private fun swap(document: JsonObject, each: (String) -> String): JsonObject {
        fun words(e: JsonElement?): Boolean = e is JsonPrimitive && e.isString && !e.content.contains(TRANSLATED) && EXPRESSION.replace(e.content, "").any { it.isLetter() } && !BROKEN.containsMatchIn(EXPRESSION.replace(e.content, ""))
        fun text(e: JsonElement) = if (words(e)) JsonPrimitive(each(e.jsonPrimitive.content)) else e
        fun named(o: JsonObject, names: Set<String>) = JsonObject(o.mapValues { (k, v) -> if (k in names) text(v) else v })
        fun props(type: String, props: JsonObject) = JsonObject(props.mapValues { (name, value) ->
            when {
                name in TEXTS && type !in LITERAL -> text(value)
                name == "rules" && value is JsonArray -> JsonArray(value.map { if (it is JsonObject) named(it, setOf("message")) else it })
                name in LISTS && value is JsonArray -> JsonArray(value.map { item ->
                    when {
                        item is JsonObject -> named(item, IN_LISTS)
                        // A plain option is both what people read and what is sent. Only the first may change.
                        name == "options" && words(item) -> buildJsonObject { put("label", text(item)); put("value", item) }
                        name in SHOWN_LISTS || type == "bulletList" -> text(item)
                        else -> item
                    }
                })
                else -> value
            }
        })
        fun visit(e: JsonElement): JsonElement = when (e) {
            is JsonArray -> JsonArray(e.map(::visit))
            is JsonObject -> {
                val type = e.text("type"); val action = e.text("do")
                JsonObject(e.mapValues { (k, v) ->
                    when {
                        k == "props" && v is JsonObject -> props(type, v)
                        k == "a11y" && v is JsonObject -> named(v, setOf("label", "state"))
                        k == "args" && v is JsonObject && action.isNotEmpty() -> JsonObject((if (action in SPEAKS) named(v, SPEAKS.getValue(action)) else v).mapValues { (n, a) -> if (a is JsonArray || n == "content") visit(a) else a })
                        k in LITERAL_KEYS -> v
                        v is JsonObject || v is JsonArray -> visit(v)
                        else -> v
                    }
                })
            }
            else -> e
        }
        return JsonObject(document.mapValues { (k, v) -> if (k in SCREEN) visit(v) else v })
    }

    /**
     * Runs Connect's [work] on a screen that has its words in it again, since that is how Connect recognizes lists and names things. Each word
     * carries its key in letters nobody sees, so it finds its way back even if two texts read the same.
     */
    fun <T : JsonElement> spelled(document: JsonObject, work: (JsonObject) -> T): T {
        val tables = tables(document); val table = tables[base(tables)] ?: return work(document); val back = mutableMapOf<String, String>()
        val open = each(document) { s -> CALL.matchEntire(s)?.groupValues?.get(1)?.let { key -> table[key]?.let { it + mark(table.keys.indexOf(key)) } }?.also { back[it] = s } ?: s } as JsonObject
        val out = work(open); val plain = { s: String -> s.filter { it !in MARKS } }
        @Suppress("UNCHECKED_CAST") if (out !is JsonObject || out["root"] == null) return each(out, plain) as T
        // Example answers in `meta` are data, so they keep the words.
        val done = JsonObject(out.mapValues { (k, v) -> each(v) { s -> back[s].takeIf { k != "meta" } ?: plain(s) } })
        // Example texts that a live list replaced need no translation any more.
        val was = calls(document); val gone = was - calls(done); val now = tables(done)
        @Suppress("UNCHECKED_CAST") return (if (gone.isEmpty()) done else done.with(now.mapValues { (_, t) -> t - gone })) as T
    }
    private fun each(e: JsonElement, change: (String) -> String): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { each(it.value, change) }); is JsonArray -> JsonArray(e.map { each(it, change) })
        is JsonPrimitive -> if (e.isString) JsonPrimitive(change(e.content)) else e
    }
    private fun calls(document: JsonObject): Set<String> = buildSet { each(JsonObject(document - "strings")) { s -> CALLED.findAll(s).forEach { add(it.groupValues[1]) }; s } }
    private fun mark(n: Int): String = n.toString(4).map { MARKS[it - '0'] }.joinToString("")

    private fun tables(document: JsonObject): Map<String, Map<String, String>> = (document["strings"] as? JsonObject).orEmpty().mapValues { (_, t) -> (t as? JsonObject).orEmpty().mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() } }
    /** The same choice as [dev.weft.core.Translator] makes. */
    private fun base(tables: Map<String, Map<String, String>>) = if ("en" in tables) "en" else tables.keys.firstOrNull()
    private fun JsonObject.with(tables: Map<String, Map<String, String>>) = JsonObject(this + ("strings" to JsonObject(tables.mapValues { (_, t) -> JsonObject(t.mapValues { JsonPrimitive(it.value) }) })))
    private fun valid(code: String) = code.also { if (!CODE.matches(it)) refuse(422, "A language is a code such as ur, or pt-BR.") }
    private fun free(wish: String, taken: Collection<String>): String { var name = wish; var i = 2; while (name in taken) name = wish + i++; return name }
    private fun slug(text: String) = text.replace(Regex("\\{\\w+}"), " ").lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.take(5).joinToString("_").take(40).ifEmpty { "text" }
    private fun stem(key: String) = if (key.substringAfterLast('.') in PLURALS) key.substringBeforeLast('.') else key
    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private val CODE = Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})*")
    private val EXPRESSION = Regex("\\{\\{((?:[^{}'\"]|'[^']*'|\"[^\"]*\"|\\{[^{}]*})*)}}"); private val TRANSLATED = Regex("\\{\\{[^}]*\\bt\\("); private val BROKEN = Regex("\\{\\{")
    private val CALL = Regex("\\{\\{t\\('([^']+)'\\)}}"); private val CALLED = Regex("\\bt\\('([^']+)'"); private const val MARKS = "\u2061\u2062\u2063\u2064"
    private val PATH = Regex("[A-Za-z_]\\w*(\\.[A-Za-z_]\\w*)*")
    private val PLURALS = setOf("zero", "one", "two", "few", "many", "other")
    private val TEXTS = setOf("title", "text", "subtitle", "overline", "label", "placeholder", "helper", "caption", "alt", "startLabel", "endLabel", "xLabel", "yLabel", "header", "message", "description")
    /** Their text is code or data. */
    private val LITERAL = setOf("codeBlock", "qrCode")
    private val LISTS = setOf("items", "options", "labels", "steps", "columns", "rows", "spans", "segments"); private val SHOWN_LISTS = setOf("labels", "steps")
    private val IN_LISTS = setOf("label", "title", "text", "subtitle", "description", "caption")
    private val SPEAKS = mapOf("toast" to setOf("text", "actionLabel"), "confirm" to setOf("title", "text", "ok", "cancel"), "announce" to setOf("text"), "share" to setOf("text"))
    private val LITERAL_KEYS = setOf("modifier", "repeat", "track", "animate"); private val SCREEN = setOf("root", "templates", "watch", "onLoad", "timers", "machines")
}
