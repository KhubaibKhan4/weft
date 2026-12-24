package playground

import dev.weft.core.*
import kotlinx.serialization.json.*
import kotlin.math.*

/** What the theme controls show. */
data class Look(val color: String, val radius: Float, val fontScale: Float)

fun lookOf(document: Document): Look = document.theme.let { Look(it?.light?.get("primary")?.takeIf { c -> c.length == 7 && parseColor(c) != null } ?: "#6750A4", it?.radius?.get("medium") ?: 12f, it?.fontScale ?: 1f) }

/** A light and a dark palette from one color, readable at every brightness. */
fun themeFrom(color: String, radius: Float): ThemeSpec {
    val (h, s) = hueAndSaturation(parseColor(color) ?: 0xff0b6e4f)
    val light = mapOf(
        "primary" to readable(h, s, 0.40, -0.02, parseColor(hsl(h, 0.25 * s, 0.93))!!, 4.8), "primaryContainer" to hsl(h, 0.6 * s, 0.88), "secondaryContainer" to hsl(h, 0.35 * s, 0.92),
        "surface" to hsl(h, 0.3 * s, 0.985), "background" to hsl(h, 0.25 * s, 0.965), "surfaceContainerLow" to hsl(h, 0.3 * s, 0.955), "surfaceContainer" to hsl(h, 0.28 * s, 0.94), "surfaceContainerHighest" to hsl(h, 0.25 * s, 0.93),
    )
    val dark = mapOf(
        "primary" to readable(h, s, 0.68, 0.02, parseColor(hsl(h, 0.25 * s, 0.17))!!, 7.0), "primaryContainer" to hsl(h, 0.5 * s, 0.22), "secondaryContainer" to hsl(h, 0.22 * s, 0.19),
        "surface" to hsl(h, 0.18 * s, 0.08), "background" to hsl(h, 0.2 * s, 0.06), "surfaceContainerLow" to hsl(h, 0.18 * s, 0.11), "surfaceContainer" to hsl(h, 0.18 * s, 0.13), "surfaceContainerHighest" to hsl(h, 0.18 * s, 0.17),
    )
    return ThemeSpec(light, dark, radius = corners(radius))
}

private fun corners(medium: Float) = mapOf("small" to medium / 2, "medium" to medium, "large" to medium * 1.5f)

internal val pretty = Json { prettyPrint = true; @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class) run { prettyPrintIndent = "  " } }

/** Writes the chosen look into the screen's own `theme`, and leaves everything else in the text as it is. Null when the text is broken. */
fun retheme(text: String, color: String? = null, radius: Float? = null, fontScale: Float? = null): String? {
    val document = runCatching { Document.decode(text); Json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return null
    val theme = (document["theme"] as? JsonObject).orEmpty().toMutableMap()
    fun merge(name: String, values: Map<String, JsonElement>, drop: Set<String> = emptySet()) { theme[name] = JsonObject((theme[name] as? JsonObject).orEmpty().filterKeys { it !in drop } + values) }
    if (color != null) themeFrom(color, 0f).let { new ->
        // An old "onPrimary" was chosen for the old color. Without it, Weft picks black or white.
        fun apply(name: String, roles: Map<String, String>) = merge(name, roles.mapValues { JsonPrimitive(it.value) }, roles.keys.mapTo(mutableSetOf()) { "on" + it.replaceFirstChar(Char::uppercase) })
        apply("light", new.light); apply("dark", new.dark)
    }
    if (radius != null) merge("radius", corners(radius.coerceIn(0f, 40f)).mapValues { JsonPrimitive(it.value) })
    if (fontScale != null) theme["fontScale"] = JsonPrimitive((fontScale.coerceIn(0.5f, 2f) * 100).roundToInt() / 100.0)
    // Near the top, where people can see it change.
    val rest = document - "theme"
    return pretty.encodeToString(JsonElement.serializer(), JsonObject(buildMap { rest["id"]?.let { put("id", it) }; put("theme", JsonObject(theme)); putAll(rest) }))
}

private fun hueAndSaturation(argb: Long): Pair<Double, Double> {
    val r = (argb shr 16 and 255) / 255.0; val g = (argb shr 8 and 255) / 255.0; val b = (argb and 255) / 255.0
    val top = maxOf(r, g, b); val low = minOf(r, g, b); val d = top - low
    if (d < 0.001) return 0.0 to 0.0
    val h = when (top) { r -> (g - b) / d; g -> (b - r) / d + 2; else -> (r - g) / d + 4 } * 60
    return (h + 360) % 360 to d / (1 - abs(top + low - 1)).coerceAtLeast(0.001)
}

private fun hsl(h: Double, s: Double, l: Double): String {
    val a = s.coerceIn(0.0, 1.0) * minOf(l, 1 - l)
    fun channel(n: Int): String { val k = (n + h / 30) % 12; return ((l - a * maxOf(-1.0, minOf(k - 3, 9 - k, 1.0))) * 255).roundToInt().coerceIn(0, 255).toString(16).padStart(2, '0') }
    return "#" + (channel(0) + channel(8) + channel(4)).uppercase()
}

/** Moves the brightness until the color can be read on [background]. */
private fun readable(h: Double, s: Double, start: Double, step: Double, background: Long, ratio: Double): String {
    var l = start
    while (l in 0.05..0.95 && contrast(parseColor(hsl(h, s, l))!!, background) < ratio) l += step
    return hsl(h, s, l)
}
