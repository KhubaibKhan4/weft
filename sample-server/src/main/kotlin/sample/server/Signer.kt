package sample.server

import dev.weft.core.SignedEnvelope
import java.security.*
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** Signs payloads with Ed25519. In production the key belongs in a key service, not in the web server. */
class Signer(private val keyId: String, private val key: PrivateKey) {
    fun sign(payload: String): String {
        val signature = Signature.getInstance("Ed25519").run { initSign(key); update(payload.toByteArray()); sign() }
        return SignedEnvelope(payload, keyId, Base64.getEncoder().encodeToString(signature)).encode()
    }

    companion object {
        /**
         * Reads `WEFT_SIGNING_KEY`, a base64 PKCS#8 key. Without it, uses a demo key made from a public sentence,
         * which the sample app trusts. Anyone can sign with that one.
         */
        fun fromEnvironment(): Signer = System.getenv("WEFT_SIGNING_KEY")?.let { Signer(System.getenv("WEFT_KEY_ID") ?: "prod", load(Base64.getDecoder().decode(it))) } ?: demo()

        fun demo(seed: String = "weft sample key, not a secret"): Signer {
            val raw = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
            val prefix = byteArrayOf(0x30, 0x2e, 2, 1, 0, 0x30, 5, 6, 3, 0x2b, 0x65, 0x70, 4, 0x22, 4, 0x20)
            return Signer("demo", load(prefix + raw))
        }

        private fun load(pkcs8: ByteArray) = KeyFactory.getInstance("Ed25519").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
    }
}
