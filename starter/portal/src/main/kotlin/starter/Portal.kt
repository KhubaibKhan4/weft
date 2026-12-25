package starter

import com.zaxxer.hikari.*
import dev.weft.portal.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.routing.*
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.*
import java.io.File

/** Only for this computer: nobody else can open the portal, so the password may be in the code. */
const val EMAIL = "me@example.com"
const val PASSWORD = "weft-starter"

/** `./gradlew :portal:run` opens a portal on this computer. What you change is kept in `portal/data`; delete that folder to start again. */
fun main(): Unit = runBlocking(Dispatchers.Default) {
    val database = EmbeddedPostgres.builder().setDataDirectory(File("data").absoluteFile).setCleanDataDirectory(false).start()
    val source = HikariDataSource(HikariConfig().apply { dataSource = database.postgresDatabase; maximumPoolSize = 5 })
    val server = localPortal(PostgresPortalStore(source).also { it.createTables() }, LOCAL_PORT, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    Runtime.getRuntime().addShutdownHook(Thread { server.stop(); source.close(); database.close() })
    println("Your portal is at http://localhost:$LOCAL_PORT")
    println("Sign in as $EMAIL with the password $PASSWORD")
    awaitCancellation()
}

class LocalPortal(private val portal: Portal, private val server: EmbeddedServer<*, *>, private val scope: CoroutineScope) {
    fun stop() { server.stop(200, 1_000); runBlocking { portal.flush() }; scope.cancel() }
}

/** A portal with one app, which has [firstScreens]. An app that is there already stays as it is. */
suspend fun localPortal(store: PortalStore, port: Int, scope: CoroutineScope): LocalPortal {
    val portal = Portal(store, "http://localhost:$port", scope)
    portal.prepare(EMAIL, PASSWORD, APP_ID, APP_KEY, firstScreens)
    return LocalPortal(portal, embeddedServer(Netty, port = port, host = "127.0.0.1") { routing { weftPortal(portal) } }.start(), scope)
}
