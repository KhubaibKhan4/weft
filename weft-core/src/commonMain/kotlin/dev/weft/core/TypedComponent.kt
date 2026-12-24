@file:OptIn(ExperimentalSerializationApi::class)

package dev.weft.core

import kotlinx.serialization.*
import kotlinx.serialization.descriptors.*
import kotlinx.serialization.json.*
import kotlin.reflect.KProperty1

/**
 * A component of your own whose props are a `@Serializable` class, shared by the server and the app. The compiler then checks both sides:
 *
 * ```
 * @Serializable data class MapProps(val lat: Double, val lng: Double, val zoom: Int = 12)
 * val StoreMap = typedComponent<MapProps>("map", "A map with one pin.")
 * ```
 *
 * Give a property a default value to make it optional. Create one with [typedComponent].
 */
public class TypedComponent<T : Any>(
    private val serializer: KSerializer<T>,
    public val name: String,
    description: String = "",
    events: List<String> = emptyList(),
    slots: List<String> = emptyList(),
    container: Boolean = false,
    /** What a text prop means, where it is more than text: `color`, `icon` or `bind`, by prop name. */
    kinds: Map<String, String> = emptyMap(),
) {
    private val descriptor = serializer.descriptor

    init {
        require(descriptor.kind == StructureKind.CLASS || descriptor.kind == StructureKind.OBJECT) { "The props of '$name' must be a class" }
        require(kinds.keys.all { it in descriptor.elementNames }) { "'$name' has no prop ${(kinds.keys - descriptor.elementNames.toSet()).joinToString()}" }
    }

    /** For [Catalog], so the linter, the JSON schema and the prompt know this component: `Catalog.Default + StoreMap.spec`. */
    public val spec: ComponentSpec = ComponentSpec(
        name, description,
        (0 until descriptor.elementsCount).map { i ->
            val type = descriptor.getElementDescriptor(i); val prop = descriptor.getElementName(i)
            PropSpec(prop, kinds[prop] ?: type.propType(), !descriptor.isElementOptional(i) && !type.isNullable, if (type.plain().kind == SerialKind.ENUM) type.plain().elementNames.toList() else emptyList())
        },
        events, slots, container,
    )

    /**
     * Reads evaluated props. An expression gives a number or text whatever the property's type, so close matches are converted: 3.0 to an
     * `Int`, 5 to a `String`. A missing or unknown optional value becomes its default. Throws [WeftException] if a required one is missing.
     */
    public fun read(values: Map<String, Any?>): T = try {
        json.decodeFromJsonElement(serializer, fit(descriptor, values))
    } catch (e: IllegalArgumentException) {
        throw WeftException("Component '$name' got props it cannot use: ${e.message?.lineSequence()?.first()}", e)
    }

    /** The props that differ from their defaults. */
    public fun write(value: T): JsonObject = json.encodeToJsonElement(serializer, value).jsonObject

    /** The name of the prop for [property], for places that take a name: `StoreMap[MapProps::lat]`. */
    public operator fun get(property: KProperty1<T, *>): String = property.name.also {
        require(it in descriptor.elementNames) { "'$name' has no prop named '$it'. If it has a @SerialName, use that name as text." }
    }

    private fun fit(type: SerialDescriptor, value: Any?): JsonElement {
        if (type.isInline) return fit(type.getElementDescriptor(0), value)
        return when (type.kind) {
            PrimitiveKind.STRING, PrimitiveKind.CHAR, SerialKind.ENUM -> if (value == null) JsonNull else JsonPrimitive(value.asText())
            PrimitiveKind.BOOLEAN -> if (value == null) JsonNull else JsonPrimitive(value.asBool())
            PrimitiveKind.BYTE, PrimitiveKind.SHORT, PrimitiveKind.INT, PrimitiveKind.LONG -> whole(value)
            PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE -> value.asNumber().toJson()
            StructureKind.LIST -> if (value is List<*>) JsonArray(value.map { fit(type.getElementDescriptor(0), it) }) else JsonNull
            StructureKind.MAP -> if (value is Map<*, *>) JsonObject(value.entries.associate { it.key.toString() to fit(type.getElementDescriptor(1), it.value) }) else JsonNull
            StructureKind.CLASS, StructureKind.OBJECT -> if (value !is Map<*, *>) JsonNull else JsonObject(
                (0 until type.elementsCount).mapNotNull { i ->
                    val key = type.getElementName(i); val v = value[key]
                    // Leaving a null out gives the default, or null where the type allows it.
                    if (v == null) null else fit(type.getElementDescriptor(i), v).takeIf { it != JsonNull }?.let { key to it }
                }.toMap(),
            )
            else -> value.toJson()
        }
    }

    // A whole number that passed through a Double keeps its digits only up to 2^53, so text is read directly.
    private fun whole(value: Any?): JsonElement = (value as? String)?.trim()?.toLongOrNull()?.let(::JsonPrimitive)
        ?: value.asNumber()?.takeIf { it.isFinite() }?.let { JsonPrimitive(kotlin.math.round(it).toLong()) } ?: JsonNull

    private fun SerialDescriptor.plain(): SerialDescriptor = if (isInline) getElementDescriptor(0).plain() else this
    private fun SerialDescriptor.propType(): String = when (plain().kind) {
        PrimitiveKind.STRING, PrimitiveKind.CHAR -> "text"
        PrimitiveKind.BOOLEAN -> "bool"
        is PrimitiveKind -> "number"
        SerialKind.ENUM -> "enum"
        StructureKind.LIST -> "list"
        else -> "any"
    }

    private companion object { val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true } }
}

/** See [TypedComponent]. [events] and [slots] are names separated by spaces. */
public inline fun <reified T : Any> typedComponent(
    name: String, description: String = "", events: String = "", slots: String = "", container: Boolean = false, kinds: Map<String, String> = emptyMap(),
): TypedComponent<T> = TypedComponent(serializer<T>(), name, description, events.split(' ').filter { it.isNotEmpty() }, slots.split(' ').filter { it.isNotEmpty() }, container, kinds)
