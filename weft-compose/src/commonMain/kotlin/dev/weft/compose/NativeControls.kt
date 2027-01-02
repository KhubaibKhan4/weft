package dev.weft.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.weft.core.toJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal expect fun CameraControl(modifier: Modifier, label: String, onCapture: () -> Unit, fallback: @Composable () -> Unit)

@Composable
internal expect fun BiometricControl(modifier: Modifier, label: String, onVerified: () -> Unit, fallback: @Composable () -> Unit)

@Composable
internal expect fun BarcodeControl(modifier: Modifier, label: String, onScan: (String) -> Unit, fallback: @Composable () -> Unit)

internal val nativeControlRenderers = mapOf<String, Renderer>(
    "cameraCapture" to {
        CameraControl(modifier, props.textOrNull("label") ?: "Take photo", { fire("capture") }) {
            NativeFallback("Camera", "open")
        }
    },
    "barcodeScanner" to {
        BarcodeControl(modifier, props.textOrNull("label") ?: "Read barcode", { update(it) }) {
            NativeFallback("Barcode scanner", "open")
        }
    },
    "biometricPrompt" to {
        BiometricControl(modifier, props.textOrNull("label") ?: "Verify identity", { fire("verified") }) {
            NativeFallback("Biometric verification", "open")
        }
    },
    "shareSheet" to {
        OutlinedButton(modifier = modifier, onClick = {
            // Bind the value as data so braces in shared text are never parsed as an action expression.
            val args = mapOf("text" to "{{shareValue}}").toJson() as kotlinx.serialization.json.JsonObject
            session.dispatch(listOf(dev.weft.core.Action("share", args)), mapOf("shareValue" to props.text("text")))
        }) { Text(props.textOrNull("label") ?: "Share") }
    },
)

@Composable
private fun NodeScope.NativeFallback(name: String, event: String) {
    Column(modifier) {
        if (handles(event)) OutlinedButton(onClick = { fire(event) }) { Text(name) }
        else Text("$name is unavailable on this device.")
        Fallback()
    }
}

@Composable
internal fun ScanImageControl(
    modifier: Modifier,
    label: String,
    picker: FilePicker,
    onScan: (String) -> Unit,
    decode: suspend (ByteArray) -> String?,
) {
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(onScan)
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    Column(modifier) {
        OutlinedButton(enabled = !busy, onClick = {
            busy = true
            message = null
            scope.launch {
                try {
                    val image = picker.pick(listOf("image/*"), 10L * 1024 * 1024) ?: return@launch
                    val barcode = decode(image.bytes)
                    if (barcode == null) message = "No barcode was found in this image."
                    else { report(barcode); message = "Barcode read." }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    message = "Could not read this image."
                } finally {
                    busy = false
                }
            }
        }) { Text(label) }
        message?.let { Text(it) }
    }
}
