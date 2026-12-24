package dev.weft.compose

import androidx.compose.runtime.*
import dev.weft.core.*

/** Lets the user choose a file. Return null if they close the dialog. Throw [WeftException] with a message for them if it cannot be used. */
public fun interface FilePicker {
    /** [accept] has types such as `image/png` or `image/` with a star, and is empty for any file. Check the size before you read the file. */
    public suspend fun pick(accept: List<String>, maxBytes: Long): PickedFile?
}

/** Replaces the system's dialog for `filePicker`, for example to offer your own camera screen. */
public val LocalFilePicker: ProvidableCompositionLocal<FilePicker?> = staticCompositionLocalOf { null }

/** The system's dialog, or null where there is none. */
@Composable internal expect fun rememberFilePicker(): FilePicker?

internal fun tooLarge(maxBytes: Long): Nothing = throw WeftException("The file is larger than ${if (maxBytes < 1_000_000) "${maxBytes / 1_000} kB" else "${maxBytes / 1_000_000} MB"}")
