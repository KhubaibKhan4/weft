package dev.weft.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import java.io.File

/** Storage in the app's private files. Left out of cloud backups, because it can hold unsent requests. */
public fun androidStorage(context: Context, name: String = "weft"): Storage = FileStorage(File(context.applicationContext.noBackupFilesDir, name))

/**
 * Follows the default network. A Wi-Fi sign-in page counts as offline. A network Android could not validate counts as
 * online: Android probes its own servers, which company networks and some countries block while yours is reachable.
 */
public class AndroidConnectivity(context: Context) : Connectivity {
    private val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override val online: Flow<Boolean> = callbackFlow {
        fun usable(c: NetworkCapabilities?) = c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) { trySend(usable(networkCapabilities)) }
            override fun onLost(network: Network) { trySend(false) }
        }
        trySend(usable(manager.getNetworkCapabilities(manager.activeNetwork)))
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()
}
