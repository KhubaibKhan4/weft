package dev.weft.compose

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File

@Composable
internal actual fun supportsLocalPdf(): Boolean = true

@Composable
internal actual fun LocalPdf(bytes: ByteArray, page: Int, onPages: (Int) -> Unit, onError: () -> Unit, modifier: Modifier) {
    val cache = LocalContext.current.cacheDir
    val reportPages by rememberUpdatedState(onPages)
    val reportError by rememberUpdatedState(onError)
    val preview by produceState<Bitmap?>(null, bytes, page) {
        value = null
        try {
            val (count, bitmap) = withContext(Dispatchers.IO) {
                val temp = File.createTempFile("weft-pdf-", ".pdf", cache)
                try {
                    temp.writeBytes(bytes)
                    val descriptor = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = try {
                        PdfRenderer(descriptor)
                    } catch (failure: Exception) {
                        descriptor.close()
                        throw failure
                    }
                    renderer.use {
                        val count = it.pageCount
                        val bitmap = it.openPage(page.coerceIn(0, count - 1)).use { sheet ->
                            val scale = 1200f / maxOf(sheet.width, sheet.height)
                            Bitmap.createBitmap(
                                (sheet.width * scale).toInt().coerceAtLeast(1),
                                (sheet.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888,
                            ).apply {
                                eraseColor(Color.WHITE)
                                sheet.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                        count to bitmap
                    }
                } finally {
                    temp.delete()
                }
            }
            value = bitmap
            reportPages(count)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            reportError()
        }
    }
    preview?.let { Image(it.asImageBitmap(), "PDF page ${page + 1}", modifier) }
}

internal actual val systemPdfNavigation: Boolean = false
