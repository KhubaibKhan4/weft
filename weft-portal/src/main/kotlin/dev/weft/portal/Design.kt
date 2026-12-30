package dev.weft.portal

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*

/** The colors, corners and spacing a project's screens share. It reaches people only through drafts, like any other change. */
@Serializable
internal data class Design(val name: String = "", val theme: ThemeSpec = ThemeSpec(), val by: String = "", val at: Long = 0)

private val COLOR = Regex("#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})"); private val TOKEN = Regex("[A-Za-z][A-Za-z0-9]{0,59}")

internal suspend fun Portal.design(app: App): Design? = store.get("design", app.id)?.let { Json.decodeFromString<Design>(it.data) }

internal suspend fun Portal.saveDesign(app: App, body: JsonObject, by: Account): Design {
    val name = body.text("name").trim(); if (name.length > 60) refuse(422, "The name can have at most 60 characters.")
    val theme = try { WeftJson.decodeFromJsonElement(ThemeSpec.serializer(), body["theme"] ?: refuse(400, "There are no colors to save.")) } catch (_: SerializationException) { refuse(422, "This is not a design system.") } catch (_: IllegalArgumentException) { refuse(422, "This is not a design system.") }
    for (colors in listOf(theme.light, theme.dark)) {
        if (colors.size > 200) refuse(422, "A design system can have at most 200 colors.")
        colors.forEach { (k, v) -> if (!TOKEN.matches(k)) refuse(422, "\"${k.take(60)}\" cannot be a name. Use letters and digits, and start with a letter."); if (!COLOR.matches(v)) refuse(422, "$k needs a color such as #0B6E4F.") }
    }
    for (sizes in listOf(theme.spacing, theme.radius)) sizes.forEach { (k, v) -> if (!TOKEN.matches(k) || !v.isFinite() || v !in 0f..200f) refuse(422, "${k.take(60)} needs a number from 0 to 200.") }
    if (!theme.fontScale.isFinite() || theme.fontScale !in .5f..2f) refuse(422, "The text size needs a number from 0.5 to 2.")
    val next = Design(name.ifEmpty { "${app.name} design" }, theme, by.email, clock())
    repeat(5) { if (store.put("design", app.id, store.get("design", app.id)?.version ?: 0, Json.encodeToString(next))) return next }
    refuse(409, "Someone else is changing this. Try again.")
}

/** Puts the design system into [ids], as drafts. Returns the screens that changed, and those someone else saved in the meantime. */
internal suspend fun Portal.applyDesign(app: App, ids: Set<String>, by: Account): Pair<List<String>, List<String>> {
    val theme = design(app)?.theme ?: refuse(409, "Save the design system first."); val json = WeftJson.encodeToJsonElement(ThemeSpec.serializer(), theme); val pretty = Json { prettyPrint = true }
    val r = running(app.id); val drafts = r.screens.drafts().associateBy { it.screen }; val changed = mutableListOf<String>(); val missed = mutableListOf<String>()
    for (id in (r.screens.versions().keys + drafts.keys).filter { it in ids }.sorted()) {
        val draft = drafts[id]; val now = try { draft?.let { Json.parseToJsonElement(it.text).jsonObject } } catch (_: IllegalArgumentException) { missed += id; continue }
            ?: r.screens.load(id)?.let { s -> JsonObject(Json.parseToJsonElement((s.next?.document ?: s.published).encode()).jsonObject - "revision") } ?: continue
        if (now["theme"] == json) continue
        // Colors a screen has under its own names stay, since its parts may use them.
        val own = (now["theme"] as? JsonObject); fun merged(part: String) = JsonObject((own?.get(part) as? JsonObject).orEmpty().filterKeys { it !in ROLES && it !in ROLES.map { r -> "on" + r.replaceFirstChar(Char::uppercase) } } + (json.jsonObject[part] as? JsonObject).orEmpty())
        val mixed = JsonObject(json.jsonObject + listOf("light", "dark").associateWith(::merged).filterValues { it.isNotEmpty() })
        if (own == mixed) continue
        val next = JsonObject(buildMap { now["schema"]?.let { put("schema", it) }; now["id"]?.let { put("id", it) }; put("theme", mixed); putAll(now - "theme") })
        if (r.screens.saveDraft(ScreenDraft(id, pretty.encodeToString(JsonElement.serializer(), next), by.email, clock(), (draft?.version ?: 0) + 1, draft?.let { it.authors + it.by }.orEmpty() + by.email))) changed += id else missed += id
    }
    return changed to missed
}

private val ROLES = setOf("primary", "primaryContainer", "secondary", "secondaryContainer", "tertiary", "tertiaryContainer", "background", "surface", "surfaceVariant", "error", "outline", "surfaceContainer", "surfaceContainerHigh", "surfaceContainerHighest", "surfaceContainerLow")
