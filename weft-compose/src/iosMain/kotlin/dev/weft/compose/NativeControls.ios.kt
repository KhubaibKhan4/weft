@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.weft.compose

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.cinterop.*
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.*
import platform.Vision.*
import platform.darwin.NSObject
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import platform.LocalAuthentication.LAContext
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthenticationWithBiometrics
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

@Composable
internal actual fun BiometricControl(modifier: Modifier, label: String, onVerified: () -> Unit, fallback: @Composable () -> Unit) {
    if (NSBundle.mainBundle.objectForInfoDictionaryKey("NSFaceIDUsageDescription") == null) {
        fallback()
        return
    }
    val verified by rememberUpdatedState(onVerified)
    var request by remember { mutableStateOf<LAContext?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { request?.invalidate(); request = null } }
    Column(modifier) {
        OutlinedButton(enabled = request == null, onClick = {
            val context = LAContext()
            val policy = LAPolicyDeviceOwnerAuthenticationWithBiometrics
            if (context.canEvaluatePolicy(policy, null)) {
                request = context
                error = null
                context.evaluatePolicy(policy, "Verify your identity") { success, failure ->
                    dispatch_async(dispatch_get_main_queue()) {
                        if (request === context) {
                            request = null
                            if (success) verified() else error = failure?.localizedDescription
                        }
                    }
                }
            } else error = "Biometric authentication is unavailable."
        }) { Text(label) }
        error?.let { Text(it) }
    }
}

@Composable
internal actual fun CameraControl(modifier: Modifier, label: String, onCapture: () -> Unit, fallback: @Composable () -> Unit) {
    if (NSBundle.mainBundle.objectForInfoDictionaryKey("NSCameraUsageDescription") == null ||
        !UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera)) {
        fallback()
        return
    }
    var photo by remember { mutableStateOf<UIImage?>(null) }
    var active by remember { mutableStateOf<CameraDelegate?>(null) }
    val capture by rememberUpdatedState(onCapture)
    DisposableEffect(Unit) { onDispose { active?.controller?.dismissViewControllerAnimated(false, null); active = null } }
    Column(modifier) {
        OutlinedButton(enabled = active == null, onClick = {
            val presenter = topController() ?: return@OutlinedButton
            val controller = UIImagePickerController()
            controller.sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
            val delegate = CameraDelegate(controller) { image ->
                active = null
                if (image != null) { photo = image; capture() }
            }
            active = delegate
            controller.delegate = delegate
            presenter.presentViewController(controller, true, null)
        }) { Text(label) }
        photo?.let { image ->
            UIKitView(
                factory = { UIImageView().apply { contentMode = UIViewContentMode.UIViewContentModeScaleAspectFit } },
                modifier = Modifier.fillMaxWidth().height(180.dp),
                update = { it.image = image },
            )
        }
    }
}

private class CameraDelegate(val controller: UIImagePickerController, private val done: (UIImage?) -> Unit) :
    NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        val image = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
        picker.dismissViewControllerAnimated(true) { done(image) }
    }
    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true) { done(null) }
    }
}

@Composable
internal actual fun BarcodeControl(modifier: Modifier, label: String, onScan: (String) -> Unit, fallback: @Composable () -> Unit) {
    val picker = rememberFilePicker() ?: return fallback()
    Column(modifier) {
        LiveBarcodeIos(onScan)
        ScanImageControl(Modifier, label, picker, onScan) { bytes ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { scanIosBarcode(bytes) }
        }
    }
}

private fun scanIosBarcode(bytes: ByteArray): String? {
    if (bytes.isEmpty()) return null
    val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
    val request = VNDetectBarcodesRequest()
    val decoder = VNImageRequestHandler(data, emptyMap<Any?, Any>())
    if (!decoder.performRequests(listOf(request), null)) return null
    return request.results.orEmpty().filterIsInstance<VNBarcodeObservation>().firstNotNullOfOrNull { it.payloadStringValue }
}
