package dev.weft.portal

import dev.weft.core.*
import dev.weft.dashboard.*
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@Serializable internal data class Preview(val app: String, val screen: String, val by: String, val until: Long)

/** Links that show the draft of one screen to whoever has them, for a day at most. Only a digest of each is kept. */
internal class Previews(private val portal: Portal, address: String) {
    val address = address.trimEnd('/')
    private val store = portal.store
    private val seen = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    val open = ConcurrentHashMap<String, AtomicInteger>()

    private suspend fun all(app: String) = store.all("preview").map { it.id to Json.decodeFromString<Preview>(it.data) }.filter { it.second.app == app }

    // Do not retain a draft or its secret. A periodic read still covers other servers.
    private val changes = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 64)
    suspend fun waitFor(p: Preview) {
        withTimeoutOrNull(1000) { changes.first { it.first == p.app && it.second == p.screen } }
    }
    fun of(app: App) = object : PhonePreviews {
        override fun changed(screen: String) { changes.tryEmit(app.id to screen) }
        override suspend fun open(screen: String, by: String): PhonePreview {
            // A script's token is nobody's, so a link of it would never end with a person's membership.
            check((app.members[by] ?: Role.Viewer) > Role.Viewer) { "Only people in this project can make a link." }
            all(app.id).sortedByDescending { it.second.until }.drop(MOST - 1).forEach { store.delete("preview", it.first) }
            val secret = Accounts.secret(); val until = portal.clock() + DAY
            store.put("preview", Accounts.digest(secret), 0, Json.encodeToString(Preview(app.id, screen, by, until)))
            return PhonePreview("$address/preview/#$secret", until)
        }
        override suspend fun watching(screen: String): Int = all(app.id).filter { it.second.screen == screen }.sumOf { (id, _) -> seen[id]?.values?.count { portal.clock() - it < 6_000 } ?: 0 }
        override suspend fun close(screen: String) = all(app.id).filter { it.second.screen == screen }.forEach { store.delete("preview", it.first); seen -= it.first }
    }

    /** Null once the link is too old or was stopped, and once the person who made it has left the project. */
    suspend fun find(id: String): Pair<Preview, App>? {
        val p = store.get("preview", id)?.let { Json.decodeFromString<Preview>(it.data) }?.takeIf { it.until > portal.clock() } ?: return null
        val app = portal.appSoon(p.app)?.takeIf { !it.closed && (it.members[p.by] ?: Role.Viewer) > Role.Viewer } ?: return null
        return p to app
    }
    fun saw(id: String, phone: String) {
        if (seen.size > 2_000) seen.clear()
        val phones = seen.computeIfAbsent(id) { ConcurrentHashMap() }; val now = portal.clock()
        if (phones.size >= 50) phones.entries.removeIf { now - it.value >= 6000 }
        if (phones.containsKey(phone) || phones.size < 50) phones[phone] = now
    }
    /** The draft, or else what everyone gets. Pictures come from the address the phone can reach. */
    suspend fun text(p: Preview): String? {
        val r = portal.running(p.app)
        return (r.screens.draft(p.screen)?.text ?: r.rollouts.current(p.screen, null, emptyMap())?.encode())?.replace("${portal.url}/pictures/", "$address/preview/pictures/")
    }

    companion object { const val DAY = 86_400_000L; private const val MOST = 50; const val MOST_OPEN = 20 }
}

/**
 * Only the pages that show a draft on a phone, for people with a link to one. [weftPortal] has them too. Mount this on a server of its own to
 * let phones in your network see drafts, while the portal itself stays on your computer. Its address is the `previews` of the [Portal].
 */
public fun Route.weftPreviews(portal: Portal) {
    val previews = portal.links
    route("/preview") {
        get("/api/draft") {
            call.response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
            val secret = call.request.headers["Weft-Preview"].orEmpty(); val id = Accounts.digest(secret.take(100)); val phone = call.request.headers["Weft-Phone"].orEmpty().take(40)
            suspend fun gone() = call.respondText("This link has ended.", status = HttpStatusCode.NotFound)
            if (previews.find(id) == null) return@get gone()
            val open = previews.open.compute(id) { _, old -> (old ?: AtomicInteger()).also { it.incrementAndGet() } }!!
            try {
                if (open.get() > Previews.MOST_OPEN) return@get call.respondText("Too many phones use this link.", status = HttpStatusCode.TooManyRequests)
                // Waits for a change, so it arrives at once and a phone does not have to ask all the time.
                val after = call.request.queryParameters["after"].orEmpty(); val end = System.nanoTime() + WAIT_MS * 1_000_000
                while (true) {
                    val (p, app) = previews.find(id) ?: return@get gone(); previews.saw(id, phone)
                    val text = previews.text(p) ?: return@get gone(); val mark = Accounts.digest(text).take(16)
                    if (mark != after) return@get call.respondText(buildJsonObject {
                        put("mark", mark); put("project", app.name); put("screen", p.screen); put("until", p.until)
                        // While someone is in the middle of a change, the phone keeps what it has.
                        if (try { Document.decode(text); true } catch (_: WeftException) { false }) put("text", text)
                    }.toString(), ContentType.Application.Json)
                    if (System.nanoTime() > end) return@get call.respond(HttpStatusCode.NoContent)
                    previews.waitFor(p)
                }
            } finally { previews.open.computeIfPresent(id) { _, count -> count.takeIf { it.decrementAndGet() > 0 } } }
        }
        suspend fun RoutingContext.picture(app: String, name: String) {
            val type = when (name.substringAfterLast('.')) { "png" -> ContentType.Image.PNG; "jpg", "jpeg" -> ContentType.Image.JPEG; "gif" -> ContentType.Image.GIF; "webp" -> ContentType("image", "webp"); "avif" -> ContentType("image", "avif"); "json" -> ContentType.Application.Json; else -> null }
            val bytes = type?.let { portal.store.picture(app, name) } ?: return call.respondText("Not found", status = HttpStatusCode.NotFound)
            call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append(HttpHeaders.CacheControl, "public, max-age=31536000, immutable", safeOnly = false); call.respondBytes(bytes, type)
        }
        get("/pictures/{app}/{name}") { picture(call.parameters["app"].orEmpty(), call.parameters["name"].orEmpty()) }
        // The player asks here, with the whole address. It only gets pictures of this portal.
        get("/api/image") {
            val at = call.request.queryParameters["url"].orEmpty().substringAfter("${previews.address}/preview/pictures/", "").split('/')
            if (at.size != 2) call.respondText("Not found", status = HttpStatusCode.NotFound) else picture(at[0], at[1])
        }
        get("/player/{path...}") {
            val path = call.parameters.getAll("path").orEmpty()
            val bytes = path.takeIf { p -> p.isNotEmpty() && p.all(FILE::matches) }?.joinToString("/")?.let { Portal::class.java.getResourceAsStream("/weft-dashboard/builder/$it") }?.use { it.readBytes() } ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
            call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append("Content-Security-Policy", "frame-ancestors 'self'"); call.response.headers.append(HttpHeaders.CacheControl, "no-cache", safeOnly = false)
            val tag = "\"${Accounts.digest(bytes.size.toString() + bytes.contentHashCode()).take(16)}\""; call.response.headers.append(HttpHeaders.ETag, tag)
            // The player is several megabytes, and the same each time.
            if (call.request.headers[HttpHeaders.IfNoneMatch]?.removePrefix("W/") == tag) return@get call.respond(HttpStatusCode.NotModified)
            call.respondBytes(bytes, when (path.last().substringAfterLast('.')) { "html" -> ContentType.Text.Html.withCharset(Charsets.UTF_8); "js" -> ContentType.Text.JavaScript.withCharset(Charsets.UTF_8); "css" -> ContentType.Text.CSS.withCharset(Charsets.UTF_8); "svg" -> ContentType.Image.SVG; "png" -> ContentType.Image.PNG; "wasm" -> ContentType("application", "wasm"); "ttf" -> ContentType("font", "ttf"); "json" -> ContentType.Application.Json; else -> ContentType.Application.OctetStream })
        }
        for (name in listOf("", "preview.js", "preview.css")) get("/$name") {
            val file = name.ifEmpty { "preview.html" }; val bytes = checkNotNull(Portal::class.java.getResourceAsStream("/weft-portal/$file")).use { it.readBytes() }
            call.response.headers.append("X-Content-Type-Options", "nosniff"); call.response.headers.append("Referrer-Policy", "no-referrer"); call.response.headers.append("X-Robots-Tag", "noindex"); call.response.headers.append(HttpHeaders.CacheControl, "no-cache", safeOnly = false)
            call.response.headers.append("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; frame-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
            call.respondBytes(bytes, when (file.substringAfterLast('.')) { "html" -> ContentType.Text.Html; "js" -> ContentType.Text.JavaScript; else -> ContentType.Text.CSS }.withCharset(Charsets.UTF_8))
        }
    }
}
private const val WAIT_MS = 20_000L
private val FILE = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")

/** This computer's address in your own network, such as `192.168.1.20`, or null if it is not in one. */
public fun networkAddress(): String? = NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.isVirtual }.sortedBy { if (it.name.startsWith("en") || it.name.startsWith("eth") || it.name.startsWith("wl")) it.index else it.index + 1_000 }
    .flatMap { it.inetAddresses.asSequence() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
