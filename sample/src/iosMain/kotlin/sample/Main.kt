package sample

import androidx.compose.runtime.*
import androidx.compose.ui.window.ComposeUIViewController
import dev.weft.core.*

private val preview = mutableStateOf<String?>(null)

/** Shows the draft behind a code from the portal. */
@Suppress("unused")
fun openPreview(link: String) { preview.value = link }

@Suppress("FunctionName", "unused")
fun MainViewController() = ComposeUIViewController { val storage = remember { AppleStorage() }; val network = remember { AppleConnectivity() }; preview.value?.let { PreviewScreen(it) { preview.value = null } } ?: App(storage, network) }
