@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.weft.compose

import androidx.compose.runtime.*
import kotlin.js.js

private fun available(): Boolean = js("globalThis.isSecureContext && !!globalThis.navigator.geolocation")
private fun watchPosition(position: (Double, Double) -> Unit, error: (String) -> Unit): Int = js(
    """navigator.geolocation.watchPosition(
        function (sample) { position(sample.coords.latitude, sample.coords.longitude); },
        function (failure) { error(failure.code === 1 ? 'Location permission denied.' : 'Location unavailable.'); },
        {enableHighAccuracy:true, maximumAge:1000, timeout:15000}
    )""",
)
private fun stopPosition(id: Int): Unit = js("navigator.geolocation.clearWatch(id)")

@Composable internal actual fun supportsLocation(): Boolean = available()

@Composable
internal actual fun TrackLocation(enabled: Boolean, position: (Double, Double) -> Unit, error: (String) -> Unit) {
    val report by rememberUpdatedState(position)
    val failed by rememberUpdatedState(error)
    DisposableEffect(enabled) {
        val watch = if (enabled && available()) watchPosition({ lat, lon -> report(lat, lon) }, { failed(it) }) else null
        onDispose { watch?.let(::stopPosition) }
    }
}

internal actual val defaultTileTemplate: String? = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
