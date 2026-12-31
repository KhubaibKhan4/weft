package dev.weft.portal

import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.*
import java.net.ServerSocket
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds

class MailTest {
    private var now = 1_800_000_000_000L
    private class Sent(val to: String, val subject: String, val text: String, val html: String) { val token get() = text.substringAfter("/#/link/").substringBefore('\n') }
    private val box = Channel<Sent>(Channel.UNLIMITED)
    private suspend fun next() = withTimeout(5.seconds) { box.receive() }
    private suspend fun nothing() { delay(150); assertNull(box.tryReceive().getOrNull()?.subject) }

    private inner class Browser(val http: HttpClient) {
        var cookie: String? = null
        suspend fun ask(method: HttpMethod, path: String, body: String?, status: Int): JsonObject {
            val r = http.request("/api/$path") { this.method = method; header("Weft-Portal", "1"); cookie?.let { header(HttpHeaders.Cookie, "weft_portal=$it") }; body?.let { setBody(it) } }
            r.headers.getAll(HttpHeaders.SetCookie)?.forEach { cookie = it.substringAfter("weft_portal=").substringBefore(';').ifEmpty { null } }
            val text = r.bodyAsText(); assertEquals(status, r.status.value, "$path: $text"); return Json.parseToJsonElement(text).jsonObject
        }
        suspend fun get(path: String, status: Int = 200) = ask(HttpMethod.Get, path, null, status)
        suspend fun post(path: String, body: String = "{}", status: Int = 200) = ask(HttpMethod.Post, path, body, status)
        suspend fun unconfirmed() = get("me")["me"]!!.jsonObject["unconfirmed"]!!.jsonPrimitive.boolean
        suspend fun signIn(password: String, status: Int = 200) = post("sign-in", """{"email":"eve@b.co","password":"$password"}""", status)
    }
    private fun with(mail: PortalMail? = PortalMail { to, subject, text, html -> box.send(Sent(to, subject, text, html)) }, test: suspend (Portal, () -> Browser) -> Unit) = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val portal = Portal(MemoryPortalStore(), "http://localhost", scope, "CODE", true, clock = { now }, hashRounds = 1_000, mail = mail)
        routing { weftPortal(portal) }
        try { portal.accounts.create("ann@b.co", "Ann", "a long password", first = true); test(portal) { Browser(createClient { followRedirects = false }) } } finally { scope.cancel() }
    }
    private suspend fun Browser.eve() = apply { post("sign-up", """{"name":"Buy http://spam.test","email":"Eve@b.co","password":"a long password"}""") }

    @Test fun anAddressIsConfirmedWithTheLinkThatWasSent() = with { _, new ->
        val eve = new().eve(); assertTrue(eve.unconfirmed()); val first = next()
        assertEquals("eve@b.co", first.to); assertFalse("spam" in first.text + first.html + first.subject) // a stranger's words must not reach someone's mailbox
        // Opening the link changes nothing yet: programs that check emails open links as well.
        assertTrue(new().get("links/${first.token}")["confirm"]!!.jsonPrimitive.boolean); assertTrue(eve.unconfirmed())
        new().post("links/${first.token}"); assertFalse(eve.unconfirmed()); new().post("links/${first.token}", status = 404)
        eve.post("me/confirm"); nothing()
    }
    @Test fun aLinkToConfirmDoesNotSignAnyoneIn() = with { _, new ->
        new().eve(); val token = next().token; val other = new(); other.post("links/$token"); assertNull(other.cookie)
    }
    @Test fun nobodyIsFloodedWithEmails() = with { _, new ->
        val eve = new().eve(); next(); repeat(2) { eve.post("me/confirm"); next() }; eve.post("me/confirm", status = 429); eve.post("forgot", """{"email":"eve@b.co"}"""); nothing()
        now += 16 * 60_000; eve.post("me/confirm"); next()
    }
    @Test fun aForgottenPasswordIsReplacedByEmail() = with { _, new ->
        val eve = new().eve(); next(); val lost = new(); lost.post("forgot", """{"email":" EVE@b.co "}"""); val a = next(); lost.post("forgot", """{"email":"eve@b.co"}"""); val b = next()
        assertEquals("Choose a new password", a.subject); lost.post("links/${a.token}", """{"password":"short"}""", 422)
        lost.post("links/${a.token}", """{"password":"a brand new one"}"""); assertFalse(lost.unconfirmed()); assertEquals("Your password was changed", next().subject)
        eve.get("me/devices", 401); new().signIn("a long password", 401); new().signIn("a brand new one")
        // The other link was for the old password.
        lost.post("links/${b.token}", """{"password":"yet another one"}""", 404)
    }
    @Test fun aLinkForANewPasswordWorksForOneHour() = with { _, new ->
        new().eve(); next(); new().post("forgot", """{"email":"eve@b.co"}"""); val token = next().token; now += 3_600_001; new().get("links/$token", 404)
    }
    @Test fun nobodyLearnsWhoHasAnAccount() = with { _, new -> assertEquals(new().post("forgot", """{"email":"ann@b.co"}"""), new().post("forgot", """{"email":"nobody@b.co"}""")); assertEquals("ann@b.co", next().to); nothing() }
    @Test fun aLinkEndsWithItsAccount() = with { portal, new ->
        new().eve(); val old = next().token; portal.delete("eve@b.co"); now += 1; new().eve(); next(); new().post("links/$old", status = 404)
    }
    /** Someone makes an account with an address that is not theirs, and connects their own Google account to get back in. */
    @Test fun aNewPasswordLocksOutWhoeverTookTheAddress() = with { portal, new ->
        new().eve(); next(); portal.accounts.connect("eve@b.co", "stranger", "stranger@b.co"); assertNotNull(portal.accounts.byGoogle("stranger"))
        val real = new(); real.post("forgot", """{"email":"eve@b.co"}"""); real.post("links/${next().token}", """{"password":"this one is mine"}"""); assertNull(portal.accounts.byGoogle("stranger")); assertFalse(real.get("me")["me"]!!.jsonObject["google"]!!.jsonPrimitive.boolean)
    }
    @Test fun withoutMailNothingAsksForIt() = with(mail = null) { _, new -> val eve = new().eve(); assertFalse(eve.unconfirmed()); assertFalse(eve.get("me")["mail"]!!.jsonPrimitive.boolean); new().post("forgot", """{"email":"eve@b.co"}""", 409); eve.post("me/confirm") }
    @Test fun aBrokenMailServerDoesNotStopTheSignUp() = with(mail = { _, _, _, _ -> error("down") }) { _, new -> assertTrue(new().eve().unconfirmed()) }

    /** Plays a mail server, and returns what it was told. [encrypts] is whether it says it can. */
    private fun server(work: suspend (Int) -> Unit): List<String> = ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress()).use { socket ->
        val heard = java.util.Collections.synchronizedList(mutableListOf<String>())
        val thread = kotlin.concurrent.thread { try { socket.accept().use { s ->
            val out = s.getOutputStream(); fun say(t: String) { out.write("$t\r\n".toByteArray()); out.flush() }; val lines = s.getInputStream().bufferedReader(); say("220 test"); var body = false
            while (true) { val l = lines.readLine() ?: break; heard += l; if (body) { if (l == ".") { body = false; say("250 ok") } } else when (l.take(4).uppercase()) { "EHLO" -> { say("250-test"); say("250 AUTH PLAIN") }; "AUTH" -> say("235 ok"); "DATA" -> { body = true; say("354 go on") }; "QUIT" -> { say("221 bye"); break }; else -> say("250 ok") } }
        } } catch (_: java.io.IOException) { } }
        runBlocking { work(socket.localPort) }; thread.join(5_000); heard.toList()
    }
    @Test fun aMailServerGetsTheWholeMessage() {
        val letter = Letter.confirm("https://weft.example.com/#/link/abc"); val heard = server { port -> SmtpMail("127.0.0.1", port, "user", "secret", "Weft <weft@example.com>").send("eve@b.co", letter.subject, letter.text, letter.html) }
        assertTrue("MAIL FROM:<weft@example.com>" in heard && "RCPT TO:<eve@b.co>" in heard && "From: Weft <weft@example.com>" in heard && "Subject: Confirm your email address" in heard, heard.joinToString("\n"))
        assertTrue(heard.any { it.startsWith("AUTH") } && heard.any { "text/plain" in it } && heard.any { "text/html" in it } && heard.any { "/#/link/abc" in it })
    }
    @Test fun anAddressCannotAddRecipients() { for (bad in listOf("a@b.co,c@d.co", "a@b.co\r\nBcc: c@d.co", "A <a@b.co>, c@d.co")) assertFails(bad) { runBlocking { SmtpMail("127.0.0.1", 1, from = "weft@example.com").send(bad, "s", "t", "h") } } }
}
