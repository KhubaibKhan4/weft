package dev.weft.core

import kotlinx.serialization.json.*

/**
 * Compact binary form of any Weft payload. Repeated keys and strings are stored once.
 * Decoding checks every length, so truncated or hostile input fails cleanly.
 */
public object WeftBinary {
    private val MAGIC = byteArrayOf('W'.code.toByte(), 'F'.code.toByte(), 'T'.code.toByte(), 1)

    public fun encode(document: Document): ByteArray = encode(WeftJson.encodeToJsonElement(Document.serializer(), document))

    public fun decodeDocument(bytes: ByteArray, limits: Limits = Limits()): Document = try {
        WeftJson.decodeFromJsonElement(Document.serializer(), decode(bytes)).also(limits::check)
    } catch (e: IllegalArgumentException) { throw WeftException("Not a valid Weft document", e) }

    public fun encode(json: JsonElement): ByteArray {
        val counts = linkedMapOf<String, Int>()
        fun count(e: JsonElement) {
            when (e) {
                is JsonObject -> e.forEach { (k, v) -> counts[k] = (counts[k] ?: 0) + 1; count(v) }
                is JsonArray -> e.forEach(::count)
                is JsonPrimitive -> if (e.isString || e.inlineNumber()) counts[e.content] = (counts[e.content] ?: 0) + 1
            }
        }
        count(json)
        // The most frequent strings get the one-byte indexes.
        val table = counts.entries.sortedByDescending { it.value }.map { it.key }
        val index = table.withIndex().associate { it.value to it.index }
        val out = Writer()
        MAGIC.forEach { out.byte(it.toInt()) }
        out.varint(table.size.toLong())
        table.forEach { s -> s.encodeToByteArray().let { out.varint(it.size.toLong()); out.bytes(it) } }
        fun write(e: JsonElement) {
            when (e) {
                JsonNull -> out.byte(NULL)
                is JsonObject -> { out.byte(OBJECT); out.varint(e.size.toLong()); e.forEach { (k, v) -> out.varint(index.getValue(k).toLong()); write(v) } }
                is JsonArray -> { out.byte(ARRAY); out.varint(e.size.toLong()); e.forEach(::write) }
                is JsonPrimitive -> when {
                    e.isString -> { out.byte(STRING); out.varint(index.getValue(e.content).toLong()) }
                    e.booleanOrNull != null -> out.byte(if (e.boolean) TRUE else FALSE)
                    e.inlineNumber() -> { out.byte(NUMBER); out.varint(index.getValue(e.content).toLong()) }
                    else -> { out.byte(INT); e.long.let { out.varint((it shl 1) xor (it shr 63)) } }
                }
            }
        }
        write(json)
        return out.result()
    }

    /** Numbers that are not canonical integers keep their exact source text. */
    private fun JsonPrimitive.inlineNumber() = !isString && this !is JsonNull && booleanOrNull == null && longOrNull?.toString() != content

    public fun decode(bytes: ByteArray): JsonElement {
        val r = Reader(bytes)
        MAGIC.forEach { if (r.byte() != it.toInt()) throw WeftException("Not a Weft binary payload") }
        val table = List(r.size()) { r.text(r.size()) }
        fun string() = r.varint().let { i -> if (i !in table.indices) throw WeftException("Corrupt payload") else table[i.toInt()] }
        fun read(depth: Int): JsonElement {
            if (depth > 500) throw LimitException("Payload is nested too deeply")
            return when (val tag = r.byte()) {
                NULL -> JsonNull
                TRUE -> JsonPrimitive(true)
                FALSE -> JsonPrimitive(false)
                INT -> r.varint().let { JsonPrimitive((it ushr 1) xor -(it and 1)) }
                NUMBER -> string().let { s -> JsonPrimitive(s.toDoubleOrNull()).let { WeftJson.parseToJsonElement(if (it is JsonNull) "null" else s) } }
                STRING -> JsonPrimitive(string())
                ARRAY -> JsonArray(List(r.size()) { read(depth + 1) })
                OBJECT -> JsonObject(buildMap { repeat(r.size()) { put(string(), read(depth + 1)) } })
                else -> throw WeftException("Corrupt payload: tag $tag")
            }
        }
        return read(0).also { if (!r.done) throw WeftException("Unexpected data after the payload") }
    }

    private const val NULL = 0; private const val FALSE = 1; private const val TRUE = 2; private const val INT = 3
    private const val NUMBER = 4; private const val STRING = 5; private const val ARRAY = 6; private const val OBJECT = 7

    private class Writer {
        private var data = ByteArray(1024); private var size = 0
        fun byte(b: Int) { if (size == data.size) data = data.copyOf(size * 2); data[size++] = b.toByte() }
        fun bytes(b: ByteArray) { while (size + b.size > data.size) data = data.copyOf(data.size * 2); b.copyInto(data, size); size += b.size }
        fun varint(value: Long) { var v = value; while (v and 0x7fL.inv() != 0L) { byte((v.toInt() and 0x7f) or 0x80); v = v ushr 7 }; byte(v.toInt()) }
        fun result() = data.copyOf(size)
    }

    private class Reader(val data: ByteArray) {
        var at = 0
        val done get() = at == data.size
        fun byte(): Int = if (at >= data.size) throw WeftException("Payload is truncated") else data[at++].toInt()
        fun varint(): Long {
            var v = 0L; var shift = 0
            while (true) { val b = byte(); v = v or ((b and 0x7f).toLong() shl shift); if (b >= 0) return v; shift += 7; if (shift > 63) throw WeftException("Corrupt payload") }
        }
        /** Every element takes at least one byte, so a larger count is a lie. */
        fun size(): Int = varint().let { if (it < 0 || it > data.size - at) throw WeftException("Payload is truncated") else it.toInt() }
        fun text(length: Int): String = data.decodeToString(at, at + length).also { at += length }
    }
}
