package dev.weft.dashboard

import dev.weft.core.*
import kotlinx.serialization.json.*

/**
 * Answers one message of the Model Context Protocol, so tools such as Claude Code, Codex, Gemini CLI, Cursor or VS Code can work on the screens
 * of this app. Mount it at an address that takes POST requests, and check who asks: [user] says what they may do. Returns null for a
 * notification, which gets the status 202 without a body.
 */
public suspend fun Dashboard.mcp(message: JsonObject, user: DashboardUser): JsonObject? {
    val id = message["id"]; val params = message["params"] as? JsonObject ?: JsonObject(emptyMap()); val method = message.str("method")
    if (id == null || id == JsonNull || method.isEmpty()) return null
    fun reply(name: String, value: JsonElement) = buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put(name, value) }
    fun error(code: Int, text: String) = reply("error", buildJsonObject { put("code", code); put("message", text) })
    return when (method) {
        "initialize" -> reply("result", buildJsonObject {
            put("protocolVersion", params.str("protocolVersion").takeIf { it in MCP_VERSIONS } ?: MCP_VERSIONS.first())
            putJsonObject("capabilities") { putJsonObject("tools") {} }; putJsonObject("serverInfo") { put("name", "weft"); put("title", "Weft"); put("version", "0.2.0") }
            put("instructions", "Works on the screens of one app, which are Weft documents in JSON. Call list_components before writing a screen, check_screen before saving it, and save_draft to keep it. repair_screen mends broken JSON, and check_accessibility finds what is hard to use. For several screens that belong together, use list_links to see that each can be reached. People see a screen only after release_screen, so release only when the person asked for it.")
        })
        "ping" -> reply("result", JsonObject(emptyMap()))
        "tools/list" -> reply("result", buildJsonObject { put("tools", JsonArray(TOOLS.filter { it.allowed(user) }.map { it.description })) })
        "tools/call" -> {
            val tool = TOOLS.find { it.name == params.str("name") && it.allowed(user) } ?: return error(-32602, "There is no such tool, or this token may not use it.")
            fun result(text: String, failed: Boolean) = reply("result", buildJsonObject { putJsonArray("content") { addJsonObject { put("type", "text"); put("text", text) } }; put("isError", failed) })
            try { result(tool.run(api, user, params["arguments"] as? JsonObject ?: JsonObject(emptyMap())), false) }
            catch (e: Refused) { result((listOf(e.message.orEmpty()) + e.issues.map { "${it.message} (${it.at})" }).joinToString("\n"), true) }
            catch (e: WeftException) { result(e.message.orEmpty(), true) }
        }
        else -> error(-32601, "Unknown method")
    }
}

/** The versions of the protocol that [mcp] speaks, newest first. */
public val MCP_VERSIONS: List<String> = listOf("2025-11-25", "2025-06-18", "2025-03-26")

private class Tool(val name: String, title: String, about: String, private val schema: JsonObject, val allowed: (DashboardUser) -> Boolean, reads: Boolean, open: Boolean = false, val run: suspend (DashboardApi, DashboardUser, JsonObject) -> String) {
    val description = buildJsonObject { put("name", name); put("title", title); put("description", about); put("inputSchema", schema); putJsonObject("annotations") { put("readOnlyHint", reads); if (!reads) put("destructiveHint", open); put("openWorldHint", open) } }
}
private fun schema(vararg fields: Pair<String, String>, required: Set<String> = fields.map { it.first }.toSet()) = buildJsonObject {
    put("type", "object"); putJsonObject("properties") { fields.forEach { (name, about) -> putJsonObject(name) { put("type", if (name == "document" || name == "texts") "object" else if (name == "percent" || name == "version" || name == "minutes") "number" else "string"); put("description", about) } } }
    putJsonArray("required") { required.forEach { add(it) } }; put("additionalProperties", false)
}
private fun JsonObject.need(name: String) = str(name).ifEmpty { refuse(422, "\"$name\" is missing.") }
private fun JsonObject.document() = (this["document"] as? JsonObject ?: (this["document"] as? JsonPrimitive)?.contentOrNull?.let { try { Json.parseToJsonElement(it) as? JsonObject } catch (_: IllegalArgumentException) { null } } ?: refuse(422, "\"document\" has to be a Weft document.")).toString()

private val TOOLS = listOf(
    Tool("list_screens", "List screens", "All screens of the app: which are live, which have a draft, and how a gradual release is going.", schema(), { true }, true) { api, user, _ -> api.list(user).getValue("screens").toString() },
    Tool("read_screen", "Read a screen", "The document of one screen, live and as a draft, with its version numbers and the team's comments.", schema("id" to "Name of the screen, such as home"), { true }, true) { api, _, a ->
        val s = api.screen(a.need("id")); JsonObject(s.filterKeys { it in setOf("id", "version", "published", "offline", "liveText", "draft", "rollout", "plan", "notes") }).toString()
    },
    Tool("list_components", "List components", "Everything a screen can use, with props, slots and events, and how a document is built. Read it before writing a screen.", schema("name" to "Only this component, for its details", required = emptySet()), { true }, true) { api, _, a -> api.guide(a.str("name")) },
    Tool("check_screen", "Check a screen", "Finds mistakes in a document, and lists what would change for people. Saves nothing.", schema("id" to "Name of the screen", "document" to "The whole Weft document"), { true }, true) { api, _, a ->
        api.check(a.need("id"), buildJsonObject { put("text", a.document()) }).toString()
    },
    Tool("save_draft", "Save a draft", "Saves a whole screen as a draft. Nobody but the team sees it. For a new screen or draft, version is 0. Otherwise it is the draft's version from read_screen.", schema("id" to "Name of the screen", "document" to "The whole Weft document", "version" to "Version of the draft that this replaces, or 0"), { it.canEdit }, false) { api, user, a ->
        val id = a.need("id"); val text = a.document(); val saved = api.save(id, buildJsonObject { put("text", api.neat(text)); put("version", a["version"] ?: JsonPrimitive(0)) }, user)
        val errors = api.check(id, buildJsonObject { put("text", text) }).getValue("findings"); "Saved as version ${saved["version"]}. Findings: $errors"
    },
    Tool("repair_screen", "Repair a screen", "Mends broken JSON and misspelled parts by rules, and says what it did and what is left. Saves nothing.", schema("text" to "The broken text", "id" to "Name of the screen"), { it.canEdit }, true) { api, _, a ->
        api.repair(buildJsonObject { put("text", (a["text"] as? JsonObject)?.toString() ?: a.need("text")); put("id", a.need("id")) }).toString()
    },
    Tool("check_accessibility", "Check accessibility", "Finds poor contrast, small targets, and missing labels and descriptions. Those marked easy are fixed in fixedDocument, which is not saved.", schema("document" to "The whole Weft document"), { true }, true) { api, user, a ->
        val body = buildJsonObject { put("text", a.document()) }; val found = api.review(body); val fixed = if (user.canEdit && found.getValue("issues").jsonArray.any { it.jsonObject["easy"] == JsonPrimitive(true) }) try { api.accessible(body).str("text") } catch (_: Refused) { "" } else ""
        JsonObject(found + if (fixed.isEmpty()) emptyMap() else mapOf("fixedDocument" to Json.parseToJsonElement(fixed))).toString()
    },
    Tool("list_links", "List links between screens", "Which screens open which, names that are opened but do not exist, and screens that no other screen opens.", schema(), { true }, true) { api, _, _ -> api.links().toString() },
    Tool("read_texts", "Read the texts of a screen", "All texts by language, how many are missing in each, and \"loose\" texts that are not in the list yet.", schema("id" to "Name of the screen"), { true }, true) { api, _, a -> Languages.parts(api.newest(a.need("id"))).toString() },
    Tool("write_texts", "Translate a screen", "Saves texts of one language as a draft, by the keys from read_texts. It adds the language if it is new. Keep names in {braces}. If the screen has no languages yet, call it first with the language its texts are in now and empty texts, to get the keys.",
        schema("id" to "Name of the screen", "language" to "Code such as en or pt-BR", "texts" to "Key to text"), { it.canEdit }, false) { api, user, a ->
        val id = a.need("id"); val code = a.need("language"); val texts = a["texts"] as? JsonObject ?: refuse(422, "\"texts\" has to be an object."); val before = api.newest(id); var doc = before; val parts = Languages.parts(doc)
        fun step(name: String) = buildJsonObject { put("do", name); put("language", code); put("texts", texts) }
        if (parts.str("base").isEmpty() || parts.getValue("loose").jsonArray.isNotEmpty() && parts.str("base") == code) doc = Languages.change(doc, step("start"))
        else if (parts.getValue("languages").jsonArray.none { it.jsonObject.str("code") == code }) doc = Languages.change(doc, step("add"))
        val known = Languages.parts(doc).getValue("texts").jsonArray.map { it.jsonObject.str("key") }.toSet(); (texts.keys - known).firstOrNull()?.let { refuse(422, "There is no text with the key \"$it\". Call read_texts for the keys.") }
        if (texts.isNotEmpty()) doc = Languages.change(doc, step("write"))
        val saved = api.save(id, buildJsonObject { put("text", api.neat(doc.toString())); put("version", api.draftVersion(id)) }, user); "Saved as version ${saved["version"]}. " + Languages.parts(doc)
    },
    Tool("list_shared_components", "List shared components", "Parts that many screens use, where each is used, and how a screen uses one. Prefer them over making the same part again.", schema(), { true }, true) { api, _, _ -> JsonObject(api.shared().filterKeys { it == "parts" }).toString() },
    Tool("discard_draft", "Discard a draft", "Throws away the unreleased changes of a screen. Nobody can get them back, so only do this when the person asked for it.", schema("id" to "Name of the screen", "version" to "Version of the draft, from read_screen"), { it.canEdit }, false, true) { api, user, a ->
        val id = a.need("id"); api.discard(id, buildJsonObject { put("version", a["version"] ?: JsonNull) }); api.workspace.record(id, user.name, "Discarded the draft of"); "Discarded."
    },
    Tool("release_screen", "Release a screen", "Shows the draft to real users: to everyone, or to a share of them with percent. Only do this when the person asked for it.", schema("id" to "Name of the screen", "percent" to "Share of the users, from 1 to 100"), { it.canRelease }, false, true) { api, user, a ->
        val id = a.need("id"); val s = api.screen(id); val draft = (s["draft"] as? JsonObject)?.get("version") ?: refuse(409, "This screen has no draft to release.")
        api.release(id, buildJsonObject { put("percent", a["percent"] ?: JsonPrimitive(100)); put("draft", draft); put("version", s["version"] ?: JsonPrimitive(0)) }, user); api.workspace.notifyRelease(id, "Released a version"); "Released."
    },
    Tool("read_analytics", "Read analytics", "What people did in the app lately: events, screens, versions, crashes.", schema("minutes" to "How far back, up to 1440", required = emptySet()), { true }, true) { api, _, a ->
        api.workspace.insights.snapshot(((a["minutes"] as? JsonPrimitive)?.doubleOrNull ?: 1440.0).toInt().coerceIn(5, 1440), emptyMap(), listOf("screen_view", "tap", "purchase")).toString().take(60_000)
    },
)
