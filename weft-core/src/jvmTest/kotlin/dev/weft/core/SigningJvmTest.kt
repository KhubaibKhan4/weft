package dev.weft.core

import kotlinx.coroutines.runBlocking
import java.security.*
import java.util.Base64
import kotlin.random.Random
import kotlin.test.*

/** Checks the common verifier against the JDK's own Ed25519. */
class SigningJvmTest {
    private val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private fun raw(k: PublicKey) = k.encoded.takeLast(32).toByteArray()
    private fun sign(m: ByteArray, p: PrivateKey = pair.private) = Signature.getInstance("Ed25519").run { initSign(p); update(m); sign() }
    private fun envelope(json: String, key: String = "k1") = SignedEnvelope(json, key, Base64.getEncoder().encodeToString(sign(json.encodeToByteArray()))).encode()

    @Test fun agreesWithTheJdk() {
        val g = KeyPairGenerator.getInstance("Ed25519"); val r = Random(1)
        repeat(150) {
            val p = g.generateKeyPair(); val m = r.nextBytes(r.nextInt(400)); val s = sign(m, p.private)
            assertTrue(Ed25519.verify(raw(p.public), m, s)); assertFalse(Ed25519.verify(raw(pair.public), m, s))
val at = r.nextInt(64)
            s[at] = (s[at] + 1).toByte()
            assertFalse(Ed25519.verify(raw(p.public), m, s))
        }
    }
    @Test fun rejectsMalleableSignature() {
        val m = "x".encodeToByteArray(); val s = sign(m)
        val order = java.math.BigInteger("7237005577332262213973186563042994240857116359379907606001950938285454250989")
        val shifted = java.math.BigInteger(1, s.copyOfRange(32, 64).reversedArray()).add(order).toByteArray().reversedArray().copyOf(32)
        assertFalse(Ed25519.verify(raw(pair.public), m, s.copyOfRange(0, 32) + shifted))
    }
    private fun rejects(part: String, block: suspend () -> Unit) { val e = assertFailsWith<SignatureException> { runBlocking { block() } }; assertTrue(part in e.message!!, e.message) }
    @Test fun patchRules() {
        val v = DocumentVerifier(mapOf("k1" to raw(pair.public)))
        fun open(p: Patch) = v.openPatch(envelope(p.encode()), "home")
        assertEquals(2, open(Patch(1, 2, emptyList(), "home")).revision)
        rejects("for 'home'") { open(Patch(1, 2, emptyList(), "shop")) }; rejects("for 'home'") { open(Patch(1, 2, emptyList())) }
        rejects("base revision") { open(Patch(null, 2, emptyList(), "home")) }; rejects("forward") { open(Patch(2, 2, emptyList(), "home")) }
        rejects("not signed") { v.openPatch(Patch(1, 2, emptyList(), "home").encode(), "home") }
        // A signed document is not a patch, and a signed patch is not a document.
        assertFailsWith<PatchException> { v.openPatch(envelope("""{"id":"home","revision":5,"root":{"type":"text"}}"""), "home") }
        assertFailsWith<WeftException> { runBlocking { v.open(envelope(Patch(1, 2, emptyList(), "home").encode()), "home") } }
    }
    @Test fun verifierRules() = runBlocking {
        val v = DocumentVerifier(mapOf("k1" to raw(pair.public)), clock = { 1_000 })
        fun doc(rev: Int, id: String = "home", extra: String = "") = """{"id":"$id","revision":$rev,$extra"root":{"type":"text"}}"""
        assertEquals(5, v.open(envelope(doc(5)), "home").revision)
        rejects("does not match") { v.open(envelope(doc(6)).replace("\\\"revision\\\":6", "\\\"revision\\\":7"), "home") }
        rejects("older") { v.open(envelope(doc(4)), "home") }
        rejects("Expected document") { v.open(envelope(doc(9, "admin")), "home") }
        rejects("expired") { v.open(envelope(doc(9, extra = "\"expiresAt\":999,")), "home") }
        rejects("Unknown signing key") { v.open(envelope(doc(9), "k2"), "home") }
        rejects("not signed") { v.open(doc(9), "home") }
    }
    @Test fun aRefusedScreenDoesNotCostTheSavedOne() = runBlocking {
        fun doc(revision: Int, type: String) = envelope("""{"id":"home","revision":$revision,"root":{"type":"$type"}}""")
        val storage = MemoryStorage(); var reply = doc(5, "text")
        suspend fun launch() = buildList {
            // A new verifier and repository each time, like a new launch of the app.
            val verifier = DocumentVerifier(mapOf("k1" to raw(pair.public)), storage)
            DocumentRepository({ _, _ -> reply }, storage, verifier, Capabilities()).load("home").collect { add(it.origin to it.document.revision) }
        }
        assertEquals(listOf(Origin.Network to 5L), launch())
        reply = doc(9, "hologram")
        repeat(3) { assertEquals(listOf(Origin.Cache to 5L), launch(), "launch $it") }
        reply = doc(4, "text"); assertEquals(listOf(Origin.Cache to 5L), launch(), "older screens are still refused")
        reply = doc(10, "text"); assertEquals(listOf(Origin.Cache to 5L, Origin.Network to 10L), launch())
    }
}
