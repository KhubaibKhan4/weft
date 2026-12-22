@file:OptIn(ExperimentalTestApi::class)
package dev.weft.compose

import androidx.compose.ui.test.*
import kotlinx.coroutines.test.TestResult

/** [runComposeUiTest], once the platform can draw. */
expect fun uiTest(block: suspend ComposeUiTest.() -> Unit): TestResult
