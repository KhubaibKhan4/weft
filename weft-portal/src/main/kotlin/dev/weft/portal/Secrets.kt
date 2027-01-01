package dev.weft.portal

import dev.weft.dashboard.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.net.*
import java.security.*
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.*

/** Encrypts the keys people save, so a copy of the database is no use without the server's secret. */
internal class Vault(secret: String) {
    private val key = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest("weft-portal:$secret".encodeToByteArray()), "AES")
    /** [about] says what the secret is for, so it cannot be moved to another project. */
    fun close(text: String, about: String): String {
        val iv = ByteArray(12).also(SecureRandom()::nextBytes); val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)); c.updateAAD(about.encodeToByteArray())
        return Base64.getEncoder().encodeToString(iv + c.doFinal(text.encodeToByteArray()))
    }
    /** Null if the server's secret is another one now. */
    fun open(text: String, about: String): String? = try {
        val all = Base64.getDecoder().decode(text); val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, all, 0, 12)); c.updateAAD(about.encodeToByteArray())
        c.doFinal(all, 12, all.size - 12).decodeToString()
    } catch (_: GeneralSecurityException) { null } catch (_: IllegalArgumentException) { null }
}

/** Who writes screens in one project. [key] is encrypted. */
@Serializable
internal data class AiSettings(val provider: AiProvider, val model: String, val key: String = "", val address: String = "", val by: String = "", val at: Long = 0)

internal suspend fun Portal.aiSettings(app: String): AiSettings? = store.get("ai", app)?.let { Json.decodeFromString<AiSettings>(it.data) }

/** Reads what someone typed. An empty key means the saved one, but only for the same service, so a key never goes to another address. */
internal suspend fun Portal.aiFrom(app: App, body: JsonObject, by: Account): Pair<AiSettings, String> {
    val provider = AiProvider.entries.find { it.name == body.text("provider") } ?: refuse(422, "Choose a service."); val model = body.text("model").trim(); val old = aiSettings(app.id)
    if (model.length > 200) refuse(422, "This name is too long.")
    val address = if (provider == AiProvider.Compatible) body.text("address").trim().trimEnd('/') else ""; if (provider == AiProvider.Compatible) reachable(address)
    val vault = vault ?: refuse(409, "This portal cannot keep keys yet. Whoever runs it has to set PORTAL_SECRET.")
    val key = body.text("key").trim().ifEmpty { old?.takeIf { it.provider == provider && it.address == address && it.key.isNotEmpty() }?.let { vault.open(it.key, "ai/${app.id}") }.orEmpty() }
    if (key.length > 500) refuse(422, "This key is too long."); if (key.isEmpty() && provider != AiProvider.Compatible) refuse(422, "Paste your key.")
    return AiSettings(provider, model, if (key.isEmpty()) "" else vault.close(key, "ai/${app.id}"), address, by.email, clock()) to key
}
internal suspend fun Portal.saveAi(app: App, next: AiSettings?) {
    if (next == null) store.delete("ai", app.id)
    else { if (next.model.isEmpty()) refuse(422, "Choose a model."); if (!store.put("ai", app.id, store.get("ai", app.id)?.version ?: 0, Json.encodeToString(next))) refuse(409, "Someone else is changing this. Try again.") }
}
internal suspend fun Portal.writer(app: String): ScreenWriter? {
    val s = aiSettings(app) ?: return null; val key = if (s.key.isEmpty()) "" else vault?.open(s.key, "ai/$app") ?: return null
    // The name can lead somewhere else by now, so it is looked up again for each screen.
    return object : ScreenWriter {
        private fun model(): AiWriter { if (s.address.isNotEmpty()) reachable(s.address); return AiWriter(s.provider, s.model, key, s.address) }
        override suspend fun write(instructions: String, prompt: String) = model().write(instructions, prompt)
        override suspend fun write(instructions: String, prompt: String, picture: AiPicture) = model().write(instructions, prompt, picture)
    }
}
/** On a portal in the internet, nobody may make the server ask a computer in its own network. */
internal fun Portal.reachable(address: String) {
    val uri = try { URI(address) } catch (_: URISyntaxException) { refuse(422, "This is not an address.") }; val local = url.startsWith("http://")
    if (uri.host == null || uri.userInfo != null || uri.query != null || uri.scheme != "https" && !(local && uri.scheme == "http")) refuse(422, "The address has to begin with https://")
    if (!local && try { InetAddress.getAllByName(uri.host).any { it.isLoopbackAddress || it.isAnyLocalAddress || it.isLinkLocalAddress || it.isSiteLocalAddress || it.isMulticastAddress || it is Inet6Address && it.address[0].toInt() and 0xfe == 0xfc } } catch (_: UnknownHostException) { true }) refuse(422, "This address cannot be reached from here.")
}
