@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.weft.compose

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.*
import platform.Foundation.NSData
import platform.Foundation.create
import platform.PDFKit.PDFDocument
import platform.PDFKit.PDFView

@Composable
internal actual fun supportsLocalPdf(): Boolean = true

@Composable
internal actual fun LocalPdf(bytes: ByteArray, page: Int, onPages: (Int) -> Unit, onError: () -> Unit, modifier: Modifier) {
    val document = remember(bytes) {
        if (bytes.isEmpty()) null else bytes.usePinned {
            PDFDocument(NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()))
        }
    }
    val count = document?.pageCount?.toInt() ?: 0
    LaunchedEffect(document) { if (count == 0) onError() else onPages(count) }
    if (document != null && count > 0) {
        UIKitView(
            factory = { PDFView().apply { autoScales = true } },
            modifier = modifier,
            update = { view ->
                if (view.document !== document) view.document = document
                document.pageAtIndex(page.coerceIn(0, count - 1).toULong())?.let { view.goToPage(it) }
            },
        )
    }
}

internal actual val systemPdfNavigation: Boolean = false
