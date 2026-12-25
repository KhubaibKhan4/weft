package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.Base64

/** What the page can ask for. Every change names the version the person was looking at, so nobody acts on something they have not seen. */
internal class DashboardApi(private val rollouts: SavedRollouts, private val store: ScreenStore, private val linter: Linter, private val limits: Limits, private val saveImage: (suspend (String, ByteArray) -> String)?, private val loadsImages: Boolean = false, private val goals: List<String> = emptyList()) {
    /** The team's own components, or its own idea of a built-in one, for the builder. */
    private val components = buildJsonArray {
        linter.catalog.components.values.filter { it != Catalog.Default.components[it.name] }.forEach { c ->
            addJsonObject {
                put("name", c.name); put("description", c.description); put("container", c.container)
                putJsonArray("events") { c.events.forEach { add(it) } }; putJsonArray("slots") { c.slots.forEach { add(it) } }
                putJsonArray("props") { c.props.forEach { p -> addJsonObject { put("name", p.name); put("type", p.type); put("required", p.required); putJsonArray("options") { p.options.forEach { add(it) } } } } }
            }
        }
    }

    private val pretty = Json(WeftJson) { prettyPrint = true; prettyPrintIndent = "  " }

    suspend fun list(user: DashboardUser): JsonObject {
        rollouts.sync()
        val screens = rollouts.screens.associateBy { it.id }; val drafts = store.drafts().associateBy { it.screen }
        return buildJsonObject {
            putJsonObject("user") { put("name", user.name); put("edit", user.canEdit); put("release", user.canRelease) }
            putJsonArray("screens") {
                (screens.keys + drafts.keys).sorted().forEach { id ->
                    addJsonObject {
                        put("id", id); put("published", screens[id]?.published?.revision)
                        rollouts.status(id)?.let { put("rollout", rollout(it)) }
                        screens[id]?.plan?.let { put("plan", plan(it)) }
                        drafts[id]?.let { putJsonObject("draft") { put("by", it.by); put("at", it.at) } }
                    }
                }
            }
        }
    }

    suspend fun screen(id: String): JsonObject {
        rollouts.sync()
        val saved = store.load(id); val draft = store.draft(id)
        if (saved == null && draft == null) refuse(404, "There is no screen named '$id'.")
        return buildJsonObject {
            put("id", id); put("version", saved?.version ?: 0); put("components", components); put("pictures", loadsImages); put("uploads", saveImage != null); putJsonArray("goals") { goals.forEach { add(it) } }
            // What someone would change next: the newest version that is out.
            (saved?.next?.document ?: saved?.plan?.takeIf { it.back == null }?.document ?: saved?.published)?.let { put("text", text(it)) }
            saved?.published?.let { put("liveText", text(it)) }
            put("published", saved?.published?.revision)
            rollouts.status(id)?.let { put("rollout", rollout(it)) }
            saved?.plan?.let { put("plan", plan(it)) }
            draft?.let { putJsonObject("draft") { put("text", it.text); put("by", it.by); put("at", it.at); put("version", it.version) } }
            putJsonArray("history") {
                rollouts.history(id).forEach { addJsonObject { put("action", it.action); put("by", it.by); put("at", it.at); put("detail", it.detail); put("revision", it.document?.revision) } }
            }
        }
    }

    suspend fun version(id: String, revision: Long?): JsonObject {
        val document = rollouts.history(id, 1_000).firstNotNullOfOrNull { e -> e.document?.takeIf { it.revision == revision } } ?: refuse(404, "That version is no longer in the history.")
        return buildJsonObject { put("text", text(document)) }
    }

    suspend fun save(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val text = body["text"]?.jsonPrimitive?.contentOrNull ?: refuse(400, "There is no text to save.")
        if (text.length > limits.maxPayloadChars) refuse(413, "This screen is too large.")
        val draft = ScreenDraft(id, text, user.name, System.currentTimeMillis(), body.number("version") + 1)
        if (!store.saveDraft(draft)) refuse(409, conflict(id))
        return buildJsonObject { put("version", draft.version) }
    }

    fun generated(raw: String): JsonObject {
        if (raw.length > limits.maxPayloadChars) refuse(413, "Generated screen is too large.")
        val generated = decoded(raw.trim().removePrefix("```json").removeSuffix("```").trim())
        // Treat model output as an untrusted layout. Do not carry actions, timers, or data sources into the builder.
        fun layout(node: Node): Node {
            if (node.type !in setOf("column", "row", "text", "button")) refuse(422, "The generator returned an unsupported component.")
            fun fields(values: JsonObject, keys: Set<String>) = JsonObject(values.filter { (key, value) ->
                key in keys && value is JsonPrimitive
            })
            return Node(node.type, props = fields(node.props, setOf("text", "style", "spacing", "scroll")),
                modifier = fields(node.modifier, setOf("padding", "fillWidth")), children = node.children.map(::layout))
        }
        val document = Document("generated", layout(generated.root))
        val errors = linter.lint(document).filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) refuse(422, "Generated screen needs changes. Try a simpler prompt.", errors)
        return buildJsonObject { put("text", text(document)) }
    }

    private fun decoded(text: String) = try { Document.decode(text, limits) } catch (e: WeftException) { refuse(422, "Fix the JSON first: ${e.message}") }
    private fun screen(body: JsonObject) = Json.parseToJsonElement(decoded(body["text"]?.let { (it as? JsonPrimitive)?.contentOrNull } ?: refuse(400, "There is no screen to change.")).encode()).jsonObject

    /** Says which texts the screen has in which language, and changes them if there is a `step`. */
    fun languages(body: JsonObject): JsonObject {
        val document = screen(body); val step = body["step"] as? JsonObject ?: return Languages.parts(document)
        return buildJsonObject { put("text", text(decoded(Languages.change(document, step).toString()))) }
    }

    /** Says what on the screen can be connected, and connects it if there is a `step`. */
    fun wire(body: JsonObject): JsonObject {
        val document = screen(body)
        val step = body["step"] as? JsonObject ?: return Languages.spelled(document) { Wiring.parts(it) }
        if (step["do"] == JsonPrimitive("match")) return Languages.spelled(document) { Wiring.match(it, step) }
        return buildJsonObject { put("text", text(decoded(Languages.spelled(document) { Wiring.connect(it, step) }.toString()))) }
    }

    suspend fun discard(id: String, body: JsonObject): JsonObject {
        if (!store.deleteDraft(id, body.number("version"))) refuse(409, conflict(id))
        return DONE
    }

    /** The draft this person looked at, if it may go out. */
    private suspend fun ready(id: String, body: JsonObject): Pair<ScreenDraft, Document> {
        val draft = store.draft(id)?.takeIf { it.version == body.number("draft") } ?: refuse(409, conflict(id))
        val written = try { Document.decode(draft.text, limits) } catch (e: WeftException) { refuse(422, "The draft cannot be read: ${e.message}") }
        // Someone may have pasted real data as an example answer. It is for the preview only.
        val document = written.copy(meta = JsonObject(written.meta - Wiring.REPLIES))
        if (document.id != id) refuse(422, "The draft's \"id\" is \"${document.id}\", but this screen is named \"$id\".")
        val errors = linter.lint(document).filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) refuse(422, "Fix the errors in the draft first.", errors)
        return draft to document
    }

    /** Restore only a revision that was actually published. Keep the current draft and push policy. */
    suspend fun restore(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val saved = current(id, body) ?: refuse(404, "Screen not found.")
        if (saved.next != null || saved.plan != null) refuse(409, "Finish the rollout or scheduled release first.")
        val revision = body.number("revision")
        val old = rollouts.history(id, 1000).firstOrNull {
            it.action in setOf("publish", "finish", "restore") && it.document?.revision == revision
        }?.document ?: refuse(404, "This published revision is no longer available.")
        val now = System.currentTimeMillis()
        if (old.expiresAt?.let { it <= now } == true) refuse(422, "This document has expired.")
        val restored = old.copy(revision = maxOf(now, saved.published.revision + 1))
        val errors = linter.lint(restored).filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) refuse(422, "This revision is no longer compatible.", errors)
        if (!store.save(saved.copy(published = restored, version = saved.version + 1),
                ScreenEvent(id, "restore", user.name, now, revision.toString(), restored))) refuse(409, "Screen changed. Refresh before restoring.")
        rollouts.sync()
        return DONE
    }

    suspend fun release(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val percent = body.share(); val goal = (body["goal"] as? JsonPrimitive)?.contentOrNull
        if (goal != null && goal !in goals) refuse(400, "This server does not count \"$goal\".")
        if (goal != null && percent !in 1.0..99.0) refuse(400, "In a test, some people have to see the version from before.")
        val (draft, document) = ready(id, body); val saved = current(id, body)
        // The server's own values stay the server's.
        if (percent == 100.0) {
            if (saved?.next != null) refuse(409, "Some users already see another new version. Give it to everyone or take it back first.")
            rollouts.publish(document, saved?.push.orEmpty(), user.name)
        } else {
            if (saved == null) refuse(409, "This screen is new, so there is no older version for the other users. Release it to everyone.")
            if (saved.plan != null) refuse(409, "A planned version is waiting or showing. End or cancel it first.")
            if (saved.next?.goal != null) refuse(409, "An A/B test is running. End it first.")
            rollouts.start(document, percent, push = saved.push, by = user.name, goal = goal)
        }
        // If someone saved in the meantime, their draft stays.
        store.deleteDraft(id, draft.version)
        return DONE
    }

    /** Plans the draft for later. The times are epoch milliseconds, so nobody has to agree on a time zone. */
    suspend fun plan(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val at = body.number("at"); val until = body["until"]?.takeIf { it != JsonNull }?.let { body.number("until") }; val now = System.currentTimeMillis()
        if (at < now - 60_000) refuse(422, "The start is in the past. To release now, use the buttons above.")
        if (until != null && until <= at) refuse(422, "The end has to be after the start.")
        val (draft, document) = ready(id, body)
        val saved = current(id, body) ?: refuse(409, "This screen is new, so there is nothing to show until then. Release it to everyone first.")
        if (saved.next != null) refuse(409, "Some users already see a new version. Give it to everyone or take it back first.")
        if (saved.plan?.back != null) refuse(409, "Another planned version is showing now. End it first.")
        rollouts.schedule(document, at, until, user.name)
        store.deleteDraft(id, draft.version)
        return DONE
    }

    suspend fun endPlan(id: String, body: JsonObject, user: DashboardUser, keep: Boolean): JsonObject {
        current(id, body)
        if (!(if (keep) rollouts.cancelSchedule(id, user.name) else rollouts.endSchedule(id, user.name))) refuse(409, "This plan has already ended.")
        return DONE
    }

    /** Saves what the Figma plugin made as drafts: all of it, or nothing. Asks first if that would replace someone's draft. */
    suspend fun import(body: JsonObject, user: DashboardUser): JsonObject {
        if (body["weft"] != JsonPrimitive("figma") || body["version"] != JsonPrimitive(1)) refuse(400, "This did not come from the Weft plugin for Figma, or from a newer version of it.")
        val replace = (body["replace"] as? JsonPrimitive)?.booleanOrNull == true
        val screens = (body["screens"] as? JsonArray).orEmpty().map { s ->
            val screen = s as? JsonObject; val id = (screen?.get("id") as? JsonPrimitive)?.contentOrNull; val document = screen?.get("document") as? JsonObject
            if (id == null || !SAFE.matches(id) || id.length > 100 || document == null) refuse(400, "This file is damaged.")
            val decoded = try { Document.decode(document.toString(), limits) } catch (e: WeftException) { refuse(422, "\"$id\" cannot be read: ${e.message}") }
            if (decoded.id != id) refuse(400, "This file is damaged.")
            Imported(id, decoded, (screen["notes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        }
        if (screens.isEmpty() || screens.size > 200 || screens.distinctBy { it.id }.size < screens.size) refuse(400, "This file has no screens, or too many.")
        val old = store.drafts().associateBy { it.screen }; val taken = screens.mapNotNull { old[it.id] }
        if (taken.isNotEmpty() && !replace) return buildJsonObject { putJsonArray("taken") { taken.forEach { addJsonObject { put("id", it.screen); put("by", it.by) } } } }

        val pictures = (body["images"] as? JsonArray).orEmpty().map { i ->
            val key = ((i as? JsonObject)?.get("key") as? JsonPrimitive)?.contentOrNull ?: refuse(400, "This file is damaged.")
            val bytes = try { Base64.getDecoder().decode((i["data"] as? JsonPrimitive)?.contentOrNull.orEmpty()) } catch (_: IllegalArgumentException) { refuse(400, "This file is damaged.") }
            key to bytes
        }
        val names = pictures.associate { (key, bytes) -> key to (fileName(bytes) ?: refuse(422, "One of the pictures is not a PNG, JPEG, GIF or WebP.")) }
        val addresses = saveImage?.let { save -> pictures.associate { (key, bytes) -> "figma:$key" to save(names.getValue(key), bytes) } }.orEmpty()
        return buildJsonObject {
            putJsonArray("screens") {
                screens.forEach { s ->
                    val document = Document.decode(addressed(Json.parseToJsonElement(s.document.encode()), addresses).toString(), limits)
                    val saved = store.saveDraft(ScreenDraft(s.id, text(document), user.name, System.currentTimeMillis(), (old[s.id]?.version ?: 0) + 1))
                    addJsonObject {
                        put("id", s.id); put("saved", saved)
                        putJsonArray("notes") {
                            s.notes.forEach { add(it) }
                            linter.lint(document).filter { it.severity == Severity.Error }.forEach { add(it.message) }
                            if (saveImage == null && "\"figma:" in document.encode()) add("Its pictures are missing, because this server has no place to keep them.")
                        }
                    }
                }
            }
        }
    }
    /** Keeps a picture someone chose in the builder, and tells its address. */
    suspend fun picture(body: JsonObject): JsonObject {
        val save = saveImage ?: refuse(404, "This server has no place to keep pictures.")
        val bytes = try { Base64.getDecoder().decode((body["data"] as? JsonPrimitive)?.contentOrNull.orEmpty()) } catch (_: IllegalArgumentException) { refuse(400, "This file is damaged.") }
        if (bytes.size > MAX_PICTURE) refuse(413, "This picture is too large. The most is ${MAX_PICTURE / 1_000_000} MB.")
        val name = fileName(bytes) ?: refuse(422, "This is not a PNG, JPEG, GIF or WebP picture.")
        return buildJsonObject { put("url", save(name, bytes)) }
    }
    /** Made from the content, so the same picture is kept once. Null if this is not a picture. */
    private fun fileName(bytes: ByteArray): String? = kind(bytes)?.let { "${MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { b -> "%02x".format(b) }.take(32)}.$it" }
    private class Imported(val id: String, val document: Document, val notes: List<String>)

    private fun addressed(e: JsonElement, addresses: Map<String, String>): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { addressed(it.value, addresses) })
        is JsonArray -> JsonArray(e.map { addressed(it, addresses) })
        is JsonPrimitive -> if (e.isString) addresses[e.content]?.let(::JsonPrimitive) ?: e else e
    }

    /** By the first bytes, because a name proves nothing. SVG is refused: it can hold scripts. */
    private fun kind(b: ByteArray): String? {
        fun at(offset: Int, text: String) = b.size >= offset + text.length && text.indices.all { b[offset + it] == text[it].code.toByte() }
        return when { at(0, "\u0089PNG\r\n") -> "png"; at(0, "\u00FF\u00D8\u00FF") -> "jpg"; at(0, "GIF8") -> "gif"; at(0, "RIFF") && at(8, "WEBP") -> "webp"; else -> null }
    }

    suspend fun percent(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val share = body.share(); if (current(id, body)?.next?.goal != null) refuse(409, "A test keeps its percentage, or people who change versions would blur the result.")
        if (!rollouts.percent(id, share, user.name)) refuse(409, ENDED)
        return DONE
    }

    suspend fun end(id: String, body: JsonObject, user: DashboardUser, finish: Boolean): JsonObject {
        // Taking a bad version back must not fail because someone else changed the percentage a moment ago.
        if (finish) current(id, body)
        if (!(if (finish) rollouts.finish(id, user.name) else rollouts.rollback(id, user.name))) refuse(409, ENDED)
        return DONE
    }

    private suspend fun current(id: String, body: JsonObject): SavedScreen? = store.load(id).also {
        if ((it?.version ?: 0) != body.number("version")) refuse(409, "Someone else changed this screen just now. Look at it again before you continue.")
    }

    private suspend fun conflict(id: String) = store.draft(id)?.let { "${it.by} saved a newer draft. Reload to see it." } ?: "This draft was released or discarded. Reload to continue."

    private fun rollout(status: RolloutStatus) = buildJsonObject { put("percent", status.percent); put("served", status.served); put("failing", status.failing); put("revision", status.candidate.revision)
        status.test?.let { t -> putJsonObject("test") { put("goal", t.goal); put("people", t.people); put("reached", t.reached); put("oldPeople", t.oldPeople); put("oldReached", t.oldReached); put("verdict", t.verdict.name) } }
    }
    private fun plan(plan: SavedPlan) = buildJsonObject { put("at", plan.at); put("until", plan.until); put("by", plan.by); put("running", plan.back != null) }

    // The revision is set on release, and would only confuse in the editor.
    private fun text(document: Document) = pretty.encodeToString(JsonElement.serializer(), JsonObject(Json.parseToJsonElement(document.encode()).jsonObject - "revision"))

    private fun JsonObject.number(name: String) = (this[name] as? JsonPrimitive)?.longOrNull ?: refuse(400, "\"$name\" is missing.")
    private fun JsonObject.share() = (this["percent"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in 0.0..100.0 } ?: refuse(400, "A percentage is between 0 and 100.")

    private companion object { val DONE = JsonObject(emptyMap()); const val ENDED = "This rollout has already ended." }
}
