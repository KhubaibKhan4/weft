package dev.weft.core

import kotlinx.serialization.json.*
import kotlin.math.abs
import kotlin.math.floor

/**
 * Weft's runtime values are plain Kotlin: `null`, [Boolean], [Double], [String],
 * `List<Any?>` and `Map<String, Any?>`. Every number is a [Double], so send 64-bit
 * identifiers as strings.
 */
public fun JsonElement.toValue(): Any? = when (this) {
    JsonNull -> null
    is JsonPrimitive -> if (isString) content else booleanOrNull ?: doubleOrNull ?: content
    is JsonArray -> map { it.toValue() }
    is JsonObject -> mapValues { it.value.toValue() }
}

public fun Any?.toJson(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is Boolean -> JsonPrimitive(this)
    is Double -> when {
        isNaN() || isInfinite() -> JsonNull
        isWhole(this) -> JsonPrimitive(toLong())
        else -> JsonPrimitive(this)
    }
    is Number -> JsonPrimitive(this)
    is String -> JsonPrimitive(this)
    is List<*> -> JsonArray(map { it.toJson() })
    is Map<*, *> -> JsonObject(entries.associate { it.key.toString() to it.value.toJson() })
    else -> JsonPrimitive(toString())
}

/** Converts any supported Kotlin value (ints, nested collections, JSON) to a runtime value. */
public fun normalize(value: Any?): Any? = when (value) {
    null, is Boolean, is Double, is String -> value
    is JsonElement -> value.toValue()
    is Number -> value.toDouble()
    is List<*> -> value.map(::normalize)
    is Map<*, *> -> value.entries.associate { it.key.toString() to normalize(it.value) }
    is Enum<*> -> value.name
    else -> value.toString()
}

private fun isWhole(d: Double) = d == floor(d) && abs(d) < 9.007199254740992E15

public fun Any?.asText(): String = when (this) {
    null -> ""
    is String -> this
    is Double -> if (isWhole(this)) toLong().toString() else toString()
    is List<*>, is Map<*, *> -> toJson().toString()
    else -> toString()
}

public fun Any?.asNumber(): Double? = when (this) {
    is Double -> this
    is Number -> toDouble()
    is Boolean -> if (this) 1.0 else 0.0
    is String -> trim().toDoubleOrNull()
    else -> null
}

/** False, null, 0, "" and empty collections are falsy. */
public fun Any?.asBool(): Boolean = when (this) {
    null -> false
    is Boolean -> this
    is Double -> this != 0.0 && !isNaN()
    is String -> isNotEmpty()
    is List<*> -> isNotEmpty()
    is Map<*, *> -> isNotEmpty()
    else -> true
}

@Suppress("UNCHECKED_CAST")
public fun Any?.asMap(): Map<String, Any?> = this as? Map<String, Any?> ?: emptyMap()
public fun Any?.asList(): List<Any?> = this as? List<Any?> ?: emptyList()

/** A location in state: `cart.items[0].qty`, `cart.items.0.qty` and `/cart/items/0/qty` are the same path. */
public data class StatePath(val segments: List<String>) {
    override fun toString(): String = segments.joinToString(".")
    public operator fun plus(other: StatePath): StatePath = StatePath(segments + other.segments)
    public fun startsWith(prefix: StatePath): Boolean =
        segments.size >= prefix.segments.size && segments.subList(0, prefix.segments.size) == prefix.segments

    public companion object {
        public fun parse(text: String): StatePath {
            val t = text.trim()
            if (t.startsWith("/")) {
                return StatePath(t.drop(1).split("/").filter { it.isNotEmpty() }.map { it.replace("~1", "/").replace("~0", "~") })
            }
            return StatePath(t.replace("[", ".").replace("]", "").split(".").map { it.trim().trim('\'', '"') }.filter { it.isNotEmpty() })
        }
    }
}

public fun Any?.getPath(path: StatePath): Any? = path.segments.fold(this) { current, segment ->
    when (current) {
        is Map<*, *> -> current[segment]
        is List<*> -> segment.toIntOrNull()?.let { current.getOrNull(it) }
        else -> null
    }
}

/** Copy-on-write update. Unchanged branches are shared with the original. */
public fun Any?.withPath(path: StatePath, value: Any?): Any? = update(this, path.segments, 0, value)

private const val MAX_LIST_GROWTH = 1_000

private fun update(current: Any?, segments: List<String>, at: Int, value: Any?): Any? {
    if (at == segments.size) return value
    val segment = segments[at]
    val index = segment.toIntOrNull()
    if (current is List<*> && index != null) {
        if (index < 0 || index > current.size + MAX_LIST_GROWTH) throw WeftException("Index $index is out of range")
        val copy = current.toMutableList()
        while (copy.size <= index) copy.add(null)
        copy[index] = update(copy[index], segments, at + 1, value)
        return copy
    }
    val map = current.asMap()
    return map + (segment to update(map[segment], segments, at + 1, value))
}

public open class WeftException(message: String, cause: Throwable? = null) : Exception(message, cause)
