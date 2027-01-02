package dev.weft.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.JsonObject

public data class SessionState(
    val data: Map<String, Any?> = emptyMap(),
    val machines: Map<String, String> = emptyMap(),
    /** Validation messages by bound path. */
    val errors: Map<String, String> = emptyMap(),
    /** `loading`, `error` and `loaded` per data source. */
    val sources: Map<String, Map<String, Any?>> = emptyMap(),
    val overlay: Overlay? = null,
    val message: Message? = null,
    /** `name`, `size`, `type`, `status` (`uploading`, `queued`, `done` or `error`), `progress` and `error` per bound path. */
    val uploads: Map<String, Map<String, Any?>> = emptyMap(),
)

/** A dialog or sheet opened by an action. */
public data class Overlay(val kind: String, val node: Node, val locals: Map<String, Any?>, val dismissible: Boolean)

/** A snackbar. [id] makes repeated texts distinct. */
public data class Message(
    val id: Long, val text: String, val actionLabel: String?, val onAction: List<Action>, val locals: Map<String, Any?>,
    /** `info`, `success`, `warning`, `error`, or null for the plain one. */
    val kind: String? = null,
    /** How long it stays. Null means a few seconds, and 0 until someone closes it. */
    val durationMs: Long? = null,
    val top: Boolean = false,
)

public class WeftConfig(
    public val transport: Transport = Transport.None,
    public val storage: Storage = MemoryStorage(),
    public val host: HostBridge = HostBridge.None,
    public val baseUrl: String? = null,
    public val policy: Policy = Policy(),
    public val limits: Limits = Limits(),
    public val functions: FunctionRegistry = FunctionRegistry.Default,
    /** Extra or replacement action handlers. */
    public val actions: Map<String, ActionHandler> = emptyMap(),
    /** Stable, preferably pseudonymous, id that experiments bucket on. */
    public val userId: String = "anonymous",
    /** Force variants in tests or QA builds. */
    public val experimentOverrides: Map<String, String> = emptyMap(),
    /** Values exposed to expressions as `env`. The renderer adds `width`, `dark` and `locale`. */
    public val env: Map<String, Any?> = emptyMap(),
    public val locale: String = "en",
    public val analytics: (AnalyticsEvent) -> Unit = {},
    public val onProblem: (Problem) -> Unit = {},
    public val recorder: Recorder? = null,
    public val clock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    /**
     * Told which screen the user sees, before it is drawn, and null once none is. Pass it to your crash logs, so a crash names the screen
     * even when it happens outside Weft. Called on the main thread; do not throw.
     */
    public val onScreen: (ShownScreen?) -> Unit = {},
    /** Payments, reminders and encrypted storage. */
    public val device: DeviceServices = DeviceServices(),
) {
    private class Showing { val screens = mutableListOf<Pair<Any, ShownScreen>>(); var told: ShownScreen? = null }
    private var showing = Showing()
    /** For renderers: [owner] shows [screen] now, or nothing any more when it is null. During a transition two screens show; the newest counts. */
    public fun shows(owner: Any, screen: ShownScreen?) {
        val all = showing.screens; val at = all.indexOfFirst { it.first === owner }
        when { screen == null -> { if (at < 0) return; all.removeAt(at) }; at < 0 -> all += owner to screen; else -> all[at] = owner to screen }
        val now = all.lastOrNull()?.second
        if (now != showing.told) { showing.told = now; onScreen(now) }
    }
    /** Shared by every session made with this config. */
    public var queue: OfflineQueue = OfflineQueue(storage, transport, clock)
        private set
    internal val handlers: Map<String, ActionHandler> = BuiltInActions + actions
    private var themeFlow = MutableStateFlow(SYSTEM)
    private var localeFlow = MutableStateFlow(locale)
    /** `light`, `dark` or `system`. Shared by every session, and remembered in [storage]. */
    public val theme: StateFlow<String> get() = themeFlow
    /** The language in use, which starts as [locale]. Shared and remembered like [theme]. */
    public val currentLocale: StateFlow<String> get() = localeFlow

    public suspend fun setTheme(mode: String) {
        if (mode !in setOf("light", "dark", SYSTEM)) throw WeftException("Unknown theme '$mode'")
        themeFlow.value = mode; storage.write("weft.theme", mode)
    }
    public suspend fun setLocale(locale: String) {
        if (locale.isEmpty() || locale.length > 35 || !locale.all { it.isLetterOrDigit() || it == '-' }) throw WeftException("Invalid locale")
        localeFlow.value = locale; storage.write("weft.locale", locale)
    }
    internal suspend fun restorePreferences() {
        storage.read("weft.theme")?.let { if (themeFlow.value == SYSTEM) themeFlow.value = it }
        storage.read("weft.locale")?.let { if (localeFlow.value == locale) localeFlow.value = it }
    }

    /** The same configuration, including its offline queue, with another host. */
    public fun withHost(host: HostBridge): WeftConfig = WeftConfig(
        transport, storage, host, baseUrl, policy, limits, functions, actions, userId, experimentOverrides, env, locale, analytics, onProblem, recorder, clock, onScreen, device,
    ).also { it.queue = queue; it.showing = showing; it.themeFlow = themeFlow; it.localeFlow = localeFlow }

    private companion object { const val SYSTEM = "system" }

    public val capabilities: Capabilities get() = Capabilities(actions = handlers.keys, functions = functions.names + "t")
}

/**
 * A running document: its state, logic and side effects. It has no UI dependency, so the same class
 * drives Compose, HTML rendering and headless tests.
 *
 * Use it from one thread, normally the main thread.
 */
public class WeftSession(
    document: Document,
    public val config: WeftConfig = WeftConfig(),
    private val scope: CoroutineScope,
) {
    private val documentFlow = MutableStateFlow(document)
    private val stateFlow = MutableStateFlow(initialState(document))
    private val envFlow = MutableStateFlow(normalize(config.env + mapOf("locale" to config.currentLocale.value, "width" to "compact", "dark" to false)).asMap())

    public val document: StateFlow<Document> get() = documentFlow
    public val state: StateFlow<SessionState> get() = stateFlow
    public val env: StateFlow<Map<String, Any?>> get() = envFlow

    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val sessionScope = CoroutineScope(scope.coroutineContext + job)
    private val timers = mutableMapOf<String, Job>()
    private val timeouts = mutableMapOf<String, Job>()
    private val debounces = mutableMapOf<String, Job>()
    private val throttles = mutableMapOf<String, Long>()
    private val exposed = mutableSetOf<String>()
    private val seen = mutableSetOf<String>()
    private val watched = mutableMapOf<Watcher, Any?>()
    private val watcherRuns = ArrayDeque<Long>()
    private val undo = ArrayDeque<UndoStep>()
    private val redo = ArrayDeque<UndoStep>()
    private var memo: Memo? = null
    private var started = false
    private var messageId = 0L

    private class UndoStep(val token: Any?, val values: Map<StatePath, Any?>)
    private class Memo(val state: SessionState, val env: Map<String, Any?>, val document: Document, val computed: MutableMap<String, Any?> = mutableMapOf())

    private fun initialState(document: Document) =
        SessionState(document.state.toValue().asMap(), document.machines.mapValues { it.value.initial })

    // ---- Lifecycle ----

    /** Restores persisted state, then starts sources, timers, machines and `onLoad`. Safe to call again. */
    public fun start() {
        if (started) return
        started = true
        sessionScope.launch { config.currentLocale.collect { setEnv("locale", it) } }
        sessionScope.launch {
            config.restorePreferences()
            restorePersisted()
            val doc = documentFlow.value
            watchers(prime = true)
            doc.machines.forEach { (name, spec) -> enter(name, spec, spec.initial, ActionContext(this@WeftSession)) }
            startSources(doc)
            (config.transport as? LiveTransport)?.let { feeds ->
                sessionScope.launch { collectFeeds(feeds) }
            }
            doc.timers.filterValues { it.autoStart }.keys.forEach(::startTimer)
            run(doc.onLoad)
        }
    }

    public fun close() { job.cancel() }

    private suspend fun collectFeeds(feeds: LiveTransport) {
        val valid = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")
        documentFlow.map { it.meta["feeds"] as? JsonObject }.distinctUntilChanged().collectLatest { names ->
            coroutineScope {
                for ((path, spec) in names.orEmpty().entries.take(16)) {
                    val channel = spec.toValue() as? String ?: continue
                    if (!valid.matches(path) || !valid.matches(channel)) continue
                    launch {
                        try {
                            feeds.events(channel).collect { message ->
                                require(message.length <= config.limits.maxPayloadChars)
                                this@WeftSession[path] = WeftJson.parseToJsonElement(message).toValue()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            report("Could not read feed '$channel'")
                        }
                    }
                }
            }
        }
    }

    private fun startSources(doc: Document) {
        doc.sources.forEach { (name, source) ->
            if (source.auto && (source.condition == null || check(source.condition))) load(name)
            source.refreshMs?.let { every ->
                sessionScope.launch {
                    while (true) { delay(every.coerceAtLeast(1_000)); if (source.condition == null || check(source.condition)) loadNow(name) }
                }
            }
        }
    }

    // ---- Reading ----

    public fun setEnv(name: String, value: Any?) {
        val v = normalize(value)
        if (envFlow.value[name] != v) { envFlow.value += (name to v); watchers() }
    }

    /** A scope over the current state. Each call gets a fresh evaluation budget. */
    public fun scope(locals: Map<String, Any?> = emptyMap()): Scope {
        val s = stateFlow.value; val e = envFlow.value; val d = documentFlow.value
        val m = memo?.takeIf { it.state === s && it.env === e && it.document === d } ?: Memo(s, e, d).also { memo = it }
        val base = SessionScope(m)
        return if (locals.isEmpty()) base else base.with(locals)
    }

    private val translate = WeftFunction { s, args ->
        val key = args.getOrNull(0)?.let { s.eval(it) }.asText()
        Translator(documentFlow.value.strings, s.lookup("env").asMap()["locale"].asText()).translate(key, args.getOrNull(1)?.let { s.eval(it) }.asMap())
    }
    private val functions = config.functions.plusLazy("t", translate)

    private inner class SessionScope(private val memo: Memo) : Scope {
        private val computing = mutableSetOf<String>()
        override val functions get() = this@WeftSession.functions
        override val budget = Budget(config.limits.maxExpressionSteps)
        override fun lookup(name: String): Any? = when (name) {
            "state" -> memo.state.data
            "env" -> memo.env
            "machine" -> memo.state.machines
            "errors" -> memo.state.errors
            "source" -> memo.state.sources
            "uploads" -> memo.state.uploads
            "exp" -> Assignments(memo.document.experiments.keys.associateWith(::variant))
            "now" -> config.clock().toDouble()
            "canUndo" -> undo.isNotEmpty()
            "canRedo" -> redo.isNotEmpty()
            else -> {
                val formula = memo.document.computed[name]
                when {
                    formula == null -> memo.state.data[name]
                    memo.computed.containsKey(name) -> memo.computed[name]
                    !computing.add(name) -> throw ExpressionException("Computed value '$name' depends on itself")
                    else -> try { eval(formula.removeSurrounding("{{", "}}")).also { if ("now" !in formula) memo.computed[name] = it } } finally { computing.remove(name) }
                }
            }
        }
    }

    public fun evaluate(expression: String, locals: Map<String, Any?> = emptyMap()): Any? = scope(locals).eval(expression)

    /** Evaluates a condition, treating a broken one as false after reporting it. */
    public fun check(condition: String, locals: Map<String, Any?> = emptyMap()): Boolean =
        try { scope(locals).test(condition) } catch (e: WeftException) { report("Condition \"$condition\" failed: ${e.message}", cause = e); false }

    public operator fun get(path: String): Any? = stateFlow.value.data.getPath(StatePath.parse(path))

    public fun variant(experiment: String): String? {
        val spec = documentFlow.value.experiments[experiment] ?: return null
        return config.experimentOverrides[experiment] ?: spec.assign(experiment, config.userId)
    }

    /**
     * Logs an exposure when an expression reads the variant, not when a variant's UI appears. Otherwise the control
     * group, which often shows nothing, would never be counted.
     */
    private inner class Assignments(private val variants: Map<String, String?>) : Map<String, String?> by variants {
        override fun get(key: String): String? {
            // Deferred, because expressions are evaluated while the UI is being composed.
            if (key in variants && key !in exposed) sessionScope.launch { expose(key) }
            return variants[key]
        }
    }

    /** Logs an experiment exposure once per session. */
    public fun expose(experiment: String) {
        val variant = variant(experiment) ?: return
        if (exposed.add(experiment)) track("experiment_exposure", mapOf("experiment" to experiment, "variant" to variant))
    }

    // ---- Writing ----

    public operator fun set(path: String, value: Any?) { write(StatePath.parse(path), normalize(value), token = null) }

    /** Two-way binding from an input. Consecutive edits to one field become one undo step. */
    public fun bind(path: String, value: Any?) {
        val p = StatePath.parse(path)
        write(p, normalize(value), token = "bind:$p:${config.clock() / 1_000}")
        if (p.toString() in stateFlow.value.errors) stateFlow.update { it.copy(errors = it.errors - p.toString()) }
    }

    internal fun write(path: StatePath, value: Any?, token: Any?) {
        val before = stateFlow.value
        val old = before.data.getPath(path)
        if (old == value && value != null) return
        remember(path, token)
        stateFlow.value = before.copy(data = before.data.withPath(path, value).asMap())
        trace("state", "$path = ${redact(value).asText().take(120)}".let { if (isSensitive(path)) "$path = •••" else it })
        persist(path)
        watchers()
    }

    private fun remember(path: StatePath, token: Any?) {
        val tracked = documentFlow.value.undoable.map(StatePath::parse)
        if (tracked.none { path.startsWith(it) || it.startsWith(path) }) return
        redo.clear()
        if (token != null && undo.lastOrNull()?.token == token) return
        undo.addLast(UndoStep(token, snapshot(tracked)))
        if (undo.size > 100) undo.removeFirst()
    }

    private fun snapshot(paths: List<StatePath>) = paths.associateWith { stateFlow.value.data.getPath(it) }

    public fun undo(): Boolean = step(undo, redo)
    public fun redo(): Boolean = step(redo, undo)

    private fun step(from: ArrayDeque<UndoStep>, to: ArrayDeque<UndoStep>): Boolean {
        val target = from.removeLastOrNull() ?: return false
        to.addLast(UndoStep(null, snapshot(target.values.keys.toList())))
        stateFlow.update { s -> s.copy(data = target.values.entries.fold(s.data) { d, (p, v) -> d.withPath(p, v).asMap() }) }
        target.values.keys.forEach(::persist)
        trace("state", if (from === undo) "undo" else "redo")
        watchers()
        return true
    }

    // ---- Persistence and privacy ----

    private fun storageKey(path: StatePath) = "weft.state.${documentFlow.value.id}.$path"

    private fun isSensitive(path: StatePath) = documentFlow.value.let { it.sensitive + it.secure }.any { StatePath.parse(it).let { s -> path.startsWith(s) || s.startsWith(path) } }

    private fun persist(changed: StatePath) {
        documentFlow.value.persist.map(StatePath::parse).filter { changed.startsWith(it) || it.startsWith(changed) }.forEach { path ->
            if (isSensitive(path)) return@forEach
            val value = stateFlow.value.data.getPath(path)
            sessionScope.launch { config.storage.write(storageKey(path), value.toJson().toString()) }
        }
        val vault = config.device.secureStorage ?: return
        documentFlow.value.secure.map(StatePath::parse).filter { changed.startsWith(it) || it.startsWith(changed) }.forEach { path ->
            val value = stateFlow.value.data.getPath(path)
            sessionScope.launch { try { vault.write(storageKey(path), if (value == null || value == "") null else value.toJson().toString()) } catch (e: CancellationException) { throw e } catch (e: Exception) { report("$path could not be kept safely", cause = e) } }
        }
    }

    internal fun purchases() = config.device.purchases ?: throw WeftException("This app cannot sell anything yet: WeftConfig.device has no purchases")
    internal fun scheduler() = config.device.scheduler ?: throw WeftException("This app has no reminders yet: WeftConfig.device has no scheduler")

    private suspend fun restorePersisted() {
        documentFlow.value.persist.map(StatePath::parse).filterNot(::isSensitive).forEach { path ->
            val stored = config.storage.read(storageKey(path)) ?: return@forEach
            val value = runCatching { WeftJson.parseToJsonElement(stored).toValue() }.getOrElse { return@forEach }
            stateFlow.update { it.copy(data = it.data.withPath(path, value).asMap()) }
        }
        val vault = config.device.secureStorage
        if (vault == null) { if (documentFlow.value.secure.isNotEmpty()) report("Secure values are not kept: WeftConfig.device has no secureStorage"); return }
        documentFlow.value.secure.map(StatePath::parse).forEach { path ->
            // The key can be gone, for example after a backup was put on another phone. Then the person signs in again.
            val stored = try { vault.read(storageKey(path)) } catch (e: CancellationException) { throw e } catch (e: Exception) { report("$path could not be read", cause = e); null } ?: return@forEach
            val value = runCatching { WeftJson.parseToJsonElement(stored).toValue() }.getOrElse { return@forEach }
            stateFlow.update { it.copy(data = it.data.withPath(path, value).asMap()) }
        }
    }

    /** Masks any value currently stored under a `sensitive` path, wherever it was copied to. */
    public fun redact(value: Any?): Any? {
        val secrets = mutableSetOf<String>()
        fun collect(v: Any?) { when (v) { is Map<*, *> -> v.values.forEach(::collect); is List<*> -> v.forEach(::collect); null, is Boolean -> Unit; else -> v.asText().takeIf { it.length >= 3 }?.let(secrets::add) } }
        documentFlow.value.let { it.sensitive + it.secure }.forEach { collect(stateFlow.value.data.getPath(StatePath.parse(it))) }
        if (secrets.isEmpty()) return value
        val ordered = secrets.sortedByDescending { it.length }
        fun mask(v: Any?): Any? = when (v) {
            is Map<*, *> -> v.entries.associate { it.key.toString() to mask(it.value) }
            is List<*> -> v.map(::mask)
            is String -> ordered.fold(v) { s, secret -> s.replace(secret, "•••") }
            is Double -> if (v.asText() in secrets) "•••" else v
            else -> v
        }
        return mask(value)
    }

    // ---- Actions ----

    /** Runs a chain from UI code. Failures reach [WeftConfig.onProblem]. */
    public fun dispatch(actions: List<Action>, locals: Map<String, Any?> = emptyMap()): Job =
        if (actions.isEmpty()) Job().apply { complete() } else sessionScope.launch { run(actions, locals) }

    /** Runs a chain and returns the last action's result, or null when it failed. */
    public suspend fun run(actions: List<Action>, locals: Map<String, Any?> = emptyMap()): Any? = guard {
        ActionContext(this, locals).run(actions)
    }

    private suspend fun guard(block: suspend () -> Any?): Any? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        report("Action failed: ${e.message}", cause = e)
        null
    }

    /** What `catch` can read as `error`. `body` is what the server answered, so a screen can show its messages. */
    private fun details(e: Exception, unknown: String): Map<String, Any?> = mapOf("message" to (e.message ?: unknown), "offline" to (e is OfflineException), "status" to (e as? HttpException)?.status?.toDouble(),
        "body" to (e as? HttpException)?.body?.let { text -> runCatching { WeftJson.parseToJsonElement(text).toValue() }.getOrElse { text } })

    internal suspend fun execute(action: Action, context: ActionContext): Any? {
        if (action.condition != null && !scope(context.locals).test(action.condition)) return null
        val handler = config.handlers[action.type] ?: throw WeftException("Unknown action '${action.type}'")
        if (action.type != ANSWER && config.policy.allowedActions?.contains(action.type) == false) throw PolicyException("Action '${action.type}' is not allowed")
        trace("action", action.type)
        val own = ActionContext(this, context.locals, action, context.journal, context.token, context.depth + 1)
        if (own.depth > 50) throw LimitException("Actions are nested too deeply")
        try {
            val result = try {
                handler.run(own)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (action.catch.isEmpty()) throw e
                val error = details(e, "Unknown error")
                return own.with(mapOf("error" to error)).run(action.catch)
            }
            return if (action.then.isEmpty()) result else own.with(mapOf("result" to result)).run(action.then)
        } finally {
            if (action.finally.isNotEmpty()) own.run(action.finally)
        }
    }

    internal fun debounce(key: String, ms: Long, block: suspend () -> Unit) {
        debounces.remove(key)?.cancel()
        debounces[key] = sessionScope.launch { delay(ms); guard { block() } }
    }

    internal fun throttle(key: String, ms: Long): Boolean {
        val now = config.clock()
        if (now - (throttles[key] ?: return true.also { throttles[key] = now }) < ms) return false
        throttles[key] = now
        return true
    }

    // ---- State machines ----

    public fun send(machine: String, event: String, payload: Map<String, Any?> = emptyMap()): Job =
        sessionScope.launch { guard { transition(machine, event, ActionContext(this@WeftSession, mapOf("event" to normalize(payload)))) } }

    internal suspend fun transition(machine: String, event: String, context: ActionContext): Boolean {
        val spec = documentFlow.value.machines[machine] ?: throw WeftException("Unknown state machine '$machine'")
        val current = stateFlow.value.machines[machine] ?: spec.initial
        val chosen = spec.states[current]?.on?.get(event)?.firstOrNull { it.condition == null || scope(context.locals).test(it.condition) }
        if (chosen == null) { trace("machine", "$machine ignored $event in $current"); return false }
        moveTo(machine, spec, chosen.target, chosen.actions, context)
        return true
    }

    private suspend fun moveTo(machine: String, spec: MachineSpec, target: String, actions: List<Action>, context: ActionContext) {
        if (target !in spec.states) throw WeftException("State machine '$machine' has no state '$target'")
        val current = stateFlow.value.machines[machine] ?: spec.initial
        timeouts.remove(machine)?.cancel()
        // The new state is visible before any action runs, so a second tap cannot fire the same transition twice.
        stateFlow.update { it.copy(machines = it.machines + (machine to target)) }
        trace("machine", "$machine: $current -> $target")
        watchers()
        context.run(spec.states[current]?.exit.orEmpty())
        context.run(actions)
        enter(machine, spec, target, context)
    }

    private suspend fun enter(machine: String, spec: MachineSpec, state: String, context: ActionContext) {
        val entered = spec.states[state] ?: return
        if (stateFlow.value.machines[machine] != state) return
        entered.after?.let { timeout ->
            timeouts[machine] = sessionScope.launch {
                delay(timeout.ms)
                // Detach first: moveTo cancels the pending timeout, which would be this very job.
                timeouts.remove(machine)
                guard { moveTo(machine, spec, timeout.target, emptyList(), ActionContext(this@WeftSession)) }
            }
        }
        context.run(entered.entry)
    }

    // ---- Watchers and timers ----

    /** Fires watchers whose expression changed to a new truthy value. */
    private fun watchers(prime: Boolean = false) {
        if (!started) return
        documentFlow.value.watch.forEach { w ->
            val value = try { scope().let { if ("{{" in w.expression) it.resolve(w.expression) else it.eval(w.expression) } }
            catch (e: WeftException) { report("Watcher failed: ${e.message}", cause = e); return@forEach }
            val changed = watched[w] != value
            watched[w] = value
            if (prime || !changed || !value.asBool()) return@forEach
            val now = config.clock()
            watcherRuns.addLast(now)
            while (watcherRuns.isNotEmpty() && now - watcherRuns.first() > 1_000) watcherRuns.removeFirst()
            if (watcherRuns.size > 100) { report("Watchers are firing in a loop; skipped \"${w.expression}\""); return@forEach }
            dispatch(w.actions, mapOf("value" to value))
        }
    }

    public fun startTimer(name: String) {
        val spec = documentFlow.value.timers[name] ?: return report("Unknown timer '$name'")
        stopTimer(name)
        timers[name] = sessionScope.launch {
            var tick = 0
            while (spec.times == null || tick < spec.times) {
                delay(spec.everyMs.coerceAtLeast(config.policy.minTimerMs))
                tick++
                run(spec.actions, mapOf("tick" to tick.toDouble()))
            }
        }
    }

    public fun stopTimer(name: String) { timers.remove(name)?.cancel() }

    // ---- Network ----

    internal suspend fun request(request: HttpRequest, retries: Int = 0, timeoutMs: Long = 30_000, queueOffline: Boolean = false): Any? {
        val url = config.policy.resolveRequestUrl(request.url, config.baseUrl)
        val mutation = request.method.uppercase() !in setOf("GET", "HEAD")
        // One key for every attempt, including a later replay from the queue.
        val headers = if (mutation) mapOf(OfflineQueue.IDEMPOTENCY_HEADER to randomId()) + request.headers else request.headers
        val resolved = request.copy(url = url, headers = headers, method = request.method.uppercase())
        var attempt = 0
        while (true) {
            try {
                val response = withTimeoutOrNull(timeoutMs) { config.transport.send(resolved) } ?: throw OfflineException("The request timed out")
                if (response.isSuccess) return runCatching { WeftJson.parseToJsonElement(response.body).toValue() }.getOrElse { response.body }
                if (response.status < 500 && response.status !in OfflineQueue.RETRYABLE || attempt >= retries) throw HttpException(response.status, response.body)
            } catch (e: OfflineException) {
                if (attempt >= retries) {
                    if (!queueOffline || !mutation) throw e
                    val content = listOf(resolved.url, resolved.body) + resolved.headers.values
                    if (redact(content) != content) throw WeftException("Refusing to store a request that contains sensitive values")
                    val pending = config.queue.enqueue(resolved)
                    trace("network", "queued ${resolved.method} ${resolved.url}")
                    return mapOf("queued" to true, "id" to pending.id)
                }
            }
            attempt++
            delay(250L shl attempt.coerceAtMost(6))
        }
    }

    /** Loads or reloads a data source. */
    public fun load(name: String): Job = sessionScope.launch { loadNow(name) }

    internal suspend fun loadNow(name: String) {
        val source = documentFlow.value.sources[name] ?: return report("Unknown source '$name'")
        fun status(loading: Boolean, error: String?, loaded: Boolean) = stateFlow.update {
            it.copy(sources = it.sources + (name to mapOf("loading" to loading, "error" to error, "loaded" to loaded)))
        }
        var hadData = stateFlow.value.sources[name]?.get("loaded") == true
        try {
            val s = scope()
            val request = HttpRequest(s.resolve(source.url).asText(), source.method, source.headers.mapValues { s.resolve(it.value).asText() }, source.body?.let { s.resolve(it.toValue()).toJson().toString() })
            // Another person on this phone must not see the last one's answer, so the headers and the user are part of the name.
            val slot = source.cacheMs?.let { "weft.cache.${documentFlow.value.id}.$name" }; val asked = "${config.userId} ${request.method} ${request.url} ${request.headers} ${request.body}".hashCode().toString()
            if (slot != null && !hadData) config.storage.read(slot)?.let { runCatching { WeftJson.parseToJsonElement(it).toValue().asMap() }.getOrNull() }?.takeIf { it["asked"] == asked }?.let { kept ->
                write(StatePath.parse(source.into ?: name), kept["value"], null); hadData = true
                if (config.clock() - (kept["at"].asNumber() ?: 0.0) < source.cacheMs) return status(false, null, true)
            }
            status(true, null, hadData)
            val result = request(request, retries = if (request.method.equals("GET", ignoreCase = true)) 2 else 0)
            status(false, null, true)
            write(StatePath.parse(source.into ?: name), result, null)
            if (slot != null && redact(result) == result) config.storage.write(slot, mapOf("asked" to asked, "at" to config.clock().toDouble(), "value" to result).toJson().toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status(false, e.message ?: "Failed to load", hadData)
            report("Source '$name' failed: ${e.message}", cause = e)
        }
    }

    internal suspend fun clearCache(name: String?) { documentFlow.value.sources.filter { (n, s) -> s.cacheMs != null && (name == null || n == name) }.keys.forEach { config.storage.write("weft.cache.${documentFlow.value.id}.$it", null) } }

    private val pages = mutableMapOf<String, Job>()
    /** Loads the next page behind the ones that are there. A second call waits for nothing: while a page loads, it does nothing. */
    internal suspend fun loadPage(c: ActionContext): Any? {
        val into = StatePath.parse(c.required("into")); val key = into.toString(); val reset = c.arg("reset").asBool()
        if (pages[key]?.isActive == true) { if (!reset) return null; pages.remove(key)?.cancelAndJoin() }
        val old = if (reset) emptyMap() else stateFlow.value.data.getPath(into).asMap(); if (old["end"].asBool()) return null
        val job = currentCoroutineContext()[Job]?.also { pages[key] = it }
        fun show(vararg now: Pair<String, Any?>) = write(into, stateFlow.value.data.getPath(into).asMap() + now, null)
        if (reset) write(into, mapOf("items" to stateFlow.value.data.getPath(into).asMap()["items"].asList(), "refreshing" to true, "loading" to true, "error" to null, "end" to false), null) else show("loading" to true, "error" to null)
        try {
            val page = old["page"].asNumber() ?: 0.0; val given = old["next"]
            val request = HttpRequest(scope(c.locals + mapOf("next" to given, "page" to page + 1)).resolve(c.action.args["url"]?.toValue()).asText(), headers = c.arg("headers").asMap().mapValues { it.value.asText() })
            val answer = request(request, retries = 2)
            fun at(name: String, or: String) = c.text(name).ifEmpty { or }.let { if (answer is List<*>) null else answer.asMap().getPath(StatePath.parse(it)) }
            val items = if (answer is List<*>) answer else at("items", "items").asList(); val next = at("next", "next"); val size = c.number("size")
            // The end is where the server names no next page, or sends fewer than a full one.
            val end = items.isEmpty() || (if (size != null) items.size < size else next == null || next == "" || next == false)
            // The same item can be on two pages when something new came in at the top.
            val by = c.text("key").ifEmpty { "id" }; val before = if (reset) emptyList() else old["items"].asList(); val known = before.mapNotNullTo(mutableSetOf()) { it.asMap()[by] }
            val all = before + items.filter { i -> val k = (i as? Map<*, *>)?.get(by); k == null || known.add(k) }
            write(into, mapOf("items" to all, "next" to next, "page" to page + 1, "loading" to false, "refreshing" to false, "error" to null, "end" to end), null); return items
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { show("loading" to false, "refreshing" to false, "error" to (e.message ?: "Failed to load")); throw e }
        finally { if (pages[key] === job) pages.remove(key) }
    }

    // ---- Uploads ----

    private companion object { const val STALLED_UPLOAD_MS = 60_000L; const val SILENT_UPLOAD_MS = 600_000L }

    private class Upload(val file: PickedFile, val target: UploadTarget, val onChange: List<Action>, val onError: List<Action>, val locals: Map<String, Any?>) { val id = randomId(); var job: Job? = null }
    private val uploads = mutableMapOf<String, Upload>()

    /**
     * Sends [file] and writes the server's answer to [path]. Until then the path is null, so a `required` rule holds the form back. How far it
     * is can be read from `uploads` in expressions. The upload goes on when its input scrolls away, and stops when the screen closes.
     *
     * Without a network and with [UploadTarget.offline], the file is queued and the path gets `{"queued": true, "id": …}`. The id is the
     * `Idempotency-Key` that the file will be sent with. The queue keeps its order, so a form that is queued later can refer to it.
     */
    public fun upload(path: String, file: PickedFile, target: UploadTarget, onChange: List<Action> = emptyList(), onError: List<Action> = emptyList(), locals: Map<String, Any?> = emptyMap()) {
        val at = StatePath.parse(path)
        removeUpload(path)
        val upload = Upload(file, target, onChange, onError, locals)
        uploads[at.toString()] = upload
        send(at, upload)
    }

    /** Tries a failed upload again. */
    public fun retryUpload(path: String) { val at = StatePath.parse(path); uploads[at.toString()]?.let { if (it.job?.isActive != true) send(at, it) } }

    /** Stops an upload if it is running, and empties the path. */
    public fun removeUpload(path: String) {
        val at = StatePath.parse(path)
        val old = uploads.remove(at.toString()); old?.job?.cancel()
        // After a restart, the queued file is known only by the id in the state.
        val id = old?.id ?: stateFlow.value.data.getPath(at).asMap().let { v -> v["id"]?.asText()?.takeIf { v["queued"] == true } }
        if (id != null) sessionScope.launch { config.queue.remove(id) }
        stateFlow.update { it.copy(uploads = it.uploads - at.toString(), errors = it.errors - at.toString()) }
        write(at, null, null)
    }

    /** Gives up when nothing moves any more, since a large file may rightly take longer than any fixed limit. */
    private suspend fun deliver(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit): HttpResponse = coroutineScope {
        val moved = MutableStateFlow(-1f)
        val answer = async { config.transport.upload(request, file, field) { if (moved.value < it) { moved.value = it } } }
        val shown = launch { moved.collect { if (it >= 0) onProgress(it) } }
        // Not every platform reports progress. Without it, only a long silence means something.
        val watch = launch { moved.collectLatest { delay(if (it < 0) SILENT_UPLOAD_MS else STALLED_UPLOAD_MS); answer.cancel(Stalled()) } }
        try { answer.await() } catch (_: Stalled) { throw OfflineException("The server stopped responding") } finally { shown.cancel(); watch.cancel() }
    }
    private class Stalled : CancellationException("stalled")

    private fun send(at: StatePath, upload: Upload) {
        val key = at.toString(); val file = upload.file; val target = upload.target
        var shown = -1
        fun status(status: String, progress: Float, error: String? = null) {
            // An answer can arrive after the user picked another file.
            if (uploads[key] !== upload) return
            val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
            if (status == "uploading" && percent == shown) return
            shown = percent
            stateFlow.update { it.copy(uploads = it.uploads + (key to mapOf("name" to file.name, "size" to file.size.toDouble(), "type" to file.type, "status" to status, "progress" to percent / 100.0, "error" to error))) }
            if (status != "uploading" || percent == 0) watchers()
        }
        suspend fun failed(e: Exception) {
            status("error", 0f, redact(e.message ?: "The upload failed").asText())
            if (e !is OfflineException) report("Upload to '${target.url}' failed: ${e.message}", cause = e)
            run(upload.onError, upload.locals + ("error" to details(e, "The upload failed")))
        }
        suspend fun answered(response: HttpResponse) {
            if (!response.isSuccess) return failed(HttpException(response.status, response.body))
            val value = runCatching { WeftJson.parseToJsonElement(response.body).toValue() }.getOrElse { response.body }.takeUnless { it == null || it == "" } ?: true
            status("done", 1f); trace("network", "uploaded $key")
            if (uploads[key] === upload) { write(at, value, null); run(upload.onChange, upload.locals + ("value" to value)) }
        }
        status("uploading", 0f)
        upload.job = sessionScope.launch {
            try {
                val max = minOf(target.maxBytes ?: Long.MAX_VALUE, config.policy.maxUploadBytes)
                // What the user can fix is shown to them and is not a problem of the screen.
                val refusal = if (!file.matches(target.accept)) "This kind of file is not accepted" else if (file.size > max) "The file is larger than ${fileSize(max)}" else null
                if (refusal != null) { status("error", 0f, refusal); run(upload.onError, upload.locals + ("error" to mapOf("message" to refusal, "offline" to false, "status" to null))); return@launch }
                val request = HttpRequest(config.policy.resolveRequestUrl(target.url, config.baseUrl), "POST", mapOf(OfflineQueue.IDEMPOTENCY_HEADER to upload.id))
                val response = try { deliver(request, file, target.field) { status("uploading", it) } } catch (e: OfflineException) {
                    if (!target.offline) throw e
                    if (isSensitive(at)) throw WeftException("Refusing to store a sensitive file")
                    // Listening starts first, or a queue that empties at once would go unnoticed.
                    val settled = async(start = CoroutineStart.UNDISPATCHED) { config.queue.settled.first { it.id == upload.id } }
                    try { config.queue.enqueue(request, file, target.field) } catch (e: Exception) { settled.cancel(); throw e }
                    status("queued", 0f); trace("network", "queued $key")
                    val value = mapOf("queued" to true, "id" to upload.id)
                    write(at, value, null); launch { run(upload.onChange, upload.locals + ("value" to value)) }
                    settled.await().response ?: throw WeftException("The file could not be sent")
                }
                answered(response)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (uploads[key] === upload) { write(at, null, null); failed(e) }
            }
        }
    }

    // ---- Validation ----

    /** Validates bound inputs under [formId], or the whole screen, and publishes the messages. */
    public fun validate(formId: String? = null): Boolean {
        val found = mutableMapOf<String, String>()
        val checked = mutableSetOf<String>()
        var firstId: String? = null
        fun visit(node: ResolvedNode, inside: Boolean) {
            val active = inside || node.source.id == formId
            val path = node.props["bind"]?.asText()
            if (active && path != null) {
                val key = StatePath.parse(path).toString()
                checked += key
                Validation.firstError(node.source.props["rules"].let { it?.toValue() }.asList(), get(path), scope(node.locals))?.let { found[key] = it; if (firstId == null) firstId = node.source.id }
            }
            (node.children + node.slots.values).forEach { visit(it, active) }
        }
        TreeResolver(this).resolve(documentFlow.value.root)?.let { visit(it, formId == null) }
        stateFlow.update { it.copy(errors = it.errors - checked + found) }
        // Takes the user to the first problem, which may be off screen.
        firstId?.let { command(UiCommand.Focus(it)) }
        trace("validate", if (found.isEmpty()) "ok" else "${found.size} invalid")
        return found.isEmpty()
    }

    // ---- Overlays, analytics, diagnostics ----

    private val commandFlow = MutableSharedFlow<UiCommand>(extraBufferCapacity = 16)
    /** For renderers: things to do once, rather than state to show. */
    public val commands: SharedFlow<UiCommand> get() = commandFlow
    internal fun command(c: UiCommand) { commandFlow.tryEmit(c); trace("ui", c.toString().take(120)) }

    /** Shows messages the server found, on top of the client's own rules. */
    public fun setErrors(errors: Map<String, String>) {
        stateFlow.update { s ->
            val next = errors.mapKeys { StatePath.parse(it.key).toString() }
            s.copy(errors = (s.errors + next).filterValues { it.isNotEmpty() })
        }
    }
    public fun clearErrors() { stateFlow.update { it.copy(errors = emptyMap()) } }

    private var question: CompletableDeferred<Boolean>? = null

    /** Asks a yes-or-no question. Closing the dialog any other way counts as no. */
    public suspend fun confirm(title: String, text: String = "", ok: String = "OK", cancel: String = "Cancel", danger: Boolean = false): Boolean {
        fun node(type: String, props: Map<String, Any?>, children: List<Node> = emptyList(), click: Boolean? = null) =
            Node(type, props = props.filterValues { it != null }.toJson() as JsonObject, children = children, on = click?.let { mapOf("click" to listOf(Action(ANSWER, mapOf("value" to it).toJson() as JsonObject))) }.orEmpty())
        // The text was already resolved, so it must not be read as a template again.
        val locals = mapOf("title" to title, "text" to text, "ok" to ok, "cancel" to cancel)
        val content = node("column", mapOf("spacing" to 16), listOfNotNull(
            node("text", mapOf("text" to "{{title}}", "style" to "titleLarge")),
            if (text.isEmpty()) null else node("text", mapOf("text" to "{{text}}")),
            node("flowRow", mapOf("spacing" to 8), listOf(
                node("button", mapOf("text" to "{{cancel}}", "style" to "text"), click = false),
                node("button", mapOf("text" to "{{ok}}", "color" to if (danger) "error" else null, "contentColor" to if (danger) "onError" else null), click = true),
            )),
        ))
        val answer = CompletableDeferred<Boolean>()
        show(Overlay("dialog", content, locals, true))
        question = answer
        return answer.await()
    }

    internal fun answer(yes: Boolean) { val q = question; question = null; q?.complete(yes); show(null) }

    public fun show(overlay: Overlay?) {
        question?.complete(false); question = null
        stateFlow.update { it.copy(overlay = overlay) }; trace("overlay", overlay?.kind ?: "dismissed") }

    internal fun toast(text: String, label: String?, onAction: List<Action>, locals: Map<String, Any?>, kind: String? = null, durationMs: Long? = null, top: Boolean = false) {
        stateFlow.update { it.copy(message = Message(++messageId, text, label, onAction, locals, kind, durationMs, top)) }
    }

    public fun consumeMessage(id: Long) { stateFlow.update { if (it.message?.id == id) it.copy(message = null) else it } }

    public fun track(event: String, params: Map<String, Any?> = emptyMap()) {
        val doc = documentFlow.value
        config.analytics(AnalyticsEvent(event, redact(params).asMap(), doc.id, doc.revision))
        trace("track", event)
    }

    /** Called by the renderer once a node met its visibility rule. */
    public fun impression(key: String, tracking: Tracking, locals: Map<String, Any?>) {
        if (tracking.once && !seen.add("$key:${tracking.event}")) return
        track(tracking.event, try { scope(locals).resolve(tracking.params.toValue()).asMap() } catch (e: WeftException) { report("Tracking failed: ${e.message}", cause = e); emptyMap() })
    }

    public fun report(message: String, nodeId: String? = null, cause: Throwable? = null) {
        val safe = redact(message).asText()
        trace("problem", safe)
        config.onProblem(documentFlow.value.let { Problem(safe, nodeId, cause, it.id, it.revision) })
    }

    internal fun trace(kind: String, label: String) { config.recorder?.record(config.clock(), kind, label, stateFlow.value) }

    /** Time travel: shows an earlier state without running any side effect. */
    public fun restore(state: SessionState) { stateFlow.value = state }

    // ---- Live updates ----

    /** Applies a server patch while keeping what the user typed. Throws [PatchException] when a full reload is needed. */
    public fun apply(patch: Patch) {
        val current = documentFlow.value
        swap(patch.applyTo(current).also(config.limits::check))
        patch.ops.filterIsInstance<PatchOp.State>().forEach { write(StatePath.parse(it.path), it.value.toValue(), null) }
        trace("patch", "${patch.ops.size} operations")
    }

    /** Replaces all state, for protocols where the server owns it. Not undoable. */
    public fun replaceData(data: Map<String, Any?>) {
        stateFlow.update { it.copy(data = normalize(data).asMap()) }
        trace("state", "replaced")
        watchers()
    }

    /** Hot-swaps the document. Values the user changed stay; values nobody touched take the server's new ones. */
    public fun replace(document: Document) {
        config.limits.check(document)
        swap(document)
        trace("document", "revision ${document.revision}")
    }

    private fun merge(before: Any?, after: Any?, current: Any?): Any? = when {
        current == before -> after
        after is Map<*, *> && current is Map<*, *> -> after + current.mapValues { (k, v) -> if (k in after) merge((before as? Map<*, *>)?.get(k), after[k], v) else v }
        else -> current
    }

    private fun swap(next: Document) {
        val previous = documentFlow.value
        documentFlow.value = next
        stateFlow.update { s ->
            s.copy(
                data = merge(previous.state.toValue(), next.state.toValue(), s.data).asMap(),
                machines = next.machines.mapValues { (name, spec) -> s.machines[name]?.takeIf { it in spec.states } ?: spec.initial },
            )
        }
        if (!started) return
        (previous.timers.keys - next.timers.keys).forEach(::stopTimer)
        next.timers.filter { (name, spec) -> spec.autoStart && previous.timers[name] != spec }.keys.forEach(::startTimer)
        next.sources.filter { (name, spec) -> spec.auto && previous.sources[name] != spec && (spec.condition == null || check(spec.condition)) }.keys.forEach { load(it) }
        watched.keys.retainAll(next.watch.toSet())
        watchers()
    }
}

public class HttpException(public val status: Int, public val body: String) : WeftException("The server answered $status")

internal object Validation {
    /** Returns the first failing rule's message. Empty optional fields pass every rule except `required`. */
    fun firstError(rules: List<Any?>, value: Any?, scope: Scope): String? {
        for (raw in rules) {
            val rule = raw.asMap()
            val name = rule["rule"].asText()
            val empty = value == null || value == "" || value == false || value == emptyList<Any?>()
            val limit = scope.resolve(rule["value"])
            val expression = rule["expr"] as? String
            val ok = when {
                expression != null -> scope.with(mapOf("value" to value)).test(expression)
                name == "required" -> !empty && value.asText().isNotBlank()
                empty -> true
                else -> when (name) {
                    "email" -> isEmail(value.asText())
                    "url" -> ParsedUrl.parse(value.asText()) != null
                    "number" -> value.asNumber() != null
                    "min" -> (value.asNumber() ?: Double.NEGATIVE_INFINITY) >= (limit.asNumber() ?: 0.0)
                    "max" -> (value.asNumber() ?: Double.POSITIVE_INFINITY) <= (limit.asNumber() ?: 0.0)
                    "minLength" -> value.asText().length >= (limit.asNumber() ?: 0.0)
                    "maxLength" -> value.asText().length <= (limit.asNumber() ?: 0.0)
                    "pattern" -> value.asText().length <= SafePattern.MAX_TEXT && SafePattern.of(limit.asText()).containsMatchIn(value.asText())
                    "digits" -> value.asText().all { it in '0'..'9' }
                    "luhn" -> luhn(value.asText())
                    "equals" -> value == limit
                    "oneOf" -> value in limit.asList()
                    else -> throw WeftException("Unknown validation rule '$name'")
                }
            }
            if (!ok) return scope.resolve(rule["message"])?.asText() ?: DEFAULTS[name] ?: "Invalid value"
        }
        return null
    }

    private fun luhn(text: String): Boolean {
        val digits = text.filter { it != ' ' && it != '-' }
        if (digits.length < 12 || digits.any { it !in '0'..'9' }) return false
        return digits.reversed().mapIndexed { i, c -> (c - '0').let { d -> if (i % 2 == 1) (d * 2).let { if (it > 9) it - 9 else it } else d } }.sum() % 10 == 0
    }

    private val DEFAULTS = mapOf("required" to "This field is required", "email" to "Enter a valid email", "url" to "Enter a valid link", "number" to "Enter a number")
}

/** A node with conditions, repeats, templates and expressions already applied. */
public class ResolvedNode(
    public val source: Node,
    public val key: String,
    public val props: Map<String, Any?>,
    public val modifier: Map<String, Any?>,
    public val children: List<ResolvedNode>,
    public val slots: Map<String, ResolvedNode>,
    public val locals: Map<String, Any?>,
) {
    public val type: String get() = source.type
    public fun text(name: String): String = props[name].asText()
}

/** Content handed to a template through its `slot` node. */
public data class SlotContent(val nodes: List<Node>, val locals: Map<String, Any?>)

/** One child after `if`, `repeat`, `use` and `slot` were applied. */
public data class Expanded(val node: Node, val locals: Map<String, Any?>, val key: String)

/** Turns a node's structure into concrete children. Shared by every renderer, so they cannot drift apart. */
public class TreeResolver(private val session: WeftSession) {
    public fun expand(nodes: List<Node>, locals: Map<String, Any?>, prefix: String, depth: Int = 0): List<Expanded> {
        if (depth > 40) throw LimitException("Templates are nested too deeply")
        val seen = mutableSetOf<String>()
        return nodes.flatMapIndexed { i, node ->
            expandOne(node, locals, "$prefix/${node.id ?: i}", depth)
        }.map { e ->
            // Lazy lists crash on duplicate keys, and the server controls keys, so make them unique here.
            var key = e.key; var n = 1
            while (!seen.add(key)) key = "${e.key}~${n++}"
            if (key == e.key) e else e.copy(key = key)
        }
    }

    private fun expandOne(node: Node, locals: Map<String, Any?>, key: String, depth: Int): List<Expanded> {
        val repeat = node.repeat
        if (repeat != null) {
            val items = session.evaluate(repeat.items.removeSurrounding("{{", "}}"), locals).asList()
            if (items.size > session.config.limits.maxRepeatItems) throw LimitException("Repeat has more than ${session.config.limits.maxRepeatItems} items")
            val single = node.copy(repeat = null)
            return items.flatMapIndexed { i, item ->
                val bound = locals + mapOf(repeat.name to item, "index" to i.toDouble(), repeat.name + "Index" to i.toDouble())
                val itemKey = repeat.key?.let { session.evaluate(it.removeSurrounding("{{", "}}"), bound).asText() } ?: i.toString()
                expandOne(single, bound, "$key[$itemKey]", depth)
            }
        }
        // An animated node stays in the tree so the renderer can play its exit.
        if (node.condition != null && node.animate == null && !session.check(node.condition, locals)) return emptyList()
        return when (node.type) {
            "use" -> {
                val scope = session.scope(locals)
                val name = scope.resolve(node.props["template"]?.toValue()).asText()
                val template = session.document.value.templates[name] ?: throw WeftException("Unknown template '$name'")
                val params = scope.resolve(node.props["with"]?.toValue()).asMap()
                expand(listOf(template), params + ("\$slot" to SlotContent(node.children, locals)), key, depth + 1)
            }
            "slot" -> (locals["\$slot"] as? SlotContent)?.let { expand(it.nodes, it.locals, key, depth + 1) } ?: expand(node.children, locals, key, depth + 1)
            "fragment" -> expand(node.children, locals, key, depth + 1)
            "switch" -> {
                val value = session.scope(locals).resolve(node.props["value"]?.toValue()).asText()
                listOfNotNull(node.slots[value] ?: node.slots["default"]).let { expand(it, locals, "$key:$value", depth + 1) }
            }
            else -> listOf(Expanded(node, locals, key))
        }
    }

    public fun props(node: Node, locals: Map<String, Any?>): Map<String, Any?> = resolve(node, locals, node.props) { it.props }
    public fun modifier(node: Node, locals: Map<String, Any?>): Map<String, Any?> = resolve(node, locals, node.modifier) { it.modifier }

    private fun resolve(node: Node, locals: Map<String, Any?>, base: JsonObject, pick: (Override) -> JsonObject): Map<String, Any?> {
        val width = session.env.value["width"].asText()
        // `expanded` falls back to `medium`, so one override covers every large screen.
        val override = node.adaptive[width] ?: if (width == "expanded") node.adaptive["medium"] else null
        // What a platform wants wins over what a size wants.
        val platform = node.adaptive[session.env.value["platform"].asText()]
        val merged = JsonObject(base + override?.let(pick).orEmpty() + platform?.let(pick).orEmpty())
        val scope = session.scope(locals)
        return merged.entries.associate { (k, v) -> k to if (k in RAW) v.toValue() else scope.resolve(v.toValue()) }
    }

    public fun resolve(node: Node, locals: Map<String, Any?> = emptyMap()): ResolvedNode? =
        expand(listOf(node), locals, "").firstOrNull()?.let { build(it, 0) }

    private fun build(e: Expanded, depth: Int): ResolvedNode? {
        if (depth > 200) throw LimitException("Tree is nested too deeply")
        if (e.node.condition != null && !session.check(e.node.condition, e.locals)) return null
        return ResolvedNode(
            e.node, e.key, props(e.node, e.locals), modifier(e.node, e.locals),
            expand(e.node.children, e.locals, e.key).mapNotNull { build(it, depth + 1) },
            e.node.slots.mapNotNull { (name, n) -> expand(listOf(n), e.locals, "${e.key}@$name").firstOrNull()?.let { build(it, depth + 1) }?.let { name to it } }.toMap(),
            e.locals,
        )
    }

    private companion object {
        /** Evaluated later with extra names in scope. */
        val RAW = setOf("rules")
    }
}
