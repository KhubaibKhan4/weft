package playground

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.weft.compose.*
import dev.weft.core.*
import dev.weft.server.*
import kotlinx.serialization.json.*

/*
 * A team's own components. The dashboard hands over their descriptions. Their drawing code is in the team's app, which this page does not
 * have, so the preview shows a labelled box in their place.
 */

/** The components this page knows. */
internal var catalog by mutableStateOf(Catalog.Default)
    private set

/** What the list offers for them, by the name in the document. */
internal var ownStarters: Map<String, Starter> = emptyMap()
    private set

/** Takes a JSON list of component descriptions, as the dashboard writes it, instead of the ones from before. */
internal fun learn(components: String) {
    fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
    fun JsonObject.texts(key: String) = (this[key] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
    val specs = Json.parseToJsonElement(components).jsonArray.map { it.jsonObject }.map { c ->
        val props = (c["props"] as? JsonArray).orEmpty().map { it.jsonObject }.map { PropSpec(it.text("name"), it.text("type"), it.flag("required"), it.texts("options")) }
        ComponentSpec(c.text("name"), c.text("description"), props, c.texts("events"), c.texts("slots"), c.flag("container"))
    }
    catalog = specs.fold(Catalog.Default) { all, spec -> all + spec }
    ownStarters = specs.filter { it.name !in starters }.associate { it.name to starter(it) }
}

/** `storeMap` and `store-map` become "Store map". */
internal fun label(name: String): String = name.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().lowercase().replaceFirstChar(Char::uppercase).ifEmpty { name }

/** Only what it cannot do without. The form lists the rest. */
private fun starter(spec: ComponentSpec): Starter {
    val needed = spec.props.filter { it.required }
    return Starter("Your components", label(spec.name), needed.filter { it.type == "bind" }.associate { it.name to null }) { name ->
        node(spec.name, *needed.map { p ->
            p.name to when (p.type) {
                "bind" -> name(p.name)
                "number" -> 0
                "bool" -> false
                "enum" -> p.options.firstOrNull().orEmpty()
                "list" -> emptyList<Any?>()
                "color" -> "primary"
                "icon" -> "star"
                "text" -> label(p.name)
                else -> emptyMap<String, Any?>()
            }
        }.toTypedArray())
    }
}

/** What the preview draws with: a box for every component of [catalog] that [builtIn] cannot draw. */
internal fun withOwn(builtIn: RendererRegistry, catalog: Catalog): RendererRegistry =
    (catalog.components.keys - builtIn.names - Catalog.Structural).fold(builtIn) { all, name -> all.with(name) { OwnPart() } }

@Composable
private fun NodeScope.OwnPart() {
    // Its own background, since the screen can have any color behind it.
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f); val ground = MaterialTheme.colorScheme.surface
    Column(
        modifier.defaultMinSize(120.dp, 48.dp).drawBehind { drawRoundRect(ground, cornerRadius = CornerRadius(12.dp.toPx())); drawRoundRect(line, cornerRadius = CornerRadius(12.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))) }.padding(12.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Text(label(node.type), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge)
        props.values.entries.filter { it.value != null }.take(4).forEach { (name, value) ->
            Text("$name: ${(value as? String) ?: value.toJson()}", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            node.slots.keys.forEach { Slot(it) }
            Children()
        }
    }
}
