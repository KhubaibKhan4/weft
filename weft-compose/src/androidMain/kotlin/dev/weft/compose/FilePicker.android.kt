package dev.weft.compose

import android.content.*
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.weft.core.*
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

@Composable
internal actual fun rememberFilePicker(): FilePicker? {
    val context = LocalContext.current
    // Without one, such as in a dialog window of another library, there is nobody to receive the result.
    if (LocalActivityResultRegistryOwner.current == null) return null
    val waiting = remember { arrayOfNulls<CompletableDeferred<Uri?>>(1) }
    val media = rememberLauncherForActivityResult(PickVisualMedia()) { waiting[0]?.complete(it) }
    val document = rememberLauncherForActivityResult(OpenDocument()) { waiting[0]?.complete(it) }
    return remember(context, media, document) { FilePicker { accept, maxBytes ->
        waiting[0]?.complete(null)
        val result = CompletableDeferred<Uri?>().also { waiting[0] = it }
        val images = accept.isNotEmpty() && accept.all { it.startsWith("image/") }; val videos = accept.isNotEmpty() && accept.all { it.startsWith("video/") }
        try {
            when {
                // The photo dialog needs no permission and shows only what the user picks.
                accept.size == 1 && (images || videos) && !accept[0].endsWith("/*") -> media.launch(PickVisualMediaRequest(PickVisualMedia.SingleMimeType(accept[0])))
                images -> media.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                videos -> media.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly))
                else -> document.launch(accept.ifEmpty { listOf("*/*") }.toTypedArray())
            }
        } catch (_: ActivityNotFoundException) { throw WeftException("This device has no app to choose files with") }
        result.await()?.let { withContext(Dispatchers.IO) { context.contentResolver.read(it, maxBytes) } }
    } }
}

private fun ContentResolver.read(uri: Uri, maxBytes: Long): PickedFile {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"; var size = -1L
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) { c.getString(0)?.let { name = it }; if (!c.isNull(1)) size = c.getLong(1) }
    }
    if (size > maxBytes) tooLarge(maxBytes)
    try {
        val out = ByteArrayOutputStream(if (size > 0) size.toInt() else 8192)
        // The size can be missing or wrong, so the limit is checked while reading too.
        (openInputStream(uri) ?: throw WeftException("The file could not be read")).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n); if (out.size() > maxBytes) tooLarge(maxBytes) }
        }
        return PickedFile(name, getType(uri) ?: "application/octet-stream", out.toByteArray())
    } catch (e: java.io.IOException) { throw WeftException("The file could not be read", e) } catch (e: SecurityException) { throw WeftException("The file could not be read", e) }
}
