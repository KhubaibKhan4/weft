package sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.weft.compose.*
import dev.weft.coil.coilImages
import dev.weft.core.*
import dev.weft.ktor.*
import io.ktor.client.HttpClient

/** Shows the draft behind a code from the portal, drawn by this app, and each change to it. Keep this out of the app you release. */
@Composable
fun PreviewScreen(text: String, onClose: () -> Unit) {
    val link = remember(text) { PreviewLink.parse(text) }
    var agreed by remember(text) { mutableStateOf(false) }
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) { Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Preview", Modifier.padding(8.dp), style = MaterialTheme.typography.titleMedium); TextButton(onClose) { Text("Close") } }
        when {
            link == null -> Message("This is not a preview link. Scan the code in the portal again.")
            // Any page can open the app with a link of its own.
            !agreed -> Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text("Show a draft from ${link.host}?", textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                Text("Only continue if you scanned this code yourself.", Modifier.padding(vertical = 12.dp), textAlign = TextAlign.Center); Button({ agreed = true }) { Text("Show the draft") }
            }
            else -> Draft(link)
        }
    } } }
}

@Composable
private fun Draft(link: PreviewLink) {
    val scope = rememberCoroutineScope(); val host = rememberPlatformHost { null }
    val images = remember(link) { coilImages(link::allowsImage) }
    var session by remember { mutableStateOf<WeftSession?>(null) }; var problem by remember { mutableStateOf<String?>(null) }; var over by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { session?.close() } }
    LaunchedEffect(link) {
        val client = HttpClient { followRedirects = false }
        try {
            client.previewDrafts(link, onProblem = { problem = it.message }).collect { next ->
                problem = null; val now = session
                // The same screen keeps what was typed into it.
                if (now == null) session = WeftSession(next, WeftConfig(host = host), scope) else now.apply(Diff.between(now.document.value, next.copy(revision = now.document.value.revision + 1)))
            }
            over = true
        } finally { client.close() }
    }
    if (over) Message("This link has ended. Make a new code in the portal.")
    else Box(Modifier.fillMaxSize()) {
        session?.let { WeftView(it, Modifier.fillMaxSize(), COMPONENTS, images = images) } ?: Message(if (problem == null) "Opening your screen…" else "The portal does not answer. Is this phone in the same network?")
        if (problem != null && session != null) Surface(Modifier.align(Alignment.BottomCenter).padding(16.dp), MaterialTheme.shapes.large, MaterialTheme.colorScheme.inverseSurface) { Text("Waiting for the portal", Modifier.padding(16.dp, 10.dp)) }
    }
}

@Composable
private fun Message(text: String) = Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) { Text(text, textAlign = TextAlign.Center) }
