package dev.weft.compose

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

@Composable internal actual fun supportsLocation(): Boolean = LocalActivityResultRegistryOwner.current != null

@Composable
internal actual fun TrackLocation(enabled: Boolean, position: (Double, Double) -> Unit, error: (String) -> Unit) {
    if (LocalActivityResultRegistryOwner.current == null) return
    val context = LocalContext.current
    val fine = Manifest.permission.ACCESS_FINE_LOCATION
    val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var permitted by remember(context) { mutableStateOf(has(fine) || has(coarse)) }
    val report by rememberUpdatedState(position)
    val failed by rememberUpdatedState(error)
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { result ->
        permitted = result.values.any { it }
        if (!permitted) failed("Location permission denied.")
    }
    LaunchedEffect(enabled) {
        if (enabled) {
            permitted = has(fine) || has(coarse)
            if (!permitted) launcher.launch(arrayOf(fine, coarse))
        }
    }
    DisposableEffect(context, enabled, permitted) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val listener = LocationListener { update -> report(update.latitude, update.longitude) }
        if (enabled && permitted && manager != null) {
            val sources = if (has(fine)) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                else listOf(LocationManager.NETWORK_PROVIDER)
            try {
                val available = sources.filter { manager.isProviderEnabled(it) }
                if (available.isEmpty()) failed("Turn on device location to track your position.")
                available.forEach { manager.requestLocationUpdates(it, 1000L, 2f, listener, Looper.getMainLooper()) }
            } catch (_: SecurityException) {
                failed("Location permission denied.")
            }
        }
        onDispose { manager?.removeUpdates(listener) }
    }
}

internal actual val defaultTileTemplate: String? = null
