package shop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import dev.weft.coil.coilImages
import dev.weft.compose.*
import dev.weft.core.*
import dev.weft.ktor.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import kotlinx.coroutines.CoroutineScope

/** `./gradlew :sample-shop:run`, while the server runs. The whole app: which screens there are, and what is on them, comes from the server. */
fun main() = singleWindowApplication(title = "Tea shop", state = WindowState(size = DpSize(400.dp, 820.dp))) {
    val client = remember { HttpClient { defaultRequest { header("User", "ada") } } }
    val host = rememberPlatformHost()
    val config = remember { WeftConfig(KtorTransport(client), baseUrl = HOME, host = host, onProblem = { println("${it.screen}@${it.revision}: ${it.message}") }) }
    val router = rememberRouter { scope, saved -> screens(client, HOME, scope, config, saved) }
    MaterialTheme { Surface(Modifier.fillMaxSize()) { WeftHost(router, images = coilImages { it.startsWith("https://") || it.startsWith("$HOME/") }) } }
}

fun screens(client: HttpClient, home: String, scope: CoroutineScope, config: WeftConfig, saved: String? = null) =
    Router(DocumentRepository(KtorDocumentLoader(client, "$home/ui"), config.storage), "sign-in", scope, config, restored = saved, live = KtorLiveSource(client, "$home/live"))
