@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package starter

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.weft.coil.coilImages
import dev.weft.compose.*
import dev.weft.core.*
import dev.weft.ktor.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlin.uuid.Uuid

/** The address of your portal, such as `https://portal.example.com`. While it is empty, the app uses the one on your computer. */
const val PORTAL = ""

/** The whole app. [localPortal] is where this phone finds the computer it is developed on. */
@Composable
fun App(storage: Storage, localPortal: String) {
    // Known before the first screen loads, so this phone always gets the same version of a screen. It says nothing about the person.
    val phone by produceState<String?>(null) { value = storage.read("phone") ?: Uuid.random().toString().also { storage.write("phone", it) } }
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) { phone?.let { Screens(storage, PORTAL.ifEmpty { localPortal }, it) } }
    }
}

@Composable
private fun Screens(storage: Storage, address: String, phone: String) {
    val client = remember { HttpClient { install(HttpTimeout) { connectTimeoutMillis = 5_000; requestTimeoutMillis = 15_000 } } }
    DisposableEffect(client) { onDispose { client.close() } }
    val scope = rememberCoroutineScope(); val host = rememberPlatformHost()
    val portal = remember { PortalClient(client, address, APP_ID, APP_KEY, scope) { phone } }
    val config = remember { WeftConfig(KtorTransport(client), storage, host, userId = phone, analytics = portal::track, onProblem = portal::report) }
    val router = rememberRouter { routes, saved ->
        Router(DocumentRepository(portal.screens, storage, bundled = firstScreens.associateBy { it.id }), "home", routes, config, restored = saved, live = portal.live)
    }
    val pictures = remember { coilImages { it.startsWith("https://") || it.startsWith("$address/") } }
    // The local portal calls itself localhost, which means the phone itself on an Android emulator.
    WeftHost(router, images = { url, description, scale, modifier -> pictures(url.replace("http://localhost:$LOCAL_PORT/", "$address/"), description, scale, modifier) })
}
