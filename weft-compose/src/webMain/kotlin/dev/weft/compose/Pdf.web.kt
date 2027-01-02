@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.weft.compose

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlin.io.encoding.Base64
import kotlin.js.js

@Composable internal actual fun supportsLocalPdf(): Boolean = true
internal actual val systemPdfNavigation: Boolean = true

private fun openPdf(content: String, closed: () -> Unit): () -> Unit = js(
    """{
        var bytes = Uint8Array.from(atob(content), function (character) { return character.charCodeAt(0); });
        var url = URL.createObjectURL(new Blob([bytes], {type: 'application/pdf'}));
        var dialog = document.createElement('dialog');
        dialog.setAttribute('aria-label', 'PDF preview');
        Object.assign(dialog.style, {width:'min(92vw, 960px)', height:'85vh', padding:'12px', border:'1px solid #888', borderRadius:'12px'});
        var close = document.createElement('button');
        close.type = 'button';
        close.textContent = 'Close PDF';
        var frame = document.createElement('iframe');
        frame.title = 'PDF preview';
        frame.src = url;
        Object.assign(frame.style, {width:'100%', height:'calc(100% - 32px)', border:'0', marginTop:'8px'});
        dialog.append(close, frame);
        document.body.append(dialog);
        function dispose() {
            if (!dialog.isConnected) return;
            dialog.remove();
            URL.revokeObjectURL(url);
            closed();
        }
        close.onclick = dispose;
        dialog.addEventListener('close', dispose);
        try { dialog.showModal(); } catch (error) { dispose(); throw error; }
        return dispose;
    }""",
)

@Composable
internal actual fun LocalPdf(bytes: ByteArray, page: Int, onPages: (Int) -> Unit, onError: () -> Unit, modifier: Modifier) {
    var dismiss by remember(bytes) { mutableStateOf<(() -> Unit)?>(null) }
    DisposableEffect(bytes) { onDispose { dismiss?.invoke() } }
    OutlinedButton(enabled = dismiss == null, onClick = {
        try {
            dismiss = openPdf(Base64.encode(bytes)) { dismiss = null }
        } catch (_: Exception) {
            onError()
        }
    }) { Text("Open PDF preview") }
}
