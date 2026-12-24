package dev.weft.lottie

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.weft.compose.*
import dev.weft.core.*
import io.github.alexzhirkevich.compottie.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.io.readByteArray

/**
 * Adds the `lottie` component: `RendererRegistry.Default.withLottie()`. It plays Lottie JSON from the document, and JSON or `.lottie` files
 * from a URL. Scripts and outside pictures in an animation are ignored.
 *
 * Only `https` addresses load unless [allow] says otherwise, because the server chooses them. Give the same registry to `WeftView` or
 * `WeftHost` and to `capabilities`, so the server knows this app can play animations.
 */
public fun RendererRegistry.withLottie(client: HttpClient? = null, allow: (url: String) -> Boolean = { it.startsWith("https://", ignoreCase = true) }): RendererRegistry {
    val http = lazy { client ?: HttpClient() }
    return with("lottie") {
        val name = props.text("name"); val url = props.text("url")
        val json = if (name.isEmpty()) null else session.document.collectAsState().value.animations[name]
        val spec = remember(json, url) { if (json != null) LottieCompositionSpec.JsonString(json) else if (url.isNotEmpty() && allow(url)) Fetched(url, http) else null }
        if (spec == null) { val why = if (url.isEmpty()) "There is no animation '$name'" else "The app does not allow this animation's address"; LaunchedEffect(why) { session.report(why, node.id) }; return@with Missing() }
        val loaded = rememberLottieComposition(spec); val composition = loaded.value
        loaded.error?.let { e -> LaunchedEffect(e) { session.report("An animation could not play: ${e.cause?.message ?: e.message}", node.id, e) }; return@with Missing() }
        if (composition == null) return@with Box(modifier)

        // Where movement is not wanted: how it ends, or a moment from the middle of one that never ends.
        val still = reducedMotion(); val loops = props.bool("loop", true)
        val at = props.number("progress")?.coerceIn(0.0, 1.0)?.toFloat() ?: if (still) (if (loops) 0.5f else 1f) else null
        val speed = (props.number("speed") ?: 1.0).coerceIn(-10.0, 10.0).toFloat()
        val state = animateLottieCompositionAsState(composition, isPlaying = at == null && speed != 0f && props.bool("playing", true), speed = speed, iterations = if (loops) Compottie.IterateForever else 1)
        val finished by rememberUpdatedState { fire("finish") }
        LaunchedEffect(state, composition) { snapshotFlow { state.composition === composition && state.isAtEnd && !state.isPlaying }.filter { it }.collect { finished() } }
        val plays = props.bool("playing", true); LaunchedEffect(composition, still, plays) { if (still && plays && !loops && props.number("progress") == null) finished() }

        // The painter keeps the first function it is given, so that one has to read the latest value.
        val moment = rememberUpdatedState(at)
        val scale = when (props.text("fit")) { "cover" -> ContentScale.Crop; "fill" -> ContentScale.FillBounds; "none" -> ContentScale.None; else -> ContentScale.Fit }
        val ratio = (props.number("ratio")?.toFloat() ?: (composition.width / composition.height)).takeIf { it in 0.01f..100f } ?: 1f
        // As large as it was drawn, unless the payload or the space says otherwise.
        val size = Modifier.widthIn(max = composition.width.takeIf { it in 1f..4000f }?.dp ?: 200.dp).aspectRatio(ratio)
        Image(rememberLottiePainter(composition, progress = { moment.value ?: state.progress }), props.textOrNull("alt")?.ifEmpty { null }, modifier.then(size), contentScale = scale)
    }
}

/** What shows when there is nothing to play: the node's fallback, or its description. */
@Composable
private fun NodeScope.Missing() {
    if (node.fallback != null) return Fallback()
    val alt = props.text("alt")
    Box(modifier, Alignment.Center) { if (alt.isNotEmpty()) Text(alt, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

private class Fetched(private val url: String, private val client: Lazy<HttpClient>) : LottieCompositionSpec {
    override val key: String = "weft_$url"

    override suspend fun load(): LottieComposition {
        val bytes = try {
            client.value.prepareGet(url) { expectSuccess = false }.execute { answer ->
                if (!answer.status.isSuccess()) throw HttpException(answer.status.value, "")
                answer.bodyAsChannel().readRemaining(MAX_BYTES + 1).readByteArray()
            }
        } catch (e: CancellationException) { throw e } catch (e: WeftException) { throw e } catch (e: Throwable) { throw OfflineException(e.message ?: "The network is unavailable", e) }
        if (bytes.size > MAX_BYTES) throw WeftException("It is larger than ${MAX_BYTES / 1_000_000} MB")
        // A .lottie file is a zip.
        val zip = bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        return (if (zip) LottieCompositionSpec.DotLottie(bytes) else LottieCompositionSpec.JsonString(bytes.decodeToString())).load()
    }
}

private const val MAX_BYTES = 10_000_000L
