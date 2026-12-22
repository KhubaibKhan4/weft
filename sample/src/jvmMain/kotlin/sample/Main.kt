package sample

import androidx.compose.ui.window.singleWindowApplication
import dev.weft.core.*

private val storage = desktopStorage("WeftSample")
private val network = desktopConnectivity()

fun main() = singleWindowApplication(title = "Weft sample") { App(storage, network) }
