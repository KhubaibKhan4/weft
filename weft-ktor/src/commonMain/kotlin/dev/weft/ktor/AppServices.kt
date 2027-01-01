package dev.weft.ktor

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import kotlin.random.Random

/** Events, crash reports and settings, from `weftAppServices` or a portal (see [PortalClient.services]). Create one each time the app starts. */
public class WeftAppClient(
    private val client: HttpClient,
    baseUrl: String,
    private val platform: String,
    private val build: Int,
    private val device: String = "Unknown",
    private val os: String = "Unknown",
    private val source: String = "Unknown",
    private val campaign: String = "Unknown",
    private val country: String = "Unknown",
    private val network: String = "Unknown",
    /** Sent with every request, for example to sign in. */
    private val headers: () -> Map<String, String> = { emptyMap() },
) {
    private val root = baseUrl.trimEnd('/')
    private val session = Random.nextLong().toULong().toString(36)

    /** Call only when the user has opted in. Reuse [token] for retries of the same event. */
    public suspend fun track(
        event: String,
        screen: String? = null,
        revision: Long? = null,
        durationMs: Long? = null,
        revenueCents: Long? = null,
        code: String? = null,
        token: String = Random.nextLong().toULong().toString(36),
    ): Boolean = send(event, screen, revision, durationMs, revenueCents, code, token, emptyList())

    /** Only after opt-in. Supply at most 16 reviewed function names, without messages, paths or user data. */
    public suspend fun reportWithFrames(code: String, fatal: Boolean, screen: String, frames: List<String>, revision: Long? = null): Boolean {
        require(frames.size in 1..16 && frames.all { it.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9._-]{0,95}")) })
        return send(if (fatal) "crash" else "error", screen, revision, null, null, code, Random.nextLong().toULong().toString(36), frames)
    }

    private suspend fun send(event: String, screen: String?, revision: Long?, durationMs: Long?, revenueCents: Long?,
                             code: String?, token: String, frames: List<String>): Boolean {
        val payload = buildJsonObject {
            if (frames.isNotEmpty()) putJsonArray("frames") { frames.forEach { add(it) } }
            put("session", session); put("token", token); put("event", event)
            put("platform", platform); put("build", build); put("device", device); put("os", os)
            put("country", country); put("source", source); put("campaign", campaign); put("network", network)
            screen?.let { put("screen", it) }; revision?.let { put("revision", it) }
            durationMs?.let { put("durationMs", it) }; revenueCents?.let { put("revenueCents", it) }
            code?.let { put("code", it) }
        }.toString()
        repeat(3) { attempt ->
            val response = client.post("$root/events") {
                expectSuccess = false
                header("Weft-App", "1"); headers().forEach { (k, v) -> header(k, v) }; contentType(ContentType.Application.Json); setBody(payload)
            }
            val text = response.bodyAsText()
            if (response.status.isSuccess()) return Json.parseToJsonElement(text).jsonObject.getValue("accepted").jsonPrimitive.boolean
            if (response.status.value !in listOf(429, 502, 503, 504) || attempt == 2)
                throw IllegalStateException("Event rejected (${response.status.value})")
            delay(1000L * (attempt + 1))
        }
        return false
    }

    /** Report a sanitized exception category. No exception messages, identifiers or stack traces are uploaded. */
    public suspend fun report(error: Throwable, fatal: Boolean, screen: String, revision: Long? = null): Boolean {
        val code = error::class.simpleName?.take(64)?.replace(Regex("[^a-zA-Z0-9_-]"), "_")?.ifBlank { null } ?: "UnknownError"
        return track(if (fatal) "crash" else "error", screen, revision, code = code)
    }

    /** Fetch on startup and foreground. Retain the last known good response on transient failures. */
    public suspend fun configuration(): JsonObject {
        val response = client.get("$root/config") {
            expectSuccess = false
            headers().forEach { (k, v) -> header(k, v) }
            parameter("platform", platform); parameter("build", build)
        }
        check(response.status.isSuccess()) { "Configuration unavailable (${response.status.value})" }
        return Json.parseToJsonElement(response.bodyAsText()).jsonObject
    }
}
