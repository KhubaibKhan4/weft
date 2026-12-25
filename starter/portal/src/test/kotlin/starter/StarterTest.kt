package starter

import dev.weft.core.*
import dev.weft.ktor.PortalClient
import dev.weft.portal.MemoryPortalStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.*
import java.net.ServerSocket
import kotlin.test.*

class StarterTest {
    @Test fun theScreensHaveNoMistakes() = firstScreens.forEach { s -> assertEquals(emptyList(), Linter().lint(s).map { it.toString() }, s.id) }

    @Test fun theScreensHaveTheColors() = firstScreens.forEach { assertNotNull(it.theme, it.id) }

    @Test fun theAppGetsItsScreensFromThePortal() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val portal = localPortal(MemoryPortalStore(), port, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        HttpClient { install(HttpTimeout) }.use { http ->
            val app = PortalClient(http, "http://localhost:$port", APP_ID, APP_KEY, this) { "phone" }
            for (s in firstScreens) assertEquals(s.root, Document.decode(app.screens.load(s.id, emptyMap())).root)
        }
        portal.stop()
    }
}
