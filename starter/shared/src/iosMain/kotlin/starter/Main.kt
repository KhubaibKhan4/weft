package starter

import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import dev.weft.core.AppleStorage

@Suppress("FunctionName", "unused")
fun MainViewController() = ComposeUIViewController { App(remember { AppleStorage() }, "http://localhost:$LOCAL_PORT") }
