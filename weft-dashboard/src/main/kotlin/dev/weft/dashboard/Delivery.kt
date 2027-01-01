package dev.weft.dashboard

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import kotlinx.serialization.json.*

/** Single-writer, versioned settings. Optional persistence uses an atomic file replacement. */
internal class Delivery {
    private var file: Path? = null
    private var versions = listOf(buildJsonObject {
        put("version", 0); put("at", 0); put("by", "Weft"); putJsonArray("entries") {}
    })
    @Synchronized
    fun attach(path: Path) {
        require(file == null && versions.first().long("version") == 0L)
        val target = path.toAbsolutePath()
        Files.createDirectories(target.parent)
        if (Files.exists(target)) {
            val restored = Json.parseToJsonElement(Files.readString(target)).jsonArray.map { it.jsonObject }
            require(restored.size in 1..20)
            restored.forEach { validate(it.getValue("entries").jsonArray); require(it.long("version") != null) }
            versions = restored
        }
        file = target
    }

    @Synchronized
    fun saved(): String = JsonArray(versions).toString()
    /** Takes over what another server published. */
    @Synchronized
    fun replace(text: String) {
        val restored = Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
        require(restored.size in 1..20); restored.forEach { validate(it.getValue("entries").jsonArray); require(it.long("version") != null) }
        versions = restored
    }

    @Synchronized
    fun history(): JsonObject = buildJsonObject { put("versions", JsonArray(versions)) }

    private fun validate(entries: JsonArray) {
        if (entries.size > 100 || entries.toString().length > 64000) refuse(413, "Configuration is too large.")
        val keys = mutableSetOf<String>()
        for (raw in entries) {
            val item = raw as? JsonObject ?: refuse(400, "Invalid entry.")
            val key = item.str("key")
            val kind = item.str("kind")
            val target = item.str("platform")
            if (kind !in listOf("flag", "number", "text", "update", "message") ||
                target !in listOf("All", "Android", "iOS", "Desktop", "Web") ||
                !SAFE.matches(key) || key.length > 64 || !keys.add(key)) refuse(400, "Use a unique key and a supported platform.")
            if ((item.long("percent") ?: -1L) !in 0..100 || item.str("value").length !in 1..500)
                refuse(400, "Check the value and audience percentage.")
            if (kind == "number" && item.str("value").toDoubleOrNull()?.isFinite() != true) refuse(400, "Expected a number.")
            if (kind == "flag" && item.str("value").toBooleanStrictOrNull() == null) refuse(400, "Expected true or false.")
            if (kind == "update") {
                if (target !in listOf("Android", "iOS") || key != "update.$target" ||
                    (item.long("latest") ?: -1L) !in 1..Int.MAX_VALUE.toLong() || (item.long("minimum") ?: -1L) !in 0..item.long("latest")!!)
                    refuse(400, "Check the update platform and build numbers.")
                if (item.str("title").length > 80 || item.str("button").length > 32)
                    refuse(400, "Use up to 80 characters for the title and 32 for the button.")
                val uri = runCatching { java.net.URI(item.str("url")) }.getOrNull()
                if (uri?.scheme != "https" || uri.rawUserInfo != null || uri.host != (if (target == "Android") "play.google.com" else "apps.apple.com"))
                    refuse(400, "Use an HTTPS URL from the platform's official store.")
            }
        }
    }

    @Synchronized
    fun publish(body: JsonObject, by: String): JsonObject {
        val current = versions.first().long("version")!!
        if (body.long("version") != current) refuse(409, "This configuration changed. Reload and review the new version.")
        val entries = body["entries"] as? JsonArray ?: refuse(400, "Missing entries.")
        validate(entries)
        val next = buildJsonObject {
            put("version", current + 1); put("at", System.currentTimeMillis()); put("by", by); put("entries", entries)
        }
        val updated = listOf(next) + versions.take(19)
        file?.let { target ->
            try {
                val temp = Files.createTempFile(target.parent, "settings", ".tmp")
                try {
                    Files.writeString(temp, JsonArray(updated).toString())
                    Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
                } finally { Files.deleteIfExists(temp) }
            } catch (_: java.io.IOException) { refuse(503, "Storage failed. The previous version is still active.") }
        }
        versions = updated
        return history()
    }

    @Synchronized
    fun resolve(subject: String?, platform: String, build: Long): JsonObject {
        val current = versions.first()
        val included = current.getValue("entries").jsonArray.map { it.jsonObject }.filter {
            (it.str("platform") == "All" || it.str("platform") == platform) &&
                (subject == null && it.long("percent") == 100L || subject != null && java.util.zip.CRC32().apply { update((it.str("key") + ":" + subject).encodeToByteArray()) }.value % 100 < it.long("percent")!!)
        }
        return buildJsonObject {
            put("version", current.long("version"))
            putJsonObject("values") {
                included.forEach { entry ->
                    val key = entry.str("key")
                    val value = entry.str("value")
                    when (entry.str("kind")) {
                        "number" -> put(key, value.toDouble())
                        "flag" -> put(key, value.toBoolean())
                        "text" -> put(key, value)
                    }
                }
            }
            putJsonArray("messages") { included.filter { it.str("kind") == "message" }.forEach { addJsonObject {
                put("id", it.str("key")); put("text", it.str("value"))
            } } }
            included.firstOrNull { it.str("kind") == "update" && build < it.long("latest")!! }?.let {
                putJsonObject("update") {
                    put("required", build < it.long("minimum")!!); put("latest", it.long("latest"))
                    put("message", it.str("value")); put("url", it.str("url"))
                    for (field in listOf("title", "button")) if (it.str(field).isNotBlank()) put(field, it.str(field))
                }
            }
        }
    }
}
