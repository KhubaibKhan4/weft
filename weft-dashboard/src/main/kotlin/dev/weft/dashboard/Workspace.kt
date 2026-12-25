package dev.weft.dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.URI
import java.nio.file.Path
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Configure one instance per environment. Only the names and local paths are sent to browsers. */
public class DashboardWorkspace(
    public val name: String,
    public val environments: Map<String, String> = emptyMap(),
    internal val generate: (suspend (String) -> String)? = null,
    internal val slackWebhook: String? = null,
    internal val resendKey: String? = null,
    internal val emailFrom: String? = null,
    internal val emailTo: String? = null,
) {
    init {
        require(environments.values.all { Regex("/[A-Za-z0-9_/-]+/").matches(it) && !it.startsWith("//") })
        require(slackWebhook == null || slackWebhook.startsWith("https://hooks.slack.com/services/"))
        val mail = listOf(resendKey, emailFrom, emailTo)
        require(mail.all { it == null } || mail.all { !it.isNullOrBlank() })
    }

    internal val insights = Insights()
    internal val delivery = Delivery()
    internal var demo = false
    internal var simulated = false

    /** Call once at startup, using a separate server-owned path per workspace. */
    public fun persistConfiguration(path: Path) { delivery.attach(path) }

    /** Optional single-writer rolling event log. Use a private file per workspace. */
    @Synchronized
    public fun persistAnalytics(path: Path) {
        insights.attach(AnalyticsLog(path.toAbsolutePath(),name))
    }

    /** Supply an opaque session key. Returns false for duplicate events. */
    public fun capture(session: String, event: JsonObject): Boolean =
        try { ingest(session, event) } catch (_: Refused) { false }

    /** Resolve app-visible settings for a stable audience key. Do not store secrets in these values. */
    public fun configuration(subject: String, platform: String, build: Long): JsonObject =
        delivery.resolve(subject, platform, build)

    @Synchronized
    internal fun ingest(session: String, event: JsonObject): Boolean {
        val before = insights.reopenCount
        val accepted = insights.add(session, event)
        if (before != insights.reopenCount) saveOperations()
        return accepted
    }

    private val events = ArrayDeque<JsonObject>()
    private var operations: Path? = null
    private var writeFailed = false

    /** Persist only operator activity and issue decisions. Analytics sessions remain in memory. */
    @Synchronized
    public fun persistOperations(path: Path) {
        require(operations == null && events.isEmpty())
        val target = path.toAbsolutePath()
        Files.createDirectories(target.parent)
        if (Files.exists(target)) {
            val contents = Json.parseToJsonElement(Files.readString(target)).jsonObject
            require(contents.str("workspace") == name && contents.long("format") == 1L)
            val log = contents.getValue("events").jsonArray.map { it.jsonObject }
            require(log.size <= 200 && log.all { it.long("at") != null })
            insights.restore(contents.getValue("tracked").jsonArray)
            events.addAll(log)
        }
        operations = target
        saveOperations()
        check(!writeFailed) { "Cannot initialize operations storage" }
    }

    private fun saveOperations() {
        val target = operations ?: return
        val snapshot = buildJsonObject {
            put("format",1); put("workspace",name); put("events",JsonArray(events.toList()))
            put("tracked",insights.tracked())
        }
        try {
            val tmp = Files.createTempFile(target.parent,"operations",".tmp")
            try {
                Files.writeString(tmp,snapshot.toString())
                Files.move(tmp,target,ATOMIC_MOVE,REPLACE_EXISTING)
            } finally { Files.deleteIfExists(tmp) }
            writeFailed = false
        } catch (_: java.io.IOException) {
            // A completed release must not be repeated because the auxiliary history failed.
            writeFailed = true
        }
    }
    private val email get() = !resendKey.isNullOrBlank()

    @Synchronized
    internal fun details(): JsonObject = buildJsonObject {
        put("analyticsPersistent",insights.log != null)
        put("analyticsError",insights.log?.failed == true)
        put("persistent",operations != null); put("storageError",writeFailed)
        put("name", name); put("demo", demo); put("simulated",simulated)
        putJsonObject("environments") { environments.forEach { (label, path) -> put(label, path) } }
        put("ai", generate != null)
        put("slack", slackWebhook != null)
        put("email", email)
        put("events", JsonArray(events.toList()))
    }

    @Synchronized
    internal fun record(id: String, by: String, action: String, note: String = "") {
        // The page saves while someone types. One entry for that is enough.
        events.firstOrNull()?.let { if (action == SAVED && it.str("action") == SAVED && it.str("id") == id && it.str("by") == by) events.removeFirst() }
        events.addFirst(buildJsonObject {
            put("id", id); put("by", by); put("action", action); put("note", note); put("at", System.currentTimeMillis())
        })
        if (events.size > 200) events.removeLast()
        saveOperations()
    }

    /** Also usable as the SavedRollouts onRollback callback. Never forward raw client error messages. */
    public fun notifyRelease(id: String, action: String) {
        val message = "Weft · $name · $id · $action"
        fun send(channel: String, url: String, body: JsonObject, token: String? = null) {
            try {
                val request = request(url, body, token)
                client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete { response, error ->
                    if (error != null || response.statusCode() !in 200..299) record(id, "Weft", "$channel delivery failed")
                }
            } catch (_: IllegalArgumentException) { record(id, "Weft", "$channel configuration error") }
        }
        slackWebhook?.let { send("Slack", it, buildJsonObject { put("text", message); put("mrkdwn", false) }) }
        if (email) send("Email", "https://api.resend.com/emails", buildJsonObject {
            put("from", emailFrom); putJsonArray("to") { add(emailTo!!) }; put("subject", message); put("text", message)
        }, resendKey)
    }
}

internal const val SAVED = "Saved a draft of"

private val client by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build() }
private fun request(url: String, body: JsonObject, token: String?) =
    HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(45))
        .header("Content-Type", "application/json")
        .apply { if (token != null) header("Authorization", "Bearer $token") }
        .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build()

/** Adapter for a trusted HTTPS chat completions endpoint. Only the editor's prompt is shared. */
public fun screenGenerator(endpoint: String, model: String, key: String): suspend (String) -> String {
    require(endpoint.startsWith("https://") && key.isNotBlank() && model.isNotBlank())
    return { prompt ->
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("model", model)
                putJsonArray("messages") {
                    addJsonObject {
                        put("role", "system")
                        put("content", """Design a Weft mobile screen. Return only JSON like {"id":"sample","root":{"type":"column","props":{"spacing":12,"scroll":true},"modifier":{"padding":16,"fillWidth":true},"children":[{"type":"text","props":{"text":"Welcome","style":"headlineSmall"}}]}}. Use only column, row, text, and button nodes. No actions, network, expressions or external data.""")
                    }
                    addJsonObject { put("role", "user"); put("content", prompt) }
                }
            }
            try {
                val response = client.send(request(endpoint, body, key), HttpResponse.BodyHandlers.ofInputStream())
                val bytes = response.body().use { it.readNBytes(1_000_001) }
                require(response.statusCode() in 200..299 && bytes.size <= 1_000_000)
                Json.parseToJsonElement(bytes.decodeToString()).jsonObject.getValue("choices").jsonArray.first().jsonObject
                    .getValue("message").jsonObject.getValue("content").jsonPrimitive.content
            } catch (_: Exception) { refuse(502, "The generation service could not produce a screen. Check its configuration or try again.") }
        }
    }
}
