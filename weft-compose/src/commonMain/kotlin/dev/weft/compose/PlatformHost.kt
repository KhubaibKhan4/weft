@file:Suppress("DEPRECATION") // The replacement for LocalClipboardManager has no common way to write text.

package dev.weft.compose

import androidx.compose.runtime.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import dev.weft.core.*

/** Opens the system share sheet, or returns null where there is none. */
@Composable
internal expect fun rememberShare(): ((String) -> Unit)?

/**
 * A host that opens links, copies, shares and vibrates using the platform. Everything else goes to [next].
 * Where the platform cannot share, `share` copies the text instead.
 */
@Composable
public fun rememberPlatformHost(next: HostBridge = HostBridge.None): HostBridge {
    val links by rememberUpdatedState(LocalUriHandler.current); val clipboard by rememberUpdatedState(LocalClipboardManager.current)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current); val share by rememberUpdatedState(rememberShare()); val outer by rememberUpdatedState(next)
    // Stable, because sessions are created with it.
    return remember { HostBridge { effect ->
        when (effect) {
            is Effect.OpenUrl -> { try { links.openUri(effect.url) } catch (e: IllegalArgumentException) { throw WeftException("Nothing can open this link", e) }; null }
            is Effect.Copy -> { clipboard.setText(AnnotatedString(effect.text)); null }
            is Effect.Share -> { share?.invoke(effect.text) ?: clipboard.setText(AnnotatedString(effect.text)); null }
            is Effect.Haptic -> { haptics.performHapticFeedback(when (effect.kind) { "success" -> HapticFeedbackType.Confirm; "error", "warning" -> HapticFeedbackType.Reject; "heavy", "longPress" -> HapticFeedbackType.LongPress; else -> HapticFeedbackType.ContextClick }); null }
            else -> outer.handle(effect)
        }
    } }
}
