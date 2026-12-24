package dev.weft.compose

import androidx.compose.runtime.Composable
import dev.weft.core.PickedFile
import kotlinx.coroutines.*
import java.awt.*
import java.io.File
import java.net.URLConnection
import java.nio.file.Files

private val picker = FilePicker { accept, maxBytes ->
    val chosen = CompletableDeferred<File?>()
    // Showing the dialog waits until it closes, while the window keeps drawing.
    EventQueue.invokeLater {
        try {
            val dialog = FileDialog(KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame)
            if (accept.isNotEmpty()) dialog.setFilenameFilter { folder, name -> PickedFile(name, typeOf(File(folder, name)), ByteArray(0)).matches(accept) }
            dialog.isVisible = true
            chosen.complete(dialog.files.firstOrNull())
        } catch (e: Exception) { chosen.completeExceptionally(e) }
    }
    chosen.await()?.let { file -> withContext(Dispatchers.IO) {
        if (file.length() > maxBytes) tooLarge(maxBytes)
        PickedFile(file.name, typeOf(file), file.readBytes())
    } }
}

private fun typeOf(file: File): String = URLConnection.guessContentTypeFromName(file.name) ?: runCatching { Files.probeContentType(file.toPath()) }.getOrNull() ?: "application/octet-stream"

@Composable internal actual fun rememberFilePicker(): FilePicker? = if (GraphicsEnvironment.isHeadless()) null else picker
