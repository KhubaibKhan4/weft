package dev.weft.compose

import androidx.compose.runtime.Composable

@Composable internal actual fun supportsLocation(): Boolean = false

@Composable
internal actual fun TrackLocation(enabled: Boolean, position: (Double, Double) -> Unit, error: (String) -> Unit) = Unit

internal actual val defaultTileTemplate: String? = null
