package dev.weft.core

import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64
import kotlin.math.floor

public class SignatureException(message: String) : WeftException(message)

/** A document's exact text plus a signature over it. */
@Serializable
public data class SignedEnvelope(val payload: String, val keyId: String, val signature: String) {
    public fun encode(): String = WeftJson.encodeToString(serializer(), this)
}

/**
 * Accepts only documents signed with a trusted key. TLS protects the connection; this also protects against a
 * compromised CDN, cache or proxy. The private key never leaves your publishing service.
 *
 * It rejects unknown keys, altered payloads, a document served under another route's id, expired documents, and
 * revisions older than the newest one this device has accepted.
 */
public class DocumentVerifier(
    /** Key id to 32-byte Ed25519 public key. List two while rotating. */
    private val keys: Map<String, ByteArray>,
    private val storage: Storage = MemoryStorage(),
    private val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    private val limits: Limits = Limits(),
) {
    /** Checks the signature before parsing, so untrusted bytes never reach a decoder. */
    private fun verified(envelope: String): String {
        val signed = try { WeftJson.decodeFromString(SignedEnvelope.serializer(), envelope) }
        catch (_: IllegalArgumentException) { throw SignatureException("The payload is not signed") }
        val key = keys[signed.keyId] ?: throw SignatureException("Unknown signing key '${signed.keyId}'")
        val signature = runCatching { Base64.decode(signed.signature) }.getOrNull() ?: throw SignatureException("Malformed signature")
        if (!Ed25519.verify(key, signed.payload.encodeToByteArray(), signature)) throw SignatureException("The signature does not match")
        return signed.payload
    }

    /**
     * Opens a signed live patch. It must name [expectedId] and the revision it builds on, so it cannot be moved to
     * another screen or replayed later. The new revision is not recorded, because the cached copy is still the old one.
     */
    public fun openPatch(envelope: String, expectedId: String): Patch {
        val patch = Patch.decode(verified(envelope))
        if (patch.document != expectedId) throw SignatureException("Expected a patch for '$expectedId' but received one for '${patch.document}'")
        if (patch.base == null) throw SignatureException("A signed patch must name its base revision")
        if (patch.revision <= patch.base) throw SignatureException("The patch does not move forward")
        return patch
    }

    public suspend fun open(envelope: String, expectedId: String, allowExpired: Boolean = false): Document =
        check(envelope, expectedId, allowExpired).also { accept(it) }

    /** [open] without recording the revision. Call [accept] once the document is really in use. */
    internal suspend fun check(envelope: String, expectedId: String, allowExpired: Boolean): Document {
        val document = Document.decode(verified(envelope), limits)
        if (document.id != expectedId) throw SignatureException("Expected document '$expectedId' but received '${document.id}'")
        if (!allowExpired && document.expiresAt != null && document.expiresAt < clock()) throw SignatureException("The document has expired")
        val newest = newest(document.id)
        if (document.revision < newest) throw SignatureException("Revision ${document.revision} is older than $newest")
        return document
    }

    internal suspend fun accept(document: Document) {
        if (document.revision > newest(document.id)) storage.write("weft.revision.${document.id}", document.revision.toString())
    }

    private suspend fun newest(id: String): Long = storage.read("weft.revision.$id")?.toLongOrNull() ?: Long.MIN_VALUE
}

/**
 * Ed25519 signature verification (RFC 8032) in common Kotlin, after TweetNaCl. It handles only public data,
 * so timing does not matter. There is deliberately no signing here: sign on the server with a vetted library.
 */
public object Ed25519 {
    public fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != 32 || signature.size != 64) return false
        val s = signature.copyOfRange(32, 64)
        if (!lessThanOrder(s)) return false
        val negated = unpackNegative(publicKey) ?: return false
        val h = reduce(sha512(signature.copyOfRange(0, 32) + publicKey + message))
        val p = multiply(negated, h)
        add(p, multiply(point(BX, BY), s))
        return pack(p).contentEquals(signature.copyOfRange(0, 32))
    }

    private val L = longArrayOf(0xed, 0xd3, 0xf5, 0x5c, 0x1a, 0x63, 0x12, 0x58, 0xd6, 0x9c, 0xf7, 0xa2, 0xde, 0xf9, 0xde, 0x14, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x10)
    private val ONE = field(1)
    private val D = field(0x78a3, 0x1359, 0x4dca, 0x75eb, 0xd8ab, 0x4141, 0x0a4d, 0x0070, 0xe898, 0x7779, 0x4079, 0x8cc7, 0xfe73, 0x2b6f, 0x6cee, 0x5203)
    private val D2 = field(0xf159, 0x26b2, 0x9b94, 0xebd6, 0xb156, 0x8283, 0x149a, 0x00e0, 0xd130, 0xeef3, 0x80f2, 0x198e, 0xfce7, 0x56df, 0xd9dc, 0x2406)
    private val BX = field(0xd51a, 0x8f25, 0x2d60, 0xc956, 0xa7b2, 0x9525, 0xc760, 0x692c, 0xdc5c, 0xfdd6, 0xe231, 0xc0a4, 0x53fe, 0xcd6e, 0x36d3, 0x2169)
    private val BY = field(0x6658, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666, 0x6666)
    private val SQRT_M1 = field(0xa0b0, 0x4a0e, 0x1b27, 0xc4ee, 0xe478, 0xad2f, 0x1806, 0x2f43, 0xd7a7, 0x3dfb, 0x0099, 0x2b4d, 0xdf0b, 0x4fc1, 0x2480, 0x2b83)

    private fun field(vararg v: Int) = DoubleArray(16) { v.getOrElse(it) { 0 }.toDouble() }

    /** Rejects malleable signatures, which TweetNaCl itself accepts. */
    private fun lessThanOrder(s: ByteArray): Boolean {
        for (i in 31 downTo 0) { val a = s[i].toInt() and 0xff; val b = L[i].toInt(); if (a != b) return a < b }
        return false
    }

    /**
     * Limbs are whole numbers in doubles. Every intermediate stays below 2^53, so the arithmetic is exact, and it is
     * many times faster than 64-bit integers on JavaScript, which emulates them.
     */
    private fun carry(o: DoubleArray) {
        var c = 1.0
        for (i in 0 until 16) {
            val v = o[i] + c + 65535
            c = floor(v / 65536)
            o[i] = v - c * 65536
        }
        o[0] += 38 * (c - 1)
    }

    private fun plus(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { a[it] + b[it] }
    private fun minus(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { a[it] - b[it] }
    private fun times(a: DoubleArray, b: DoubleArray): DoubleArray {
        val t = DoubleArray(31)
        for (i in 0 until 16) { val x = a[i]; for (j in 0 until 16) t[i + j] += x * b[j] }
        for (i in 0 until 15) t[i] += 38 * t[i + 16]
        return t.copyOf(16).also { carry(it); carry(it) }
    }

    private fun packField(n: DoubleArray): ByteArray {
        val limbs = n.copyOf()
        repeat(3) { carry(limbs) }
        val t = IntArray(16) { limbs[it].toInt() }
        repeat(2) {
            val m = IntArray(16)
            m[0] = t[0] - 0xffed
            for (i in 1 until 15) { m[i] = t[i] - 0xffff - ((m[i - 1] shr 16) and 1); m[i - 1] = m[i - 1] and 0xffff }
            m[15] = t[15] - 0x7fff - ((m[14] shr 16) and 1)
            val borrow = (m[15] shr 16) and 1
            m[14] = m[14] and 0xffff
            if (borrow == 0) m.copyInto(t)
        }
        return ByteArray(32) { (t[it / 2] shr (8 * (it % 2))).toByte() }
    }

    private fun unpackField(n: ByteArray) = DoubleArray(16) { ((n[2 * it].toInt() and 0xff) + ((n[2 * it + 1].toInt() and (if (it == 15) 0x7f else 0xff)) shl 8)).toDouble() }
    private fun same(a: DoubleArray, b: DoubleArray) = packField(a).contentEquals(packField(b))
    private fun parity(a: DoubleArray) = packField(a)[0].toInt() and 1

    private fun invert(i: DoubleArray): DoubleArray { var c = i; for (a in 253 downTo 0) { c = times(c, c); if (a != 2 && a != 4) c = times(c, i) }; return c }
    private fun pow2523(i: DoubleArray): DoubleArray { var c = i; for (a in 250 downTo 0) { c = times(c, c); if (a != 1) c = times(c, i) }; return c }

    private fun point(x: DoubleArray, y: DoubleArray) = arrayOf(x, y, ONE, times(x, y))

    private fun add(p: Array<DoubleArray>, q: Array<DoubleArray>) {
        val a = times(minus(p[1], p[0]), minus(q[1], q[0]))
        val b = times(plus(p[0], p[1]), plus(q[0], q[1]))
        val c = times(times(p[3], q[3]), D2)
        val d = times(p[2], q[2]).let { plus(it, it) }
        val e = minus(b, a); val f = minus(d, c); val g = plus(d, c); val h = plus(b, a)
        p[0] = times(e, f); p[1] = times(h, g); p[2] = times(g, f); p[3] = times(e, h)
    }

    private fun multiply(point: Array<DoubleArray>, scalar: ByteArray): Array<DoubleArray> {
        val r = arrayOf(DoubleArray(16), ONE, ONE, DoubleArray(16))
        for (i in 255 downTo 0) {
            add(r, r.copyOf())
            if ((scalar[i / 8].toInt() shr (i and 7)) and 1 == 1) add(r, point)
        }
        return r
    }

    private fun pack(p: Array<DoubleArray>): ByteArray {
        val z = invert(p[2])
        return packField(times(p[1], z)).also { it[31] = (it[31].toInt() xor (parity(times(p[0], z)) shl 7)).toByte() }
    }

    private fun unpackNegative(p: ByteArray): Array<DoubleArray>? {
        val y = unpackField(p)
        val num = minus(times(y, y), ONE)
        val den = plus(times(times(y, y), D), ONE)
        val den2 = times(den, den); val den4 = times(den2, den2); val den6 = times(den4, den2)
        var x = times(times(pow2523(times(times(den6, num), den)), num), times(den2, den))
        if (!same(times(times(x, x), den), num)) x = times(x, SQRT_M1)
        if (!same(times(times(x, x), den), num)) return null
        if (parity(x) == (p[31].toInt() and 0xff) shr 7) x = minus(DoubleArray(16), x)
        return point(x, y)
    }

    private fun reduce(h: ByteArray): ByteArray {
        val x = LongArray(64) { h[it].toLong() and 0xff }
        for (i in 63 downTo 32) {
            var carry = 0L
            for (j in i - 32 until i - 12) {
                x[j] += carry - 16 * x[i] * L[j - (i - 32)]
                carry = (x[j] + 128) shr 8
                x[j] -= carry shl 8
            }
            x[i - 12] += carry
            x[i] = 0
        }
        var carry = 0L
        for (j in 0 until 32) { x[j] += carry - (x[31] shr 4) * L[j]; carry = x[j] shr 8; x[j] = x[j] and 255 }
        for (j in 0 until 32) x[j] -= carry * L[j]
        val r = ByteArray(32)
        for (i in 0 until 32) { x[i + 1] += x[i] shr 8; r[i] = x[i].toByte() }
        return r
    }

    private val K: LongArray by lazy {
        // Fractional parts of the cube roots of the first 80 primes, derived exactly with integer arithmetic.
        primes(80).map { rootBits(it, 3) }.toLongArray()
    }
    private val H: LongArray by lazy { primes(8).map { rootBits(it, 2) }.toLongArray() }

    private fun primes(n: Int): List<Int> = generateSequence(2) { it + 1 }.filter { c -> (2 until c).none { c % it == 0 } }.take(n).toList()

    /** First 64 fractional bits of the [degree]th root of [n]: the largest x where x^degree <= n * 2^(64 * degree). */
    private fun rootBits(n: Int, degree: Int): Long {
        val target = IntArray(16).also { it[degree * 2] = n }
        var x = IntArray(16)
        for (bit in 67 downTo 0) {
            val candidate = x.copyOf().also { it[bit / 32] = it[bit / 32] or (1 shl (bit % 32)) }
            var power = candidate
            repeat(degree - 1) { power = mul(power, candidate) }
            if (compare(power, target) <= 0) x = candidate
        }
        return (x[1].toLong() shl 32) or (x[0].toLong() and 0xffffffffL)
    }

    private fun mul(a: IntArray, b: IntArray): IntArray {
        val out = IntArray(16)
        for (i in 0 until 16) {
            var carry = 0L
            for (j in 0 until 16 - i) {
                // Fits: (2^32-1)^2 + 2*(2^32-1) = 2^64-1, read as unsigned by ushr.
                val t = (a[i].toLong() and 0xffffffffL) * (b[j].toLong() and 0xffffffffL) + (out[i + j].toLong() and 0xffffffffL) + carry
                out[i + j] = t.toInt(); carry = t ushr 32
            }
        }
        return out
    }

    private fun compare(a: IntArray, b: IntArray): Int { for (i in 15 downTo 0) { val c = a[i].toUInt().compareTo(b[i].toUInt()); if (c != 0) return c }; return 0 }

    internal fun sha512(message: ByteArray): ByteArray {
        val padded = ByteArray((message.size + 17 + 127) / 128 * 128)
        message.copyInto(padded)
        padded[message.size] = 0x80.toByte()
        val bits = message.size.toLong() * 8
        for (i in 0 until 8) padded[padded.size - 1 - i] = (bits ushr (8 * i)).toByte()
        val h = H.copyOf()
        val w = LongArray(80)
        for (block in padded.indices step 128) {
            for (t in 0 until 16) { var v = 0L; for (b in 0 until 8) v = (v shl 8) or (padded[block + t * 8 + b].toLong() and 0xff); w[t] = v }
            for (t in 16 until 80) {
                val s0 = w[t - 15].rotateRight(1) xor w[t - 15].rotateRight(8) xor (w[t - 15] ushr 7)
                val s1 = w[t - 2].rotateRight(19) xor w[t - 2].rotateRight(61) xor (w[t - 2] ushr 6)
                w[t] = w[t - 16] + s0 + w[t - 7] + s1
            }
            val v = h.copyOf()
            for (t in 0 until 80) {
                val s1 = v[4].rotateRight(14) xor v[4].rotateRight(18) xor v[4].rotateRight(41)
                val t1 = v[7] + s1 + ((v[4] and v[5]) xor (v[4].inv() and v[6])) + K[t] + w[t]
                val s0 = v[0].rotateRight(28) xor v[0].rotateRight(34) xor v[0].rotateRight(39)
                val t2 = s0 + ((v[0] and v[1]) xor (v[0] and v[2]) xor (v[1] and v[2]))
                for (i in 7 downTo 1) v[i] = v[i - 1]
                v[4] += t1
                v[0] = t1 + t2
            }
            for (i in 0 until 8) h[i] += v[i]
        }
        return ByteArray(64) { (h[it / 8] ushr (56 - 8 * (it % 8))).toByte() }
    }
}
