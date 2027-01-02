package playground

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import dev.weft.compose.*
import dev.weft.core.*
import dev.weft.server.SharedParts
import dev.weft.lottie.withLottie
import dev.weft.server.toKotlin
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*

/** What the preview can draw. It plays animations from the screen itself; like everything here, addresses are not loaded. */
internal val COMPONENTS = RendererRegistry.Default.withLottie { false }

/**
 * The open document and what it does. [log] receives a kind and a line of text; `state` replaces the previous one.
 * While [building], `edited` carries the whole new text and `selected` the form for the selected part, or nothing.
 */
class Playground(
    /** Loads a picture from an `https` address. Without it, those are placeholders: a shared link can hold anyone's screen. */
    picture: (suspend (url: String) -> ImageBitmap?)? = null,
    private val log: (kind: String, text: String) -> Unit,
) {
    private val images = pictureLoader(picture)
    var document by mutableStateOf<Document?>(null)
        private set
    var dark by mutableStateOf(false)
    /** The language the preview is in. */
    var locale by mutableStateOf("en")
    /** Room for the clock and the camera of the phone frame. */
    var statusBar by mutableStateOf(false)
    var previewPlatform by mutableStateOf("web")
    private var run by mutableStateOf(0)

    /** Checks [text]. A broken text keeps the last working screen. */
    fun edit(text: String): Checked = check(text).also {
        // Null while the text is broken, so the builder cannot overwrite what someone is in the middle of typing.
        json = if (it.document == null) null else Json.parseToJsonElement(text) as? JsonObject
        if (it.document != null) document = it.document
        if (open != null && it.document != null && sharedRoot(open!!).removePrefix("template:") !in it.document.templates) open = null
        if (building) select(selected)
    }

    /** Starts again from the document's own state. */
    fun restart() { run++ }

    // ---- Builder ----

    private var json: JsonObject? = null
    /** Taps select instead of doing what they normally do. */
    var building by mutableStateOf(false)
        private set
    private var selected by mutableStateOf<String?>(null)
    private var drop by mutableStateOf<Drop?>(null)
    /** The part under the pointer, and the one being dragged. */
    private var hover by mutableStateOf<String?>(null)
    private var lifted by mutableStateOf<String?>(null)
    /** Says in words where a part would land, for the label beside the pointer. */
    private fun aim(to: Drop?) { drop = to; val now = if (to == null) "" else json?.node(to.parent)?.get("type")?.jsonPrimitive?.content.orEmpty(); if (now != aimed) { aimed = now; log("aim", now) } }
    private var aimed = ""
    private val spots = mutableStateMapOf<Any, Spot>()
    private var density = 1f
    /** A part that was just added, until it has been scrolled into view. */
    private var fresh by mutableStateOf<String?>(null)

    fun build(on: Boolean) { building = on; aim(null); hover = null; if (!on) spots.clear(); select(null) }

    fun select(place: String?) {
        val form = place?.takeUnless { it.startsWith("template:") && closed(it.substringBefore('/').removePrefix("template:"), open) }?.let { p -> json?.let { describe(it, p) } }
        // While the text is broken the selection waits for it to work again.
        if (json != null || place == null) selected = place.takeIf { form != null }
        log("selected", form?.toString().orEmpty())
    }

    private fun commit(change: (JsonObject) -> Edited?): Boolean {
        val now = json ?: return false.also { log("status", "Fix the JSON first.") }
        val next = change(now) ?: return false
        selected = next.selected
        log("edited", next.text)
        return true
    }

    /** Buttons and keys for the selected part. */
    fun act(name: String): Boolean {
        val at = selected ?: return false
        if (name in MOVES && json?.let { isHeld(it, at) } == true) return false.also { log("status", "This part is locked. Unlock it under Layers.") }
        return when (name) {
            "hide" -> commit { hide(it, at) }
            "lock" -> commit { lock(it, at) }
            "remove" -> commit { remove(it, at) }
            "duplicate" -> commit { duplicate(it, at) }
            "up" -> commit { nudge(it, at, -1) }
            "down" -> commit { nudge(it, at, 1) }
            else -> false
        }
    }

    /** [value] is JSON. An empty one removes the entry. [icons] has the drawings of icons that [value] mentions, or is empty if this is not about icons. */
    fun change(group: String, name: String, value: String, icons: String = ""): Boolean {
        val at = selected ?: return false
        val parsed = if (value.isEmpty()) null else try { Json.parseToJsonElement(value) } catch (_: IllegalArgumentException) { return false }
        val added = if (icons.isEmpty()) null else try { Json.parseToJsonElement(icons).jsonObject } catch (_: IllegalArgumentException) { return false }
        return commit { d -> change(d, at, group, name, parsed)?.let { e -> if (added == null) e else Edited(withIcons(e.json, d, added), e.selected) } }
    }

    fun fill(slot: String): Boolean { val at = selected ?: return false; return commit { insertSlot(it, at, slot) } }

    // ---- Layers ----

    /** The parts of the screen as a list, or nothing while the text is broken. */
    fun outline(): String = json?.let { outline(it, open) }?.toString().orEmpty()
    fun rename(name: String): Boolean { val at = selected ?: return false; return commit { rename(it, at, name) } }
    /** Moves a part to another layout, unless one of them is locked. */
    fun move(from: String, parent: String, index: Int): Boolean {
        val now = json ?: return false
        if (isHeld(now, from) || isHeld(now, parent) || !holdsChildren((now.node(parent)?.get("type") as? JsonPrimitive)?.content.orEmpty())) return false
        return commit { move(it, from, parent, index) }
    }
    /** The selected part as text that another screen can take. */
    fun copy(): String = selected?.let { at -> json?.let { copyOf(it, at) } }.orEmpty()
    fun paste(text: String): Boolean = commit { paste(it, selected, text) }.also { if (it) fresh = selected }

    /** The part under [point] that is not locked. A locked one lets the pointer through to what is behind it. */
    private fun under(point: Offset): String? = json.let { now -> pick(if (now == null) spots.values else spots.values.filter { !isHeld(now, it.place) }, point) }

    // ---- Components that many screens use ----

    /** The shared component that is open for editing. */
    private var open by mutableStateOf<String?>(null)
    private fun sharedId(starter: String) = if (starter.startsWith(SharedParts.PREFIX)) starter.removePrefix(SharedParts.PREFIX) else null
    private fun fits(id: String): Boolean = (open == null || id != open && !SharedParts.contains(id, open!!, library)).also { if (!it) log("status", "A component cannot contain itself.") }

    /** [what] is a button of the page. An answer is JSON for the page, or empty when there is nothing to say. */
    fun shared(what: String, name: String = "", value: String = ""): String {
        val at = selected; fun done(ok: Boolean) = if (ok) "true" else ""
        return when (what) {
            "learn" -> { learnShared(value); if (building) select(selected); "true" }
            "share" -> (open?.let(::sharedRoot) ?: at)?.let { p -> json?.let { shareOf(it, p, open) } }?.toString().orEmpty()
            "replace" -> done(at != null && commit { replaceShared(it, at, name) })
            "open" -> { if (json?.node(sharedRoot(name)) == null) return ""; open = name; select(sharedRoot(name)); "true" }
            // Closing takes the newest version from the library, so what was not saved is gone.
            "close" -> { open = null; select(null); json?.let { refreshShared(it, null) }?.let { e -> log("edited", e.text) }; "true" }
            "refresh" -> done(commit { refreshShared(it, at) })
            "detach" -> done(at != null && commit { detachShared(it, at) })
            "set" -> done(at != null && commit { d -> setShared(d, at, name, value.ifEmpty { null }?.let(Json::parseToJsonElement)) })
            else -> ""
        }
    }

    private fun part(name: String) = starters[name] ?: ownStarters[name]

    fun add(starter: String): Boolean {
        val at = selected ?: open?.let(::sharedRoot); val id = sharedId(starter)
        if (id != null) return fits(id) && commit { d -> afterSelection(d, at).let { (parent, index) -> insertShared(d, parent, index, id) } }.also { if (it) fresh = selected }
        val part = part(starter) ?: return false
        return commit { d -> afterSelection(d, at).let { (parent, index) -> insert(d, parent, index, part) } }.also { if (it) fresh = selected }
    }

    /** Shows where a part from the list would land. [x] and [y] are CSS pixels in the preview, or negative when it is elsewhere. */
    fun over(x: Double, y: Double): Boolean { aim(if (x < 0 || y < 0) null else target(Offset(x.toFloat(), y.toFloat()) * density, null)); return drop != null }

    fun drop(starter: String): Boolean {
        val part = part(starter); val at = drop; aim(null)
        sharedId(starter)?.let { id -> return at != null && fits(id) && commit { insertShared(it, at.parent, at.index, id) } }
        return part != null && at != null && commit { insert(it, at.parent, at.index, part) }
    }

    /** An animation file someone chose, or let go over the screen after [over]. [lottie] is its JSON. */
    fun animate(name: String, lottie: String): Boolean {
        val at = drop; aim(null)
        return commit { animate(it, selected, at?.let { d -> d.parent to d.index }, name, lottie) }.also { if (it) fresh = selected }
    }

    /** A picture that now has an address: for the part at [place], or where it was let go. Uploading takes a while, so both may be gone. */
    fun picture(place: String, name: String, url: String): Boolean {
        val at = drop; aim(null)
        return commit { d -> picture(d, place.takeIf { it.isNotEmpty() && d.node(it) != null }, at?.takeIf { d.node(it.parent) != null }?.let { it.parent to it.index }, name, url) }.also { if (it) fresh = selected }
    }

    /** The screen as Kotlin, or nothing while the text is broken. */
    fun kotlin(): String = if (json == null) "" else document?.toKotlin().orEmpty()

    private fun target(point: Offset, moving: String?) = json?.let { dropAt(it, spots.values, point, density, moving) }

    @Composable
    private fun place(node: Node): Modifier {
        val at = placeOf(node) ?: return Modifier
        val key = remember { Any() }
        DisposableEffect(key) { onDispose { spots.remove(key) } }
        val view = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
        if (fresh == at) LaunchedEffect(Unit) { withFrameNanos { }; view.bringIntoView(); fresh = null }
        return Modifier.bringIntoViewRequester(view).onGloballyPositioned { spots[key] = Spot(at, it.boundsInRoot()) }
    }

    /** A mouse drags parts around. A finger scrolls, and taps to select; the form has buttons for the rest. */
    private fun Modifier.builder(): Modifier = pointerInput(Unit) {
        awaitPointerEventScope {
            var from: Offset? = null; var held: String? = null; var dragging = false
            while (true) {
                // Before the screen's own parts see it, so a button is selected rather than pressed.
                val event = awaitPointerEvent(PointerEventPass.Initial); val change = event.changes.first()
                val touch = change.type == PointerType.Touch
                when (event.type) {
                    PointerEventType.Press -> { from = change.position; held = under(change.position); dragging = false; if (!touch) change.consume() }
                    PointerEventType.Exit -> hover = null
                    PointerEventType.Move -> if (from == null && !touch) hover = under(change.position) else from?.let { start ->
                        hover = null
                        // A press that comes without a hover first can arrive before its place is known.
                        if (held == null) { held = under(change.position); from = change.position }
                        val far = (change.position - start).getDistance() > 6 * density
                        if (touch) { if (far) from = null } else {
                            if (far && held?.let(::parentOf) != null) dragging = true
                            if (dragging) { lifted = held; aim(target(change.position, held)) }
                            change.consume()
                        }
                    }
                    PointerEventType.Release -> {
                        val to = drop; val part = held; lifted = null
                        if (dragging) { aim(null); if (to != null && part != null) commit { move(it, part, to.parent, to.index) } } else if (from != null) select(part ?: under(change.position))
                        if (from != null) change.consume()
                        from = null; held = null; dragging = false
                    }
                    else -> Unit
                }
            }
        }
    }.drawWithContent { drawContent(); outlines() }

    private fun DrawScope.outlines() {
        val round = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())
        lifted?.let { at -> spots.values.filter { it.place == at }.forEach { s -> drawRect(Color.White.copy(alpha = .55f), s.area.topLeft, s.area.size) } }
        hover?.takeIf { it != selected }?.let { at -> spots.values.filter { it.place == at }.forEach { s -> drawRoundRect(MARK.copy(alpha = .55f), s.area.topLeft, s.area.size, round, Stroke(1.dp.toPx())) } }
        // The layout that would take the part.
        drop?.takeIf { !it.empty }?.let { d -> spots.values.firstOrNull { it.place == d.parent }?.let { s -> drawRoundRect(MARK.copy(alpha = .07f), s.area.topLeft, s.area.size, round); drawRoundRect(MARK.copy(alpha = .6f), s.area.topLeft, s.area.size, round, Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))) } }
        selected?.let { at -> spots.values.filter { it.place == at }.forEach { s -> drawRect(MARK, s.area.topLeft, s.area.size, style = Stroke(2.dp.toPx())) } }
        drop?.let { d ->
            if (d.empty) { drawRect(MARK.copy(alpha = 0.18f), d.line.topLeft, d.line.size); drawRect(MARK, d.line.topLeft, d.line.size, style = Stroke(2.dp.toPx())) }
            else drawLine(MARK, d.line.topLeft, d.line.bottomRight, 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }

    // Nothing leaves the page. A shared link can hold anyone's screen, so requests and links are only reported.
    private val transport = object : Transport {
        override suspend fun send(request: HttpRequest): HttpResponse { delay(400); return reply(request, request.body, buildJsonObject { put("ok", true) }) }
        override suspend fun upload(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit): HttpResponse {
            repeat(10) { delay(80); onProgress((it + 1) / 10f) }
            return reply(request, file.toString(), buildJsonObject { put("name", file.name) })
        }
        private fun reply(request: HttpRequest, body: String?, default: JsonObject): HttpResponse {
            val path = request.url.removePrefix(BASE)
            log("request", "${request.method} $path" + body?.let { " $it" }.orEmpty())
            val asked = "${request.method} $path"; val reply = replyTo(asked, document?.meta?.get("replies") as? JsonObject)
            // What a screen loads cannot be made up, so it says that it failed, as it would in an app.
            if (reply == null && replyTo(asked, document?.sources?.values?.associate { "GET ${it.url}" to JsonPrimitive(true) }?.let(::JsonObject)) != null) return HttpResponse(404, """{"message":"There is no example answer for $path"}""")
            return HttpResponse(200, (reply ?: default).toString())
        }
    }

    private fun config() = WeftConfig(
        transport = transport, baseUrl = BASE, env = mapOf("platform" to previewPlatform),
        host = { effect ->
            log("app", describe(effect))
            when (effect) {
                is Effect.Navigate -> log("navigate", effect.route)
                Effect.Back -> log("back", "")
                else -> Unit
            }
            null
        },
        analytics = { log("event", "${it.name} ${it.params.toJson()}") },
        onProblem = { log("problem", it.message) },
    )

    private fun describe(effect: Effect): String = when (effect) {
        is Effect.Navigate -> "Go to '${effect.route}' ${effect.params.toJson()}"
        Effect.Back -> "Go back"
        is Effect.PopTo -> "Go back to '${effect.route}'"
        Effect.Reload -> "Reload the screen"
        is Effect.Prefetch -> "Load '${effect.route}' in advance"
        is Effect.OpenUrl -> "Open ${effect.url}"
        is Effect.Copy -> "Copy \"${effect.text}\""
        is Effect.Share -> "Share \"${effect.text}\""
        is Effect.Haptic -> "Vibrate (${effect.kind})"
        is Effect.Emit -> "Emit '${effect.name}' ${effect.payload.toJson()}"
    }

    @Composable
    fun Preview() {
        MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                val shown = document ?: return@Surface
                density = androidx.compose.ui.platform.LocalDensity.current.density
                val current = if (building) remember(shown, open) { mark(shown, open) } else shown
                key(run, current.id) {
                    val config = remember { config() }; val session = rememberWeftSession(current, config)
                    LaunchedEffect(locale) { config.setLocale(locale) }
                    LaunchedEffect(session, previewPlatform) { session.setEnv("platform", previewPlatform) }
                    val state by session.state.collectAsState()
                    LaunchedEffect(state.data, state.machines) { log("state", show(session.redact(state.data).toJson(), state.machines)) }
                    Column((if (building) Modifier.builder() else Modifier).fillMaxSize().background(top(current))) {
                        if (statusBar) Spacer(Modifier.height(44.dp))
                        CompositionLocalProvider(LocalNodeDecorator provides if (building) ({ node -> place(node) }) else null) {
                            WeftView(session, Modifier.weight(1f).fillMaxWidth(), remember(catalog) { withOwn(COMPONENTS, catalog) }, images = images, dark = dark)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun top(document: Document): Color {
        val colors = document.theme?.let { if (dark) it.dark.ifEmpty { it.light } else it.light }
        return colors?.get("surface")?.let(::parseColor)?.let { Color(it) } ?: MaterialTheme.colorScheme.surface
    }

    private fun show(data: JsonElement, machines: Map<String, String>) =
        STATE.encodeToString(JsonElement.serializer(), if (machines.isEmpty()) data else JsonObject((data as JsonObject) + ("machine" to machines.toJson())))

    private companion object {
        val MARK = Color(0xFF2F7BFF)
        val MOVES = setOf("remove", "up", "down")
        const val BASE = "https://playground.invalid"
        val STATE = Json { prettyPrint = true }
    }
}

/** The example answer to a request. An address such as `/teas/{{env.params.id}}` answers for every id. */
internal fun replyTo(request: String, replies: JsonObject?): JsonElement? = replies?.get(request) ?: replies?.entries?.firstOrNull { (known, _) ->
    "{{" in known && Regex(known.split(Regex("\\{\\{.*?\\}\\}")).joinToString("[^/?]*") { Regex.escape(it) }).matches(request)
}?.value
