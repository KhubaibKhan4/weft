package dev.weft.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.weft.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class Coordinate(val latitude: Double, val longitude: Double) {
    fun value() = mapOf("latitude" to latitude, "longitude" to longitude)
}

internal fun coordinate(value: Any?): Coordinate? {
    val fields = value as? Map<*, *> ?: return null
    val latitude = fields["latitude"].asNumber() ?: return null
    val longitude = fields["longitude"].asNumber() ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return Coordinate(latitude, longitude)
}

@Composable
private fun NodeScope.MapPanel(pick: Boolean) {
    val north = props.number("north", 90.0, -90.0..90.0)
    val south = props.number("south", -90.0, -90.0..90.0)
    val east = props.number("east", 180.0, -180.0..180.0)
    val west = props.number("west", -180.0, -180.0..180.0)
    val route = props.list("route").take(2048).mapNotNull(::coordinate)
    val selected = if (pick) coordinate(bound()) else coordinate(props.values["position"])
    if (north <= south || east <= west) {
        Text("Invalid map bounds", modifier)
        return
    }
    val onPick by rememberUpdatedState<(Coordinate) -> Unit> { update(it.value()) }
    val theme = MaterialTheme.colorScheme
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(props.int("height", 240, 120..640).dp)) {
            Surface(Modifier.matchParentSize(), color = theme.surfaceVariant) {}
            props.textOrNull("image")?.let {
                Picture(it, props.textOrNull("label"), Modifier.matchParentSize(), ContentScale.FillBounds)
            }
            val pointer = if (pick) Modifier.pointerInput(north, south, east, west) {
                detectTapGestures { point ->
                    if (size.width > 0 && size.height > 0) {
                        val x = (point.x / size.width).coerceIn(0f, 1f)
                        val y = (point.y / size.height).coerceIn(0f, 1f)
                        onPick(Coordinate(north - y * (north - south), west + x * (east - west)))
                    }
                }
            } else Modifier
            Canvas(Modifier.matchParentSize().then(pointer)) {
                fun project(point: Coordinate) = Offset(
                    ((point.longitude - west) / (east - west) * size.width).toFloat(),
                    ((north - point.latitude) / (north - south) * size.height).toFloat(),
                )
                clipRect {
                    route.zipWithNext().forEach { (a, b) ->
                        drawLine(theme.primary, project(a), project(b), 3.dp.toPx())
                    }
                    selected?.let {
                        val point = project(it)
                        drawCircle(theme.surface, 8.dp.toPx(), point)
                        drawCircle(theme.primary, 5.dp.toPx(), point)
                    }
                }
            }
        }
        val caption = selected?.let { "${it.latitude}, ${it.longitude}" }
        if (pick) {
            Text(caption ?: "Tap the map to pick a location")
            TextButton(onClick = { onPick(Coordinate((north + south) / 2, (east + west) / 2)) }) {
                Text("Select map center")
            }
        } else props.textOrNull("label")?.let { Text(it) }
    }
}

@Composable
internal expect fun LocalPdf(bytes: ByteArray, page: Int, onPages: (Int) -> Unit, onError: () -> Unit, modifier: Modifier)

@Composable
internal expect fun supportsLocalPdf(): Boolean
internal expect val systemPdfNavigation: Boolean

@Composable
private fun NodeScope.PdfPanel() {
    val picker = rememberFilePicker()
    val supported = supportsLocalPdf()
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<PickedFile?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var pages by remember { mutableIntStateOf(0) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!supported || picker == null) {
            Text("PDF preview is unavailable on this device.")
            Fallback()
            return@Column
        }
        OutlinedButton(enabled = !loading, onClick = {
            loading = true
            scope.launch {
                try {
                    picker.pick(listOf("application/pdf"), 20L * 1024 * 1024)?.let {
                        require(it.bytes.take(5).toByteArray().decodeToString() == "%PDF-")
                        file = it
                        page = 0
                        pages = 0
                        error = null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = "Could not read this PDF."
                } finally {
                    loading = false
                }
            }
        }) { Text("Choose PDF") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        file?.let { document ->
            Text(document.name)
            if (!systemPdfNavigation) Row {
                TextButton(enabled = page > 0, onClick = { page-- }) { Text("Previous") }
                if (pages > 0) Text("${page + 1} / $pages")
                TextButton(enabled = page + 1 < pages, onClick = { page++ }) { Text("Next") }
            }
            LocalPdf(document.bytes, page, { pages = it }, { error = "Could not render this PDF." },
                Modifier.fillMaxWidth().height(props.int("height", 360, 160..720).dp))
        }
    }
}

internal val deviceDisplayRenderers = mapOf<String, Renderer>(
    "tiledMap" to { TiledMap() },
    "embeddedMap" to { MapPanel(pick = false) },
    "locationPicker" to { MapPanel(pick = true) },
    "routeMap" to { MapPanel(pick = false) },
    "pdfViewer" to { PdfPanel() },
)
