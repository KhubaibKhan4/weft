package dev.weft.core

import android.content.Context
import android.security.keystore.*
import android.util.Base64
import kotlinx.coroutines.*
import java.security.*
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

/**
 * Storage encrypted with a key that the phone's secure hardware keeps, where it has some. Nobody can copy the key, so the values are gone after
 * an uninstall or on another phone. Meant for sign-in tokens. A password itself belongs in the person's password manager.
 */
public fun androidSecureStorage(context: Context, name: String = "weft-secure"): Storage = SecureStorage(context.applicationContext, name)

private class SecureStorage(private val context: Context, private val name: String) : Storage {
    private val values by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }
    private fun key(): SecretKey = synchronized(LOCK) {
        val all = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (all.getKey(name, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); generateKey()
        }
    }
    override suspend fun read(key: String): String? = withContext(Dispatchers.IO) {
        val all = values.getString(key, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return@withContext null
        try {
            val c = Cipher.getInstance(KIND); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12)); c.updateAAD(key.encodeToByteArray()); c.doFinal(all, 12, all.size - 12).decodeToString()
        } catch (_: GeneralSecurityException) { values.edit().remove(key).commit(); null }
    }
    override suspend fun write(key: String, value: String?): Unit = withContext(Dispatchers.IO) {
        if (value == null) { values.edit().remove(key).commit(); return@withContext }
        val c = Cipher.getInstance(KIND); c.init(Cipher.ENCRYPT_MODE, key()); c.updateAAD(key.encodeToByteArray())
        val sealed = c.iv + c.doFinal(value.encodeToByteArray())
        if (!values.edit().putString(key, Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()) throw WeftException("The phone could not save this")
    }
    private companion object { const val KIND = "AES/GCM/NoPadding"; val LOCK = Any() }
}
