package dev.weft.compose

import androidx.compose.animation.core.*
import androidx.compose.runtime.*

/**
 * Whether to keep still, for people who are sensitive to movement. Null, the default, follows the system's setting on Android, iOS and the
 * web. Desktop has no common setting, so provide a value there if your app has its own switch.
 */
public val LocalReducedMotion: ProvidableCompositionLocal<Boolean?> = compositionLocalOf { null }

/** For your own components: true when they should not move. Screens read the same as `env.reducedMotion`. */
@Composable
public fun reducedMotion(): Boolean = LocalReducedMotion.current ?: rememberReducedMotion()

/** The system's setting, kept up to date while the app runs. */
@Composable
internal expect fun rememberReducedMotion(): Boolean

/** [spec], or no movement at all where that is asked for. */
@Composable
internal fun <T> calm(spec: AnimationSpec<T>): AnimationSpec<T> = if (reducedMotion()) snap() else spec
