package dev.weft.core

import kotlinx.serialization.Serializable

/** A file the user chose. It is held in memory, so [Policy.maxUploadBytes] limits its size. */
public class PickedFile(public val name: String, /** Such as `image/png`. */ public val type: String, public val bytes: ByteArray) {
    public val size: Int get() = bytes.size
    /** Whether this file is one of [accept]: types such as `image/png` or `image/` followed by a star. An empty list accepts everything. */
    public fun matches(accept: List<String>): Boolean = accept.isEmpty() || accept.any { a ->
        a == "*/*" || a.equals(type, ignoreCase = true) || a.endsWith("/*") && type.startsWith(a.dropLast(1), ignoreCase = true)
    }
    override fun toString(): String = "PickedFile($name, $type, $size bytes)"
}

/** Where a file goes, and which files are allowed. */
public data class UploadTarget(
    val url: String,
    /** The name of the form field that holds the file. */
    val field: String = "file",
    val accept: List<String> = emptyList(),
    val maxBytes: Long? = null,
    /** Keeps the file and sends it later when there is no network. */
    val offline: Boolean = false,
)

/** What a queued request needs to find its file again. The bytes are stored on their own, so reading the queue stays quick. */
@Serializable
public data class PendingFile(val name: String, val type: String, val field: String)

/** How a queued request ended. [response] is null when it was given up or its file is gone. */
public class Settled(public val id: String, public val response: HttpResponse?)

internal fun fileSize(bytes: Long): String = when {
    bytes < 1_000 -> "$bytes bytes"
    bytes < 1_000_000 -> "${bytes / 1_000} kB"
    else -> "${bytes / 1_000_000}${(bytes % 1_000_000 / 100_000).let { if (it == 0L) "" else ".$it" }} MB"
}
