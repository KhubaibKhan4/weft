@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.weft.compose

import androidx.compose.runtime.*
import kotlin.js.JsAny
import kotlin.js.js

private fun query(): JsAny? = js("typeof matchMedia === 'function' ? matchMedia('(prefers-reduced-motion: reduce)') : null")
private fun matches(query: JsAny): Boolean = js("query.matches")
// Returns what stops it: a Kotlin function is a new object each time it goes to JavaScript.
private fun watch(query: JsAny, change: () -> Unit): JsAny = js("{ var f = function () { change(); }; query.addEventListener('change', f); return function () { query.removeEventListener('change', f); }; }")
private fun stop(watch: JsAny): Unit = js("{ watch(); }")

@Composable
internal actual fun rememberReducedMotion(): Boolean {
    val query = remember { query() } ?: return false
    var reduced by remember { mutableStateOf(matches(query)) }
    DisposableEffect(query) { val watch = watch(query) { reduced = matches(query) }; onDispose { stop(watch) } }
    return reduced
}
