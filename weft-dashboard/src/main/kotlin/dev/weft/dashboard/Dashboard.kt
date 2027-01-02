package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.io.readByteArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.drop
import kotlinx.serialization.json.*

/** Someone who may open the dashboard. Everyone can look. [name] goes into the history, and has to be a different one for everybody. */
public data class DashboardUser(
    val name: String,
    /** May change drafts, which users of the app do not see. */
    val canEdit: Boolean = false,
    /** May change what users of the app see. */
    val canRelease: Boolean = false,
    /** May approve a draft that someone else made, or ask for changes. */
    val canApprove: Boolean = canRelease,
    val advanced: Boolean = true,
)

/**
 * A page that lists the screens in [store], edits drafts in the builder, and releases them to some users or to everyone. Put it in a route
 * of its own, such as `route("/weft") { weftDashboard(...) }`.
 *
 * [user] decides who gets in, from your own login. Return null to refuse. If it sends an answer itself, such as a redirect to a login page,
 * that answer is used.
 *
 * [rollouts] has to use the same [store].
 */
public fun Route.weftDashboard(
    rollouts: SavedRollouts,
    store: ScreenStore,
    /** Errors it finds block a release. The builder offers the components of its catalog, so give it your own too. */
    linter: Linter = Linter(),
    limits: Limits = Limits(),
    /**
     * Keeps a picture that came with a design from Figma or was chosen in the builder, and returns the `https` address where apps can load
     * it. The name is made from the content, so the same picture always has the same one. Without this, designs are imported without their
     * pictures, and the builder only takes addresses.
     */
    saveImage: (suspend (name: String, bytes: ByteArray) -> String)? = null,
    /**
     * Loads the picture at an `https` address, or one on this server, for the preview, or returns null. Without it, the preview shows a placeholder. Everyone who
     * may open the dashboard can ask for any address, so check it first and load only from your own picture server.
     */
    loadImage: (suspend (url: String) -> ByteArray?)? = null,
    /** What A/B tests can be about: the names your server calls [SavedRollouts.reached] with, such as `signed_up`. Without any, the page offers no tests. */
    goals: List<String> = emptyList(),
    /**
     * What a release can be aimed at: the names of the facts your server gives to [SavedRollouts.current], such as `country`, and the values
     * each can have. An empty list allows any value.
     */
    facts: Map<String, List<String>> = emptyMap(),
    /** Whether a draft has to be approved by someone who did not work on it before it can go out. */
    needsApproval: Boolean = false,
    /** Suggests translations, which a person checks before they are saved. It returns one text for each it gets, in the same order. */
    translate: Translate? = null,
    listImages: (suspend () -> List<String>)? = null,
    user: suspend (ApplicationCall) -> DashboardUser?,
) {
    weftDashboard(DashboardWorkspace("Workspace"), rollouts, store, linter, limits, saveImage, loadImage, goals, facts, needsApproval, translate, listImages, user)
}

/** As above, with named environments, analytics, app settings and optional integrations. */
public fun Route.weftDashboard(
    workspace: DashboardWorkspace,
    rollouts: SavedRollouts,
    store: ScreenStore,
    linter: Linter = Linter(),
    limits: Limits = Limits(),
    saveImage: (suspend (name: String, bytes: ByteArray) -> String)? = null,
    loadImage: (suspend (url: String) -> ByteArray?)? = null,
    goals: List<String> = emptyList(),
    facts: Map<String, List<String>> = emptyMap(),
    needsApproval: Boolean = false,
    translate: Translate? = null,
    listImages: (suspend () -> List<String>)? = null,
    user: suspend (ApplicationCall) -> DashboardUser?,
) {
    val only = Dashboard(rollouts, store, linter, limits, saveImage, loadImage, goals, facts, needsApproval, translate, workspace, listImages)
    weftDashboards(limits) { call -> user(call)?.let { only to it } }
}

/** Translates [texts] between two languages, given as codes such as `en` and `pt-BR`. Names in {braces} have to stay as they are. */
public typealias Translate = suspend (texts: List<String>, from: String, to: String) -> List<String>

/** The screens of one app, for a server with several. See [weftDashboard] for what each part does. */
public class Dashboard(
    rollouts: SavedRollouts,
    store: ScreenStore,
    linter: Linter = Linter(),
    limits: Limits = Limits(),
    saveImage: (suspend (name: String, bytes: ByteArray) -> String)? = null,
    internal val loadImage: (suspend (url: String) -> ByteArray?)? = null,
    goals: List<String> = emptyList(),
    facts: Map<String, List<String>> = emptyMap(),
    needsApproval: Boolean = false,
    translate: Translate? = null,
    /** Analytics, app settings and integrations. Give each app its own. */
    workspace: DashboardWorkspace = DashboardWorkspace("Workspace"),
    /** The addresses of the pictures that `saveImage` kept, newest first, so the builder can offer them again. */
    listImages: (suspend () -> List<String>)? = null,
    /** Adds a button that shows a draft on a phone. */
    phone: PhonePreviews? = null,
) {
    internal val api = DashboardApi(rollouts, store, linter, limits, saveImage, loadImage != null, goals, facts, needsApproval, translate, workspace, listImages, phone)
}

/** Links that show the draft of one screen without signing in. Whoever has a link sees the draft, so let them end. */
public interface PhonePreviews {
    /** [by] is the [DashboardUser.name]. An [IllegalStateException] says why there is no link. */
    public suspend fun open(screen: String, by: String): PhonePreview
    /** How many phones show the screen right now. */
    public fun changed(screen: String) {}
    public suspend fun watching(screen: String): Int
    /** Ends every link to this screen. */
    public suspend fun close(screen: String)
}
/** [until] is when the link ends, in milliseconds. */
public class PhonePreview(public val link: String, public val until: Long)

/**
 * Like [weftDashboard], for many apps in one route, such as `route("/apps/{app}/screens") { weftDashboards { ... } }`. [find] looks at each
 * request, and returns the app it is about together with the person. Return null to refuse.
 */
public fun Route.weftDashboards(limits: Limits = Limits(), find: suspend (ApplicationCall) -> Pair<Dashboard, DashboardUser>?) {
    suspend fun RoutingContext.signedIn(): Pair<Dashboard, DashboardUser>? {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
        val found = find(call)
        if (found == null && !call.response.isSent) call.respondText("Sign in to use the dashboard.", status = HttpStatusCode.Unauthorized)
        return found
    }

    fun read(path: String, work: suspend RoutingContext.(DashboardApi, DashboardUser) -> JsonObject) = get(path) { signedIn()?.let { (app, person) -> answer { work(app.api, person) } } }

    fun write(path: String, method: HttpMethod, allowed: (DashboardUser) -> Boolean, maxBytes: Long = limits.maxPayloadChars * 4L, work: suspend RoutingContext.(DashboardApi, DashboardUser, JsonObject) -> JsonObject) = route(path, method) {
        handle {
            val (app, person) = signedIn() ?: return@handle
            answer {
                // Another site can send a form with this person's cookies, but not this header.
                if (call.request.headers["Weft-Dashboard"] == null || call.request.headers["Sec-Fetch-Site"].let { it != null && it != "same-origin" }) refuse(403, "This request did not come from the dashboard.")
                if (!allowed(person)) refuse(403, "You do not have permission to do this.")
                val bytes = call.receiveChannel().readRemaining(maxBytes + 1).readByteArray()
                if (bytes.size > maxBytes) refuse(413, "This is too large. The most is ${maxBytes / 1_000_000} MB.")
                val body = try { if (bytes.isEmpty()) JsonObject(emptyMap()) else Json.parseToJsonElement(bytes.decodeToString()).jsonObject } catch (_: IllegalArgumentException) { refuse(400, "This request is not valid JSON.") }
                val result = work(app.api, person, body)
                // The store keeps the history of releases. Here they only go to the team's channels.
                RELEASES[path.substringAfter("{id}/", "")]?.let { app.api.workspace.notifyRelease(call.parameters["id"].orEmpty(), it) }
                result
            }
        }
    }

    // Send invalidation signals only. Data requests authenticate again and use the dashboard filters.
    get("/api/insights/live") {
        val (app) = signedIn() ?: return@get
        call.response.headers.append("X-Accel-Buffering", "no")
        call.respondTextWriter(ContentType.Text.EventStream) {
            write("retry: 1500\n: connected\n\n")
            flush()
            // Periodically end the response so EventSource reconnects and rechecks authentication.
            withTimeoutOrNull(60000) {
                app.api.workspace.insights.changes.drop(1).collect {
                    write("data: refresh\n\n")
                    flush()
                    delay(850)
                }
            }
        }
    }
    read("/api/insights") { api, _ ->
        val query = call.request.queryParameters
        val filters = listOf("build", "platform", "screen", "source", "device", "country", "campaign", "os", "network", "revision").associateWith { query[it].orEmpty() }
        val steps = query.getAll("step") ?: listOf("screen_view", "tap", "purchase")
        if (steps.size !in 2..5 || steps.any { it.length !in 1..64 || !SAFE.matches(it) }) refuse(400, "Invalid funnel.")
        fun time(key: String) = query[key]?.let { it.toLongOrNull() ?: refuse(400, "Invalid time.") }
        api.workspace.insights.snapshot(query["minutes"]?.toIntOrNull() ?: 60, filters, steps, time("from"), time("to"))
    }
    write("/api/insights/validate", HttpMethod.Post, { true }, 100_000) { _, _, body ->
        val session = body.str("session")
        if (session.length !in 1..64 || body.str("event") in setOf("screen_opened", "problem"))
            refuse(400, "Use a session of 1–64 characters and a non-reserved event name.")
        for (key in (Insights.dimensions - "revision") + listOf("session", "token", "code"))
            if (key in body && (body[key] as? JsonPrimitive)?.isString != true) refuse(400, "Expected text for $key.")
        for (key in listOf("durationMs", "revenueCents"))
            if (key in body && body.long(key) == null) refuse(400, "Expected an integer for $key.")
        Insights().add(session, body)
        buildJsonObject { put("valid", true) }
    }
    write("/api/issues", HttpMethod.Post, { it.canEdit || it.canRelease }, 2048) { api, person, body ->
        val item = api.workspace.insights.triage(body.str("key"),body.str("status"),body.long("last"),
            body.long("version") ?: 0,body.str("priority").ifBlank { null },body.str("assignment"),person.name)
        api.workspace.record("", person.name, listOf(item.str("key"),item.str("status"),item.str("priority"),item.str("owner"))
            .filter(String::isNotEmpty).joinToString(" · "))
        buildJsonObject {}
    }
    read("/api/delivery") { api, _ -> api.workspace.delivery.history() }
    write("/api/delivery", HttpMethod.Post, { it.canRelease }, 256000) { api, person, body ->
        api.workspace.publish(body, person.name).also {
            api.workspace.record("", person.name, "Published app configuration v" + (body.long("version")!! + 1))
        }
    }
    write("/api/screens/{id}/restore", HttpMethod.Post, { it.canRelease }) { api, person, body ->
        api.restore(id(), body, person)
    }
    read("/api/workspace") { api, _ -> api.overview() }
    write("/api/generate", HttpMethod.Post, { it.canEdit }) { api, _, body ->
        val writer = api.workspace.writer; val generate = api.workspace.generate; if (writer == null && generate == null) refuse(503, "No generator configured.")
        val prompt = (body["prompt"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (prompt.length !in 1..2000) refuse(400, "Describe a screen in up to 2,000 characters.")
        if (writer != null) api.write(writer, prompt, body) else api.generated(generate!!(prompt))
    }
    // ---- With and without a model. Nothing here is saved: the page shows the result, and a person decides ----
    write("/api/ai/write", HttpMethod.Post, { it.canEdit }, limits.maxPayloadChars * 4L + AI_PICTURE * 4L / 3) { api, _, body -> val prompt = body.str("prompt").trim(); if (prompt.length > 2000 || prompt.isEmpty() && "picture" !in body) refuse(400, "Describe it in up to 2,000 characters."); api.write(api.ai(), prompt, body) }
    write("/api/ai/plan", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.planFlow(api.ai(), body.str("prompt").trim().also { if (it.length !in 1..2000) refuse(400, "Describe it in up to 2,000 characters.") }) }
    write("/api/ai/repair", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.repair(body) }
    write("/api/ai/review", HttpMethod.Post, { true }) { api, _, body -> api.review(body) }
    write("/api/ai/accessible", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.accessible(body) }
    read("/api/screens") { api, it -> api.list(it) }
    read("/api/screens/{id}") { api, _ -> api.screen(id()) }
    read("/api/screens/{id}/versions/{revision}") { api, _ -> api.version(id(), call.parameters["revision"]?.toLongOrNull()) }
    read("/api/activity") { api, _ -> api.activity() }
    get("/api/application.zip") {
        val (app, user) = signedIn() ?: return@get
        if (!user.canEdit) return@get call.respondText("Editor access required.", status = HttpStatusCode.Forbidden)
        val export = app.api.export()
        if (export.getValue("screens").jsonArray.isEmpty())
            return@get call.respondText("Create a valid screen first.", status = HttpStatusCode.Conflict)
        call.response.headers.append(HttpHeaders.ContentDisposition, "attachment; filename=weft-app.zip")
        call.respondBytes(withContext(Dispatchers.Default) { sourceBundle(export) }, ContentType.Application.Zip)
    }
    read("/api/export") { api, _ -> api.export() }
    write("/api/compatibility", HttpMethod.Post, { true }) { api, _, body -> api.compatibility(body) }
    write("/api/translate", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.suggest(body) }
    write("/api/screens/{id}/offline", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.offline(id(), body, person) }
    write("/api/import", HttpMethod.Post, { it.canEdit }, MAX_IMPORT) { api, person, body ->
        api.import(body, person).also { result ->
            (result["screens"] as? JsonArray)?.forEach { if (it.jsonObject.str("saved") == "true") api.workspace.record(it.jsonObject.str("id"), person.name, "Imported a draft") }
        }
    }
    read("/api/pictures") { api, _ -> api.pictures() }
    write("/api/picture", HttpMethod.Post, { it.canEdit }, MAX_PICTURE * 4L / 3 + 1_000) { api, _, body -> api.picture(body) }
    // Only changes the text it was given. The page puts the result into the builder, where it can be undone, and saves it like any other change.
    write("/api/wiring", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.wire(body) }
    write("/api/languages", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.languages(body) }
    // Reads only. The screen comes along because it may not be saved yet.
    write("/api/screens/{id}/tests", HttpMethod.Post, { true }) { api, _, body -> api.tests(id(), body) }
    write("/api/screens/{id}/check", HttpMethod.Post, { true }) { api, _, body -> api.check(id(), body) }
    write("/api/screens/{id}/notes", HttpMethod.Post, { it.canEdit || it.canApprove }) { api, person, body -> api.note(id(), body, person) }
    // One step for scripts: a whole screen, saved as the draft and, with "release", shown to everyone.
    write("/api/screens/{id}", HttpMethod.Put, { it.canEdit }) { api, person, body -> api.push(id(), body, person) }
    write("/api/screens/{id}/draft", HttpMethod.Put, { it.canEdit }) { api, person, body -> api.save(id(), body, person).also { api.phone?.changed(id()) } }
    write("/api/screens/{id}/draft", HttpMethod.Delete, { it.canEdit }) { api, person, body -> api.discard(id(), body).also { api.workspace.record(id(), person.name, "Discarded the draft of") } }
    write("/api/screens/{id}/release", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.release(id(), body, person) }
    write("/api/screens/{id}/percent", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.percent(id(), body, person) }
    write("/api/screens/{id}/finish", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.end(id(), body, person, finish = true) }
    write("/api/screens/{id}/rollback", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.end(id(), body, person, finish = false) }

    read("/api/shared") { api, _ -> api.shared() }
    write("/api/shared/{id}", HttpMethod.Put, { it.canEdit }) { api, person, body -> api.share(id(), body, person) }
    write("/api/shared/{id}", HttpMethod.Delete, { it.canEdit }) { api, person, body -> api.unshare(id(), body, person) }
    write("/api/shared-release", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.releaseShared(body, person) }
    write("/api/screens/{id}/plan", HttpMethod.Post, { it.canRelease }) { api, person, body ->
        if (!person.advanced) refuse(403, "Scheduled releases require Pro or Team.")
        api.plan(id(), body, person)
    }
    write("/api/screens/{id}/plan/end", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.endPlan(id(), body, person, keep = false) }
    write("/api/screens/{id}/plan/cancel", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.endPlan(id(), body, person, keep = true) }

    write("/api/screens/{id}/phone", HttpMethod.Post, { it.canEdit || it.canApprove }) { api, person, _ ->
        if (!person.advanced) refuse(403, "Live QR previews require Pro or Team.")
        api.phone(id(), person)
    }
    write("/api/screens/{id}/phone", HttpMethod.Delete, { it.canEdit || it.canApprove }) { api, _, _ -> api.phone?.close(id()); buildJsonObject {} }
    read("/api/screens/{id}/phone") { api, _ -> buildJsonObject { put("watching", api.phone?.watching(id()) ?: 0) } }

    get("/api/image") {
        val (app) = signedIn() ?: return@get
        // Another site cannot send this header, so it cannot make someone's browser ask.
        if (call.request.headers["Weft-Dashboard"] == null) return@get call.respondText("This request did not come from the dashboard.", status = HttpStatusCode.Forbidden)
        val url = call.request.queryParameters["url"].orEmpty()
        // This server itself may not have https yet, as on a developer's computer. No other address without it is ever asked for.
        val here = call.request.headers["Host"]?.let { url.startsWith("http://$it/", ignoreCase = true) } == true
        val bytes = if (here || url.startsWith("https://", ignoreCase = true)) app.loadImage?.invoke(url) else null
        val type = bytes?.takeIf { it.size <= MAX_PICTURE }?.let(::pictureType) ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.response.headers.append("X-Content-Type-Options", "nosniff")
        call.respondBytes(bytes, type)
    }

    get("{path...}") {
        signedIn() ?: return@get
        val path = call.parameters.getAll("path").orEmpty().joinToString("/")
        // The page's own links are relative, so its address has to end with a slash.
        if (path.isEmpty() && !call.request.path().endsWith("/")) return@get call.respondRedirect(call.request.path() + "/")
        val name = path.ifEmpty { "index.html" }
        val bytes = name.takeIf { n -> n.split('/').all { SAFE.matches(it) } }?.let { DashboardUser::class.java.getResourceAsStream("/weft-dashboard/$it") }?.use { it.readBytes() }
            ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.response.headers.append("X-Content-Type-Options", "nosniff")
        call.response.headers.append("Referrer-Policy", "no-referrer")
        // Only pages of this server may show these in a frame.
        call.response.headers.append("Content-Security-Policy", if (name.startsWith("builder/")) "frame-ancestors 'self'" else "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; frame-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'self'")
        call.respondBytes(bytes, TYPES[name.substringAfterLast('.')] ?: ContentType.Application.OctetStream)
    }
}

private const val MAX_IMPORT = 50_000_000L
/** The page makes pictures smaller before it sends them. */
internal const val AI_PICTURE = 4_000_000
internal const val MAX_PICTURE = 10_000_000

/** Only formats that cannot hold a script, by what the bytes say. */
internal fun pictureType(bytes: ByteArray): ContentType? {
    val start = String(bytes, 0, minOf(bytes.size, 12), Charsets.ISO_8859_1)
    return when {
        start.startsWith("\u0089PNG") -> ContentType.Image.PNG
        start.startsWith("\u00FF\u00D8\u00FF") -> ContentType.Image.JPEG
        start.startsWith("GIF8") -> ContentType.Image.GIF
        start.startsWith("RIFF") && start.endsWith("WEBP") -> ContentType("image", "webp")
        start.drop(4).let { it == "ftypavif" } -> ContentType("image", "avif")
        else -> null
    }
}
internal val SAFE = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")
private val TYPES = mapOf(
    "html" to ContentType.Text.Html.withCharset(Charsets.UTF_8), "js" to ContentType.Text.JavaScript.withCharset(Charsets.UTF_8), "css" to ContentType.Text.CSS.withCharset(Charsets.UTF_8),
    "svg" to ContentType.Image.SVG, "png" to ContentType.Image.PNG, "wasm" to ContentType("application", "wasm"), "ttf" to ContentType("font", "ttf"), "json" to ContentType.Application.Json,
)

private fun RoutingContext.id(): String = call.parameters["id"].orEmpty().also { if (!SAFE.matches(it) || it.length > 100) refuse(400, "A screen's name can have letters, digits, dots, dashes and underscores.") }

internal class Refused(val status: Int, message: String, val issues: List<Finding> = emptyList()) : Exception(message)
internal fun refuse(status: Int, message: String, issues: List<Finding> = emptyList()): Nothing = throw Refused(status, message, issues)

private suspend fun RoutingContext.answer(work: suspend () -> JsonObject) {
    val (status, body) = try { 200 to work() } catch (e: Refused) {
        e.status to buildJsonObject { put("error", e.message); if (e.issues.isNotEmpty()) putJsonArray("issues") { e.issues.forEach { add(it.message) } } }
    }
    call.respondText(body.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(status))
}

/** What the team's channels hear about, by the last part of the request. */
private val RELEASES = mapOf("release" to "Released a version", "percent" to "Changed the rollout share", "finish" to "Finished the rollout", "rollback" to "Rolled back", "restore" to "Restored a release",
    "plan" to "Planned a release", "plan/end" to "Ended the plan", "plan/cancel" to "Cancelled the plan", "offline" to "Changed whether the screen is offline")

/** Mount on an app route separate from the staff dashboard. Authenticate with app credentials, never a dashboard cookie. */
public fun Route.weftAppServices(
    workspace: DashboardWorkspace,
    identify: suspend (ApplicationCall) -> String?,
) {
    post("/events") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        val subject = identify(call)?.takeIf { it.isNotBlank() && it.length <= 160 }
            ?: return@post call.respond(HttpStatusCode.Unauthorized)
        answer {
            if (call.request.headers["Weft-App"] != "1") refuse(403, "Missing app header.")
            val bytes = call.receiveChannel().readRemaining(8193).readByteArray()
            if (bytes.size > 8192) refuse(413, "Event too large.")
            val event = try { Json.parseToJsonElement(bytes.decodeToString()).jsonObject }
                catch (_: IllegalArgumentException) { refuse(400, "Invalid event.") }
            val session = event.str("session")
            if (session.length !in 1..64 || !SAFE.matches(session)) refuse(400, "Invalid session token.")
            val accepted = withContext(Dispatchers.IO) { workspace.ingest("${subject.length}:$subject:$session", event) }
            buildJsonObject { put("accepted", accepted) }
        }
    }
    get("/config") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        val subject = identify(call)?.takeIf { it.isNotBlank() && it.length <= 160 }
            ?: return@get call.respond(HttpStatusCode.Unauthorized)
        answer {
            val build = call.request.queryParameters["build"]?.toLongOrNull()?.takeIf { it >= 0 } ?: refuse(400, "Invalid build.")
            workspace.configuration(subject, call.request.queryParameters["platform"].orEmpty(), build)
        }
    }
}
