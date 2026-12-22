package dev.weft.core

/** A QR code (ISO/IEC 18004, byte mode, 15% error correction). [size] modules a side, without the quiet zone. */
public class QrCode private constructor(public val size: Int, private val dark: BooleanArray) {
    public operator fun get(x: Int, y: Int): Boolean = dark[y * size + x]

    public companion object {
        // For error correction level M, by version.
        private val ECC = intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28)
        private val BLOCKS = intArrayOf(1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49)

        private fun modules(v: Int): Int {
            var n = (16 * v + 128) * v + 64
            if (v >= 2) { val a = v / 7 + 2; n -= (25 * a - 10) * a - 55; if (v >= 7) n -= 36 }
            return n
        }
        private fun capacity(v: Int) = modules(v) / 8 - ECC[v - 1] * BLOCKS[v - 1]

        /** Null when [text] does not fit, which is above 2,331 bytes. */
        public fun of(text: String): QrCode? {
            val data = text.encodeToByteArray()
            val version = (1..40).firstOrNull { 4 + (if (it < 10) 8 else 16) + data.size * 8 <= capacity(it) * 8 } ?: return null
            return Builder(version).build(data)
        }

        private fun times(x: Int, y: Int): Int { var z = 0; for (i in 7 downTo 0) { z = (z shl 1) xor ((z ushr 7) * 0x11D); z = z xor (((y ushr i) and 1) * x) }; return z }
    }

    private class Builder(val version: Int) {
        val size = version * 4 + 17
        val dark = BooleanArray(size * size)
        val fixed = BooleanArray(size * size)

        fun set(x: Int, y: Int, on: Boolean) { dark[y * size + x] = on; fixed[y * size + x] = true }

        fun build(data: ByteArray): QrCode {
            patterns()
            place(interleave(codewords(data)))
            var best = 0; var lowest = Int.MAX_VALUE
            for (m in 0..7) { mask(m); format(m); val p = penalty(); if (p < lowest) { lowest = p; best = m }; mask(m) }
            mask(best); format(best)
            return QrCode(size, dark)
        }

        private fun codewords(data: ByteArray): ByteArray {
            val total = capacity(version); val out = ByteArray(total); var bit = 0
            fun put(value: Int, n: Int) { for (i in n - 1 downTo 0) { if ((value ushr i) and 1 == 1) out[bit / 8] = (out[bit / 8].toInt() or (0x80 ushr (bit % 8))).toByte(); bit++ } }
            put(4, 4); put(data.size, if (version < 10) 8 else 16); data.forEach { put(it.toInt() and 0xff, 8) }
            bit = minOf(bit + 4, total * 8); bit = (bit + 7) / 8 * 8
            var pad = 0xEC
            while (bit < total * 8) { put(pad, 8); pad = pad xor (0xEC xor 0x11) }
            return out
        }

        private fun interleave(data: ByteArray): ByteArray {
            val blocks = BLOCKS[version - 1]; val ecc = ECC[version - 1]; val raw = modules(version) / 8
            val short = blocks - raw % blocks; val length = raw / blocks
            val divisor = IntArray(ecc).also { d -> d[ecc - 1] = 1; var root = 1; repeat(ecc) { for (j in 0 until ecc) { d[j] = times(d[j], root); if (j + 1 < ecc) d[j] = d[j] xor d[j + 1] }; root = times(root, 2) } }
            var at = 0
            val parts = List(blocks) { i ->
                val body = data.copyOfRange(at, at + length - ecc + if (i < short) 0 else 1); at += body.size
                val rest = IntArray(ecc)
                body.forEach { b -> val f = (b.toInt() and 0xff) xor rest[0]; rest.copyInto(rest, 0, 1); rest[ecc - 1] = 0; for (j in 0 until ecc) rest[j] = rest[j] xor times(divisor[j], f) }
                body to rest
            }
            val out = ArrayList<Byte>(raw)
            for (i in 0..length - ecc) parts.forEach { (b, _) -> if (i < b.size) out += b[i] }
            for (i in 0 until ecc) parts.forEach { (_, r) -> out += r[i].toByte() }
            return out.toByteArray()
        }

        private fun patterns() {
            for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
            listOf(3 to 3, size - 4 to 3, 3 to size - 4).forEach { (cx, cy) ->
                for (dy in -4..4) for (dx in -4..4) { val d = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)); val x = cx + dx; val y = cy + dy; if (x in 0 until size && y in 0 until size) set(x, y, d != 2 && d != 4) }
            }
            if (version > 1) {
                val n = version / 7 + 2; val step = (version * 8 + n * 3 + 5) / (n * 4 - 4) * 2
                val centers = List(n) { if (it == 0) 6 else size - 7 - (n - 1 - it) * step }
                for (i in 0 until n) for (j in 0 until n) if (!(i == 0 && j == 0 || i == 0 && j == n - 1 || i == n - 1 && j == 0))
                    for (dy in -2..2) for (dx in -2..2) set(centers[i] + dx, centers[j] + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
            }
            format(0)
            if (version >= 7) {
                var r = version; repeat(12) { r = (r shl 1) xor ((r ushr 11) * 0x1F25) }
                val bits = (version shl 12) or r
                for (i in 0 until 18) { val on = (bits ushr i) and 1 == 1; val a = size - 11 + i % 3; set(a, i / 3, on); set(i / 3, a, on) }
            }
        }

        private fun format(mask: Int) {
            var r = mask; repeat(10) { r = (r shl 1) xor ((r ushr 9) * 0x537) }
            val bits = ((mask shl 10) or r) xor 0x5412
            fun bit(i: Int) = (bits ushr i) and 1 == 1
            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
            for (i in 9..14) set(14 - i, 8, bit(i))
            for (i in 0..7) set(size - 1 - i, 8, bit(i))
            for (i in 8..14) set(8, size - 15 + i, bit(i))
            set(8, size - 8, true)
        }

        private fun place(data: ByteArray) {
            var i = 0; var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (v in 0 until size) for (j in 0..1) {
                    val x = right - j; val y = if ((right + 1) and 2 == 0) size - 1 - v else v
                    if (!fixed[y * size + x] && i < data.size * 8) { dark[y * size + x] = (data[i / 8].toInt() ushr (7 - i % 8)) and 1 == 1; i++ }
                }
                right -= 2
            }
        }

        private fun mask(m: Int) {
            for (y in 0 until size) for (x in 0 until size) if (!fixed[y * size + x]) {
                val flip = when (m) { 0 -> (x + y) % 2; 1 -> y % 2; 2 -> x % 3; 3 -> (x + y) % 3; 4 -> (x / 3 + y / 2) % 2; 5 -> x * y % 2 + x * y % 3; 6 -> (x * y % 2 + x * y % 3) % 2; else -> ((x + y) % 2 + x * y % 3) % 2 } == 0
                if (flip) dark[y * size + x] = !dark[y * size + x]
            }
        }

        private fun penalty(): Int {
            var score = 0
            for (axis in 0..1) for (a in 0 until size) {
                var run = 0; var color = false; var history = 0
                for (b in 0 until size) {
                    val on = if (axis == 0) dark[a * size + b] else dark[b * size + a]
                    if (b > 0 && on == color) run++ else { run = 1; color = on }
                    if (run == 5) score += 3 else if (run > 5) score++
                    // Finder-like patterns confuse scanners: 1011101 with four light modules on one side.
                    history = ((history shl 1) or (if (on) 1 else 0)) and 0x7FF
                    if (b >= 10 && (history == 0x5D0 || history == 0x05D)) score += 40
                }
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) { val c = dark[y * size + x]; if (c == dark[y * size + x + 1] && c == dark[(y + 1) * size + x] && c == dark[(y + 1) * size + x + 1]) score += 3 }
            val on = dark.count { it }; val total = size * size
            return score + ((kotlin.math.abs(on * 20 - total * 10) + total - 1) / total - 1).coerceAtLeast(0) * 10
        }
    }
}
