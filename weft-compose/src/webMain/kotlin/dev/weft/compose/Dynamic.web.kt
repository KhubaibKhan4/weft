package dev.weft.compose

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

internal actual val PLATFORM: String = "web"

@Composable
internal actual fun dynamicScheme(dark: Boolean): ColorScheme? = null
