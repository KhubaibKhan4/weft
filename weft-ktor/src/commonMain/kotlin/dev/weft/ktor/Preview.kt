package dev.weft.ktor

import dev.weft.core.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*

/** A link from the portal's **On a phone** button, which shows the draft of one screen. */
public class PreviewLink private constructor(internal val address: String, internal val secret: String) {
    /** The server the draft comes from, to show it to the person before you open it. */
    public val host: String get() = ParsedUrl.parse(address)?.host.orEmpty()

    /** True for a portal image on this preview's origin and asset path. */
    public fun allowsImage(url: String): Boolean {
        val prefix = address + "pictures/"
        return url.startsWith(prefix) && IMAGE.matches(url.removePrefix(prefix))
    }

    public companion object {
        private val IMAGE = Regex("[A-Za-z0-9_-]{1,100}/[A-Za-z0-9_-]{1,128}\\.(png|jpg|jpeg|gif|webp|avif)")
        private val SECRET = Regex("[A-Za-z0-9_-]{20,100}")

        /** Reads the link in the code, or the `weft://preview?link=...` that its page opens apps with. Null if it is neither. */
        public fun parse(text: String): PreviewLink? {
            val link = if (text.startsWith(APP)) try { text.removePrefix(APP).substringBefore('&').decodeURLQueryComponent() } catch (_: Exception) { return null } else text
            val address = link.substringBefore('#'); val secret = link.substringAfter('#', ""); val url = ParsedUrl.parse(address) ?: return null
            return if (url.scheme in setOf("http", "https") && address.endsWith("/preview/") && '?' !in address && SECRET.matches(secret)) PreviewLink(address, secret) else null
        }
        private const val APP = "weft://preview?link="
    }
}

/**
 * The draft behind [link], and again each time someone changes it. Ends when the link does. A lost connection and a draft with a mistake go
 * to [onProblem], and it goes on. Only use this in builds for your team: the screens come from whoever made the link.
 */
public fun HttpClient.previewDrafts(link: PreviewLink, limits: Limits = Limits(), onProblem: (Throwable) -> Unit = {}): Flow<Document> = flow {
    val viewer = kotlin.random.Random.nextLong().toULong().toString(36)
    var mark = ""; var wait = 1_000L
    while (currentCoroutineContext().isActive) {
        val (status, body) = try {
            get(link.address + "api/draft") {
                expectSuccess = false; parameter("after", mark); header("Weft-Preview", link.secret); header("Weft-Phone", viewer)
                // The server answers when there is a change, or after 20 seconds.
                timeout { requestTimeoutMillis = 40_000; socketTimeoutMillis = 40_000 }
            }.let { it.status to it.bodyAsText() }
        } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); onProblem(e); null to "" } catch (e: Throwable) { onProblem(e); null to "" }
        if (status == HttpStatusCode.NotFound || status == HttpStatusCode.Gone) { onProblem(HttpException(status.value, body)); return@flow }
        if (status == null || !status.isSuccess()) { if (status != null) onProblem(HttpException(status.value, body)); delay(wait); wait = (wait * 2).coerceAtMost(8_000); continue }
        wait = 1_000
        if (status == HttpStatusCode.NoContent) continue
        val document = try {
            val answer = Json.parseToJsonElement(body).jsonObject; mark = answer.getValue("mark").jsonPrimitive.content
            answer["text"]?.let { Document.decode(it.jsonPrimitive.content, limits) } ?: throw WeftException("The draft has a mistake. It shows once it is fixed.")
        } catch (e: Exception) { onProblem(e); delay(wait); null }
        if (document != null) emit(document)
    }
}
