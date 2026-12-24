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
    user: suspend (ApplicationCall) -> DashboardUser?,
) {
    val only = Dashboard(rollouts, store, linter, limits, saveImage, loadImage, goals, facts, needsApproval, translate)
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
) {
    internal val api = DashboardApi(rollouts, store, linter, limits, saveImage, loadImage != null, goals, facts, needsApproval, translate)
}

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
                work(app.api, person, body)
            }
        }
    }

    read("/api/screens") { api, it -> api.list(it) }
    read("/api/screens/{id}") { api, _ -> api.screen(id()) }
    read("/api/screens/{id}/versions/{revision}") { api, _ -> api.version(id(), call.parameters["revision"]?.toLongOrNull()) }
    read("/api/activity") { api, _ -> api.activity() }
    read("/api/export") { api, _ -> api.export() }
    write("/api/translate", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.suggest(body) }
    write("/api/screens/{id}/offline", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.offline(id(), body, person) }
    write("/api/import", HttpMethod.Post, { it.canEdit }, MAX_IMPORT) { api, person, body -> api.import(body, person) }
    write("/api/picture", HttpMethod.Post, { it.canEdit }, MAX_PICTURE * 4L / 3 + 1_000) { api, _, body -> api.picture(body) }
    // Only changes the text it was given. The page puts the result into the builder, where it can be undone, and saves it like any other change.
    write("/api/wiring", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.wire(body) }
    write("/api/languages", HttpMethod.Post, { it.canEdit }) { api, _, body -> api.languages(body) }
    // Reads only. The screen comes along because it may not be saved yet.
    write("/api/screens/{id}/check", HttpMethod.Post, { true }) { api, _, body -> api.check(id(), body) }
    write("/api/screens/{id}/notes", HttpMethod.Post, { it.canEdit || it.canApprove }) { api, person, body -> api.note(id(), body, person) }
    write("/api/screens/{id}/draft", HttpMethod.Put, { it.canEdit }) { api, person, body -> api.save(id(), body, person) }
    write("/api/screens/{id}/draft", HttpMethod.Delete, { it.canEdit }) { api, _, body -> api.discard(id(), body) }
    write("/api/screens/{id}/release", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.release(id(), body, person) }
    write("/api/screens/{id}/percent", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.percent(id(), body, person) }
    write("/api/screens/{id}/finish", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.end(id(), body, person, finish = true) }
    write("/api/screens/{id}/rollback", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.end(id(), body, person, finish = false) }

    write("/api/screens/{id}/plan", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.plan(id(), body, person) }
    write("/api/screens/{id}/plan/end", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.endPlan(id(), body, person, keep = false) }
    write("/api/screens/{id}/plan/cancel", HttpMethod.Post, { it.canRelease }) { api, person, body -> api.endPlan(id(), body, person, keep = true) }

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
internal const val MAX_PICTURE = 10_000_000

/** Only formats that cannot hold a script, by what the bytes say. */
private fun pictureType(bytes: ByteArray): ContentType? {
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
    "svg" to ContentType.Image.SVG, "png" to ContentType.Image.PNG, "wasm" to ContentType("application", "wasm"), "ttf" to ContentType("font", "ttf"),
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
