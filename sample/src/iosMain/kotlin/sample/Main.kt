package sample

import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import dev.weft.core.*

@Suppress("FunctionName", "unused")
fun MainViewController() = ComposeUIViewController { App(remember { AppleStorage() }, remember { AppleConnectivity() }) }
