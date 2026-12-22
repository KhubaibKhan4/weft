@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.weft.core

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlin.js.js

// `localStorage` throws when the user blocks site data, and does not exist in Node.
private fun get(key: String): String? = js("(function () { try { return globalThis.localStorage.getItem(key) } catch (e) { return null } })()")
private fun put(key: String, value: String): Boolean = js("(function () { try { globalThis.localStorage.setItem(key, value); return true } catch (e) { return false } })()")
private fun drop(key: String): Unit = js("(function () { try { globalThis.localStorage.removeItem(key) } catch (e) { } })()")
private fun isOnline(): Boolean = js("(globalThis.navigator && globalThis.navigator.onLine === false) ? false : true")
private fun listen(name: String, handler: () -> Unit): Unit = js("{ if (globalThis.addEventListener) globalThis.addEventListener(name, handler) }")
private fun unlisten(name: String, handler: () -> Unit): Unit = js("{ if (globalThis.removeEventListener) globalThis.removeEventListener(name, handler) }")

/** `localStorage`, usually limited to about 5 MB per site. Any script on the same site can read it. */
public class LocalStorage(private val prefix: String = "weft:") : Storage {
    override suspend fun read(key: String): String? = get(prefix + key)
    override suspend fun write(key: String, value: String?) {
        if (value == null) drop(prefix + key) else if (!put(prefix + key, value)) throw WeftException("The browser refused to store data")
    }
}

/** Follows the browser's `online` and `offline` events. */
public class BrowserConnectivity : Connectivity {
    override val online: Flow<Boolean> = callbackFlow {
        val changed: () -> Unit = { trySend(isOnline()) }
        trySend(isOnline())
        listen("online", changed); listen("offline", changed)
        awaitClose { unlisten("online", changed); unlisten("offline", changed) }
    }.conflate().distinctUntilChanged()
}
