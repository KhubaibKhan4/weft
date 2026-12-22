@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.weft.compose

import androidx.compose.runtime.Composable
import kotlin.js.js

private fun canShare(): Boolean = js("typeof navigator !== 'undefined' && typeof navigator.share === 'function'")
// Closing the share sheet rejects the promise, which is not an error.
private fun share(text: String): Unit = js("{ navigator.share({ text: text }).catch(function () { }) }")

@Composable
internal actual fun rememberShare(): ((String) -> Unit)? = if (canShare()) ::share else null
