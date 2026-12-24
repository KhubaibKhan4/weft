@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.weft.compose

import androidx.compose.runtime.Composable
import dev.weft.core.*
import kotlinx.coroutines.CompletableDeferred
import kotlin.io.encoding.Base64
import kotlin.js.js

/** [done] gets an empty name if nothing was chosen, and `!` as content for a file that is too large or cannot be read. */
private fun choose(accept: String, max: Double, done: (name: String, type: String, content: String) -> Unit): Unit = js(
    """{
        var input = document.createElement('input'); input.type = 'file'; input.accept = accept; input.style.display = 'none'; document.body.appendChild(input);
        var end = function (name, type, content) { input.remove(); done(name, type, content); };
        input.addEventListener('cancel', function () { end('', '', ''); });
        input.addEventListener('change', function () {
            var file = input.files[0]; if (!file) return end('', '', '');
            if (file.size > max) return end(file.name, 'large', '!');
            var reader = new FileReader();
            reader.onload = function () { end(file.name, file.type, String(reader.result).split(',')[1] || ''); };
            reader.onerror = function () { end(file.name, 'broken', '!'); };
            reader.readAsDataURL(file);
        });
        input.click();
    }""",
)

private val picker = FilePicker { accept, maxBytes ->
    val chosen = CompletableDeferred<Triple<String, String, String>>()
    choose(accept.joinToString(","), maxBytes.toDouble()) { name, type, content -> chosen.complete(Triple(name, type, content)) }
    val (name, type, content) = chosen.await()
    when {
        name.isEmpty() -> null
        content == "!" -> if (type == "large") tooLarge(maxBytes) else throw WeftException("The file could not be read")
        else -> PickedFile(name, type.ifEmpty { "application/octet-stream" }, Base64.decode(content))
    }
}

@Composable internal actual fun rememberFilePicker(): FilePicker? = picker
