import com.zaxxer.hikari.*
import dev.weft.dashboard.*
import dev.weft.portal.*
import io.ktor.server.engine.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.http.*
import java.util.concurrent.atomic.LongAdder
import io.ktor.server.netty.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*

/**
 * Settings come from the environment: `PORT`, `PORTAL_URL` (the address people use, with https), `PORTAL_SETUP_CODE`, `PORTAL_OPEN_SIGN_UP`,
 * and `DATABASE_URL`: `jdbc:postgresql://...` with `DATABASE_USER` and `DATABASE_PASSWORD`, or `postgresql://user:password@host/name` as most
 * hosts show it. `DATABASE_CONNECTIONS` is how many it opens at most, 10 unless you set it. On Koyeb and Render, `PORTAL_URL` is known already. Suggested translations need `TRANSLATE_URL`, the
 * address of a LibreTranslate server, and perhaps `TRANSLATE_KEY`. Generated screens need `AI_URL`, `AI_MODEL` and `AI_KEY`.
 * Projects can also save a key of their own for an AI service, which needs `PORTAL_SECRET`: at least 32 characters that stay the same.
 * Signing in with Google needs `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`.
 * Emails need `SMTP_HOST` and `MAIL_FROM`, and usually `SMTP_USER` and `SMTP_PASSWORD`. `SMTP_PORT` is 587 unless you set it.
 */
fun main(): Unit = runBlocking {
    fun setting(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
    val port = setting("PORT")?.toInt() ?: 8080; val url = setting("PORTAL_URL") ?: hosted(::setting) ?: "http://localhost:$port"
    val database = setting("DATABASE_URL")
    val revision = setting("WEFT_BUILD_REVISION")?.also {
        require(Regex("[0-9a-f]{40}").matches(it)) { "WEFT_BUILD_REVISION must be a Git commit SHA." }
    }
    if (setting("PORTAL_PRODUCTION") == "true") {
        require(database != null && url.startsWith("https://") && setting("PORTAL_SECRET") != null) {
            "Production needs a database, an HTTPS portal URL and a stable PORTAL_SECRET."
        }
    }
    val store = if (database == null) MemoryPortalStore().also { println("There is no DATABASE_URL, so everything is forgotten when this stops.") }
    else PostgresPortalStore(HikariDataSource(connection(database, setting("DATABASE_USER"), setting("DATABASE_PASSWORD")).apply { setting("DATABASE_CONNECTIONS")?.let { maximumPoolSize = it.toInt() } })).also { it.createTables() }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val portal = Portal(store, url, scope, setupCode = setting("PORTAL_SETUP_CODE") ?: Portal.newCode(), openSignUp = setting("PORTAL_OPEN_SIGN_UP") == "true",
        translate = setting("TRANSLATE_URL")?.let { libreTranslate(it, setting("TRANSLATE_KEY")) },
        generate = setting("AI_URL")?.let { screenGenerator(it, setting("AI_MODEL") ?: error("AI_MODEL is missing"), setting("AI_KEY") ?: error("AI_KEY is missing")) },
        google = setting("GOOGLE_CLIENT_ID")?.let { GoogleSignIn(it, setting("GOOGLE_CLIENT_SECRET") ?: error("GOOGLE_CLIENT_SECRET is missing")) },
        secret = setting("PORTAL_SECRET") ?: if (database == null) Portal.newCode() + Portal.newCode() + Portal.newCode() + Portal.newCode() else null,
        mail = setting("SMTP_HOST")?.let { SmtpMail(it, setting("SMTP_PORT")?.toInt() ?: 587, setting("SMTP_USER"), setting("SMTP_PASSWORD"), setting("MAIL_FROM") ?: error("MAIL_FROM is missing")) })
    setting("WEFT_STRIPE_SECRET_KEY")?.let { key ->
        require(url.startsWith("https://") || key.startsWith("sk_test_")) { "Live billing needs an HTTPS portal." }
        portal.billing = StripeBilling(key,requireNotNull(setting("WEFT_STRIPE_PRO_PRICE")),requireNotNull(setting("WEFT_STRIPE_TEAM_PRICE")))
    }
    setting("GITHUB_CLIENT_ID")?.let { portal.github = GitHubSignIn(it, requireNotNull(setting("GITHUB_CLIENT_SECRET"))) }
    setting("RELEASE_WEBHOOK_URL")?.let { endpoint ->
        val token = requireNotNull(setting("RELEASE_WEBHOOK_TOKEN"))
        portal.configureWorkspace = { it.releaseWebhook(endpoint, token) }
    }
    // Without https, only this computer can reach it: passwords would be readable on the way.
    val server = embeddedServer(Netty, port = port, host = if (url.startsWith("https://")) "0.0.0.0" else "127.0.0.1") {
        val requests = LongAdder(); val failures = LongAdder()
        val metrics = setting("METRICS_TOKEN")
        install(createApplicationPlugin("PortalMetrics") {
            on(io.ktor.server.application.hooks.ResponseSent) { call ->
                requests.increment()
                if ((call.response.status()?.value ?: 500) >= 500) failures.increment()
            }
        })
        routing {
            get("/healthz") { call.respondText("ok") }
            get("/readyz") {
                call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                revision?.let { call.response.headers.append("Weft-Build-Revision", it) }
                val ready = try { withTimeoutOrNull(4000) { store.get("setup", "done"); true } == true }
                    catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                if (ready) call.respondText("ready") else call.respond(HttpStatusCode.ServiceUnavailable)
            }
            get("/metrics") {
                if (metrics == null || call.request.headers[HttpHeaders.Authorization] != "Bearer $metrics") return@get call.respond(HttpStatusCode.NotFound)
                call.respondText("weft_requests_total ${requests.sum()}\nweft_server_errors_total ${failures.sum()}\n")
            }
            weftPortal(portal)
        }
    }
    Runtime.getRuntime().addShutdownHook(Thread { server.stop(500, 2_000); runBlocking { portal.flush() } })
    println("The portal is at $url")
    if (portal.needsSetup()) println("Nobody has an account yet. The code for the first one is ${portal.setupCode}")
    server.start(wait = true)
}

/** The address that Koyeb or Render gives a program, if this runs there. */
internal fun hosted(setting: (String) -> String?): String? = setting("KOYEB_PUBLIC_DOMAIN")?.let { "https://$it" } ?: setting("RENDER_EXTERNAL_URL")

/** Hosts show an address with the name and password in it, which the driver for Java does not read. */
internal fun connection(url: String, user: String?, password: String?): HikariConfig {
    val config = HikariConfig(); var name = user; var secret = password
    config.jdbcUrl = if (url.startsWith("jdbc:")) url else {
        val at = java.net.URI(url); require(at.host != null) { "Database host is missing." }; require(at.scheme == "postgres" || at.scheme == "postgresql") { "DATABASE_URL has to start with postgresql:// or jdbc:postgresql://" }
        fun plain(s: String) = java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
        at.rawUserInfo?.split(":", limit = 2)?.let { name = name ?: plain(it[0]); secret = secret ?: it.getOrNull(1)?.let(::plain) }
        // The other settings in such an address are for programs that are not written in Java.
        val ssl = at.rawQuery?.split("&")?.firstOrNull { it.startsWith("sslmode=") }
        "jdbc:postgresql://${at.host}${if (at.port > 0) ":${at.port}" else ""}${at.rawPath}${ssl?.let { "?$it" }.orEmpty()}"
    }
    name?.let { config.username = it }; secret?.let { config.password = it }
    return config
}
