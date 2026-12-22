package sample

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import dev.weft.core.*

@OptIn(ExperimentalComposeUiApi::class)
fun main() { ComposeViewport { App(LocalStorage("weft-sample:"), BrowserConnectivity()) } }
