package dev.weft.dashboard

import kotlinx.coroutines.CancellationException
import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.Base64

/** What the page can ask for. Every change names the version the person was looking at, so nobody acts on something they have not seen. */
internal class DashboardApi(private val rollouts: SavedRollouts, private val store: ScreenStore, internal val linter: Linter, internal val limits: Limits, private val saveImage: (suspend (String, ByteArray) -> String)?, private val loadsImages: Boolean = false, private val goals: List<String> = emptyList(), private val facts: Map<String, List<String>> = emptyMap(), private val needsApproval: Boolean = false, private val translate: Translate? = null, internal val workspace: DashboardWorkspace = DashboardWorkspace("Workspace"), private val listImages: (suspend () -> List<String>)? = null, internal val phone: PhonePreviews? = null) {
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

    /** The page needs every value, also those that are as usual. */
    private val whole = Json(WeftJson) { encodeDefaults = true }
    private val pretty = Json(WeftJson) { prettyPrint = true; prettyPrintIndent = "  " }

    suspend fun list(user: DashboardUser): JsonObject {
        rollouts.sync()
        val screens = rollouts.screens.associateBy { it.id }; val drafts = store.drafts().associateBy { it.screen }; val notes = store.notes().groupBy { it.screen }
        return buildJsonObject {
            putJsonObject("user") { put("name", user.name); put("edit", user.canEdit); put("release", user.canRelease); put("approve", user.canApprove) }
            putJsonArray("screens") {
                (screens.keys + drafts.keys).sorted().forEach { id ->
                    addJsonObject {
                        put("id", id); put("published", screens[id]?.published?.revision); put("offline", screens[id]?.offline == true)
                        rollouts.status(id)?.let { put("rollout", rollout(it)) }
                        screens[id]?.plan?.let { put("plan", plan(it)) }
                        drafts[id]?.let { putJsonObject("draft") { put("by", it.by); put("at", it.at); put("review", review(it, notes[id].orEmpty()).state) } }
                    }
                }
            }
        }
    }

    /** A Kotlin test file for the text in the editor. */
    fun tests(id: String, body: JsonObject): JsonObject {
        val document = try { Document.decode((body["text"] as? JsonPrimitive)?.contentOrNull ?: refuse(400, "The screen is missing."), limits) } catch (e: WeftException) { refuse(422, e.message ?: "This is not a screen.") }
        val text = document.copy(id = id).toTests(); return buildJsonObject { put("text", text); put("name", Regex("class (\\w+)").find(text)!!.groupValues[1] + ".kt") }
    }

    suspend fun screen(id: String): JsonObject {
        rollouts.sync()
        val saved = store.load(id); val draft = store.draft(id); val notes = if (draft == null) emptyList() else store.notes(id)
        if (saved == null && draft == null) refuse(404, "There is no screen named '$id'.")
        return buildJsonObject {
            put("id", id); put("version", saved?.version ?: 0); put("components", components); put("pictures", loadsImages); put("uploads", saveImage != null); put("phone", phone != null); putJsonArray("goals") { goals.forEach { add(it) } }
            putJsonArray("facts") { facts.forEach { (name, values) -> addJsonObject { put("name", name); putJsonArray("values") { values.forEach { add(it) } } } } }; put("needsApproval", needsApproval)
            // What someone would change next: the newest version that is out.
            (saved?.next?.document ?: saved?.plan?.takeIf { it.back == null }?.document ?: saved?.published)?.let { put("text", text(it)) }
            saved?.published?.let { put("liveText", text(it)) }
            put("published", saved?.published?.revision); put("offline", saved?.offline == true); put("suggests", translate != null || workspace.writer != null)
            rollouts.status(id)?.let { put("rollout", rollout(it)) }
            saved?.plan?.let { put("plan", plan(it)) }
            draft?.let { putJsonObject("draft") { put("text", it.text); put("by", it.by); put("at", it.at); put("version", it.version)
                putJsonArray("authors") { (it.authors + it.by).forEach { a -> add(a) } }; review(it, notes).let { r -> put("review", r.state); put("reviewer", r.by) } } }
            putJsonArray("notes") { notes.forEach { n -> addJsonObject { put("by", n.by); put("at", n.at); put("text", n.text); put("kind", WeftJson.encodeToJsonElement(DraftNote.Kind.serializer(), n.kind)) } } }
            putJsonArray("history") {
                rollouts.history(id).forEach { addJsonObject { put("action", it.action); put("by", it.by); put("at", it.at); put("detail", it.detail); put("revision", it.document?.revision) } }
            }
        }
    }

    /** Everything that happened to any screen, the newest first. */
    suspend fun activity(): JsonObject = buildJsonObject {
        putJsonArray("events") { rollouts.recent(100).forEach { addJsonObject { put("screen", it.screen); put("action", it.action); put("by", it.by); put("at", it.at); put("detail", it.detail) } } }
    }

    /** The workspace, with what the store and the team's other work have to tell, the newest first. */
    suspend fun overview(): JsonObject {
        val released = rollouts.recent(200).map { buildJsonObject { put("id", it.screen); put("kind", it.action); put("by", it.by); put("at", it.at); put("detail", it.detail); put("note", "") } }
        val details = workspace.details(); val events = (released + details.getValue("events").jsonArray.map { it.jsonObject }).sortedByDescending { it.long("at") }.take(200)
        return buildJsonObject {
            put("workspace", JsonObject(details + ("events" to JsonArray(events))))
            rollouts.guard?.let { putJsonObject("guard") { put("rate", it.maxFailing); put("minimum", it.minFailing) } }
        }
    }

    /** All screens as someone would edit them next, drafts included. [import] reads it again, here or in another dashboard. */
    suspend fun export(): JsonObject {
        val drafts = store.drafts().associateBy { it.screen }
        val screens = (store.versions().keys + drafts.keys).sorted().mapNotNull { id ->
            // A draft that is broken right now would make the whole file unreadable.
            val draft = drafts[id]?.let { try { Document.decode(it.text, limits) } catch (_: WeftException) { null } }?.takeIf { it.id == id }
            (draft ?: store.load(id)?.let { it.next?.document ?: it.published })?.let { id to it }
        }
        return buildJsonObject { put("weft", "screens"); put("version", 1); putJsonArray("screens") { screens.forEach { (id, d) -> addJsonObject { put("id", id); put("document", JsonObject(Json.parseToJsonElement(d.encode()).jsonObject - "revision")) } } } }
    }

    suspend fun compatibility(body: JsonObject): JsonObject {
        if ((body["protocol"] as? JsonPrimitive)?.intOrNull == null ||
            listOf("components", "actions", "functions").any { body[it] !is JsonArray })
            refuse(400, "Supply the full capability manifest from the target app build.")
        val capabilities = try { Capabilities.decode(body.toString()) }
        catch (_: WeftException) { refuse(400, "Invalid capability manifest.") }
        val drafts = store.drafts().associateBy { it.screen }
        val screens = (store.versions().keys + drafts.keys).sorted().map { id ->
            val draft = drafts[id]
            val document = if (draft != null) try { Document.decode(draft.text, limits) }
                catch (_: WeftException) { null }
            else store.load(id)?.let { it.next?.document ?: it.published }
            val missing = if (document == null || document.id != id) listOf("invalid document")
                else capabilities.missing(document)
            buildJsonObject {
                put("id", id)
                put("draft", draft != null)
                putJsonArray("missing") { missing.forEach { add(it) } }
            } to missing.isEmpty()
        }
        return buildJsonObject {
            put("compatible", screens.all { it.second })
            putJsonArray("screens") { screens.forEach { add(it.first) } }
        }
    }

    suspend fun offline(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val off = body["offline"] == JsonPrimitive(true); val saved = current(id, body) ?: refuse(409, "This screen was never released.")
        if (off && (saved.next != null || saved.plan != null)) refuse(409, "End the rollout or the plan first.")
        if (!(if (off) rollouts.takeOffline(id, user.name) else rollouts.bringBack(id, user.name))) refuse(409, if (off) "This screen is offline already." else "This screen is not offline.")
        return DONE
    }

    /** Suggestions for the texts that [language] does not have yet. Nothing is saved: a person looks at them first. */
    suspend fun suggest(body: JsonObject): JsonObject {
        val ask = translate ?: workspace.writer?.let(::translator) ?: refuse(404, "This server cannot translate.")
        val parts = Languages.parts(screen(body)); val base = parts["base"]?.jsonPrimitive?.contentOrNull ?: refuse(409, "Prepare the screen's own texts first."); val code = (body["language"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (parts["languages"]!!.jsonArray.none { it.jsonObject["code"] == JsonPrimitive(code) } || code == base) refuse(409, "This screen no longer has that language.")
        val open = parts["texts"]!!.jsonArray.map { it.jsonObject }.mapNotNull { t -> val own = t["in"]!!.jsonObject; own[base]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && own[code]?.jsonPrimitive?.content.isNullOrBlank() }?.let { t["key"]!!.jsonPrimitive.content to it } }
        if (open.isEmpty()) refuse(409, "Every text is translated already.")
        val said = try { ask(open.map { it.second }, base, code) } catch (e: CancellationException) { throw e } catch (e: Refused) { throw e } catch (e: Exception) { System.err.println("Weft dashboard, translating: $e"); refuse(502, "The translation service did not answer. Try again, or type the texts.") }
        if (said.size != open.size) refuse(502, "The translation service sent an answer that does not fit.")
        // The app puts values where the names in braces are, so a text that lost one would show wrong.
        val good = open.zip(said).filter { (o, s) -> s.isNotBlank() && BRACES.findAll(o.second).map { it.value }.sorted().toList() == BRACES.findAll(s).map { it.value }.sorted().toList() }
        return buildJsonObject { putJsonObject("texts") { good.forEach { (o, s) -> put(o.first, s) } }; put("left", open.size - good.size) }
    }

    suspend fun version(id: String, revision: Long?): JsonObject {
        val document = rollouts.history(id, 1_000).firstNotNullOfOrNull { e -> e.document?.takeIf { it.revision == revision } } ?: refuse(404, "That version is no longer in the history.")
        return buildJsonObject { put("text", text(document)) }
    }

    suspend fun save(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val text = body["text"]?.jsonPrimitive?.contentOrNull ?: refuse(400, "There is no text to save.")
        if (text.length > limits.maxPayloadChars) refuse(413, "This screen is too large.")
        val old = store.draft(id)
        val draft = ScreenDraft(id, text, user.name, System.currentTimeMillis(), body.number("version") + 1, old?.let { it.authors + it.by }.orEmpty() + user.name)
        if (!store.saveDraft(draft)) refuse(409, conflict(id))
        workspace.record(id, user.name, SAVED)
        return buildJsonObject { put("version", draft.version) }
    }

    /** Saves a whole screen from a script, and with `release` shows it to everyone. Without `replace` it leaves the draft of a person alone. */
    suspend fun push(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val release = body["release"] == JsonPrimitive(true); if (release && !user.canRelease) refuse(403, "You do not have permission to release.")
        val document = decoded((body["document"] as? JsonObject ?: refuse(400, "The \"document\" is missing.")).toString())
        if (document.id != id) refuse(422, "The \"id\" of the document is \"${document.id}\", but this screen is named \"$id\".")
        val draft = store.draft(id); val saved = store.load(id); val next = json(document) - "revision"
        if (draft != null && draft.by != user.name && body["replace"] != JsonPrimitive(true)) refuse(409, "${draft.by} is working on a draft of this screen. Send \"replace\": true to replace it.")
        // A script often sends everything it has, and most of it is out already.
        if (draft == null && saved != null && saved.next == null && !saved.offline && json(saved.published) - "revision" == next) return buildJsonObject { put("changed", false); put("released", true) }
        val version = save(id, buildJsonObject { put("text", text(document)); put("version", draft?.version ?: 0) }, user).getValue("version")
        if (release) { release(id, buildJsonObject { put("percent", 100); put("draft", version); put("version", saved?.version ?: 0) }, user); workspace.notifyRelease(id, "Released a version") }
        return buildJsonObject { put("changed", true); put("released", release) }
    }

    // ---- Shared components ----

    /** What someone would change next, as plain JSON, or null if the draft is broken. */
    private suspend fun newest(id: String, draft: ScreenDraft?): JsonObject? =
        if (draft != null) try { Json.parseToJsonElement(draft.text) as? JsonObject } catch (_: IllegalArgumentException) { null } else base(id)
    private suspend fun base(id: String): JsonObject? = store.load(id)?.let { s -> JsonObject(json(s.next?.document ?: s.plan?.takeIf { it.back == null }?.document ?: s.published) - "revision") }
    internal suspend fun newest(id: String): JsonObject { val draft = store.draft(id); return newest(id, draft) ?: if (draft != null) refuse(422, "The draft of this screen is broken. Repair it first.") else refuse(404, "There is no screen named '$id'.") }
    internal suspend fun draftVersion(id: String): Long = store.draft(id)?.version ?: 0
    internal suspend fun names(): List<String> = (store.versions().keys + store.drafts().map { it.screen }).distinct().sorted()
    internal suspend fun newestScreens(): Map<String, JsonObject> { val drafts = store.drafts().associateBy { it.screen }; return names().mapNotNull { id -> newest(id, drafts[id])?.let { id to it } }.toMap() }
    private fun same(a: JsonObject, b: JsonObject) = a == b || try { json(Document.decode(a.toString(), limits)) == json(Document.decode(b.toString(), limits)) } catch (_: WeftException) { false }

    /** The project's components, the screens that show each, and the drafts that only hold their newest versions. */
    suspend fun shared(): JsonObject {
        val (parts, version) = workspace.shared(); val library = parts.associateBy { it.id }; val drafts = store.drafts().associateBy { it.screen }; val on = mutableMapOf<String, MutableList<String>>()
        val ready = mutableListOf<Pair<String, Long>>(); val mixed = mutableListOf<String>()
        if (parts.isNotEmpty()) for (id in (store.versions().keys + drafts.keys).sorted()) {
            val draft = drafts[id]; val now = newest(id, draft) ?: continue; val used = SharedParts.used(now, library).filter { it in library }; used.forEach { on.getOrPut(it) { mutableListOf() } += id }
            if (draft == null || used.isEmpty()) continue
            val out = base(id) ?: continue; if (same(out, SharedParts.refresh(out, library))) continue
            if (same(now, SharedParts.refresh(out, library))) ready += id to draft.version else mixed += id
        }
        return buildJsonObject {
            put("version", version); putJsonArray("parts") { parts.forEach { p -> add(JsonObject(whole.encodeToJsonElement(SharedPart.serializer(), p).jsonObject + ("screens" to JsonArray(on[p.id].orEmpty().map(::JsonPrimitive))))) } }
            putJsonArray("ready") { ready.forEach { (id, v) -> addJsonObject { put("id", id); put("draft", v) } } }; putJsonArray("mixed") { mixed.forEach { add(it) } }
        }
    }

    /** Makes or changes a component, and brings the drafts of all screens that show it up to date. The screen `except` is open in the editor, which does that itself. */
    suspend fun share(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        if (!SHARED_ID.matches(id)) refuse(422, "Use small letters, digits and dashes for the component's address.")
        val (parts, version) = workspace.shared(); val old = parts.find { it.id == id }; val given = body.number("version")
        if (given == 0L && old != null) refuse(409, "There is a component with this name already.")
        if (given != (old?.version ?: 0)) refuse(409, if (old == null) "This component was deleted in the meantime." else "${old.by} changed this component in the meantime. Close this and look at it again.")
        if (old == null && parts.size >= 200) refuse(422, "A project can have at most 200 shared components.")
        val name = ((body["name"] as? JsonPrimitive)?.contentOrNull ?: old?.name).orEmpty().trim(); if (name.isEmpty() || name.length > 60) refuse(422, "Give the component a name with at most 60 characters.")
        if (parts.any { it.id != id && it.name.equals(name, ignoreCase = true) }) refuse(409, "There is a component with this name already.")
        fun words(key: String) = (body[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val clip = body["clip"] as? JsonObject
        val next = if (clip == null) old?.copy(name = name, version = old.version + 1, by = user.name, at = System.currentTimeMillis()) ?: refuse(400, "There is no part to share.") else try {
            SharedParts.pack(id, name, clip, (body["texts"] as? JsonArray).orEmpty().map { t -> SharedParts.Pick(chosen(t, "at"), chosen(t, "prop"), chosen(t, "label")) }, words("keep").toSet(), old, user.name, System.currentTimeMillis())
        } catch (e: IllegalArgumentException) { refuse(422, e.message ?: "This part cannot be shared.") }
        val all = parts.filter { it.id != id } + next; val library = all.associateBy { it.id }
        if (SharedParts.contains(id, id, library) || clip != null && SharedParts.used(JsonObject(mapOf("root" to next.node)), library).any { it == id }) refuse(422, "A component cannot contain itself.")
        // Alone on a screen it has to work, so it cannot break the screens that show it.
        val trial = decoded(SharedParts.refresh(buildJsonObject { put("schema", 1); put("id", "trial"); put("root", SharedParts.use(next)) }, library).toString())
        val errors = linter.lint(trial).filter { it.severity == Severity.Error }; if (errors.isNotEmpty()) refuse(422, "Fix the errors in this part first: ${errors.first().message}", errors)
        if (!workspace.saveShared(all.sortedBy { it.name.lowercase() }, version)) refuse(409, "Someone else changed a component just now. Try again.")
        val (changed, missed) = if (clip == null) emptyList<String>() to emptyList() else bringUp(id, library, (body["except"] as? JsonPrimitive)?.contentOrNull, user)
        workspace.record(name, user.name, if (old == null) "Shared the component" else "Changed the shared component")
        return JsonObject(shared() + buildJsonObject { putJsonArray("changed") { changed.forEach { add(it) } }; putJsonArray("missed") { missed.forEach { add(it) } } })
    }

    private fun chosen(text: JsonElement, key: String) = ((text as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull ?: refuse(400, "A chosen text cannot be read.")
    private suspend fun bringUp(part: String, library: Map<String, SharedPart>, except: String?, user: DashboardUser): Pair<List<String>, List<String>> {
        val drafts = store.drafts().associateBy { it.screen }; val changed = mutableListOf<String>(); val missed = mutableListOf<String>()
        for (id in (store.versions().keys + drafts.keys).sorted()) {
            if (id == except) continue
            val draft = drafts[id]; val now = newest(id, draft); if (now == null) { if (draft != null && SharedParts.PREFIX + part in draft.text) missed += id; continue }
            if (part !in SharedParts.used(now, library)) continue
            val next = SharedParts.refresh(now, library); if (next == now) continue
            if (store.saveDraft(ScreenDraft(id, pretty.encodeToString(JsonElement.serializer(), next), user.name, System.currentTimeMillis(), (draft?.version ?: 0) + 1, draft?.let { it.authors + it.by }.orEmpty() + user.name))) changed += id else missed += id
        }
        return changed to missed
    }

    /** Screens keep their copies, so nothing changes in an app. */
    suspend fun unshare(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val (parts, version) = workspace.shared(); val old = parts.find { it.id == id } ?: refuse(404, "This component was deleted already.")
        if (body.number("version") != old.version) refuse(409, "${old.by} changed this component in the meantime. Look at it again.")
        parts.find { it.id != id && SharedParts.contains(it.id, id, parts.associateBy { p -> p.id }) }?.let { refuse(409, "\"${it.name}\" contains this component. Change or delete that one first.") }
        if (!workspace.saveShared(parts - old, version)) refuse(409, "Someone else changed a component just now. Try again.")
        workspace.record(old.name, user.name, "Deleted the shared component"); return shared()
    }

    /** Releases drafts that hold nothing but new versions of components. Each goes through [release], so approvals and running tests still count. */
    suspend fun releaseShared(body: JsonObject, user: DashboardUser): JsonObject {
        val ready = shared().getValue("ready").jsonArray.associate { it.jsonObject.getValue("id").jsonPrimitive.content to it.jsonObject.getValue("draft") }; val done = mutableListOf<String>(); val left = mutableListOf<Pair<String, String>>()
        for (e in (body["screens"] as? JsonArray).orEmpty()) {
            val id = ((e as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull ?: continue
            if (ready[id] == null || ready[id] != e.jsonObject["draft"]) { left += id to "Its draft changed in the meantime."; continue }
            try { release(id, buildJsonObject { put("percent", 100); put("draft", ready.getValue(id)); put("version", store.load(id)?.version ?: 0) }, user); workspace.notifyRelease(id, "Released a version"); done += id } catch (x: Refused) { left += id to x.message.orEmpty() }
        }
        return JsonObject(shared() + buildJsonObject { putJsonArray("released") { done.forEach { add(it) } }; putJsonArray("left") { left.forEach { (id, why) -> addJsonObject { put("id", id); put("why", why) } } } })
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

    /** For tools that write screens. */
    fun guide(name: String): String = if (name.isEmpty()) linter.catalog.prompt() else linter.catalog.components[name]?.let { c -> buildJsonObject {
        put("name", c.name); put("description", c.description); putJsonArray("events") { c.events.forEach { add(it) } }; putJsonArray("slots") { c.slots.forEach { add(it) } }
        putJsonArray("props") { c.props.forEach { p -> addJsonObject { put("name", p.name); put("type", p.type); put("required", p.required); if (p.options.isNotEmpty()) putJsonArray("options") { p.options.forEach { add(it) } } } } }
    }.toString() } ?: refuse(404, "There is no component named \"$name\".")
    fun neat(text: String): String = text(decoded(text))

    internal fun decoded(text: String) = try { Document.decode(text, limits) } catch (e: WeftException) { refuse(422, "Fix the JSON first: ${e.message}") }
    internal fun screen(body: JsonObject) = Json.parseToJsonElement(decoded(body["text"]?.let { (it as? JsonPrimitive)?.contentOrNull } ?: refuse(400, "There is no screen to change.")).encode()).jsonObject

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

    /** What is worth a look before a release, and what it changes. */
    suspend fun check(id: String, body: JsonObject): JsonObject {
        val document = decoded((body["text"] as? JsonPrimitive)?.contentOrNull ?: refuse(400, "There is no screen to check.")); val saved = store.load(id)
        return buildJsonObject {
            putJsonArray("findings") { linter.lint(document).forEach { f -> addJsonObject { put("error", f.severity == Severity.Error); put("message", f.message); put("rule", f.rule); if (f.at.startsWith("root")) put("at", f.at.substringBefore('#')) } } }
            (saved?.next?.document ?: saved?.published)?.let { out -> putJsonArray("changes") { Changes.between(json(out), json(document)).forEach { c -> addJsonObject { put("text", c.text); put("at", c.at) } } } }
        }
    }
    internal fun json(document: Document) = Json.parseToJsonElement(document.encode()).jsonObject

    private class Review(val state: String?, val by: String?)
    /** Where the draft stands. An approval is for one text: it is void after a change, and holds again if the change is undone. */
    private fun review(draft: ScreenDraft, notes: List<DraftNote>): Review {
        val last = notes.lastOrNull { it.kind != DraftNote.Kind.Comment } ?: return Review(null, null)
        // Asking again does not undo an approval of the same text.
        val decision = notes.lastOrNull { it.kind == DraftNote.Kind.AskForChanges || it.kind == DraftNote.Kind.Approve }
        if (decision?.kind == DraftNote.Kind.Approve && decision.approves == fingerprint(draft.text) && decision.by !in draft.authors + draft.by) return Review("approved", decision.by)
        return when (last.kind) { DraftNote.Kind.AskForReview -> Review("asked", last.by); DraftNote.Kind.AskForChanges -> Review("changes", last.by); else -> Review("changed", last.by) }
    }
    private fun fingerprint(text: String) = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }

    suspend fun note(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val kind = try { WeftJson.decodeFromJsonElement(DraftNote.Kind.serializer(), body["kind"] ?: JsonNull) } catch (_: IllegalArgumentException) { refuse(400, "This kind of note is not known.") }
        val text = (body["text"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim(); if (text.length > 2_000) refuse(413, "This is too long. The most is 2,000 characters.")
        val draft = store.draft(id) ?: refuse(409, conflict(id)); val approves = kind == DraftNote.Kind.Approve
        when (kind) {
            DraftNote.Kind.Comment -> if (text.isEmpty()) refuse(422, "Write something first.")
            DraftNote.Kind.AskForReview -> if (!user.canEdit) refuse(403, "You do not have permission to do this.")
            DraftNote.Kind.AskForChanges, DraftNote.Kind.Approve -> if (!user.canApprove) refuse(403, "You do not have permission to do this.")
        }
        if (approves && draft.version != body.number("draft")) refuse(409, conflict(id))
        if (approves && user.name in draft.authors + draft.by) refuse(409, "You worked on this draft, so someone else has to approve it.")
        if (!store.addNote(DraftNote(id, user.name, System.currentTimeMillis(), kind, text, if (approves) fingerprint(draft.text) else null))) refuse(409, conflict(id))
        workspace.record(id, user.name, when (kind) { DraftNote.Kind.Comment -> "Commented on"; DraftNote.Kind.AskForReview -> "Asked for a review of"; DraftNote.Kind.AskForChanges -> "Asked for changes to"; DraftNote.Kind.Approve -> "Approved" }, text)
        return DONE
    }

    private class Ready(val draft: ScreenDraft, val document: Document, val note: String)
    /** The draft this person looked at, if it may go out. */
    private suspend fun ready(id: String, body: JsonObject): Ready {
        val draft = store.draft(id)?.takeIf { it.version == body.number("draft") } ?: refuse(409, conflict(id))
        val written = try { Document.decode(draft.text, limits) } catch (e: WeftException) { refuse(422, "The draft cannot be read: ${e.message}") }
        // Someone may have pasted real data as an example answer. It is for the preview only.
        val document = written.copy(meta = JsonObject(written.meta - Wiring.REPLIES))
        if (document.id != id) refuse(422, "The draft's \"id\" is \"${document.id}\", but this screen is named \"$id\".")
        val errors = linter.lint(document).filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) refuse(422, "Fix the errors in the draft first.", errors)
        val approved = review(draft, store.notes(id)).takeIf { it.state == "approved" }?.by
        if (needsApproval && approved == null) refuse(409, "Someone who did not work on this draft has to approve it first.")
        return Ready(draft, document, approved?.let { "approved by $it" }.orEmpty())
    }

    /** Null is everyone. */
    private fun audience(body: JsonObject): Audience? {
        val given = body["audience"]?.takeIf { it != JsonNull } ?: return null
        val audience = try { WeftJson.decodeFromJsonElement(Audience.serializer(), given) } catch (e: IllegalArgumentException) { refuse(422, if (e is kotlinx.serialization.SerializationException) "This audience cannot be read." else e.message.orEmpty()) }
        // Spelled as the server knows it, so the history reads well.
        return Audience(audience.rules.map { rule ->
            val known = facts[rule.fact] ?: refuse(422, "This server does not know \"${rule.fact}\".")
            if (known.isNotEmpty() && (rule.compare == Compare.Is || rule.compare == Compare.IsNot)) return@map rule.copy(values = rule.values.map { v -> known.firstOrNull { it.equals(v.trim(), ignoreCase = true) } ?: refuse(422, "\"$v\" is not a ${rule.fact.replace('_', ' ')} this server knows. It knows ${known.joinToString()}.") })
            rule
        })
    }

    /** Restore only a revision that was actually published. Keep the current draft and push policy. */
    suspend fun restore(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val saved = current(id, body) ?: refuse(404, "Screen not found.")
        if (saved.offline) refuse(409, "Bring the screen back first.")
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
        val aim = audience(body)
        if (!user.advanced && (percent != 100.0 || aim != null || goal != null))
            refuse(403, "Staged and targeted releases require Pro or Team.")
        val ready = ready(id, body); val document = ready.document; val saved = current(id, body)
        // The server's own values stay the server's.
        if (percent == 100.0 && aim == null) {
            if (saved?.next != null) refuse(409, "Some users already see another new version. Give it to everyone or take it back first.")
            rollouts.publish(document, saved?.push.orEmpty(), user.name, ready.note)
        } else {
            if (saved == null) refuse(409, "This screen is new, so there is no older version for the other users. Release it to everyone first.")
            if (saved.offline) refuse(409, "This screen is offline. Bring it back first, or release it to everyone.")
            if (saved.plan != null) refuse(409, "A planned version is waiting or showing. End or cancel it first.")
            if (saved.next?.goal != null) refuse(409, "An A/B test is running. End it first.")
            rollouts.start(document, percent, push = saved.push, by = user.name, goal = goal, audience = aim, note = ready.note)
        }
        // If someone saved in the meantime, their draft stays.
        store.deleteDraft(id, ready.draft.version)
        return DONE
    }

    /** Plans the draft for later. The times are epoch milliseconds, so nobody has to agree on a time zone. */
    suspend fun plan(id: String, body: JsonObject, user: DashboardUser): JsonObject {
        val at = body.number("at"); val until = body["until"]?.takeIf { it != JsonNull }?.let { body.number("until") }; val now = System.currentTimeMillis()
        if (at < now - 60_000) refuse(422, "The start is in the past. To release now, use the buttons above.")
        if (until != null && until <= at) refuse(422, "The end has to be after the start.")
        val aim = audience(body); val ready = ready(id, body)
        val saved = current(id, body) ?: refuse(409, "This screen is new, so there is nothing to show until then. Release it to everyone first.")
        if (saved.offline) refuse(409, "This screen is offline. Bring it back first.")
        if (saved.next != null) refuse(409, "Some users already see a new version. Give it to everyone or take it back first.")
        if (saved.plan?.back != null) refuse(409, "Another planned version is showing now. End it first.")
        rollouts.schedule(ready.document, at, until, user.name, saved.push, aim, ready.note)
        store.deleteDraft(id, ready.draft.version)
        return DONE
    }

    suspend fun endPlan(id: String, body: JsonObject, user: DashboardUser, keep: Boolean): JsonObject {
        current(id, body)
        if (!(if (keep) rollouts.cancelSchedule(id, user.name) else rollouts.endSchedule(id, user.name))) refuse(409, "This plan has already ended.")
        return DONE
    }

    /** Saves what the Figma plugin or [export] made as drafts: all of it, or nothing. Asks first if that would replace someone's draft. */
    suspend fun import(body: JsonObject, user: DashboardUser): JsonObject {
        if (body["weft"] !in setOf(JsonPrimitive("figma"), JsonPrimitive("screens")) || body["version"] != JsonPrimitive(1)) refuse(400, "This did not come from Weft's plugin for Figma or another dashboard, or from a newer version of them.")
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
                    val saved = store.saveDraft(ScreenDraft(s.id, text(document), user.name, System.currentTimeMillis(), (old[s.id]?.version ?: 0) + 1, setOf(user.name)))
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
    /** A link to this draft for a phone, and the code that holds it: one text for each row, with 1 where it is dark. */
    suspend fun phone(id: String, user: DashboardUser): JsonObject {
        val previews = phone ?: refuse(404, "This server does not show drafts on phones.")
        if (store.draft(id) == null && store.load(id) == null) refuse(404, "There is no screen named '$id'.")
        val made = try { previews.open(id, user.name) } catch (e: IllegalStateException) { refuse(422, e.message.orEmpty()) }
        val code = QrCode.of(made.link) ?: refuse(422, "The address of this server is too long for a code.")
        return buildJsonObject { put("link", made.link); put("until", made.until); putJsonArray("code") { for (y in 0 until code.size) add(String(CharArray(code.size) { x -> if (code[x, y]) '1' else '0' })) } }
    }
    /** Pictures that were used before, newest first. */
    suspend fun pictures(): JsonObject = buildJsonObject { putJsonArray("pictures") { listImages?.invoke().orEmpty().take(500).forEach { add(it) } } }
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

    private fun rollout(status: RolloutStatus) = buildJsonObject { put("percent", status.percent); put("served", status.served); put("failing", status.failing); put("revision", status.candidate.revision); status.audience?.let { put("audience", audience(it)) }
        status.test?.let { t -> putJsonObject("test") { put("goal", t.goal); put("people", t.people); put("reached", t.reached); put("oldPeople", t.oldPeople); put("oldReached", t.oldReached); put("verdict", t.verdict.name) } }
    }
    private fun plan(plan: SavedPlan) = buildJsonObject { put("at", plan.at); put("until", plan.until); put("by", plan.by); put("running", plan.back != null); plan.audience?.let { put("audience", audience(it)) } }
    private fun audience(audience: Audience) = WeftJson.encodeToJsonElement(Audience.serializer(), audience)

    // The revision is set on release, and would only confuse in the editor.
    internal fun text(document: Document) = pretty.encodeToString(JsonElement.serializer(), JsonObject(Json.parseToJsonElement(document.encode()).jsonObject - "revision"))

    private fun JsonObject.number(name: String) = (this[name] as? JsonPrimitive)?.longOrNull ?: refuse(400, "\"$name\" is missing.")
    private fun JsonObject.share() = (this["percent"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in 0.0..100.0 } ?: refuse(400, "A percentage is between 0 and 100.")

    private companion object { val SHARED_ID = Regex("[a-z][a-z0-9-]{0,59}"); val DONE = JsonObject(emptyMap()); val BRACES = Regex("\\{\\w+}"); const val ENDED = "This rollout has already ended." }
}
