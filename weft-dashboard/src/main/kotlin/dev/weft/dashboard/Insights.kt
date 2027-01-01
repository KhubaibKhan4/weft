package dev.weft.dashboard

import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.MutableStateFlow

internal fun JsonObject.str(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.long(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull

/** A rolling, per-workspace buffer. Neither the session nor the event token leaves this class. */
internal class Insights(private val clock: () -> Long = System::currentTimeMillis) {
    internal data class Hit(
        val time: Long, val session: String, val dimension: Map<String, String>,
        val latency: Long?, val value: Long?, val issue: String?, val token: String, val frames: List<String> = emptyList(),
    )
    companion object { val dimensions = listOf("event", "screen", "platform", "device", "os", "build", "country", "source", "campaign", "revision", "network") }
    var log: AnalyticsLog? = null
        private set

    /** Set when several servers share what they count. Then ids are hashed the same way on all of them. */
    private var salt: String? = null
    private val outbox = ArrayDeque<Hit>()
    private fun hashed(value: String): String? = log?.fingerprint(value) ?: salt?.let { fingerprint(it, value) }

    @Synchronized
    fun share(salt: String) { check(log == null && rows.isEmpty()); this.salt = salt }
    @Synchronized
    fun waiting(): Boolean = outbox.isNotEmpty()
    /** What the other servers do not have yet. [putBack] returns it if saving failed. */
    @Synchronized
    fun take(): List<Hit> = outbox.toList().also { outbox.clear() }
    @Synchronized
    fun putBack(hits: List<Hit>) { outbox.addAll(0, hits); while (outbox.size > 20000) outbox.removeFirst() }

    /** Adds what other servers counted. */
    @Synchronized
    fun merge(hits: List<Hit>) {
        val new = hits.filter { it.time >= clock() - 86400000 && (it.token.isEmpty() || tokens.add(it.token)) }; if (new.isEmpty()) return
        val all = (rows + new).sortedBy { it.time }; rows.clear(); rows.addAll(all.takeLast(20000))
        all.dropLast(rows.size).forEach { tokens.remove(it.token); dropped++ }
        changes.value++
    }
    /** Takes over decisions from other servers. The one that was changed most often wins. */
    @Synchronized
    fun mergeTracked(entries: JsonArray) {
        var changed = false
        entries.map { it.jsonObject }.forEach { e -> val key = e.str("key"); if ((e.long("version") ?: 0) > (states[key]?.long("version") ?: 0)) { states.remove(key); states[key] = e; changed = true } }
        while (states.size > 500) states.remove(states.keys.first())
        if (changed) changes.value++
    }

    @Synchronized
    fun attach(storage: AnalyticsLog) {
        check(log == null && rows.isEmpty())
        rows.addAll(storage.load(clock()))
        rows.map { it.token }.filterTo(tokens) { it.isNotEmpty() }
        log = storage
    }
    private val rows = ArrayDeque<Hit>()
    private val tokens = hashSetOf<String>()
    private val states = linkedMapOf<String, JsonObject>()
    private val recent = linkedMapOf<String, Pair<Long, Int>>()
    private var dropped = 0L
    val changes = MutableStateFlow(0L)

    @Synchronized
    fun add(session: String, event: JsonObject, now: Long = clock()): Boolean {
        if (session.length !in 1..240) refuse(400, "Invalid session.")
        val previous = recent[session]
        val count = if (previous != null && now - previous.first < 1000) previous.second + 1 else 1
        if (count > 30) refuse(429, "Too many events. Try again later.")
        recent[session] = (if (count == 1) now else previous!!.first) to count
        if (recent.size > 5000) recent.remove(recent.keys.first())
        val fields = dimensions.associateWith { key ->
            val value = event.str(key).trim()
            if (value.length > 64 || value.any(Char::isISOControl)) refuse(400, "Invalid $key.")
            value.ifEmpty { "Unknown" }
        }
        val name = event.str("event")
        if (!SAFE.matches(name)) refuse(400, "Invalid event name.")
        val issue = if (name in listOf("crash", "error", "bug")) {
            val code = event.str("code")
            if (!SAFE.matches(code) || code.length > 64) refuse(400, "Use a short issue code without personal details.")
            "$name/$code"
        } else null
        val frames = when (val rawFrames = event["frames"]) {
            null -> emptyList()
            is JsonArray -> {
                if (issue == null || rawFrames.size > 16) refuse(400, "Use up to 16 frames on an issue.")
                rawFrames.map {
                    val symbol = (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content.orEmpty()
                    if (symbol.length !in 1..96 || !SAFE.matches(symbol)) refuse(400, "Use symbolic frame names only.")
                    symbol
                }
            }
            else -> refuse(400, "Expected a list of frames.")
        }
        val latency = event.long("durationMs")
        val revenue = event.long("revenueCents")
        if (latency != null && latency !in 0..86400000 || revenue != null && revenue !in 0..1000000000)
            refuse(400, "Invalid duration or revenue.")
        val key = event.str("token")
        if (key.length > 100) refuse(400, "Invalid event token.")
        val raw = "${session.length}:$session:$key"
        val token = if (key.isEmpty()) "" else hashed("token:$raw") ?: raw
        while (rows.isNotEmpty() && rows.first().time < now - 86400000) {
            tokens.remove(rows.removeFirst().token)
            dropped++
        }
        if (token in tokens) return false
        val hit = Hit(now, hashed("session:$session") ?: session, fields, latency, revenue, issue, token, frames)
        log?.append(hit,rows)
        if (salt != null) { outbox.addLast(hit); if (outbox.size > 20000) outbox.removeFirst() }
        if (token.isNotEmpty()) tokens.add(token)
        rows.addLast(hit)
        while (rows.size > 20000) {
            tokens.remove(rows.removeFirst().token)
            dropped++
        }
        if (issue != null) {
            val tracked = states[issue]
            if (tracked != null) {
                val reopened = tracked.str("status") == "Resolved"
                if (reopened) reopenCount++
                states[issue] = JsonObject(tracked + mapOf("last" to JsonPrimitive(now),
                    "status" to JsonPrimitive(if (reopened) "Open" else tracked.str("status")),
                    "version" to JsonPrimitive((tracked.long("version") ?: 0) + 1)))
            }
        }
        changes.value++
        return true
    }

    var reopenCount = 0L
        private set

    @Synchronized
    fun tracked(): JsonArray = JsonArray(states.values.toList())

    @Synchronized
    fun restore(entries: JsonArray) {
        require(states.isEmpty() && entries.size <= 500)
        val restored = entries.map { it.jsonObject }.associateBy { it.str("key") }
        require(restored.size == entries.size && restored.all { (name, item) ->
            name.isNotBlank() && item.str("status") in setOf("Open","Investigating","Resolved") && item.long("version") != null
        })
        states.putAll(restored)
    }

    @Synchronized
    fun triage(key: String, status: String, last: Long?, version: Long = 0, priority: String? = null,
               assignment: String = "", by: String = ""): JsonObject {
        if (status !in listOf("Open", "Investigating", "Resolved")) refuse(400, "Invalid status.")
        if (priority != null && priority !in listOf("P1","P2","P3")) refuse(400, "Invalid priority.")
        val old = states[key]
        val newest = rows.lastOrNull { it.issue == key }?.time ?: old?.long("last") ?: refuse(404, "Issue expired.")
        if (last != newest || version != (old?.long("version") ?: 0L)) refuse(409, "Issue changed. Review the latest report.")
        val owner = when (assignment) {
            "claim" -> by
            "clear" -> ""
            "" -> old?.str("owner").orEmpty()
            else -> refuse(400, "Invalid assignment.")
        }
        val item = buildJsonObject {
            put("key",key); put("last",newest); put("status",status); put("owner",owner)
            put("priority",priority ?: old?.str("priority") ?: "P2")
            put("version",version + 1); put("by",by); put("at",clock())
        }
        states.remove(key)
        states[key] = item
        if (states.size > 500) states.remove(states.keys.first())
        changes.value++
        return item
    }

    fun snapshot(minutes: Int, filters: Map<String, String>, steps: List<String> = listOf("screen_view", "tap", "purchase"),
                 from: Long? = null, to: Long? = null): JsonObject {
        val current = clock()
        val now = to ?: current
        val start = from ?: (now - minutes.coerceIn(1, 1440) * 60000L)
        if ((from == null) != (to == null) || start < current - 86400000L || now > current || start >= now)
            refuse(400, "Choose a start and end within the last 24 hours.")
        val duration = now - start
        val (all, status, discarded) = synchronized(this) {
            Triple(rows.filter { it.time in start..now }, states.toMap(), dropped)
        }
        val data = all.filter { hit -> filters.all { (key, value) -> value.isEmpty() || hit.dimension[key] == value } }
        val sessions = data.groupBy { it.session }
        val crashes = data.filter { it.issue?.startsWith("crash/") == true }
        val times = data.mapNotNull { it.latency }.sorted()
        val funnel = IntArray(steps.size)
        for (hits in sessions.values) {
            var stage = 0
            for (hit in hits) {
                if (stage == steps.size) break
                if (hit.dimension["event"] == steps[stage]) funnel[stage++]++
            }
        }
        val buckets = IntArray(30)
        data.forEach { buckets[((it.time - start) * 30 / duration).toInt().coerceIn(0, 29)]++ }
        return buildJsonObject {
            put("at", now); put("from", start); put("discarded", discarded)
            put("first", all.firstOrNull()?.time)
            put("sessions", sessions.size); put("events", data.size)
            put("active", sessions.count { it.value.last().time >= now - 60000 })
            put("crashed", crashes.distinctBy { it.session }.size)
            put("crashes", crashes.size)
            put("p95", times.getOrNull((times.size * 95 + 99) / 100 - 1))
            put("p50", times.getOrNull((times.size - 1) / 2))
            put("revenue", data.sumOf { it.value ?: 0L })
            put("installs", sessions.count { it.value.any { h -> h.dimension["event"] == "install" } })
            put("buyers", sessions.count { it.value.any { h -> h.dimension["event"] == "purchase" } })
            putJsonArray("funnel") { steps.forEachIndexed { i, step -> addJsonObject { put("name", step); put("sessions", funnel[i]) } } }
            put("purchases", data.count { it.dimension["event"] == "purchase" })
            put("singleEvent", sessions.count { it.value.size == 1 })
            putJsonArray("timeline") { buckets.forEach { add(it) } }
            putJsonObject("options") {
                for (key in listOf("platform", "build", "screen", "source", "device", "country", "campaign", "event", "os", "network", "revision")) putJsonArray(key) {
                    all.map { it.dimension.getValue(key) }.distinct().sorted().take(200).forEach { add(it) }
                }
            }
            putJsonObject("groups") {
                for (key in dimensions) putJsonArray(key) {
                    data.groupBy { it.dimension.getValue(key) }.entries.sortedByDescending { it.value.size }.take(25).forEach { (label, group) ->
                        addJsonObject {
                            put("name", label); put("count", group.size)
                            put("sessions", group.distinctBy { it.session }.size)
                            put("crashed", group.filter { it.dimension["event"] == "crash" }.distinctBy { it.session }.size)
                            put("revenue", group.sumOf { it.value ?: 0L })
                            if (key == "build") {
                                val durations = group.mapNotNull { it.latency }.sorted()
                                put("p95", durations.getOrNull((durations.size * 95 + 99) / 100 - 1))
                                put("buyers",group.filter { it.dimension["event"] == "purchase" }.distinctBy { it.session }.size)
                                put("errors",group.count { it.dimension["event"] == "error" })
                                put("bugs",group.count { it.dimension["event"] == "bug" })
                            }
                        }
                    }
                }
            }
            putJsonArray("tracked") {
                status.values.sortedByDescending { it.long("at") }.forEach { add(it) }
            }
            putJsonArray("issues") {
                data.filter { it.issue != null }.groupBy { it.issue!! }.entries.sortedByDescending { it.value.last().time }.take(100).forEach { (key, reports) ->
                    addJsonObject {
                        put("key", key); put("status", status[key]?.str("status") ?: "Open")
                        put("owner",status[key]?.str("owner").orEmpty()); put("priority",status[key]?.str("priority") ?: "P2")
                        put("version",status[key]?.long("version") ?: 0L)
                        put("count", reports.size); put("sessions", reports.distinctBy { it.session }.size)
                        put("first", reports.first().time); put("last", reports.last().time)
                        val latest = reports.last()
                        for (field in listOf("screen", "device", "os", "build", "revision", "platform", "network"))
                            put(field, latest.dimension[field])
                        putJsonArray("frames") { latest.frames.forEach { add(it) } }
                        putJsonArray("trail") {
                            sessions.getValue(latest.session).takeWhile { it !== latest }.takeLast(5).forEach { prior ->
                                addJsonObject {
                                    put("event", prior.dimension["event"]); put("screen", prior.dimension["screen"])
                                    put("secondsAgo", (latest.time - prior.time) / 1000)
                                }
                            }
                        }
                    }
                }
            }
            putJsonArray("performance") {
                data.groupBy { it.dimension["screen"] }.entries.sortedByDescending { it.value.size }.take(20).forEach { (screen, hits) ->
                    val timings = hits.mapNotNull { it.latency }.sorted()
                    addJsonObject {
                        put("screen", screen); put("events", hits.size); put("timed", timings.size)
                        put("p95", timings.getOrNull((timings.size * 95 + 99) / 100 - 1))
                    }
                }
            }
            putJsonArray("recent") {
                data.takeLast(12).asReversed().forEach { h -> addJsonObject {
                    put("at", h.time)
                    for (field in dimensions) put(field, h.dimension[field])
                    put("durationMs", h.latency); put("revenueCents", h.value)
                } }
            }
        }
    }
}
