package dev.weft.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlin.math.*

internal data class MapTile(val x: Int, val y: Int, val zoom: Int) {
    val span = 1 shl zoom

    fun url(template: String): String = template.replace("{z}", zoom.toString())
        .replace("{x}", x.toString()).replace("{y}", y.toString())

    fun move(dx: Int, dy: Int): MapTile = copy(x = (x + dx + span) % span, y = (y + dy).coerceIn(0, span - 1))

    fun center(): Coordinate = Coordinate(
        atan(sinh(PI * (1 - 2 * (y + 0.5) / span))) * 180 / PI,
        (x + 0.5) * 360 / span - 180,
    )

    fun project(point: Coordinate): Offset {
        val (east, south) = world(point)
        return Offset((east * span - x).toFloat(), (south * span - y).toFloat())
    }

    companion object {
        fun at(point: Coordinate, zoom: Int): MapTile {
            val (east, south) = world(point)
            val span = 1 shl zoom
            return MapTile((east * span).toInt().coerceIn(0, span - 1), (south * span).toInt().coerceIn(0, span - 1), zoom)
        }

        private fun world(point: Coordinate): Pair<Double, Double> {
            val lat = point.latitude.coerceIn(-85.05112878, 85.05112878) * PI / 180
            return (point.longitude + 180) / 360 to (1 - asinh(tan(lat)) / PI) / 2
        }
    }
}

internal expect val defaultTileTemplate: String?

@Composable
internal fun NodeScope.TiledMap() {
    val configured = props.textOrNull("tiles") ?: defaultTileTemplate
    val template = configured?.takeIf { it.startsWith("https://") && listOf("{z}", "{x}", "{y}").all(it::contains) }
    val starting = Coordinate(props.number("latitude", 51.5072, -90.0..90.0), props.number("longitude", -0.1276, -180.0..180.0))
    val zoom = props.int("zoom", 12, 0..18)
    var tile by remember(starting, zoom) { mutableStateOf(MapTile.at(starting, zoom)) }
    val trackingAvailable = supportsLocation()
    var tracking by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf<Coordinate?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val onPosition by rememberUpdatedState<(Coordinate) -> Unit> { update(it.value()) }
    TrackLocation(tracking, { lat, lon ->
        val point = Coordinate(lat, lon)
        location = point
        problem = null
        onPosition(point)
    }, { problem = it; tracking = false })
    val route = props.list("route").take(2048).mapNotNull(::coordinate)
    val marker = location ?: coordinate(props.values["position"])
    val theme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.widthIn(max = 430.dp).fillMaxWidth().aspectRatio(1f)) {
            if (template != null) {
                Picture(tile.url(template), "Map tile", Modifier.matchParentSize(), ContentScale.FillBounds)
            } else {
                Surface(Modifier.matchParentSize(), color = theme.surfaceVariant) {
                    Box(Modifier.padding(16.dp)) { Text("Set an HTTPS tile provider to show map imagery.") }
                }
            }
            Canvas(Modifier.matchParentSize()) {
                fun Offset.scaled() = Offset(x * size.width, y * size.height)
                clipRect {
                    route.zipWithNext().forEach { (a, b) ->
                        drawLine(theme.primary, tile.project(a).scaled(), tile.project(b).scaled(), 3.dp.toPx())
                    }
                    marker?.let {
                        val point = tile.project(it).scaled()
                        drawCircle(theme.surface, 8.dp.toPx(), point)
                        drawCircle(theme.primary, 5.dp.toPx(), point)
                    }
                }
            }
        }
        if (template != null) {
            val osm = template == "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
            Text(if (osm) "© OpenStreetMap contributors · openstreetmap.org/copyright"
                else props.textOrNull("attribution") ?: "Map tiles", style = MaterialTheme.typography.labelSmall)
        }
        Row {
            TextButton(onClick = { tile = tile.move(-1, 0) }) { Text("West") }
            TextButton(onClick = { tile = tile.move(0, -1) }) { Text("North") }
            TextButton(onClick = { tile = tile.move(0, 1) }) { Text("South") }
            TextButton(onClick = { tile = tile.move(1, 0) }) { Text("East") }
        }
        Row {
            TextButton(enabled = tile.zoom > 0, onClick = { tile = MapTile.at(tile.center(), tile.zoom - 1) }) { Text("Zoom out") }
            TextButton(enabled = tile.zoom < 18, onClick = { tile = MapTile.at(tile.center(), tile.zoom + 1) }) { Text("Zoom in") }
        }
        if (props.bool("gps") && trackingAvailable) {
            OutlinedButton(onClick = { tracking = !tracking; problem = null }) {
                Text(if (tracking) "Stop location tracking" else "Start location tracking")
            }
            location?.let { point ->
                TextButton(onClick = { tile = MapTile.at(point, tile.zoom) }) { Text("Center on my location") }
            }
            problem?.let { Text(it, color = theme.error) }
        }
    }
}
