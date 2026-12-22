@file:OptIn(ExperimentalTestApi::class)

package dev.weft.test

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.DpSize
import kotlinx.coroutines.test.TestResult

internal actual fun runUi(size: DpSize, block: suspend ComposeUiTest.() -> Unit): TestResult =
    whenReady { runSkikoComposeUiTest(Size(size.width.value, size.height.value)) { block() } }

/** Runs [test] once Skia is loaded. */
internal expect fun whenReady(test: () -> TestResult): TestResult
