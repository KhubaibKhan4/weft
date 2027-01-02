package dev.weft.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable internal actual fun supportsLocalPdf(): Boolean = false

@Composable
internal actual fun LocalPdf(bytes: ByteArray, page: Int, onPages: (Int) -> Unit, onError: () -> Unit, modifier: Modifier) = Unit

internal actual val systemPdfNavigation: Boolean = false
