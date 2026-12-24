@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.weft.compose

import androidx.compose.runtime.Composable
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.UIKit.*

/** The controller on top, so the sheet also works over a dialog. */
internal fun topController(): UIViewController? {
    val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
    val windows = scenes.sortedBy { it.activationState != UISceneActivationStateForegroundActive }.flatMap { it.windows.filterIsInstance<UIWindow>() }
    var top = (windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull())?.rootViewController
    while (true) top = top?.presentedViewController ?: return top
}

private fun share(text: String) {
    val controller = topController() ?: return
    val sheet = UIActivityViewController(listOf(text), null)
    // iPad shows a popover, which crashes without an anchor.
    sheet.popoverPresentationController?.let { p -> p.sourceView = controller.view; controller.view.bounds.useContents { p.sourceRect = CGRectMake(size.width / 2, size.height / 2, 0.0, 0.0) } }
    controller.presentViewController(sheet, true, null)
}

@Composable
internal actual fun rememberShare(): ((String) -> Unit)? = ::share
