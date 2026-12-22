@file:OptIn(ExperimentalTestApi::class)

package dev.weft.test

import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import kotlinx.coroutines.test.TestResult

// The device decides how large the display is.
internal actual fun runUi(size: DpSize, block: suspend ComposeUiTest.() -> Unit): TestResult = runComposeUiTest { block() }
