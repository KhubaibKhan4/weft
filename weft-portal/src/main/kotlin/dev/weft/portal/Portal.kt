package dev.weft.portal

import dev.weft.core.*
import dev.weft.dashboard.*
import dev.weft.server.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.time.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

@Serializable
internal data class TeamRole(val level: Role, val approve: Boolean)

/** [key] is inside every copy of the app, so it is no secret: it only keeps the counts of one app apart from those of others. */
@Serializable
internal data class App(
    val id: String, val name: String, val key: String, val members: Map<String, Role>, val goals: List<String> = emptyList(),
    val facts: Map<String, List<String>> = mapOf("platform" to listOf("android", "ios", "web", "desktop"), "country" to emptyList(), "language" to emptyList(), "app_version" to emptyList()),
    val roles: Map<String, TeamRole> = emptyMap(), val assignments: Map<String, String> = emptyMap(),
    val environment: String = "", val needsApproval: Boolean = false, val start: String? = null, val closed: Boolean = false, val at: Long = 0,
    /** User ids that get drafts, by the name someone gave them. */
    val testers: Map<String, String> = emptyMap(),
    /** Hears about releases. Whoever has this address can write to the channel, so it never leaves the server. */
    val slack: String? = null,
    /** Where the app runs. Empty for apps from before one could say so. */
    val platforms: List<String> = emptyList(),
)

/**
 * Accounts, and for each app its screens, flows, tests and events. Mount it with [weftPortal].
 *
 * [url] is the address people use, such as `https://weft.example.com`. Apps load their screens from it as well.
 */
public class Portal(
    internal val store: PortalStore,
    url: String,
    /** Looks at plans and other servers' changes until it ends. */
    private val scope: CoroutineScope,
    /** Whoever has it can make the first account. After that it is of no use. */
    public val setupCode: String = newCode(),
    /** Lets anyone make an account, and apps of their own. Otherwise people need an invitation. */
    internal val openSignUp: Boolean = false,
    /** For the builder and the checks. Give it the catalog with your own components. */
    private val linter: Linter = Linter(),
    internal val clock: () -> Long = System::currentTimeMillis,
    /** Suggests translations. See [weftDashboard]. */
    private val translate: Translate? = null,
    /** How much work each guess at a password takes. Only tests should lower it. */
    hashRounds: Int = 600_000,
    /** Drafts a screen from a description, such as [screenGenerator]. */
    private val generate: (suspend (String) -> String)? = null,
    /** Adds a button to sign in with Google. */
    internal val google: GoogleSignIn? = null,
    /** Encrypts the keys that people save for AI services. Keep it the same, and out of the database. Without it, they cannot save any. */
    secret: String? = null,
    /** Sends emails, such as [SmtpMail]. Without it, nobody confirms their address, and only the first account can make links for a new password. */
    internal val mail: PortalMail? = null,
    /** Where phones see drafts, if that is not [url]: the address of a server with [weftPreviews]. */
    previews: String? = null,
) {
    /** Optional GitHub OAuth app. Configure before mounting routes. */
    public var github: GitHubSignIn? = null
    public var billing: StripeBilling? = null
    internal var exampleOwners: Set<String> = emptySet()
    internal suspend fun subscription(email: String, refresh: Boolean = false): StripeBilling.Status {
        if (email in exampleOwners) return StripeBilling.Status("Team","demo",false)
        return billing?.status(this,email,refresh) ?: if (store.get("billing",email) == null)
            StripeBilling.Status("Free","free",false) else StripeBilling.Status("Unknown","unavailable",false)
    }
    private val capacity = Mutex()
    private suspend fun saveProject(app: App, before: App? = null, version: Long = 0): Boolean {
        val added = app.members.filter { (email,role) -> !app.closed && role == Role.Owner &&
            (before == null || before.closed || before.members[email] != Role.Owner) }.keys
        val data = Json.encodeToString(app)
        if (added.isEmpty()) return store.put("app",app.id,version,data)
        val limits = added.associateWith { email -> planLimit(subscription(email,true).plan) }
        if (store is PostgresPortalStore) return store.putProject(app.id,version,data,limits)
        return capacity.withLock {
            limits.forEach { (email,limit) ->
                if (appsOf(email).count { !it.closed && it.members[email] == Role.Owner } >= limit) projectLimit(limit)
            }
            store.put("app",app.id,version,data)
        }
    }
    /** Called once for each project on this server. */
    public var configureWorkspace: (DashboardWorkspace) -> Unit = {}
    internal val vault = secret?.let { require(it.length >= 32) { "The secret needs at least 32 characters." }; Vault(it) }
    internal val url = url.trimEnd('/')
    internal val links by lazy { Previews(this, previews ?: url) }
    internal val accounts = Accounts(store, clock, hashRounds); internal val troubles = Troubles(store, clock)

    internal class Running(val rollouts: SavedRollouts, val screens: ScreenStore, val drafts: LiveDocuments, val workspace: DashboardWorkspace) {
        val streams = java.util.concurrent.atomic.AtomicInteger()
    }
    private val running = ConcurrentHashMap<String, Running>(); private val starting = Mutex()
    private val versions = object : ScreenStore by store.screens {
        // Every app looks for changes each second. They share one look at the database.
        private val lock = Mutex(); private var last: Map<String, Long> = emptyMap(); private var at = Long.MIN_VALUE
        override suspend fun versions() = lock.withLock { val now = System.nanoTime(); if (at == Long.MIN_VALUE || now - at > 500_000_000) { last = store.screens.versions(); at = System.nanoTime() }; last }
    }

    init {
        scope.launch { while (true) { delay(5.seconds); quietly { flush() } } }
        scope.launch { while (true) { quietly { accounts.clean() }; delay(3600.seconds) } }
        // Plans have to begin on time, also in an app nobody has looked at since this server started.
        scope.launch { while (true) { quietly { store.all("app").forEach { r -> app(r.id)?.let { if (!it.closed) running(it.id) } } }; delay(30.seconds) } }
    }
    /** Sends in the background, so how long an answer takes does not tell whether there is an account. */
    internal fun post(to: String, letter: Letter) {
        val mail = mail ?: return
        scope.launch {
            for (wait in listOf(5, 30, 0)) try { mail.send(to, letter.subject, letter.text, letter.html); return@launch } catch (e: CancellationException) { throw e } catch (e: Exception) {
                System.err.println("Weft portal: an email could not be sent: $e"); delay(wait.seconds)
            }
        }
    }
    /** Asks someone to confirm their address. Returns false if they were asked too often. */
    internal suspend fun askToConfirm(account: Account): Boolean {
        if (mail == null || account.confirmed) return true; if (!accounts.mayMail(account.email)) return false
        post(account.email, Letter.confirm("$url/#/link/" + accounts.confirmTicket(account))); return true
    }
    private suspend fun quietly(work: suspend () -> Unit) { try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { System.err.println("Weft portal: $e") } }

    public suspend fun needsSetup(): Boolean = !accounts.any()

    /**
     * Fills a portal nobody uses yet, so an app in development works at once: the first account, one app called [app] whose copies use [key],
     * and [screens], released to everyone. Returns false, and changes nothing, once there is an account.
     *
     * The password would be in your code, so only do this for a portal that other computers cannot reach.
     */
    public suspend fun prepare(email: String, password: String, app: String, key: String, screens: List<Document>): Boolean {
        require(key.length in 8..200) { "The key needs 8 to 200 characters" }
        if (!needsSetup()) return false
        val owner = accounts.create(email, email.substringBefore('@'), password, first = true)
        val made = edit(create(app, owner).id) { it.copy(key = key) }
        running(made.id).let { r -> screens.forEach { r.rollouts.publish(it, by = owner.email) } }
        return true
    }

    // ---- Apps ----
    private class Kept(val app: App?, val at: Long); private val kept = ConcurrentHashMap<String, Kept>()
    internal suspend fun app(id: String): App? = store.get("app", id)?.let { Json.decodeFromString<App>(it.data) }
    /** For apps in people's hands, which ask often. A change takes up to two seconds to arrive. */
    internal suspend fun appSoon(id: String): App? {
        val now = clock(); kept[id]?.let { if (now - it.at in 0..2_000) return it.app }
        if (kept.size > 10_000) kept.clear()
        return app(id).also { kept[id] = Kept(it, now) }
    }
    internal suspend fun appsOf(email: String): List<App> = store.all("app").map { Json.decodeFromString<App>(it.data) }.filter { email in it.members }

    /** Leaves every team, and then deletes the account. An app never stays behind without an owner. */
    internal suspend fun delete(email: String) {
        if (store.get("billing",email) != null) {
            val stripe = billing ?: refuse(503,"Billing is unavailable.")
            stripe.canDelete(this,email)
        }
        val apps = appsOf(email); apps.find { a -> a.members.none { it.key != email && it.value == Role.Owner } }?.let { refuse(409, "${it.name} would have no owner. Make someone else its owner first.") }
        apps.forEach { a -> edit(a.id) { it.copy(members = it.members - email, assignments = it.assignments - email) } }
        val previous = accounts.find(email); val google = previous?.google
        if (!store.delete("account", email)) refuse(404, "There is no such account.")
        store.delete("billing",email)
        previous?.github?.let { store.delete("github", it) }
        if (google != null) accounts.forget(google); store.all("session").forEach { if (Json.decodeFromString<Session>(it.data).email == email) store.delete("session", it.id) }
    }
    internal suspend fun create(name: String, owner: Account, platforms: List<String> = emptyList()): App {
        val shown = name.trim(); if (shown.isEmpty() || shown.length > 60) refuse(422, "Give the app a name, with at most 60 characters.")
        val wish = java.text.Normalizer.normalize(shown, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-').ifEmpty { "app" }
        for (n in 1..200) {
            val app = App(if (n == 1) wish else "$wish-$n", shown, Accounts.secret().take(24), mapOf(owner.email to Role.Owner), at = clock(), platforms = platforms)
            if (saveProject(app)) return app
        }
        refuse(409, "There are too many apps with this name.")
    }
    /** A new app with the same screens, as drafts, and the same settings. The team, the numbers and the key stay behind. */
    internal suspend fun copy(from: App, name: String, owner: Account, environment: String = ""): App {
        val old = running(from.id).screens; val drafts = old.drafts().associateBy { it.screen }; val pretty = Json { prettyPrint = true }
        val texts = (old.versions().keys + drafts.keys).sorted().mapNotNull { id ->
            (drafts[id]?.text ?: old.load(id)?.let { s -> pretty.encodeToString(JsonElement.serializer(), JsonObject(Json.parseToJsonElement((s.next?.document ?: s.published).encode()).jsonObject - "revision")) })?.let { id to it }
        }
        val made = create(name, owner, from.platforms); val app = edit(made.id) { it.copy(environment = environment, goals = from.goals, facts = from.facts, needsApproval = from.needsApproval, start = from.start) }
        // The copies on the screens come along with the texts, and the components they belong to with this.
        store.get("workspace", "${from.id}/shared")?.let { store.put("workspace", "${app.id}/shared", 0, it.data) }
        val new = running(app.id).screens; texts.forEach { (id, text) -> new.saveDraft(ScreenDraft(id, text, owner.email, clock(), 1, setOf(owner.email))) }
        return app
    }
    internal suspend fun edit(id: String, change: (App) -> App): App {
        repeat(5) {
            val old = store.get("app", id) ?: refuse(404, "There is no such app."); val before = Json.decodeFromString<App>(old.data); val next = change(before)
            if (next.members.none { it.value == Role.Owner }) refuse(409, "An app needs an owner. Make someone else the owner first.")
            if (saveProject(next,before,old.version)) { kept.remove(id); return next }
        }
        refuse(409, "Someone else is changing this app. Try again.")
    }

    internal suspend fun running(id: String): Running = running[id] ?: starting.withLock {
        running[id] ?: DashboardWorkspace(id, generate = generate).let { w ->
            Running(SavedRollouts(AppScreens(versions, id), clock = clock, onRollback = { screen, _ -> w.notifyRelease(screen, "Taken back, because too many people had a problem") }), AppScreens(store.screens, id), LiveDocuments(clock = clock), w)
        }.also {
            configureWorkspace(it.workspace); it.workspace.connect(AppWorkspace(store, id)); it.workspace.slackWebhook = app(id)?.slack
            it.rollouts.sync(); it.rollouts.follow(scope) { e -> System.err.println("Weft portal, $id: $e") }; running[id] = it
        }
    }
    /** With what other servers saved until a few seconds ago. If the database does not answer, apps still get what this server knows. */
    internal suspend fun workspace(app: App): Running = running(app.id).also { r -> r.workspace.slackWebhook = app.slack; r.workspace.writer = writer(app.id); quietly { r.workspace.refresh() } }
    internal suspend fun dashboard(app: App): Dashboard = workspace(app).let { r ->
        val pictures = "$url/pictures/${app.id}/"
        Dashboard(r.rollouts, r.screens, linter, saveImage = { name, bytes -> store.savePicture(app.id, name, bytes); pictures + name },
            loadImage = { address -> if (address.startsWith(pictures)) store.picture(app.id, address.removePrefix(pictures)) else null }, goals = app.goals, facts = app.facts, needsApproval = app.needsApproval, translate = translate, workspace = r.workspace,
            listImages = { store.pictures(app.id).filterNot { it.endsWith(".json") }.map { pictures + it } }, phone = links.of(app))
    }

    // ---- Events ----
    private val waiting = ConcurrentHashMap<Pair<String, EventCount>, Long>(); private val names = ConcurrentHashMap<String, MutableSet<String>>(); private val flushing = Mutex()
    private fun today() = Instant.ofEpochMilli(clock()).atZone(ZoneOffset.UTC).toLocalDate()

    /** Counts one event, unless its name cannot be one. The key of an app is public, so the number of different names has a limit. */
    internal fun count(app: String, name: String, screen: String): Boolean {
        if (!EVENT.matches(name) || screen.isNotEmpty() && (!SCREEN.matches(screen))) return false
        val day = today().toString(); val known = names.computeIfAbsent("$app/$day") { ConcurrentHashMap.newKeySet() }
        if ("$name/$screen" !in known) { if (known.size >= MOST_NAMES) return false; known += "$name/$screen" }
        waiting.merge(app to EventCount(day, name, screen, 0), 1, Long::plus)
        return true
    }
    /** Saves what was counted since the last time. Call it before the server stops. */
    public suspend fun flush() { running.values.forEach { r -> if (r.workspace.pending) quietly { r.workspace.sync() } }; quietly { troubles.save() }; saveCounts() }
    private suspend fun saveCounts(): Unit = flushing.withLock {
        val now = waiting.keys.mapNotNull { k -> waiting.remove(k)?.let { k.first to k.second.copy(count = it) } }
        now.groupBy({ it.first }, { it.second }).forEach { (app, counts) ->
            try { store.addCounts(app, counts) } catch (e: Exception) { counts.forEach { waiting.merge(app to it.copy(count = 0), it.count, Long::plus) }; throw e }
        }
        val day = today().toString(); names.keys.removeIf { !it.endsWith(day) }
    }
    internal suspend fun events(app: String, days: Int): Pair<List<String>, List<EventCount>> {
        saveCounts(); val all = List(days) { today().minusDays((days - 1L) - it).toString() }
        return all to store.counts(app, all.first())
    }

    // ---- Flows ----
    internal suspend fun flow(app: App): JsonObject {
        val r = running(app.id); val drafts = r.screens.drafts().associateBy { it.screen }; val saved = r.screens.versions().keys; val ids = (saved + drafts.keys).sorted()
        val opened = events(app.id, 7).second.filter { it.name == OPENED }.groupBy { it.screen }.mapValues { (_, c) -> c.sumOf { it.count } }
        val documents = ids.associateWith { id ->
            drafts[id]?.let { d -> runCatching { Json.parseToJsonElement(d.text).jsonObject }.getOrNull() } ?: r.screens.load(id)?.let { Json.parseToJsonElement((it.next?.document ?: it.published).encode()).jsonObject }
        }
        val links = documents.flatMap { (id, d) -> d?.let { Flows.links(id, it) }.orEmpty() }
        return buildJsonObject {
            put("start", app.start?.takeIf { it in ids } ?: ids.firstOrNull { it == "home" } ?: ids.firstOrNull { id -> links.none { !it.external && it.to == id } } ?: ids.firstOrNull())
            putJsonArray("screens") { ids.forEach { id -> addJsonObject { put("id", id); put("released", id in saved); put("draft", id in drafts); put("opened", opened[id] ?: 0) } } }
            putJsonArray("links") { links.filterNot { it.external }.forEach { l -> addJsonObject { put("from", l.from); put("to", l.to); put("by", l.by); put("at", l.at); put("known", l.to in ids) } } }
            putJsonArray("externalLinks") {
                links.filter { it.external }.forEach { link ->
                    addJsonObject { put("from", link.from); put("url", link.to); put("by", link.by) }
                }
            }
        }
    }

    // ---- Tests ----
    internal suspend fun tests(app: App): JsonObject {
        val r = running(app.id); r.rollouts.sync()
        return buildJsonObject {
            putJsonArray("goals") { app.goals.forEach { add(it) } }
            val ids = r.screens.versions().keys.sorted()
            putJsonArray("screens") { ids.forEach { add(it) } }
            putJsonArray("running") {
                ids.forEach { id -> r.rollouts.status(id)?.let { s -> s.test?.let { t -> addJsonObject {
                    put("screen", id); put("percent", s.percent); put("failing", s.failing); s.audience?.let { put("audience", it.toString()) }
                    put("goal", t.goal); put("people", t.people); put("reached", t.reached); put("oldPeople", t.oldPeople); put("oldReached", t.oldReached); put("verdict", t.verdict.name)
                } } } }
            }
            putJsonArray("ended") {
                ids.flatMap { id ->
                    // From the oldest on, so each end finds the start before it.
                    var start: ScreenEvent? = null
                    r.screens.history(id, 200).reversed().mapNotNull { e -> when { e.action == "test" -> { start = e; null }; e.action in ENDS && start != null -> { val s = start!!; start = null; s to e }; else -> null } }
                }.sortedByDescending { it.second.at }.take(50).forEach { (s, e) -> addJsonObject { put("screen", e.screen); put("from", s.at); put("to", e.at); put("by", e.by); put("kept", e.action == "finish"); put("about", s.detail); put("result", e.detail) } }
            }
        }
    }

    // ---- What apps get ----
    internal fun facts(app: App, header: String?): Map<String, String> {
        if (header == null || header.length > 4_000) return emptyMap()
        val given = try { Json.parseToJsonElement(header) as? JsonObject } catch (_: SerializationException) { null } ?: return emptyMap()
        return given.filterKeys { it in app.facts }.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it.take(200) } }.toMap()
    }
    /** What a tester sees: the draft if there is one that works, and otherwise what anyone would get. Each tester has their own line of versions. */
    private suspend fun forTester(app: App, id: String, user: String, facts: Map<String, String>): Document? {
        val r = running(app.id); val draft = r.screens.draft(id)?.let { d -> try { Document.decode(d.text) } catch (_: WeftException) { null } }?.takeIf { d -> d.id == id && linter.lint(d).none { it.severity == Severity.Error } }
        return (draft ?: r.rollouts.current(id, user, facts))?.let { r.drafts.publish(it, key = "$user/$id") }
    }
    internal suspend fun current(app: App, id: String, user: String?, facts: Map<String, String>): Document? = if (user != null && user in app.testers.values) forTester(app, id, user, facts) else running(app.id).rollouts.current(id, user, facts)
    internal suspend fun changes(app: App, id: String, user: String?, revision: Long, facts: Map<String, String>): Flow<Patch> {
        val r = running(app.id); if (user == null || user !in app.testers.values) return r.rollouts.changes(id, user, revision, facts)
        return channelFlow { launch { while (true) { delay(2.seconds); quietly { forTester(app, id, user, facts) } } }; r.drafts.changes("$user/$id", revision).collect { send(it) } }
    }

    public companion object {
        /** A code for [setupCode], easy to type. */
        public fun newCode(): String = Accounts.secret().filter { it.isLetterOrDigit() }.uppercase().take(16).chunked(4).joinToString("-")
        internal const val OPENED = "screen_opened"; internal const val PROBLEM = "problem"
        private const val MOST_NAMES = 500; private val ENDS = setOf("finish", "rollback")
        internal val EVENT = Regex("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,63}"); internal val SCREEN = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}")
    }
}
