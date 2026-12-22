package dev.weft.coil

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.weft.compose.ImageLoader

/**
 * Loads images with Coil: memory and disk cache, GIF and SVG if you add those Coil modules.
 * Only `https` addresses load unless [allow] says otherwise, because the server chooses them.
 */
public fun coilImages(allow: (url: String) -> Boolean = { it.startsWith("https://", ignoreCase = true) }): ImageLoader = { url, description, scale, modifier ->
    val permitted = remember(url) { allow(url) }
    var state by remember(url) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    val failed = !permitted || state is AsyncImagePainter.State.Error
    Box(if (state is AsyncImagePainter.State.Success) modifier else modifier.background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center, propagateMinConstraints = true) {
        if (permitted) AsyncImage(url, description, Modifier, contentScale = scale, onState = { state = it })
        if (failed && !description.isNullOrEmpty()) Text(description, Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
