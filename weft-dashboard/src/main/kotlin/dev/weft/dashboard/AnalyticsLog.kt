package dev.weft.dashboard

import kotlinx.serialization.json.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.nio.file.StandardOpenOption.APPEND
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

internal fun fingerprint(salt: String, value: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest("$salt:$value".toByteArray()))

internal fun encode(hit: Insights.Hit): String = buildJsonObject {
    put("time",hit.time); put("session",hit.session); put("token",hit.token)
    put("duration",hit.latency); put("revenue",hit.value); put("issue",hit.issue)
    if (hit.frames.isNotEmpty()) putJsonArray("frames") { hit.frames.forEach { add(it) } }
    putJsonObject("dimensions") { hit.dimension.forEach { (key,value) -> put(key,value) } }
}.toString()

internal fun decode(line: String): Insights.Hit {
    val item = Json.parseToJsonElement(line).jsonObject
    val dimensions = item.getValue("dimensions").jsonObject.mapValues { it.value.jsonPrimitive.content }
    require(dimensions.keys == Insights.dimensions.toSet())
    return Insights.Hit(requireNotNull(item.long("time")),item.str("session"),dimensions,item.long("duration"),
        item.long("revenue"),item.str("issue").ifBlank { null },item.str("token"), item["frames"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty())
}

/** Append one normalized event at a time. Owned by the synchronized Insights instance. */
internal class AnalyticsLog(private val file: Path, workspace: String) {
    private val header = buildJsonObject {
        put("format","weft-events-1")
        put("workspace",workspace)
    }
    private var salt = UUID.randomUUID().toString()
    private var sinceRewrite = 0
    var failed = false
        private set

    fun fingerprint(value: String): String = fingerprint(salt, value)

    fun load(now: Long): List<Insights.Hit> {
        Files.createDirectories(file.parent)
        val retained = ArrayDeque<Insights.Hit>()
        if (Files.exists(file)) Files.newBufferedReader(file).use { reader ->
            val meta = Json.parseToJsonElement(requireNotNull(reader.readLine())).jsonObject
            require(meta.str("format") == header.str("format") && meta.str("workspace") == header.str("workspace"))
            salt = UUID.fromString(meta.str("salt")).toString()
            while (true) {
                val line = reader.readLine() ?: break
                val hit = decode(line)
                if (hit.time < now - 86400000L) continue
                retained.addLast(hit)
                if (retained.size > 20000) retained.removeFirst()
            }
        }
        rewrite(retained)
        return retained
    }

    private fun rewrite(rows: Collection<Insights.Hit>) {
        val tmp = Files.createTempFile(file.parent,"analytics",".tmp")
        try {
            Files.newBufferedWriter(tmp).use { out ->
                out.appendLine(JsonObject(header + ("salt" to JsonPrimitive(salt))).toString())
                rows.forEach { out.appendLine(encode(it)) }
            }
            Files.move(tmp,file,ATOMIC_MOVE,REPLACE_EXISTING)
            sinceRewrite = 0
        } finally { Files.deleteIfExists(tmp) }
    }

    fun append(hit: Insights.Hit, rows: Collection<Insights.Hit>) {
        try {
            if (failed || sinceRewrite >= 2000) rewrite(rows)
            Files.writeString(file,encode(hit) + "\n",APPEND)
            sinceRewrite++
            failed = false
        } catch (_: java.io.IOException) {
            failed = true
            refuse(503,"Analytics storage unavailable. Retry with the same event token.")
        }
    }
}
