package dev.weft.portal

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import java.security.*
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * [stamp] changes with the password, which ends every session from before. The first account is [admin]. [google] is the person's id there.
 * Someone who came from Google has no password of their own ([chosen]) until they choose one.
 */
@Serializable internal data class Account(val email: String, val name: String, val password: String, val stamp: String, val admin: Boolean = false, val at: Long = 0, val google: String? = null, val chosen: Boolean = true, /** What they do, such as Designer. */ val title: String = "", /** Counts up with each photo, and is 0 without one. */ val photo: Long = 0, /** They opened a link that was sent to [email], or Google vouches for it. */ val confirmed: Boolean = false, val github: String? = null)
@Serializable internal data class Session(val email: String, val stamp: String, val until: Long, val at: Long = 0, /** What the browser calls itself. */ val browser: String = "")
/**
 * An invitation to an app, or without one to choose a new password for [email], or with [confirm] to show that the address is theirs. A link
 * that was sent by email has a [mark], which ends it when the account is no longer the one it was sent for.
 */
@Serializable internal data class Ticket(val until: Long, val by: String, val app: String? = null, val role: Role? = null, val email: String? = null, val confirm: Boolean = false, val mark: String? = null)

@Serializable
public enum class Role { Viewer, Reviewer, Editor, Releaser, Owner }

/** Accounts, passwords and sessions. Secrets are only stored as hashes: whoever reads the database cannot sign in with it. */
internal class Accounts(private val store: PortalStore, private val clock: () -> Long, private val rounds: Int) {
    private val slow = Semaphore(4) // each hash keeps a processor busy, so a flood of guesses cannot take all of them
    private class Tries(val count: Int, val since: Long)
    private val tries = ConcurrentHashMap<String, Tries>()
    private val dummy by lazy { hash("nobody", ByteArray(16), rounds) }

    suspend fun find(email: String) = read("account", key(email), Account.serializer())?.first
    suspend fun any() = store.get("setup", "done") != null

    suspend fun create(email: String, name: String, password: String, first: Boolean = false, google: String? = null): Account {
        val mail = key(email); if (!MAIL.matches(mail) || mail.length > 200) refuse(422, "This is not an email address.")
        val shown = name.trim(); if (shown.isEmpty() || shown.length > 80) refuse(422, "Enter your name, with at most 80 characters.")
        check(password); val account = Account(mail, shown, protect(password), secret(), first, clock(), google, chosen = google == null, confirmed = google != null)
        // Of two people with the code, only one becomes the first.
        if (first && !store.put("setup", "done", 0, mail)) refuse(409, "The portal is already set up. Sign in instead.")
        if (!store.put("account", mail, 0, Json.encodeToString(account))) { if (first) store.delete("setup", "done"); refuse(409, "There is already an account with this address. Sign in instead.") }
        return account
    }

    private val made = ArrayDeque<Long>()
    /** Anyone may come in here, and each password takes a lot of work to protect. So a script cannot make accounts without end. */
    fun openDoor() = synchronized(made) {
        val now = clock(); while (made.isNotEmpty() && now - made.first() > WINDOW) made.removeFirst()
        if (made.size >= MOST_NEW) refuse(429, "Many people are making an account right now. Try again in 15 minutes.")
        made.addLast(now)
    }

    suspend fun signIn(email: String, password: String): Account {
        val mail = key(email).take(200); val now = clock()
        val t = tries.compute(mail) { _, old -> if (old == null || now - old.since > WINDOW) Tries(1, now) else Tries(old.count + 1, old.since) }!!
        if (tries.size > 10_000) tries.values.removeIf { now - it.since > WINDOW }
        if (t.count > MOST_TRIES) refuse(429, "Too many attempts. Try again in 15 minutes.")
        val account = find(mail)
        // As much work without an account, so the time it takes does not tell which addresses exist.
        val right = matches(password.take(1_000), account?.password ?: dummy)
        if (account == null || !right) refuse(401, "The address or the password is wrong.")
        tries.remove(mail)
        return account
    }

    /** With [mailed], the link to do this came by email, so the address is theirs. */
    suspend fun setPassword(email: String, password: String, mailed: Boolean = false): Account {
        check(password); val (account, version) = read("account", key(email), Account.serializer()) ?: refuse(404, "There is no such account.")
        // Whoever made the account before its address was confirmed may be someone else, and must not get back in with their Google account.
        val stranger = account.google?.takeIf { mailed && !account.confirmed }
        val next = account.copy(password = protect(password), stamp = secret(), chosen = true, confirmed = account.confirmed || mailed, google = if (stranger != null) null else account.google)
        if (!store.put("account", account.email, version, Json.encodeToString(next))) refuse(409, "This account was changed in the meantime. Try again.")
        tries.remove(account.email); if (stranger != null) forget(stranger)
        return next
    }

    // ---- Links that go out by email ----
    private val mailed = HashMap<String, Tries>()
    /** Keeps a script from filling someone's mailbox, or from sending mail without end. */
    fun mayMail(email: String): Boolean = synchronized(mailed) {
        val now = clock(); mailed.values.removeIf { now - it.since > WINDOW }; val t = mailed[key(email)]
        if ((t?.count ?: 0) >= MOST_MAIL_EACH || mailed.values.sumOf { it.count } >= MOST_MAIL) false else { mailed[key(email)] = Tries((t?.count ?: 0) + 1, t?.since ?: now); true }
    }
    suspend fun confirmTicket(account: Account): String = ticket(Ticket(clock() + 3 * 86_400_000L, "", email = account.email, confirm = true, mark = "${account.at}"))
    suspend fun resetTicket(account: Account): String = ticket(Ticket(clock() + 3_600_000L, "", email = account.email, mark = account.stamp))

    /** Ends every session of this account. */
    suspend fun signOutEverywhere(email: String): Account {
        val (account, version) = read("account", key(email), Account.serializer()) ?: refuse(404, "There is no such account.")
        val next = account.copy(stamp = secret()); if (!store.put("account", account.email, version, Json.encodeToString(next))) refuse(409, "This account was changed in the meantime. Try again.")
        return next
    }

    // ---- Tokens, with which scripts come in ----
    /** Returns the token. Only its digest is kept, so nobody can look it up later. */
    suspend fun token(access: Access): String {
        if (tokens(access.app).size >= MOST_TOKENS) refuse(422, "Use at most $MOST_TOKENS tokens.")
        return ("weft_" + secret()).also { store.put("access", digest(it), 0, Json.encodeToString(access)) }
    }
    suspend fun tokens(app: String): List<Pair<String, Access>> = store.all("access").map { it.id to Json.decodeFromString<Access>(it.data) }.filter { it.second.app == app }.sortedBy { it.second.at }
    suspend fun access(token: String): Access? {
        val id = digest(token.takeIf { it.length in 20..100 } ?: return null)
        repeat(8) {
            val (access, version) = read("access", id, Access.serializer()) ?: return null
            val now = clock()
            if (access.expires != 0L && now >= access.expires) return null
            val updated = access.copy(used = now, uses = access.uses + 1)
            if (store.put("access", id, version, Json.encodeToString(updated))) return updated
        }
        refuse(503, "Token busy. Try again.")
    }
    suspend fun revoke(app: String, id: String) { if (tokens(app).none { it.first == id } || !store.delete("access", id)) refuse(404, "There is no such token.") }

    // ---- Google ----
    /** The account that belongs to this person at Google. An account with the same address is not enough: nobody checked that address. */
    suspend fun byGoogle(id: String): Account? = store.get("google", digest(id))?.let { r -> find(r.data)?.takeIf { it.google == id } }
    suspend fun known(person: GoogleSignIn.Person): Account? = byGoogle(person.id) ?: find(person.email)?.takeIf { it.google == person.id }
    /** Someone who presses twice comes back twice at once. Both times lead to the one account. */
    suspend fun createWithGoogle(person: GoogleSignIn.Person): Account =
        try { create(person.email, person.name, secret(), google = person.id).also { remember(person.id, it.email) } } catch (e: Refused) { if (e.status == 409) known(person) ?: throw e else throw e }
    /** [address] is the one Google vouches for. */
    suspend fun connect(email: String, id: String?, address: String? = null) {
        val (account, version) = read("account", key(email), Account.serializer()) ?: refuse(404, "There is no such account.")
        if (id != null) byGoogle(id)?.let { if (it.email != account.email) refuse(409, "Another account already uses this Google account.") }
        if (!store.put("account", account.email, version, Json.encodeToString(account.copy(google = id, confirmed = account.confirmed || address != null && key(address) == account.email)))) refuse(409, "This account was changed in the meantime. Try again.")
        account.google?.let { forget(it) }; if (id != null) remember(id, account.email)
    }
    private suspend fun remember(id: String, email: String) { forget(id); store.put("google", digest(id), 0, email) }
    suspend fun forget(id: String) { store.delete("google", digest(id)) }

    /** Returns the secret for the cookie. */
    suspend fun begin(account: Account, browser: String = ""): String = secret().also { store.put("session", digest(it), 0, Json.encodeToString(Session(account.email, account.stamp, clock() + SESSION, clock(), browser.take(300)))) }
    /** Where [account] is signed in, the newest first. */
    suspend fun sessions(account: Account): List<Pair<String, Session>> = store.all("session").map { it.id to Json.decodeFromString<Session>(it.data) }.filter { (_, s) -> s.email == account.email && s.stamp == account.stamp && s.until > clock() }.sortedByDescending { it.second.at }
    suspend fun endOther(account: Account, id: String) { if (sessions(account).none { it.first == id } || !store.delete("session", id)) refuse(404, "This device is already signed out.") }
    suspend fun change(email: String, change: (Account) -> Account): Account {
        repeat(5) { val (old, version) = read("account", key(email), Account.serializer()) ?: refuse(404, "There is no such account."); val next = change(old); if (store.put("account", old.email, version, Json.encodeToString(next))) return next }
        refuse(409, "This account was changed in the meantime. Try again.")
    }
    suspend fun of(cookie: String?): Account? {
        val id = digest(cookie?.takeIf { it.length in 20..100 } ?: return null); val session = read("session", id, Session.serializer())?.first ?: return null
        val account = if (session.until > clock()) find(session.email) else null
        if (account == null || account.stamp != session.stamp) { store.delete("session", id); return null }
        return account
    }
    suspend fun end(cookie: String?) { if (cookie != null) store.delete("session", digest(cookie)) }

    suspend fun ticket(ticket: Ticket): String = secret().also { store.put("ticket", digest(it), 0, Json.encodeToString(ticket)) }
    suspend fun look(secret: String): Ticket = read("ticket", digest(secret.take(100)), Ticket.serializer())?.first?.takeIf { it.until > clock() && fits(it) } ?: refuse(404, "This link was already used, or it is too old. Ask for a new one.")
    private suspend fun fits(t: Ticket): Boolean { if (t.mark == null) return true; val account = find(t.email ?: return false) ?: return false; return t.mark == if (t.confirm) "${account.at}" else account.stamp }
    /** Each link works once. */
    suspend fun use(secret: String): Ticket = look(secret).also { if (!store.delete("ticket", digest(secret))) refuse(404, "This link was already used.") }

    /** Removes what is too old to be of use. */
    suspend fun clean() {
        val now = clock()
        store.all("session").forEach { if (Json.decodeFromString<Session>(it.data).until < now) store.delete("session", it.id) }
        store.all("ticket").forEach { if (Json.decodeFromString<Ticket>(it.data).until < now) store.delete("ticket", it.id) }
        store.all("preview").forEach { if (Json.decodeFromString<Preview>(it.data).until < now) store.delete("preview", it.id) }
    }

    private suspend fun <T> read(kind: String, id: String, serializer: KSerializer<T>): Pair<T, Long>? = store.get(kind, id)?.let { Json.decodeFromString(serializer, it.data) to it.version }
    private fun check(password: String) { if (password.length < 10) refuse(422, "Use at least 10 characters. A few words are fine."); if (password.length > 1_000) refuse(422, "This password is too long.") }
    private suspend fun protect(password: String) = slow.withPermit { withContext(Dispatchers.Default) { hash(password, ByteArray(16).also(RANDOM::nextBytes), rounds) } }
    private suspend fun matches(password: String, saved: String): Boolean = slow.withPermit {
        withContext(Dispatchers.Default) { val (n, salt) = saved.split('$'); MessageDigest.isEqual(hash(password, Base64.getDecoder().decode(salt), n.toInt()).toByteArray(), saved.toByteArray()) }
    }

    companion object {
        private val RANDOM = SecureRandom()
        private const val MOST_TRIES = 10; private const val MOST_NEW = 50; private const val MOST_TOKENS = 20; private const val MOST_MAIL = 200; private const val MOST_MAIL_EACH = 3; private const val WINDOW = 15 * 60_000L; private const val SESSION = 30 * 86_400_000L
        private val MAIL = Regex("[^\\s@/]+@[^\\s@/]+\\.[^\\s@/]+")
        fun key(email: String) = email.trim().lowercase()
        fun secret(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(RANDOM::nextBytes))
        fun digest(secret: String): String = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray()).joinToString("") { "%02x".format(it) }
        private fun hash(password: String, salt: ByteArray, rounds: Int): String {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, rounds, 256)).encoded
            return "$rounds$${Base64.getEncoder().encodeToString(salt)}$${Base64.getEncoder().encodeToString(bytes)}"
        }
    }
}

/** What a token may do in one app. */
@Serializable internal data class Access(val app: String, val name: String, val role: Role, val by: String, val at: Long, val used: Long = 0, val expires: Long = 0, val uses: Long = 0)

internal class Refused(val status: Int, message: String) : Exception(message)
internal fun refuse(status: Int, message: String): Nothing = throw Refused(status, message)
