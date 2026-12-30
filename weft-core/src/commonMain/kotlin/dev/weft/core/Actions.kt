package dev.weft.core

import kotlinx.coroutines.*

public fun interface ActionHandler {
    /** The return value is bound to `result` in the action's `then` chain. Throw to run `catch`. */
    public suspend fun run(context: ActionContext): Any?
}

internal class Write(val path: StatePath, val old: Any?, val new: Any?)

public class ActionContext internal constructor(
    public val session: WeftSession,
    public val locals: Map<String, Any?> = emptyMap(),
    public val action: Action = Action(""),
    internal val journal: MutableList<Write>? = null,
    internal val token: Any = Any(),
    internal val depth: Int = 0,
) {
    /** An argument with its expressions evaluated now, against the current state. */
    public fun arg(name: String): Any? = action.args[name]?.let { session.scope(locals).resolve(it.toValue()) }
    public fun text(name: String): String = arg(name).asText()
    public fun number(name: String): Double? = arg(name).asNumber()
    public fun required(name: String): String =
        text(name).ifEmpty { throw WeftException("Action '${action.type}' needs '$name'") }

    /** Nested actions, left unevaluated until they run. */
    public fun actions(name: String): List<Action> = action.args[name].decodeActions()

    public fun with(extra: Map<String, Any?>): ActionContext = ActionContext(session, locals + extra, action, journal, token, depth)
    internal fun recording(into: MutableList<Write>) = ActionContext(session, locals, action, into, token, depth)

    public suspend fun run(actions: List<Action>): Any? {
        var result: Any? = null
        for (a in actions) result = session.execute(a, this)
        return result
    }

    /** Writes state. All writes from one user gesture form a single undo step. */
    public fun write(path: StatePath, value: Any?) {
        val new = normalize(value)
        journal?.add(Write(path, session.state.value.data.getPath(path), new))
        session.write(path, new, token)
    }

    public fun read(path: StatePath): Any? = session.state.value.data.getPath(path)
}

internal val BuiltInActions: Map<String, ActionHandler> = buildMap {
    fun on(name: String, handler: ActionHandler) = put(name, handler)
    fun ActionContext.path() = StatePath.parse(required("path"))

    // State
    on("set") { c -> c.arg("value").also { c.write(c.path(), it) } }
    on("toggle") { c -> (!c.read(c.path()).asBool()).also { c.write(c.path(), it) } }
    on("increment") { c ->
        val next = (c.read(c.path()).asNumber() ?: 0.0) + (c.number("by") ?: 1.0)
        next.coerceAtLeast(c.number("min") ?: next).coerceAtMost(c.number("max") ?: Double.MAX_VALUE).also { c.write(c.path(), it) }
    }
    on("append") { c -> c.write(c.path(), c.read(c.path()).asList() + c.arg("value")) }
    on("insert") { c ->
        val list = c.read(c.path()).asList()
        val at = (c.number("index")?.toInt() ?: 0).coerceIn(0, list.size)
        c.write(c.path(), list.take(at) + c.arg("value") + list.drop(at))
    }
    // Removes by index, by value, or every item where the unevaluated `where` holds.
    on("remove") { c ->
        val list = c.read(c.path()).asList()
        val where = c.action.args["where"]?.toValue() as? String
        val index = c.number("index")?.toInt()
        c.write(c.path(), when {
            where != null -> list.filterIndexed { i, v -> !c.session.scope(c.locals + mapOf("it" to v, "index" to i.toDouble())).test(where) }
            index != null -> list.filterIndexed { i, _ -> i != index }
            else -> c.arg("value").let { v -> list.filter { it != v } }
        })
    }
    on("move") { c ->
        val list = c.read(c.path()).asList().toMutableList()
        val from = c.number("from")?.toInt() ?: -1
        val to = c.number("to")?.toInt() ?: -1
        if (from in list.indices && to in list.indices) { list.add(to, list.removeAt(from)); c.write(c.path(), list) }
    }
    on("toggleItem") { c ->
        val list = c.read(c.path()).asList(); val v = c.arg("value")
        c.write(c.path(), if (v in list) list - listOf(v).toSet() else list + v)
    }
    on("merge") { c -> c.write(c.path(), c.read(c.path()).asMap() + c.arg("value").asMap()) }
    on("reset") { c -> c.write(c.path(), c.session.document.value.state.toValue().getPath(c.path())) }
    on("undo") { c -> c.session.undo() }
    on("redo") { c -> c.session.redo() }

    // Control flow
    on("sequence") { c -> c.run(c.actions("actions")) }
    on("parallel") { c -> coroutineScope { c.actions("actions").map { async { c.run(listOf(it)) } }.awaitAll() } }
    on("when") { c ->
        val test = c.action.args["test"]?.toValue().asText()
        c.run(c.actions(if (c.session.scope(c.locals).test(test)) "do" else "else"))
    }
    on("forEach") { c ->
        c.arg("items").asList().also { if (it.size > 1_000) throw LimitException("forEach is limited to 1000 items") }
            .forEachIndexed { i, v -> c.with(mapOf("item" to v, "index" to i.toDouble())).run(c.actions("do")) }
    }
    on("delay") { c -> delay((c.number("ms") ?: 0.0).toLong().coerceIn(0, 600_000)) }
    on("debounce") { c -> c.session.debounce(c.text("key").ifEmpty { "default" }, (c.number("ms") ?: 300.0).toLong()) { c.run(c.actions("do")) } }
    on("throttle") { c -> if (c.session.throttle(c.text("key").ifEmpty { "default" }, (c.number("ms") ?: 1_000.0).toLong())) c.run(c.actions("do")) else null }
    on("retry") { c ->
        val times = (c.number("times") ?: 3.0).toInt().coerceIn(1, 10); var wait = (c.number("delayMs") ?: 500.0).toLong().coerceIn(0, 60_000)
        var attempt = 1
        while (true) {
            try { return@on c.with(mapOf("attempt" to attempt.toDouble())).run(c.actions("do")) }
            catch (e: CancellationException) { throw e }
            catch (e: PolicyException) { throw e }
            catch (e: Exception) { if (attempt++ >= times) throw e }
            delay(wait); wait = (wait * 2).coerceAtMost(60_000)
        }
        @Suppress("UNREACHABLE_CODE") null
    }
    on("fail") { c -> throw WeftException(c.text("message").ifEmpty { "Failed" }) }

    // Network
    on("request") { c ->
        val body = c.arg("body")
        val headers = c.arg("headers").asMap().mapValues { it.value.asText() }
        val request = HttpRequest(
            c.required("url"), c.text("method").ifEmpty { "GET" },
            if (body != null && headers.keys.none { it.equals("Content-Type", true) }) headers + ("Content-Type" to "application/json") else headers,
            body?.let { it as? String ?: it.toJson().toString() },
        )
        val result = c.session.request(
            request,
            retries = (c.number("retry")?.toInt() ?: 0).coerceIn(0, c.session.config.policy.maxRetries),
            timeoutMs = (c.number("timeoutMs") ?: 30_000.0).toLong().coerceIn(1, 300_000),
            queueOffline = c.text("offline") == "queue",
        )
        c.text("into").takeIf { it.isNotEmpty() }?.let { c.write(StatePath.parse(it), result) }
        result
    }
    // Shows the outcome immediately, then undoes exactly those writes if the server disagrees.
    on("optimistic") { c ->
        val journal = mutableListOf<Write>()
        c.recording(journal).run(c.actions("apply"))
        try {
            c.run(c.actions("commit"))
        } catch (e: Exception) {
            withContext(NonCancellable) {
                journal.asReversed().forEach { w ->
                    val now = c.session.state.value.data.getPath(w.path)
                    val a = w.old.asDelta(); val b = w.new.asDelta(); val n = now.asDelta()
                    when {
                        now == w.new -> c.session.write(w.path, w.old, c.token)
                        // Another change landed on the same counter meanwhile: take back only our share.
                        b != null && n != null && (a != null || w.old == null) -> c.session.write(w.path, n - (b - (a ?: 0.0)), c.token)
                        else -> c.session.trace("optimistic", "kept newer value at ${w.path}")
                    }
                }
                c.session.trace("optimistic", "rolled back ${journal.size} writes")
            }
            throw e
        }
    }
    on("load") { c -> c.session.loadNow(c.required("source")) }
    // One page after the other: `into` holds items, next, loading, error and end. A list calls it from endReached.
    on("loadPage") { c -> c.session.loadPage(c) }
    on("clearCache") { c -> c.session.clearCache(c.text("source").ifEmpty { null }) }
    on("flushQueue") { c -> c.session.config.queue.flush().let { mapOf("sent" to it.sent, "remaining" to it.remaining, "rejected" to it.rejected.size) }.let(::normalize) }

    // The device
    fun Purchase.toMap() = mapOf("product" to product, "status" to status.name.lowercase(), "token" to token)
    on("purchase") { c ->
        val bought = c.session.purchases().buy(c.required("product")).toMap(); c.text("into").takeIf { it.isNotEmpty() }?.let { c.write(StatePath.parse(it), bought - "token") }; bought
    }
    on("restorePurchases") { c ->
        val owned = c.session.purchases().owned().filter { it.status == Purchase.Status.Bought }.map { it.product }; c.text("into").takeIf { it.isNotEmpty() }?.let { c.write(StatePath.parse(it), owned) }; owned
    }
    on("loadProducts") { c ->
        val all = c.session.purchases().products(c.arg("products").asList().map { it.asText() }).map { mapOf("id" to it.id, "title" to it.title, "price" to it.price, "description" to it.description, "subscription" to it.subscription) }
        c.text("into").takeIf { it.isNotEmpty() }?.let { c.write(StatePath.parse(it), all) }; all
    }
    on("schedule") { c ->
        val now = c.session.config.clock(); val at = c.number("at")?.toLong() ?: (now + (c.number("inMs") ?: throw WeftException("Action 'schedule' needs 'at' or 'inMs'")).toLong())
        val task = ScheduledTask(c.required("id"), at, c.text("title"), c.text("text"), c.number("everyMs")?.toLong()?.coerceAtLeast(60_000), c.text("route").ifEmpty { null }, c.text("work").ifEmpty { null }, c.arg("exact").asBool(), c.arg("network").asBool(), c.arg("charging").asBool())
        if (task.work == null && task.title.isEmpty()) throw WeftException("Action 'schedule' needs 'title' or 'work'"); if (at <= now && task.everyMs == null) throw WeftException("This time is already over")
        c.session.scheduler().schedule(task); mapOf("id" to task.id, "at" to at.toDouble())
    }
    on("cancelSchedule") { c -> c.session.scheduler().cancel(c.required("id")) }

    // Logic
    on("send") { c -> c.session.transition(c.required("machine"), c.required("event"), c.with(mapOf("event" to c.arg("payload")))) }
    // Server-side validation: paths to messages. An empty message clears that field.
    on("setErrors") { c -> c.session.setErrors(c.arg("errors").asMap().mapValues { it.value.asText() }) }
    on("clearErrors") { c -> c.session.clearErrors() }
    on("validate") { c -> if (!c.session.validate(c.text("form").ifEmpty { null })) throw WeftException("Some fields need attention") else true }
    on("startTimer") { c -> c.session.startTimer(c.required("timer")) }
    on("stopTimer") { c -> c.session.stopTimer(c.required("timer")) }

    // Presentation
    on("toast") { c -> c.session.toast(c.text("text"), c.text("actionLabel").ifEmpty { null }, c.actions("onAction"), c.locals, c.text("kind").ifEmpty { null }, c.number("durationMs")?.takeIf { it.isFinite() }?.toLong()?.coerceIn(0, 60_000), c.text("position") == "top") }
    fun overlay(kind: String) = ActionHandler { c ->
        val template = c.text("template")
        val node = if (template.isNotEmpty()) c.session.document.value.templates[template] ?: throw WeftException("Unknown template '$template'")
        else c.action.args["content"]?.let { WeftJson.decodeFromJsonElement(Node.serializer(), it) } ?: throw WeftException("'$kind' needs 'template' or 'content'")
        c.session.show(Overlay(kind, node, c.locals + c.arg("with").asMap(), c.action.args["dismissible"]?.toValue() != false))
    }
    on("dialog", overlay("dialog"))
    on("sheet", overlay("sheet"))
    on("confirm") { c ->
        val yes = c.session.confirm(c.text("title"), c.text("text"), c.text("ok").ifEmpty { "OK" }, c.text("cancel").ifEmpty { "Cancel" }, c.arg("danger").asBool())
        c.run(c.actions(if (yes) "do" else "else"))
        yes
    }
    on(ANSWER) { c -> c.session.answer(c.arg("value").asBool()) }
    on("scrollTo") { c -> c.session.command(UiCommand.ScrollTo(c.required("id"))) }
    on("focus") { c -> c.session.command(UiCommand.Focus(c.required("id"))) }
    on("announce") { c -> c.session.command(UiCommand.Announce(c.required("text"))) }
    on("setTheme") { c -> c.session.config.setTheme(c.required("mode")) }
    on("setLocale") { c -> c.session.config.setLocale(c.required("locale")) }
    on("dismiss") { c -> c.session.show(null) }

    // Host
    suspend fun ActionContext.effect(e: Effect) = normalize(session.config.host.handle(e))
    on("navigate") { c -> c.effect(Effect.Navigate(c.required("route"), c.arg("params").asMap(), c.arg("replace").asBool())) }
    on("back") { c -> c.effect(Effect.Back) }
    on("popTo") { c -> c.effect(Effect.PopTo(c.required("route"))) }
    on("reload") { c -> c.effect(Effect.Reload) }
    on("prefetch") { c -> c.effect(Effect.Prefetch(c.required("route"), c.arg("params").asMap())) }
    on("openUrl") { c ->
        val url = c.required("url")
        val scheme = url.substringBefore(':', "").lowercase()
        if (scheme !in c.session.config.policy.openUrlSchemes) throw PolicyException("Links with scheme '$scheme' are not allowed")
        if (scheme == "https" || scheme == "http") ParsedUrl.parse(url) ?: throw PolicyException("Invalid URL")
        c.effect(Effect.OpenUrl(url))
    }
    on("copy") { c -> c.effect(Effect.Copy(c.text("text"))) }
    on("share") { c -> c.effect(Effect.Share(c.text("text"))) }
    on("haptic") { c -> c.effect(Effect.Haptic(c.text("kind").ifEmpty { "tap" })) }
    on("emit") { c -> c.effect(Effect.Emit(c.required("name"), c.arg("payload").asMap())) }
    on("track") { c -> c.session.track(c.required("event"), c.arg("params").asMap()) }
    on("log") { c -> c.session.trace("log", c.session.redact(c.text("message")).asText()) }
}

/** Internal to `confirm`; exempt from the allowlist so that allowing `confirm` is enough. */
internal const val ANSWER: String = "answer"

private fun Any?.asDelta(): Double? = this as? Double
