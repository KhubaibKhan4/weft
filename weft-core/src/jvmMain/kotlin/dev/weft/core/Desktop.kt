package dev.weft.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.NetworkInterface

/** Storage in the user's application data folder. */
public fun desktopStorage(appName: String): Storage {
    require(appName.isNotBlank() && appName.none { it in "/\\:" || it < ' ' } && appName != "." && appName != "..") { "Invalid app name" }
    val home = System.getProperty("user.home")
    val os = System.getProperty("os.name").lowercase()
    val base = when {
        "mac" in os -> File(home, "Library/Application Support")
        "win" in os -> File(System.getenv("APPDATA") ?: home)
        else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share")
    }
    return FileStorage(File(File(base, appName), "weft"))
}

/** Online while any real network interface is up. It cannot tell whether that network reaches the internet. */
public fun desktopConnectivity(everyMs: Long = 5_000): Connectivity = PollingConnectivity(everyMs) {
    withContext(Dispatchers.IO) {
        runCatching { NetworkInterface.getNetworkInterfaces().asSequence().any { it.isUp && !it.isLoopback && !it.isVirtual && it.inetAddresses.asSequence().any { a -> !a.isLoopbackAddress && !a.isLinkLocalAddress } } }.getOrDefault(true)
    }
}
