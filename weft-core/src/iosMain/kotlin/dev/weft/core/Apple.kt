@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.weft.core

import kotlinx.cinterop.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import platform.Foundation.*
import platform.Network.*
import platform.darwin.dispatch_queue_create

/** One file per key in Application Support, unreadable until the device was unlocked once after a restart. */
public class AppleStorage(name: String = "weft") : Storage {
    private val lock = Mutex()
    private val directory: String = run {
        require(name.isNotBlank() && '/' !in name && name != "." && name != "..") { "Invalid storage name" }
        val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        "$base/$name"
    }
    private fun path(key: String) = "$directory/${storageFileName(key)}"

    override suspend fun read(key: String): String? = lock.withLock {
        withContext(Dispatchers.IO) { NSString.stringWithContentsOfFile(path(key), NSUTF8StringEncoding, null) }
    }

    override suspend fun write(key: String, value: String?): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            val files = NSFileManager.defaultManager
            if (value == null) { files.removeItemAtPath(path(key), null); return@withContext }
            files.createDirectoryAtPath(directory, true, null, null)
            val data = NSString.create(string = value).dataUsingEncoding(NSUTF8StringEncoding) ?: throw WeftException("Could not encode a stored value")
            if (!data.writeToFile(path(key), NSDataWritingAtomic or NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication, null)) throw WeftException("Could not write to storage")
        }
    }
}

/** Follows the system's network path. */
public class AppleConnectivity : Connectivity {
    override val online: Flow<Boolean> = callbackFlow {
        val monitor = nw_path_monitor_create()
        nw_path_monitor_set_queue(monitor, dispatch_queue_create("dev.weft.network", null))
        nw_path_monitor_set_update_handler(monitor) { path -> trySend(nw_path_get_status(path) == nw_path_status_satisfied) }
        nw_path_monitor_start(monitor)
        awaitClose { nw_path_monitor_cancel(monitor) }
    }.conflate().distinctUntilChanged()
}
