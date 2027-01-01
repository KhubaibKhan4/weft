package dev.weft.portal

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.net.http.*
import java.time.Duration
import java.util.Base64

/** OAuth for linked accounts only. No repository access or email matching. */
public class GitHubSignIn internal constructor(private val client: String, private val secret: String,
                                              private val send: suspend (HttpRequest) -> JsonObject) {
    public constructor(client: String, secret: String) : this(client, secret, ::fetch)

    @kotlinx.serialization.Serializable
    internal data class Attempt(
        val session: String, val started: Long, val connect: Boolean,
        val state: String = Accounts.secret(), val verifier: String = Accounts.secret()
    ) {
        fun encode(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(Json.encodeToString(this).toByteArray())
        companion object {
            fun decode(value: String?): Attempt? = try {
                value?.takeIf { it.length < 2000 }?.let { Json.decodeFromString<Attempt>(Base64.getUrlDecoder().decode(it).decodeToString()) }
            } catch (_: IllegalArgumentException) { null }
        }
    }

    internal fun address(a: Attempt, redirect: String): String {
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(a.verifier.toByteArray()))
        return "https://github.com/login/oauth/authorize?" + form("client_id" to client, "redirect_uri" to redirect,
            "state" to a.state, "code_challenge" to challenge, "code_challenge_method" to "S256")
    }

    internal suspend fun identity(code: String, verifier: String, redirect: String): String? {
        return try {
            val payload = form("client_id" to client, "client_secret" to secret, "code" to code,
                "code_verifier" to verifier, "redirect_uri" to redirect)
            val token = send(request("https://github.com/login/oauth/access_token")
                .header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(payload)).build()).text("access_token")
            if (token.isBlank()) return null
            send(request("https://api.github.com/user").header("Authorization","Bearer $token").GET().build())
                .text("id").toLongOrNull()?.takeIf { it > 0 }?.toString()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    private companion object {
        val http by lazy { HttpClient.newHttpClient() }
        fun form(vararg values: Pair<String,String>) = values.joinToString("&") { (k,v) -> "$k=" + URLEncoder.encode(v, Charsets.UTF_8) }
        fun request(url: String) = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(15)).header("Accept","application/json").header("User-Agent","Weft-Portal")
        suspend fun fetch(request: HttpRequest): JsonObject = withContext(Dispatchers.IO) {
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            check(response.statusCode() == 200)
            Json.parseToJsonElement(response.body()).jsonObject
        }
    }
}
