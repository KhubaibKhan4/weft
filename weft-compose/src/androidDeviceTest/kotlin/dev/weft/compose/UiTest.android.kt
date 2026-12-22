@file:OptIn(ExperimentalTestApi::class)
package dev.weft.compose

import androidx.compose.ui.test.*
import kotlinx.coroutines.test.TestResult

actual fun uiTest(block: suspend ComposeUiTest.() -> Unit): TestResult = runComposeUiTest { block() }
