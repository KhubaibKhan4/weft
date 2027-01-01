package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.*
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
import java.util.UUID

/** Configure one instance per environment. Only the names and local paths are sent to browsers. */
public class DashboardWorkspace(
    public val name: String,
    public val environments: Map<String, String> = emptyMap(),
    internal val generate: (suspend (String) -> String)? = null,
    slackWebhook: String? = null,
    internal val resendKey: String? = null,
    internal val emailFrom: String? = null,
    internal val emailTo: String? = null,
) {
    init {
        require(environments.values.all { Regex("/[A-Za-z0-9_/-]+/").matches(it) && !it.startsWith("//") })
        val mail = listOf(resendKey, emailFrom, emailTo)
        require(mail.all { it == null } || mail.all { !it.isNullOrBlank() })
    }

    /** An incoming webhook of Slack that hears about releases. */
    @Volatile
    public var slackWebhook: String? = null
        set(value) { require(value == null || value.startsWith("https://hooks.slack.com/services/")); field = value }
    init { this.slackWebhook = slackWebhook }

    /** Writes whole screens with all components, and changes them. See [AiWriter]. While it is null, `generate` does it, with only a few parts. */
    @Volatile
    public var writer: ScreenWriter? = null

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

    // ---- Kept outside this server ----
    private var store: WorkspaceStore? = null
    private val gate = Mutex(); private val source = UUID.randomUUID().toString()
    private val known = mutableMapOf<String, Long>(); private var last = 0L; @Volatile private var changed = false; @Volatile private var synced = 0L

    /** Keeps settings, activity, decisions about issues and analytics in [store]. Call it before the first use, instead of the `persist` functions. */
    public suspend fun connect(store: WorkspaceStore) {
        gate.withLock {
            check(this.store == null && operations == null && insights.log == null) { "This workspace already has a place to keep things." }
            val salt = store.load("salt")?.data ?: UUID.randomUUID().toString().let { new -> if (store.save("salt", 0, new)) new else store.load("salt")!!.data }
            insights.share(salt); this.store = store
        }
        sync()
    }
    // ---- Components that many screens use ----
    private var sharedFile: Path? = null; private var sharedText: String? = null; private var sharedVersion = 0L
    /** Keeps the shared components in a file, when there is no [WorkspaceStore]. Without either they last until the server stops. Screens always keep their copies. */
    public fun persistShared(path: Path) { sharedFile = path.toAbsolutePath().also { Files.createDirectories(it.parent); if (Files.exists(it)) { sharedText = Files.readString(it); sharedVersion = 1 } } }
    internal suspend fun shared(): Pair<List<SharedPart>, Long> = gate.withLock {
        val saved = store.let { s -> if (s != null) s.load(SHARED)?.let { it.data to it.version } else sharedText?.let { it to sharedVersion } }
        (saved?.let { WeftJson.decodeFromString(SHARED_PARTS, it.first) } ?: emptyList()) to (saved?.second ?: 0)
    }
    /** False if someone else was faster. */
    internal suspend fun saveShared(parts: List<SharedPart>, before: Long): Boolean = gate.withLock {
        val text = WeftJson.encodeToString(SHARED_PARTS, parts); val s = store
        if (s != null) return@withLock s.save(SHARED, before, text)
        if (before != sharedVersion) return@withLock false
        sharedFile?.let { f -> withContext(Dispatchers.IO) { val new = f.resolveSibling("${f.fileName}.new"); Files.writeString(new, text); Files.move(new, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING) } }
        sharedText = text; sharedVersion++; true
    }

    /** Whether [sync] has something to save. */
    public val pending: Boolean get() = changed || insights.waiting()
    /** Like [sync], unless the last one was less than five seconds ago. */
    public suspend fun refresh() { if (System.nanoTime() - synced > 5_000_000_000 || synced == 0L) sync() }

    /** Saves what is new and takes over what other servers did. Call it every few seconds while [pending], and before the server stops. */
    public suspend fun sync(): Unit = gate.withLock {
        val store = store ?: return
        pull(store)
        val saved = store.load("activity")
        if (saved != null && saved.version != known["activity"]) { takeOver(saved.data); known["activity"] = saved.version }
        if (changed) {
            changed = false
            // If another server was faster, the next time has its changes too.
            try { if (store.save("activity", saved?.version ?: 0, activity().toString())) known["activity"] = (saved?.version ?: 0) + 1 else changed = true } catch (e: Exception) { changed = true; throw e }
        }
        val hits = insights.take()
        if (hits.isNotEmpty()) try { store.append(source, hits.maxOf { it.time }, hits.size, hits.joinToString("\n") { encode(it) }) } catch (e: Exception) { insights.putBack(hits); throw e }
        val entries = store.entries(last, System.currentTimeMillis() - 86_400_000)
        insights.merge(entries.filter { it.source != source }.flatMap { e -> e.data.lines().map(::decode) })
        entries.lastOrNull()?.let { last = it.id }
        synced = System.nanoTime()
    }
    private suspend fun pull(store: WorkspaceStore) { store.load("settings")?.let { if (it.version != known["settings"]) { delivery.replace(it.data); known["settings"] = it.version } } }

    internal suspend fun publish(body: JsonObject, by: String): JsonObject {
        val store = store ?: return withContext(Dispatchers.IO) { delivery.publish(body, by) }
        return gate.withLock {
            pull(store); val before = delivery.saved(); val answer = delivery.publish(body, by); val at = known["settings"] ?: 0
            val done = try { store.save("settings", at, delivery.saved()) } catch (e: Exception) { delivery.replace(before); throw e }
            if (!done) { delivery.replace(before); refuse(409, "This configuration changed. Reload and review the new version.") }
            known["settings"] = at + 1; answer
        }
    }
    @Synchronized
    private fun activity() = buildJsonObject { put("events", JsonArray(events.toList())); put("tracked", insights.tracked()) }
    @Synchronized
    private fun takeOver(text: String) {
        val saved = Json.parseToJsonElement(text).jsonObject
        val all = (events + saved.getValue("events").jsonArray.map { it.jsonObject }).distinct().sortedByDescending { it.long("at") }; events.clear()
        for (e in all) if (events.size < 200 && !(e.str("action") == SAVED && events.lastOrNull()?.let { l -> l.str("action") == SAVED && l.str("id") == e.str("id") && l.str("by") == e.str("by") } == true)) events.addLast(e)
        insights.mergeTracked(saved.getValue("tracked").jsonArray)
    }

    /** Resolve app-visible settings for a stable audience key. Without a [subject], settings for only some people are left out. Do not store secrets in these values. */
    public fun configuration(subject: String?, platform: String, build: Long): JsonObject =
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
        if (store != null) { changed = true; return }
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
        put("analyticsPersistent",insights.log != null || store != null)
        put("analyticsError",insights.log?.failed == true)
        put("persistent",operations != null || store != null); put("storageError",writeFailed)
        put("name", name); put("demo", demo); put("simulated",simulated)
        putJsonObject("environments") { environments.forEach { (label, path) -> put(label, path) } }
        put("ai", generate != null || writer != null); put("aiChanges", writer != null)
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

    private var hook: Pair<String,String>? = null
    /** Configure on the server. Never accept a destination from project members. */
    public fun releaseWebhook(url: String, bearer: String) {
        val target = URI.create(url)
        require(target.scheme == "https" && target.host != null && target.userInfo == null && bearer.isNotBlank())
        hook = url to bearer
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
        hook?.let { (url, bearer) -> send("Webhook",url,buildJsonObject {
            put("project",name); put("screen",id); put("action",action); put("at",System.currentTimeMillis())
        },bearer) }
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

/**
 * Suggests translations with a [LibreTranslate](https://libretranslate.com) server, your own or theirs. [url] is its address, such as
 * `http://localhost:5000`. The texts of a screen are sent there when an editor asks for suggestions.
 */
public fun libreTranslate(url: String, key: String? = null): Translate = { texts, from, to ->
    withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            putJsonArray("q") { texts.forEach { add(it) } }; put("source", from.substringBefore('-').lowercase()); put("target", to.substringBefore('-').lowercase()); put("format", "text")
            key?.let { put("api_key", it) }
        }
        try {
            val response = client.send(request(url.trimEnd('/') + "/translate", body, null), HttpResponse.BodyHandlers.ofInputStream())
            val bytes = response.body().use { it.readNBytes(4_000_001) }; require(response.statusCode() in 200..299 && bytes.size <= 4_000_000)
            Json.parseToJsonElement(bytes.decodeToString()).jsonObject.getValue("translatedText").jsonArray.map { it.jsonPrimitive.content }.also { require(it.size == texts.size) }
        } catch (_: Exception) { refuse(502, "The translation service did not answer as expected. It may not know this language.") }
    }
}

private const val SHARED = "shared"
private val SHARED_PARTS = kotlinx.serialization.builtins.ListSerializer(SharedPart.serializer())
