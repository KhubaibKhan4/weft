package dev.weft.compose

import android.content.ActivityNotFoundException
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.TakePicturePreview
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal actual fun CameraControl(modifier: Modifier, label: String, onCapture: () -> Unit, fallback: @Composable () -> Unit) {
    if (LocalActivityResultRegistryOwner.current == null || !LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
        fallback()
        return
    }
    var preview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    val captured by rememberUpdatedState(onCapture)
    val launcher = rememberLauncherForActivityResult(TakePicturePreview()) {
        if (it != null) {
            preview = it
            captured()
        }
    }
    if (unavailable) {
        fallback()
        return
    }
    Column(modifier) {
        OutlinedButton(onClick = {
            try { launcher.launch(null) } catch (_: ActivityNotFoundException) { unavailable = true }
        }) { Text(label) }
        preview?.let { Image(it.asImageBitmap(), "Captured photo", Modifier.fillMaxWidth().height(180.dp)) }
    }
}

@Composable
internal actual fun BiometricControl(modifier: Modifier, label: String, onVerified: () -> Unit, fallback: @Composable () -> Unit) {
    if (Build.VERSION.SDK_INT < 28) {
        fallback()
        return
    }
    val context = LocalContext.current
    val verified by rememberUpdatedState(onVerified)
    var request by remember { mutableStateOf<CancellationSignal?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { request?.cancel(); request = null } }
    Column(modifier) {
        OutlinedButton(enabled = request == null, onClick = {
            error = null
            val signal = CancellationSignal()
            request = signal
            val executor = context.mainExecutor
            try {
                BiometricPrompt.Builder(context)
                    .setTitle("Verify identity")
                    .setNegativeButton("Cancel", executor) { _, _ -> signal.cancel() }
                    .build()
                    .authenticate(signal, executor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                            if (request === signal) { request = null; verified() }
                        }

                        override fun onAuthenticationError(code: Int, message: CharSequence?) {
                            if (request === signal) { request = null; error = message?.toString() }
                        }
                    })
            } catch (_: SecurityException) {
                request = null
                error = "Biometric authentication is unavailable."
            }
        }) { Text(label) }
        error?.let { Text(it) }
    }
}

@Composable
internal actual fun BarcodeControl(modifier: Modifier, label: String, onScan: (String) -> Unit, fallback: @Composable () -> Unit) {
    val picker = rememberFilePicker()
    if (picker == null) {
        fallback()
        return
    }
    val report by rememberUpdatedState(onScan)
    val preview = rememberLauncherForActivityResult(com.journeyapps.barcodescanner.ScanContract()) { result ->
        result.contents?.let(report)
    }
    Column(modifier) {
        if (LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            OutlinedButton(onClick = {
                val options = com.journeyapps.barcodescanner.ScanOptions()
                    .setPrompt("Place a barcode inside the frame")
                    .setBeepEnabled(false)
                    .setOrientationLocked(false)
                preview.launch(options)
            }) { Text("Scan with camera") }
        }
        ScanImageControl(Modifier, label, picker, onScan) { bytes ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { scanAndroidBarcode(bytes) }
        }
    }
}

private fun scanAndroidBarcode(bytes: ByteArray): String? {
    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
    val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val luminance = com.google.zxing.RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        val input = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(luminance))
        return try { com.google.zxing.MultiFormatReader().decode(input).text }
        catch (_: com.google.zxing.NotFoundException) { null }
    } finally {
        bitmap.recycle()
    }
}
