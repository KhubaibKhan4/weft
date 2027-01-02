package dev.weft.compose

import androidx.compose.runtime.Composable

/** Permission requests and subscriptions belong to the rendered screen's lifetime. */
@Composable
internal expect fun TrackLocation(enabled: Boolean, position: (Double, Double) -> Unit, error: (String) -> Unit)

@Composable
internal expect fun supportsLocation(): Boolean
