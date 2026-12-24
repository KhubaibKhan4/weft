import com.zaxxer.hikari.*
import dev.weft.portal.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*

/**
 * Settings come from the environment: `PORT`, `PORTAL_URL` (the address people use, with https), `PORTAL_SETUP_CODE`, `PORTAL_OPEN_SIGN_UP`,
 * and `DATABASE_URL` (`jdbc:postgresql://...`) with `DATABASE_USER` and `DATABASE_PASSWORD`.
 */
fun main(): Unit = runBlocking {
    fun setting(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
    val port = setting("PORT")?.toInt() ?: 8080; val url = setting("PORTAL_URL") ?: "http://localhost:$port"
    val database = setting("DATABASE_URL")
    val store = if (database == null) MemoryPortalStore().also { println("There is no DATABASE_URL, so everything is forgotten when this stops.") }
    else PostgresPortalStore(HikariDataSource(HikariConfig().apply { jdbcUrl = database; setting("DATABASE_USER")?.let { username = it }; setting("DATABASE_PASSWORD")?.let { password = it } })).also { it.createTables() }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val portal = Portal(store, url, scope, setupCode = setting("PORTAL_SETUP_CODE") ?: Portal.newCode(), openSignUp = setting("PORTAL_OPEN_SIGN_UP") == "true")
    // Without https, only this computer can reach it: passwords would be readable on the way.
    val server = embeddedServer(Netty, port = port, host = if (url.startsWith("https://")) "0.0.0.0" else "127.0.0.1") { routing { weftPortal(portal) } }
    Runtime.getRuntime().addShutdownHook(Thread { server.stop(500, 2_000); runBlocking { portal.flush() } })
    println("The portal is at $url")
    if (portal.needsSetup()) println("Nobody has an account yet. The code for the first one is ${portal.setupCode}")
    server.start(wait = true)
}
