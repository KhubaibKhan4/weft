@file:OptIn(ExperimentalTestApi::class)
package dev.weft.compose

import androidx.compose.ui.test.*
import kotlinx.coroutines.test.TestResult
import org.jetbrains.skiko.wasm.onWasmReady
import kotlin.js.Promise

// Kotlin/JS loads Skia in the background. Apps wait for it in ComposeViewport; tests have to do it themselves.
@Suppress("UNCHECKED_CAST")
actual fun uiTest(block: suspend ComposeUiTest.() -> Unit): TestResult =
    Promise<Unit> { resolve, _ -> onWasmReady { resolve(Unit) } }.then { runComposeUiTest { block() } } as TestResult
