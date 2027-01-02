@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.weft.compose

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import platform.AVFoundation.*
import platform.Foundation.NSBundle
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create

@Composable
internal fun LiveBarcodeIos(onScan: (String) -> Unit) {
    if (NSBundle.mainBundle.objectForInfoDictionaryKey("NSCameraUsageDescription") == null) return
    val report by rememberUpdatedState(onScan)
    val source = remember { AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) } ?: return
    var open by remember { mutableStateOf(false) }
    var requesting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { requesting = false; open = false } }
    OutlinedButton(enabled = !open && !requesting, onClick = {
        requesting = true
        error = null
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
            dispatch_async(dispatch_get_main_queue()) {
                if (requesting) {
                    requesting = false
                    if (granted) open = true else error = "Camera permission denied."
                }
            }
        }
    }) { Text("Scan with camera") }
    error?.let { Text(it) }
    if (!open) return
    val camera = remember(source) { scanner(source) }
    if (camera == null) {
        Text("Camera scanner unavailable.")
    } else {
        DisposableEffect(camera) {
            val (session, output) = camera
            val worker = dispatch_queue_create("dev.weft.barcode", null)
            var accepting = true
            val delegate = object : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
                override fun captureOutput(output: AVCaptureOutput, didOutputMetadataObjects: List<*>, fromConnection: AVCaptureConnection) {
                    if (!accepting) return
                    val value = didOutputMetadataObjects.filterIsInstance<AVMetadataMachineReadableCodeObject>()
                        .firstNotNullOfOrNull { it.stringValue } ?: return
                    accepting = false
                    open = false
                    report(value)
                }
            }
            output.setMetadataObjectsDelegate(delegate, dispatch_get_main_queue())
            val supported = listOf(AVMetadataObjectTypeQRCode, AVMetadataObjectTypeCode128Code,
                AVMetadataObjectTypeEAN13Code, AVMetadataObjectTypeEAN8Code, AVMetadataObjectTypeDataMatrixCode,
                AVMetadataObjectTypePDF417Code, AVMetadataObjectTypeAztecCode, AVMetadataObjectTypeUPCECode)
            output.metadataObjectTypes = output.availableMetadataObjectTypes.filter { it in supported }
            dispatch_async(worker) { session.startRunning() }
            onDispose {
                accepting = false
                output.setMetadataObjectsDelegate(null, null)
                // Keep the weakly held delegate alive until the capture output is detached.
                delegate.hashCode()
                dispatch_async(worker) { session.stopRunning() }
            }
        }
        UIKitView(
            factory = { BarcodePreview(camera.first) },
            modifier = Modifier.fillMaxWidth().height(240.dp),
        )
    }
    TextButton(onClick = { open = false }) { Text("Close scanner") }
}

private fun scanner(source: AVCaptureDevice): Pair<AVCaptureSession, AVCaptureMetadataOutput>? {
    val input = AVCaptureDeviceInput.deviceInputWithDevice(source, null) ?: return null
    val session = AVCaptureSession()
    val output = AVCaptureMetadataOutput()
    if (!session.canAddInput(input) || !session.canAddOutput(output)) return null
    session.addInput(input)
    session.addOutput(output)
    return session to output
}

private class BarcodePreview(session: AVCaptureSession) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val preview = AVCaptureVideoPreviewLayer(session = session).also {
        it.videoGravity = AVLayerVideoGravityResizeAspectFill
        layer.addSublayer(it)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        preview.frame = bounds
    }
}
