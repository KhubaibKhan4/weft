package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.json.*

/** What the page can ask for. Every change names the version the person was looking at, so nobody acts on something they have not seen. */
internal class DashboardApi(private val rollouts: SavedRollouts, private val store: ScreenStore, private val linter: Linter, private val limits: Limits) {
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
            put("id", id); put("version", saved?.version ?: 0)
            // What someone would change next: the newest version that is out.
            (saved?.next?.document ?: saved?.published)?.let { put("text", text(it)) }
            put("published", saved?.published?.revision)
            rollouts.status(id)?.let { put("rollout", rollout(it)) }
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

    suspend fun discard(id: String, body: JsonObject): JsonObject {
        if (!store.deleteDraft(id, body.number("version"))) refuse(409, conflict(id))
        return DONE
    }

    suspend fun release(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val percent = body.share()
        val draft = store.draft(id)?.takeIf { it.version == body.number("draft") } ?: refuse(409, conflict(id))
        val document = try { Document.decode(draft.text, limits) } catch (e: WeftException) { refuse(422, "The draft cannot be read: ${e.message}") }
        if (document.id != id) refuse(422, "The draft's \"id\" is \"${document.id}\", but this screen is named \"$id\".")
        val errors = linter.lint(document).filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) refuse(422, "Fix the errors in the draft first.", errors)
        val saved = current(id, body)
        // The server's own values stay the server's.
        if (percent == 100.0) {
            if (saved?.next != null) refuse(409, "Some users already see another new version. Give it to everyone or take it back first.")
            rollouts.publish(document, saved?.push.orEmpty(), user.name)
        } else {
            if (saved == null) refuse(409, "This screen is new, so there is no older version for the other users. Release it to everyone.")
            rollouts.start(document, percent, push = saved.push, by = user.name)
        }
        // If someone saved in the meantime, their draft stays.
        store.deleteDraft(id, draft.version)
        return DONE
    }

    suspend fun percent(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val share = body.share(); current(id, body)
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

    private fun rollout(status: RolloutStatus) = buildJsonObject { put("percent", status.percent); put("served", status.served); put("failing", status.failing); put("revision", status.candidate.revision) }

    // The revision is set on release, and would only confuse in the editor.
    private fun text(document: Document) = pretty.encodeToString(JsonElement.serializer(), JsonObject(Json.parseToJsonElement(document.encode()).jsonObject - "revision"))

    private fun JsonObject.number(name: String) = (this[name] as? JsonPrimitive)?.longOrNull ?: refuse(400, "\"$name\" is missing.")
    private fun JsonObject.share() = (this["percent"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in 0.0..100.0 } ?: refuse(400, "A percentage is between 0 and 100.")

    private companion object { val DONE = JsonObject(emptyMap()); const val ENDED = "This rollout has already ended." }
}
