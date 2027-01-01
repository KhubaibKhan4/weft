package dev.weft.dashboard

import dev.weft.core.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.*
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration

/** Answers [prompt] with a Weft document as JSON. [instructions] teach it the format, and list the components it can use. */
public fun interface ScreenWriter {
    public suspend fun write(instructions: String, prompt: String): String

    /** As [write], with a picture to look at. Without it, editors cannot turn a screenshot into a screen. */
    public suspend fun write(instructions: String, prompt: String, picture: AiPicture): String = throw UnsupportedOperationException("This writer cannot look at pictures.")
}

/** A PNG, JPEG or WebP. [data] is Base64. */
public class AiPicture(public val type: String, public val data: String)

/** Services that can write screens. [Compatible] is any other with OpenAI's chat completions, such as Ollama, OpenRouter, Mistral or Groq. */
public enum class AiProvider(public val address: String) {
    Claude("https://api.anthropic.com/v1"), OpenAI("https://api.openai.com/v1"), Gemini("https://generativelanguage.googleapis.com/v1beta"), Compatible("")
}

/**
 * Writes screens with a language model. [address] is only for [AiProvider.Compatible], such as `http://localhost:11434/v1` for Ollama, which
 * needs no [key]. What an editor describes is sent there, and the screen they ask to change.
 */
public class AiWriter(private val provider: AiProvider, private val model: String, private val key: String = "", address: String = "") : ScreenWriter {
    private val base = address.ifBlank { provider.address }.trim().trimEnd('/')
    init {
        require(base.startsWith("https://") || base.startsWith("http://")) { "The address has to begin with https://" }
        require(provider == AiProvider.Compatible || key.isNotBlank()) { "The key is missing." }
    }

    override suspend fun write(instructions: String, prompt: String): String = send(instructions, prompt, null)
    override suspend fun write(instructions: String, prompt: String, picture: AiPicture): String = send(instructions, prompt, picture)

    private suspend fun send(instructions: String, prompt: String, picture: AiPicture?): String {
        require(model.isNotBlank()) { "The model is missing." }
        fun JsonObjectBuilder.messages(system: Boolean) = putJsonArray("messages") {
            if (system) addJsonObject { put("role", "system"); put("content", instructions) }
            addJsonObject { put("role", "user")
                if (picture == null) put("content", prompt) else putJsonArray("content") {
                    if (provider == AiProvider.Claude) addJsonObject { put("type", "image"); putJsonObject("source") { put("type", "base64"); put("media_type", picture.type); put("data", picture.data) } }
                    else addJsonObject { put("type", "image_url"); putJsonObject("image_url") { put("url", "data:${picture.type};base64,${picture.data}") } }
                    addJsonObject { put("type", "text"); put("text", prompt) }
                }
            }
        }
        val answer = when (provider) {
            AiProvider.Claude -> ask("/messages", buildJsonObject {
                put("model", model); put("max_tokens", 32_000); put("system", instructions); messages(false)
                // If the safety checks of these models decline a harmless screen, the API tries another model by itself.
                if (model in FALLBACKS) put("fallbacks", "default")
            })
            AiProvider.Gemini -> ask("/models/${segment(model.removePrefix("models/"))}:generateContent", buildJsonObject {
                putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", instructions) } } }
                putJsonArray("contents") { addJsonObject { put("role", "user"); putJsonArray("parts") { picture?.let { p -> addJsonObject { putJsonObject("inlineData") { put("mimeType", p.type); put("data", p.data) } } }; addJsonObject { put("text", prompt) } } } }
                putJsonObject("generationConfig") { put("responseMimeType", "application/json") }
            })
            else -> ask("/chat/completions", buildJsonObject { put("model", model); messages(true); putJsonObject("response_format") { put("type", "json_object") } })
        }
        val (text, end) = when (provider) {
            AiProvider.Claude -> answer.list("content").lastOrNull { it.str("type") == "text" }?.str("text") to answer.str("stop_reason")
            AiProvider.Gemini -> answer.list("candidates").firstOrNull().let { c -> (c?.get("content") as? JsonObject)?.list("parts")?.filter { it["thought"] != JsonPrimitive(true) }?.joinToString("") { it.str("text") } to c?.str("finishReason").orEmpty() }
            else -> answer.list("choices").firstOrNull().let { c -> (c?.get("message") as? JsonObject)?.str("content") to c?.str("finish_reason").orEmpty() }
        }
        when (end) {
            "refusal", "SAFETY", "PROHIBITED_CONTENT", "content_filter" -> refuse(422, "The model declined to write this screen. Describe it in another way.")
            "max_tokens", "MAX_TOKENS", "length" -> refuse(422, "The screen became too long. Describe a smaller one.")
        }
        return text?.takeIf { it.isNotBlank() } ?: refuse(502, "The model gave no answer. Try again.")
    }

    /** The models this key can use. It also shows whether the key works: if not, it throws an [IllegalStateException] that says why. */
    public suspend fun models(): List<String> = try { names() } catch (e: Refused) { throw IllegalStateException(e.message) }
    private suspend fun names() = when (provider) {
        AiProvider.Claude -> ask("/models?limit=100", null).list("data").map { it.str("id") }
        AiProvider.Gemini -> ask("/models?pageSize=200", null).list("models").filter { m -> (m["supportedGenerationMethods"] as? JsonArray)?.contains(JsonPrimitive("generateContent")) != false }.map { it.str("name").removePrefix("models/") }
        else -> ask("/models", null).list("data").map { it.str("id") }.sorted()
    }.filter(String::isNotEmpty)

    private suspend fun ask(path: String, body: JsonObject?): JsonObject = withContext(Dispatchers.IO) {
        val request = try {
            HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(if (body == null) 15 else 300)).header("Content-Type", "application/json").apply {
                when (provider) {
                    AiProvider.Claude -> { header("x-api-key", key); header("anthropic-version", "2026-10-21"); if (body != null && "fallbacks" in body) header("anthropic-beta", "server-side-fallback-2026-07-01") }
                    AiProvider.Gemini -> header("x-goog-api-key", key)
                    else -> if (key.isNotBlank()) header("Authorization", "Bearer $key")
                }
                if (body != null) POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            }.build()
        } catch (_: IllegalArgumentException) { refuse(422, "The key or the address has characters that cannot be right.") }
        val (status, bytes) = try { http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()).let { r -> r.get().let { it.statusCode() to it.body().use { b -> b.readNBytes(MOST + 1) } } } }
        catch (e: java.util.concurrent.ExecutionException) { if (e.cause is HttpTimeoutException) refuse(504, "The model took too long. Try again, or describe a smaller screen."); refuse(502, "The service cannot be reached. Check its address.") }
        catch (_: IOException) { refuse(502, "The service stopped in the middle of its answer. Try again.") }
        when (status) {
            in 200..299 -> {}
            401, 403 -> refuse(422, "The service does not accept this key."); 404 -> refuse(422, "The service does not know this model or address.")
            429 -> refuse(429, "The service is busy, or the limit of this key is used up. Try again later.")
            in 500..599 -> refuse(502, "The service has a problem at the moment. Try again later.")
            413 -> refuse(422, "The screen or the picture is too large for this service.")
            else -> {
                // Only the service knows why, such as an account without credit or a model that the account may not use.
                val why = reason(bytes)
                refuse(422, if (why.isEmpty()) "The service did not accept the request ($status). Check the model" + (if (body != null && ("\"image" in body.toString() || "inlineData" in body.toString())) ", and whether it can look at pictures." else ".") else "The service did not accept the request ($status). It says: $why")
            }
        }
        if (bytes.size > MOST) refuse(502, "The answer was too large.")
        try { Json.parseToJsonElement(bytes.decodeToString()).jsonObject } catch (_: IllegalArgumentException) { refuse(502, "The service answered with something that is not JSON. Check its address.") }
    }

    /** What the service says about an error, without the key if it repeats that. */
    private fun reason(bytes: ByteArray): String {
        val body = try { Json.parseToJsonElement(bytes.decodeToString()) } catch (_: IllegalArgumentException) { return "" }
        val error = ((body as? JsonArray)?.firstOrNull() ?: body).let { (it as? JsonObject)?.get("error") }
        val said = (error as? JsonObject)?.str("message") ?: (error as? JsonPrimitive)?.contentOrNull.orEmpty()
        return (if (key.isBlank()) said else said.replace(key, "…")).filter { !it.isISOControl() }.trim().let { if (it.length > 400) it.take(399) + "…" else it }
    }

    private fun segment(name: String) = URLEncoder.encode(name, Charsets.UTF_8)
    private fun JsonObject.list(name: String) = (this[name] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private companion object {
        const val MOST = 2_000_000
        // It never follows redirects, so a key only goes to the address it was made for.
        val http: HttpClient by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build() }
        val FALLBACKS = setOf("claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-6", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-6", "claude-sonnet-5-5")
    }
}

/** What a model may use on a screen it writes. An answer is only a proposal, and nothing new in it can reach the network or a person's data. */
internal object Proposal {
    private val ACTIONS = setOf("set", "toggle", "increment", "append", "insert", "remove", "move", "toggleItem", "merge", "reset", "undo", "redo", "sequence", "parallel", "when", "forEach", "delay", "setErrors", "clearErrors", "validate", "toast", "dialog", "sheet", "confirm", "scrollTo", "focus", "dismiss", "navigate", "back", "haptic")
    private val MEDIA = setOf("image", "video", "audio", "lottie")
    private val PARTS = setOf("schema", "id", "state", "computed", "root", "theme")
    private val ADDRESSES = setOf("src", "url", "poster", "name")

    fun instructions(catalog: Catalog, changes: Boolean = false): String = catalog.prompt(buildString {
        appendLine("More rules:")
        appendLine("- The root is usually a column with scroll true, spacing and modifier {\"padding\":16,\"fillWidth\":true}, or a scaffold when there is a topBar or bottomBar.")
        appendLine("- Every modifier size is a number. Colors are theme names such as primary, surfaceVariant or onSurface, so the screen works in light and dark. Text styles are Material names such as headlineSmall, titleMedium, bodyMedium.")
        appendLine("- Use only these actions: ${ACTIONS.joinToString()}. Load nothing from the network, and use no picture or video addresses: use icon, avatar with initials, or a box with a color instead.")
        appendLine("- Icon names are Material names in camelCase, such as home, search, favorite, person, shoppingCart.")
        appendLine("- Give inputs a label, and pictures and icon buttons a description. Write real, short texts for the screen the person describes.")
        append("- If you get a screen to change, answer with the whole screen, and keep everything the person did not mention.")
        if (changes) { appendLine()
            appendLine("- The screen already works with real data. Copy every bind, every repeat, every {{expression}}, every existing picture and every existing action exactly, including actions that are not in the list above. You may move them, and change how they look.")
            append("- Keep nodes of type \"use\" as they are. Leave out sources, strings, templates, icons and animations: they stay as they are without your help.")
        }
    })

    /** Without anything a screen of a model must not have. What was in [old] already may stay, exactly as it was. */
    fun clean(document: JsonObject, old: JsonObject? = null): JsonObject {
        val actions = mutableSetOf<JsonObject>(); val addresses = mutableSetOf<String>()
        fun learn(e: JsonElement) { when (e) { is JsonArray -> e.forEach(::learn); is JsonObject -> { if (e["do"] is JsonPrimitive) actions += e; e.forEach { (k, v) -> if (k in ADDRESSES && v is JsonPrimitive && v.isString) addresses += v.content; learn(v) } }; else -> {} } }
        old?.let(::learn)
        fun walk(value: JsonElement): JsonElement = when (value) {
            is JsonArray -> JsonArray(value.filterNot { it is JsonObject && it !in actions && it["do"].let { d -> d is JsonPrimitive && d.content !in ACTIONS } }.map(::walk))
            is JsonObject -> when {
                value in actions -> value
                // A made-up picture would stay empty for everyone, so an icon marks its place until someone adds a real one.
                value["type"].let { it is JsonPrimitive && it.content in MEDIA } && (value["props"] as? JsonObject).orEmpty().none { (k, v) -> k in ADDRESSES && v is JsonPrimitive && v.content in addresses } ->
                    JsonObject(value.filterKeys { it in setOf("id", "modifier", "if", "repeat") } + mapOf("type" to JsonPrimitive("icon"), "props" to buildJsonObject { put("name", "photo") }))
                else -> JsonObject(value.filterNot { (k, v) -> v is JsonPrimitive && v.isString && (k == "src" || k == "url" || k == "poster") && v.content !in addresses && (old != null || ":" in v.content) }.mapValues { (_, v) -> walk(v) })
            }
            else -> value
        }
        val new = JsonObject(document.filterKeys { it in PARTS }.mapValues { (_, v) -> walk(v) }); if (old == null) return new
        // A value may get a new start, but not turn into something else, or what reads it would break.
        val state = (old["state"] as? JsonObject).orEmpty(); val next = (new["state"] as? JsonObject).orEmpty()
        val both = state.mapValues { (k, v) -> next[k]?.takeIf { it::class == v::class && (it !is JsonPrimitive || v !is JsonPrimitive || it.isString == v.isString) } ?: v } + next.filterKeys { it !in state }
        val sums = (new["computed"] as? JsonObject).orEmpty() + (old["computed"] as? JsonObject).orEmpty()
        return JsonObject(old + new.filterKeys { it !in setOf("id", "state", "computed", "schema") } + buildMap { if (both.isNotEmpty()) put("state", JsonObject(both)); if (sums.isNotEmpty()) put("computed", JsonObject(sums)) })
    }

    /** The screen as a model should see it. Drawings are long and stay as they are. */
    fun shown(document: JsonObject): JsonObject = JsonObject(document.filterKeys { it !in setOf("icons", "animations", "meta", "revision") })

    /** What ties a screen to its data and to the app, in words a person understands. */
    private fun ties(document: JsonObject): Map<String, String> {
        val out = linkedMapOf<String, String>(); val data = listOf("state", "computed", "sources").flatMap { (document[it] as? JsonObject).orEmpty().keys }.toSet() + "env"
        fun visit(e: JsonElement) {
            when (e) {
                is JsonArray -> e.forEach(::visit)
                is JsonObject -> {
                    val act = e.str("do")
                    if (act.isNotEmpty() && (act !in ACTIONS || act == "navigate")) { val args = e["args"] as? JsonObject ?: JsonObject(emptyMap()); val to = args.str("route").ifEmpty { args.str("url") }; out["do:$act:$to"] = if (act == "navigate") "opening “$to”" else "the action “$act”" + if (to.isEmpty()) "" else " to $to" }
                    (e["props"] as? JsonObject)?.let { p -> p.str("bind").takeIf { it.isNotEmpty() }?.let { out["bind:$it"] = "the field for “$it”" }; if (e.str("type") == "use") p.str("template").let { out["use:$it"] = "the component “${it.removePrefix("shared:")}”" } }
                    (e["repeat"] as? JsonObject)?.str("items")?.takeIf { it.isNotEmpty() }?.let { out["list:$it"] = "the list “$it”" }
                    e.values.forEach(::visit)
                }
                is JsonPrimitive -> if (e.isString) SHOWN.findAll(e.content).forEach { m -> NAMES.findAll(QUOTED.replace(m.groupValues[1], "")).map { it.value }.filter { it.substringBefore('.') in data }.forEach { out["shows:$it"] = "the value “$it”" } }
            }
        }
        document["root"]?.let(::visit); return out
    }
    fun lost(old: JsonObject, new: JsonObject): List<String> { val now = ties(new); return ties(old).filterKeys { it !in now }.values.distinct() }

    fun routes(document: JsonElement): Set<String> = buildSet {
        fun visit(e: JsonElement) { when (e) { is JsonArray -> e.forEach(::visit); is JsonObject -> { if (e.str("do") == "navigate") (e["args"] as? JsonObject)?.str("route")?.takeIf { it.isNotEmpty() && "{{" !in it }?.let { add(it.substringBefore('?')) }; e.values.forEach(::visit) }; else -> {} } }
        visit(document)
    }
    private val SHOWN = Regex("\\{\\{(.+?)\\}\\}"); private val NAMES = Regex("(?<![\\w.])[A-Za-z_]\\w*(?:\\.[A-Za-z_]\\w*)*(?!\\()"); private val QUOTED = Regex("'[^']*'")
}
