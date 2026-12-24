package sample

import dev.weft.compose.RendererRegistry
import dev.weft.core.*
import dev.weft.ktor.*
import io.ktor.client.HttpClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

/** Everything that differs between the pretend server and a real one. [up] is the Online switch. */
class Backend(
    val baseUrl: String,
    val storage: Storage,
    val up: MutableStateFlow<Boolean>,
    val loader: DocumentLoader,
    val transport: Transport,
    val live: LiveSource? = null,
    val verifier: DocumentVerifier? = null,
    val close: () -> Unit = {},
)

fun fakeBackend(storage: Storage): Backend = FakeServer().let { Backend("https://demo.weft.test", storage, it.up, it.loader, it.transport) }

/** What a real app does: load signed screens over HTTP, follow live patches, and send actions. */
@OptIn(ExperimentalCoroutinesApi::class)
fun realBackend(url: String, storage: Storage): Backend {
    val client = HttpClient()
    // Kept apart, because the pretend server's screens are not signed.
    val own = object : Storage {
        override suspend fun read(key: String) = storage.read("server.$key")
        override suspend fun write(key: String, value: String?) = storage.write("server.$key", value)
    }
    val verifier = DocumentVerifier(SAMPLE_KEYS, own)
    val loader = KtorDocumentLoader(client, "$url/ui", RendererRegistry.Default.capabilities(WeftConfig()))
    val transport = KtorTransport(client)
    val live = KtorLiveSource(client, "$url/live", verifier, onError = { println("live: ${it.message}") })
    val up = MutableStateFlow(true)
    fun online() { if (!up.value) throw OfflineException() }
    return Backend(
        url, own, up,
        loader = { route, params -> online(); loader.load(route, params) },
        transport = object : Transport {
            override suspend fun send(request: HttpRequest) = online().let { transport.send(request) }
            override suspend fun upload(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit) = online().let { transport.upload(request, file, field, onProgress) }
        },
        live = { route, params, revision -> up.flatMapLatest { if (it) live.patches(route, params, revision) else emptyFlow() } },
        verifier = verifier, close = client::close,
    )
}
