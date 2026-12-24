@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.weft.compose

import androidx.compose.runtime.Composable
import dev.weft.core.*
import kotlinx.cinterop.*
import kotlinx.coroutines.CompletableDeferred
import platform.Foundation.*
import platform.PhotosUI.*
import platform.UIKit.*
import platform.UniformTypeIdentifiers.*
import platform.darwin.NSObject
import platform.posix.memcpy

/** Both dialogs keep only a weak reference to their delegate, so this holds on to it while one is open. */
private var delegate: NSObject? = null

private val picker = FilePicker { accept, maxBytes ->
    val controller = topController() ?: return@FilePicker null
    val chosen = CompletableDeferred<Result<PickedFile?>>()
    val done = { result: Result<PickedFile?> -> chosen.complete(result); Unit }
    val images = accept.isNotEmpty() && accept.all { it.startsWith("image/") }; val videos = accept.isNotEmpty() && accept.all { it.startsWith("video/") }
    val dialog: UIViewController = if (images || videos) {
        // Runs outside the app, so it needs no permission. "Compatible" turns HEIC into JPEG, which servers can read.
        val setup = PHPickerConfiguration().apply { filter = if (images) PHPickerFilter.imagesFilter else PHPickerFilter.videosFilter; preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCompatible }
        PHPickerViewController(setup).apply { delegate = Photos(maxBytes, done).also { keep(it) } }
    } else UIDocumentPickerViewController(forOpeningContentTypes = accept.ifEmpty { listOf("*/*") }.map(::contentType), asCopy = true).apply { delegate = Files(maxBytes, done).also { keep(it) } }
    controller.presentViewController(dialog, true, null)
    try { chosen.await().getOrThrow() } finally { delegate = null }
}

private fun keep(it: NSObject) { delegate = it }

private fun contentType(mime: String): UTType = when (mime) {
    "image/*" -> UTTypeImage; "video/*" -> UTTypeMovie; "audio/*" -> UTTypeAudio; "text/*" -> UTTypeText
    else -> UTType.typeWithMIMEType(mime) ?: UTTypeItem
}

private fun read(url: NSURL, name: String, type: UTType?, maxBytes: Long): Result<PickedFile?> = runCatching {
    val size = (NSFileManager.defaultManager.attributesOfItemAtPath(url.path.orEmpty(), null)?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0
    if (size > maxBytes) tooLarge(maxBytes)
    val data = NSData.dataWithContentsOfURL(url) ?: throw WeftException("The file could not be read")
    val bytes = ByteArray(data.length.toInt()).also { all -> if (all.isNotEmpty()) all.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) } }
    PickedFile(name, (type ?: UTType.typeWithFilenameExtension(url.pathExtension.orEmpty()))?.preferredMIMEType ?: "application/octet-stream", bytes)
}

private class Photos(private val maxBytes: Long, private val done: (Result<PickedFile?>) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        val item = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return done(Result.success(null))
        val id = item.registeredTypeIdentifiers.firstOrNull() as? String ?: return done(Result.failure(WeftException("The file could not be read")))
        // The file exists only until this block returns.
        item.loadFileRepresentationForTypeIdentifier(id) { url, _ ->
            done(if (url == null) Result.failure(WeftException("The file could not be read")) else read(url, url.lastPathComponent ?: "photo", UTType.typeWithIdentifier(id), maxBytes))
        }
    }
}

private class Files(private val maxBytes: Long, private val done: (Result<PickedFile?>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return done(Result.success(null))
        done(read(url, url.lastPathComponent ?: "file", null, maxBytes))
    }
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = done(Result.success(null))
}

@Composable internal actual fun rememberFilePicker(): FilePicker? = picker
