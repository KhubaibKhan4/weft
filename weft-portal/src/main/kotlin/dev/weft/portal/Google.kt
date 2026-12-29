package dev.weft.portal

import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.net.http.*
import java.time.Duration
import java.util.Base64

/**
 * Lets people sign in and make an account with Google. Create an OAuth client of the type "Web application" in the Google Cloud console, and
 * add the portal's address followed by `/auth/google/callback` to its redirect addresses.
 */
public class GoogleSignIn internal constructor(
    private val clientId: String, private val clientSecret: String, private val page: String,
    /** Sends a form to Google, and returns what it answers. */
    private val exchange: suspend (Map<String, String>) -> String,
) {
    public constructor(clientId: String, clientSecret: String) : this(clientId, clientSecret, "https://accounts.google.com/o/oauth2/v2/auth", ::ask)

    /** [id] stays the same when someone changes their address. */
    internal class Person(val id: String, val email: String, val name: String)

    /** One attempt, which only the browser that began it can finish. */
    @Serializable
    internal data class Attempt(val state: String = Accounts.secret(), val nonce: String = Accounts.secret(), val verifier: String = Accounts.secret(), val invite: String? = null, val connect: Boolean = false) {
        fun encode(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(Json.encodeToString(this).toByteArray())
        companion object { fun decode(text: String?): Attempt? = try { text?.take(2_000)?.let { Json.decodeFromString<Attempt>(Base64.getUrlDecoder().decode(it).decodeToString()) } } catch (_: IllegalArgumentException) { null } }
    }

    internal fun address(attempt: Attempt, redirect: String): String {
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(attempt.verifier.toByteArray()))
        return page + "?" + form(mapOf("client_id" to clientId, "redirect_uri" to redirect, "response_type" to "code", "scope" to "openid email profile", "state" to attempt.state, "nonce" to attempt.nonce, "code_challenge" to challenge, "code_challenge_method" to "S256", "prompt" to "select_account"))
    }

    /** Returns null if Google does not vouch for this person. */
    internal suspend fun person(code: String, attempt: Attempt, redirect: String, now: Long): Person? {
        val answer = try { exchange(mapOf("code" to code, "client_id" to clientId, "client_secret" to clientSecret, "redirect_uri" to redirect, "grant_type" to "authorization_code", "code_verifier" to attempt.verifier)) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { System.err.println("Weft portal: Google did not answer as expected: $e"); return null }
        return try {
            // The token comes from Google itself over https, so it needs no check of its signature. What it says does need one.
            val token = Json.parseToJsonElement(answer).jsonObject.getValue("id_token").jsonPrimitive.content
            val said = Json.parseToJsonElement(Base64.getUrlDecoder().decode(token.split('.')[1]).decodeToString()).jsonObject
            fun text(name: String) = (said[name] as? JsonPrimitive)?.contentOrNull
            val right = text("iss") in setOf("https://accounts.google.com", "accounts.google.com") && text("aud") == clientId && text("nonce") == attempt.nonce &&
                (text("exp")?.toLongOrNull() ?: 0) * 1000 > now && text("email_verified") == "true"
            val id = text("sub"); val email = text("email")
            if (right && !id.isNullOrEmpty() && email != null) Person(id, email, text("name")?.trim()?.take(80)?.ifEmpty { null } ?: email.substringBefore('@').take(80)) else null.also { System.err.println("Weft portal: what Google said does not fit this attempt, or the address is not confirmed.") }
        } catch (_: IllegalArgumentException) { null } catch (_: NoSuchElementException) { null } catch (_: IndexOutOfBoundsException) { null }
    }

    private companion object {
        val client: HttpClient by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build() }
        fun form(fields: Map<String, String>) = fields.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, Charsets.UTF_8) }
        suspend fun ask(fields: Map<String, String>): String = withContext(Dispatchers.IO) {
            val request = HttpRequest.newBuilder(URI("https://oauth2.googleapis.com/token")).timeout(Duration.ofSeconds(15)).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form(fields))).build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            check(response.statusCode() == 200) { "status ${response.statusCode()}" }
            response.body()
        }
    }
}
