@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.weft.compose

import androidx.compose.runtime.*
import kotlinx.cinterop.useContents
import platform.CoreLocation.*
import platform.Foundation.NSBundle
import platform.Foundation.NSError
import platform.darwin.NSObject

@Composable
internal actual fun supportsLocation(): Boolean =
    NSBundle.mainBundle.objectForInfoDictionaryKey("NSLocationWhenInUseUsageDescription") != null

@Composable
internal actual fun TrackLocation(enabled: Boolean, position: (Double, Double) -> Unit, error: (String) -> Unit) {
    val supported = supportsLocation()
    val report by rememberUpdatedState(position)
    val failed by rememberUpdatedState(error)
    DisposableEffect(enabled, supported) {
        val manager = if (enabled && supported) CLLocationManager() else null
        val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
            override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
                val sample = didUpdateLocations.lastOrNull() as? CLLocation ?: return
                sample.coordinate.useContents { report(latitude, longitude) }
            }

            override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
                failed("Location unavailable. Check location permissions and device settings.")
            }
        }
        manager?.apply {
            this.delegate = delegate
            desiredAccuracy = kCLLocationAccuracyBest
            distanceFilter = 2.0
            requestWhenInUseAuthorization()
            startUpdatingLocation()
        }
        onDispose {
            manager?.stopUpdatingLocation()
            manager?.delegate = null
            // CLLocationManager only retains a weak reference.
            delegate.hashCode()
        }
    }
}

internal actual val defaultTileTemplate: String? = null
