import com.zaxxer.hikari.*
import dev.weft.dashboard.*
import dev.weft.portal.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*

/**
 * Settings come from the environment: `PORT`, `PORTAL_URL` (the address people use, with https), `PORTAL_SETUP_CODE`, `PORTAL_OPEN_SIGN_UP`,
 * and `DATABASE_URL` (`jdbc:postgresql://...`) with `DATABASE_USER` and `DATABASE_PASSWORD`. Suggested translations need `TRANSLATE_URL`, the
 * address of a LibreTranslate server, and perhaps `TRANSLATE_KEY`. Generated screens need `AI_URL`, `AI_MODEL` and `AI_KEY`.
 * Projects can also save a key of their own for an AI service, which needs `PORTAL_SECRET`: at least 32 characters that stay the same.
 * Signing in with Google needs `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`.
 * Emails need `SMTP_HOST` and `MAIL_FROM`, and usually `SMTP_USER` and `SMTP_PASSWORD`. `SMTP_PORT` is 587 unless you set it.
 */
fun main(): Unit = runBlocking {
    fun setting(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
    val port = setting("PORT")?.toInt() ?: 8080; val url = setting("PORTAL_URL") ?: "http://localhost:$port"
    val database = setting("DATABASE_URL")
    val store = if (database == null) MemoryPortalStore().also { println("There is no DATABASE_URL, so everything is forgotten when this stops.") }
    else PostgresPortalStore(HikariDataSource(HikariConfig().apply { jdbcUrl = database; setting("DATABASE_USER")?.let { username = it }; setting("DATABASE_PASSWORD")?.let { password = it } })).also { it.createTables() }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val portal = Portal(store, url, scope, setupCode = setting("PORTAL_SETUP_CODE") ?: Portal.newCode(), openSignUp = setting("PORTAL_OPEN_SIGN_UP") == "true",
        translate = setting("TRANSLATE_URL")?.let { libreTranslate(it, setting("TRANSLATE_KEY")) },
        generate = setting("AI_URL")?.let { screenGenerator(it, setting("AI_MODEL") ?: error("AI_MODEL is missing"), setting("AI_KEY") ?: error("AI_KEY is missing")) },
        google = setting("GOOGLE_CLIENT_ID")?.let { GoogleSignIn(it, setting("GOOGLE_CLIENT_SECRET") ?: error("GOOGLE_CLIENT_SECRET is missing")) },
        secret = setting("PORTAL_SECRET") ?: if (database == null) Portal.newCode() + Portal.newCode() + Portal.newCode() + Portal.newCode() else null,
        mail = setting("SMTP_HOST")?.let { SmtpMail(it, setting("SMTP_PORT")?.toInt() ?: 587, setting("SMTP_USER"), setting("SMTP_PASSWORD"), setting("MAIL_FROM") ?: error("MAIL_FROM is missing")) })
    // Without https, only this computer can reach it: passwords would be readable on the way.
    val server = embeddedServer(Netty, port = port, host = if (url.startsWith("https://")) "0.0.0.0" else "127.0.0.1") { routing { weftPortal(portal) } }
    Runtime.getRuntime().addShutdownHook(Thread { server.stop(500, 2_000); runBlocking { portal.flush() } })
    println("The portal is at $url")
    if (portal.needsSetup()) println("Nobody has an account yet. The code for the first one is ${portal.setupCode}")
    server.start(wait = true)
}
