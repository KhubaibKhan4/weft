@file:OptIn(ExperimentalLayoutApi::class)

package dev.weft.compose

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.delay
import kotlin.math.*

/** Plays a video or audio URL with the player the app already uses. [kind] is `video` or `audio`. */
public typealias MediaPlayer = @Composable (url: String, kind: String, title: String?, poster: String?, modifier: Modifier) -> Unit

@Composable
private fun statusColor(kind: String): Color = when (kind) { "success" -> Color(0xFF2A9D74); "warning" -> Color(0xFFC98A00); "error" -> MaterialTheme.colorScheme.error; "info" -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.outline }

private fun iso(day: Long): String { val (y, m, d) = civilFromDays(day); return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}" }
internal fun dayOf(value: Any?): Long? = (value as? String)?.takeIf { it.length >= 10 }?.let { parseDate(it.take(10)) }?.floorDiv(86_400_000L)

@Composable
private fun NodeScope.Media(kind: String) {
    val url = props.text("url"); val title = props.textOrNull("title"); val player = weft.media
    if (player != null && url.isNotEmpty()) return player(url, kind, title, props.textOrNull("poster"), modifier)
    // Without a player, the system opens the link. That goes through the same URL policy as `openUrl`.
    val open = Modifier.clickable(role = Role.Button, onClickLabel = "Play") { session.dispatch(listOf(Action("openUrl", mapOf("url" to "{{url}}").toJson() as kotlinx.serialization.json.JsonObject)), mapOf("url" to url)) }
    if (kind == "audio") Row(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).then(open).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { WeftIcon("play", null); Text(title ?: "Play audio") }
    else Box(modifier.widthIn(120.dp, 640.dp).aspectRatio(props.number("ratio", 16 / 9.0, 0.1..10.0).toFloat()).clip(MaterialTheme.shapes.medium).background(Color.Black).then(open).semantics(mergeDescendants = true) { contentDescription = title ?: "Play video" }, Alignment.Center) {
        props.textOrNull("poster")?.let { Picture(it, null, Modifier.matchParentSize()) }
        Box(Modifier.size(56.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), Alignment.Center) { WeftIcon("play", null, Modifier.size(32.dp), Color.White) }
    }
}

private class Branch(val label: String, val value: Any?, val icon: String?, val depth: Int, val path: String, val parent: Boolean)

internal val moreDisplayRenderers: Map<String, Renderer> = renderers {
    r("status") {
        Row(modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(10.dp).background(weftColor(props.values["color"]) ?: statusColor(props.text("kind")), CircleShape)); Text(props.text("text"), style = MaterialTheme.typography.labelLarge) }
    }
    r("avatarGroup") {
        val all = props.list("items"); val most = props.int("max", 4, 1..20); val size = (dp(props.values["size"]) ?: 36.dp).coerceIn(16.dp, 200.dp)
        fun name(v: Any?) = (v as? Map<*, *>)?.get("name").asText().ifEmpty { if (v is String) v else "" }
        Row(modifier.clearAndSetSemantics { contentDescription = all.take(20).joinToString { name(it) } }) {
            val ring = Modifier.size(size).border(2.dp, MaterialTheme.colorScheme.surface, CircleShape).padding(2.dp).clip(CircleShape)
            @Composable fun bubble(text: String) = Box(ring.background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) { Text(text, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
            all.take(most).forEachIndexed { i, v -> Box(Modifier.offset(x = -(size * 0.3f) * i)) { val url = (v as? Map<*, *>)?.get("url").asText(); if (url.isNotEmpty() && weft.images != null) Picture(url, null, ring) else bubble(name(v).split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }) } }
            if (all.size > most) Box(Modifier.offset(x = -(size * 0.3f) * most)) { bubble("+${all.size - most}") }
        }
    }
    r("quote") {
        Row(modifier.height(IntrinsicSize.Min)) { Box(Modifier.width(4.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary, CircleShape)); Column(Modifier.padding(start = 16.dp), Arrangement.spacedBy(4.dp)) { Text(props.text("text"), fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyLarge); props.textOrNull("author")?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
    }
    r("keyValues") {
        Column(modifier, Arrangement.spacedBy(8.dp)) { props.list("items").take(500).forEach { raw -> val m = raw.asMap(); Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(16.dp)) { Text(m["label"].asText(), Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant); Text(m["value"].asText(), fontWeight = if (m["bold"].asBool()) FontWeight.Bold else null, textAlign = TextAlign.End) } } }
    }
    r("bulletList") {
        val ordered = props.bool("ordered"); val icon = props.textOrNull("icon")
        Column(modifier, Arrangement.spacedBy(6.dp)) { props.list("items").take(500).forEachIndexed { i, v -> Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp)) { if (icon != null) WeftIcon(icon, null, Modifier.size(20.dp), weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary) else Text(if (ordered) "${i + 1}." else "•"); Text(v.asText()) } } }
    }
    r("animatedNumber") {
        val target = props.number("value") ?: 0.0; val from = remember { target }; val progress = remember { Animatable(1f) }; val move = calm<Float>(tween(props.int("durationMs", 600, 0..10_000)))
        var start by remember { mutableDoubleStateOf(from) }; var end by remember { mutableDoubleStateOf(target) }
        LaunchedEffect(target) { if (target != end) { start += (end - start) * progress.value; end = target; progress.snapTo(0f); progress.animateTo(1f, move) } }
        fun show(v: Double): String { val d = props.int("decimals", 0, 0..6); return session.evaluate(when (props.text("format")) { "currency" -> if (props.number("decimals") == null) "currency(v, c)" else "currency(v, c, d)"; "percent" -> "percent(v, d)"; "compact" -> "compact(v)"; else -> "formatNumber(v, d)" }, mapOf("v" to v, "d" to d.toDouble(), "c" to props.text("currency").ifEmpty { "USD" })).asText() }
        Text(show(if (progress.value >= 1f) end else start + (end - start) * progress.value), modifier.semantics { contentDescription = show(target) }, weftColor(props.values["color"]) ?: Color.Unspecified, style = textStyle(props.textOrNull("style"), MaterialTheme.typography.headlineMedium))
    }
    r("typewriter") {
        val text = props.text("text").take(20_000); var shown by remember { mutableIntStateOf(0) }; val pace = props.int("charMs", 25, 1..1_000); val still = reducedMotion()
        // Text that grows, as a streamed answer does, continues from where it was.
        LaunchedEffect(text, pace) { if (shown > text.length) shown = 0; val running = shown < text.length; if (still) shown = text.length; while (shown < text.length) { delay(pace.toLong()); shown = (shown + 1).coerceAtMost(text.length) }; if (running) fire("finish") }
        Text(text.take(shown), modifier.semantics { contentDescription = text }, weftColor(props.values["color"]) ?: Color.Unspecified, style = textStyle(props.textOrNull("style")))
    }
    r("marquee") { val still = reducedMotion(); Text(props.text("text"), if (still) modifier else modifier.basicMarquee(Int.MAX_VALUE, velocity = (dp(props.values["speed"]) ?: 30.dp).coerceAtLeast(1.dp)), weftColor(props.values["color"]) ?: Color.Unspecified, maxLines = if (still) Int.MAX_VALUE else 1, softWrap = still, style = textStyle(props.textOrNull("style"))) }
    r("calendar") {
        val value = bound().asText(); val chosen = dayOf(value); val today = session.config.clock().floorDiv(86_400_000L)
        var shift by remember { mutableIntStateOf(0) }
        val (y0, m0, _) = civilFromDays(chosen ?: dayOf(props.text("month") + "-01") ?: today)
        val month = y0.toInt() * 12 + m0.toInt() - 1 + shift; val first = parseDate("${month.floorDiv(12).toString().padStart(4, '0')}-${(month.mod(12) + 1).toString().padStart(2, '0')}-01")?.floorDiv(86_400_000L) ?: today
        val following = month + 1; val length = ((parseDate("${following.floorDiv(12).toString().padStart(4, '0')}-${(following.mod(12) + 1).toString().padStart(2, '0')}-01")?.floorDiv(86_400_000L) ?: (first + 30)) - first).toInt().coerceIn(28, 31)
        val monday = props.text("weekStart") != "sunday"; val lead = ((first + 4).mod(7L).toInt() - if (monday) 1 else 0).mod(7)
        val marks = props.list("marks").associate { m -> val x = m as? Map<*, *>; (x?.get("date") ?: m).asText() to x?.get("color") }; val low = dayOf(props.text("min")); val high = dayOf(props.text("max"))
        Column(modifier.widthIn(max = 420.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { IconButton({ shift-- }) { WeftIcon("back", "Previous month") }; Text(session.evaluate("formatDate(d, 'MMMM yyyy')", mapOf("d" to first * 86_400_000.0)).asText(), Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium); IconButton({ shift++ }) { WeftIcon("forward", "Next month") } }
            Row(Modifier.clearAndSetSemantics { }) { (if (monday) "MTWTFSS" else "SMTWTFS").forEach { Text(it.toString(), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            for (week in 0 until (lead + length + 6) / 7) Row { for (d in 0..6) {
                val n = week * 7 + d - lead; val day = first + n; val text = iso(day)
                if (n !in 0 until length) Spacer(Modifier.weight(1f).height(44.dp)) else {
                    val on = day == chosen; val enabled = (low == null || day >= low) && (high == null || day <= high); val scheme = MaterialTheme.colorScheme
                    Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if (on) scheme.primary else Color.Transparent).then(if (day == today) Modifier.border(1.dp, scheme.primary, CircleShape) else Modifier).clickable(enabled, role = Role.Button) { shift = 0; update(text) }.semantics(mergeDescendants = true) { selected = on; contentDescription = text }, Alignment.Center) {
                        Text("${n + 1}", Modifier.clearAndSetSemantics { }, if (on) scheme.onPrimary else if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f), style = MaterialTheme.typography.bodyMedium)
                        if (text in marks) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(5.dp).background(weftColor(marks[text]) ?: if (on) scheme.onPrimary else scheme.primary, CircleShape))
                    }
                }
            } }
        }
    }
    r("tree") {
        val roots = props.values["items"]; val open = remember { mutableStateMapOf<String, Boolean>() }; val selected = bound(); val expandAll = props.bool("expanded")
        val rows = mutableListOf<Branch>()
        fun visit(list: List<Any?>, depth: Int, at: String) { list.forEachIndexed { i, raw -> if (rows.size < 1_000 && depth < 30) { val m = raw as? Map<*, *> ?: mapOf("label" to raw); val kids = m["children"].asList(); val path = "$at/$i"; rows += Branch(m["label"].asText(), m["value"] ?: m["label"], m["icon"]?.asText(), depth, path, kids.isNotEmpty()); if (kids.isNotEmpty() && (open[path] ?: expandAll)) visit(kids, depth + 1, path) } } }
        visit(roots.asList(), 0, "")
        Column(modifier) { rows.forEach { b -> key(b.path) {
            val shown = open[b.path] ?: expandAll; val on = selected != null && selected == b.value
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).clickable { if (b.parent) open[b.path] = !shown; if (!b.parent || handles("select")) { props.textOrNull("bind")?.let { session.bind(it, b.value) }; fire("select", mapOf("value" to b.value)) } }.semantics { if (b.parent) stateDescription = if (shown) "Expanded" else "Collapsed"; this.selected = on }.heightIn(min = 44.dp).padding(start = (b.depth * 20).dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (b.parent) WeftIcon("expand", null, Modifier.size(20.dp).rotate(if (shown) 0f else -90f)) else Spacer(Modifier.width(20.dp)); b.icon?.let { WeftIcon(it, null, Modifier.size(20.dp)) }; Text(b.label)
            }
        } } }
    }
    r("qrCode") {
        val text = props.text("text"); val code = remember(text) { if (text.isEmpty()) null else QrCode.of(text) }; val dark = weftColor(props.values["color"]) ?: Color.Black
        if (code == null && text.isNotEmpty()) LaunchedEffect(text) { session.report("Text is too long for a QR code", node.id) }
        // Scanners need a light background and a four-module margin, in dark mode too.
        Canvas(modifier.size((dp(props.values["size"]) ?: 180.dp).coerceAtLeast(40.dp)).background(Color.White).semantics { if (node.a11y?.label == null) contentDescription = props.text("alt").ifEmpty { "QR code" } }) {
            if (code != null) { val m = size.minDimension / (code.size + 8); val path = Path(); for (y in 0 until code.size) { var x = 0; while (x < code.size) { val s = x; while (x < code.size && code[x, y]) x++; if (x > s) path.addRect(Rect((s + 4) * m, (y + 4) * m, (x + 4) * m, (y + 5) * m)); x++ } }; drawPath(path, dark) }
        }
    }
    r("beforeAfter") {
        var at by remember { mutableFloatStateOf(props.number("start", 0.5, 0.0..1.0).toFloat()) }; val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(modifier.aspectRatio(props.number("ratio", 1.5, 0.1..10.0).toFloat()).clip(MaterialTheme.shapes.medium).pointerInput(rtl) { detectHorizontalDragGestures { c, _ -> c.consume(); at = (c.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) } }.semantics { contentDescription = props.text("alt").ifEmpty { "Before and after" }; progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f); setProgress { at = it.coerceIn(0f, 1f); true } }) {
            Picture(props.text("after"), null, Modifier.matchParentSize())
            Picture(props.text("before"), null, Modifier.matchParentSize().drawWithContent { val c = this; clipRect(right = size.width * at) { c.drawContent() } })
            Canvas(Modifier.matchParentSize()) { val x = size.width * at; drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx()); drawCircle(Color.White, 14.dp.toPx(), Offset(x, size.height / 2)) }
        }
    }
    r("chatBubble") {
        val mine = props.bool("mine"); val scheme = MaterialTheme.colorScheme; val fg = if (mine) scheme.onPrimary else scheme.onSurfaceVariant
        Column(modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            props.textOrNull("name")?.let { Text(it, Modifier.padding(horizontal = 12.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant) }
            Surface(Modifier.widthIn(max = 320.dp), RoundedCornerShape(18.dp, 18.dp, if (mine) 4.dp else 18.dp, if (mine) 18.dp else 4.dp), if (mine) scheme.primary else scheme.surfaceVariant, fg) { Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(6.dp)) { if (props.text("text").isNotEmpty()) Text(props.text("text")); Children() } }
            props.textOrNull("caption")?.let { Text(it, Modifier.padding(horizontal = 12.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant) }
        }
    }
    r("video") { Media("video") }
    r("audio") { Media("audio") }
    r("confetti") {
        val trigger = props.values["trigger"]; val time = remember { Animatable(1f) }; val count = props.int("count", 80, 1..400); val colors = props.list("colors").mapNotNull { weftColor(it) }.ifEmpty { PALETTE }; val move = calm<Float>(tween(2_200, easing = LinearEasing))
        LaunchedEffect(trigger) { if (trigger.asBool()) { time.snapTo(0f); time.animateTo(1f, move); fire("finish") } }
        Canvas(modifier.fillMaxWidth().height(dp(props.values["height"]) ?: 240.dp).clipToBounds().clearAndSetSemantics { }) {
            val t = time.value; if (t < 1f) { val r = kotlin.random.Random(trigger.hashCode()); repeat(count) { i ->
                val angle = r.nextFloat() * 2 * PI.toFloat(); val speed = 0.3f + r.nextFloat() * 0.7f; val s = (4 + r.nextInt(5)).dp.toPx()
                val x = size.width / 2 + cos(angle) * speed * size.width * 0.6f * t; val y = size.height * 0.4f + sin(angle) * speed * size.height * 0.6f * t + size.height * 1.1f * t * t
                rotate(t * 720 * (r.nextFloat() - 0.5f), Offset(x, y)) { drawRect(colors[i % colors.size].copy(alpha = (2 - 2 * t).coerceIn(0f, 1f)), Offset(x - s / 2, y - s / 4), Size(s, s / 2)) }
            } }
        }
    }
}

private fun nums(v: Any?, most: Int = 2_000) = v.asList().take(most).map(::finite)

internal val moreChartRenderers: Map<String, Renderer> = renderers {
    r("heatmap") {
        val rows = props.list("values").take(60).map { nums(it, 100) }; val columns = rows.maxOfOrNull { it.size } ?: 0; val x = props.list("columns").map { it.asText() }; val y = props.list("rows").map { it.asText() }
        val low = rows.minOfOrNull { it.minOrNull() ?: 0f } ?: 0f; val high = rows.maxOfOrNull { it.maxOrNull() ?: 0f } ?: 0f; val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary; val blank = MaterialTheme.colorScheme.surfaceVariant; val cell = (dp(props.values["cell"]) ?: 24.dp).coerceIn(4.dp, 100.dp)
        Column(modifier.semantics(mergeDescendants = true) { if (node.a11y?.label == null) contentDescription = "Heatmap, from ${low.toDouble().asText()} to ${high.toDouble().asText()}" }, Arrangement.spacedBy(2.dp)) {
            if (columns > 0) rows.forEachIndexed { i, row -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (y.isNotEmpty()) Text(y.getOrNull(i) ?: "", Modifier.width(64.dp).padding(end = 6.dp).clearAndSetSemantics { }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                Canvas(Modifier.weight(1f).height(cell)) { val w = size.width / columns; row.forEachIndexed { c, v -> val f = if (high > low) (v - low) / (high - low) else 1f; drawRoundRect(lerp(blank, color, 0.08f + 0.92f * f), Offset(w * c + 1, 0f), Size((w - 2).coerceAtLeast(0.5f), size.height), CornerRadius(3.dp.toPx())) } }
            } }
            if (x.isNotEmpty() && columns > 0) Row(Modifier.padding(start = if (y.isNotEmpty()) 64.dp else 0.dp).clearAndSetSemantics { }) { repeat(columns) { Text(x.getOrNull(it) ?: "", Modifier.weight(1f), maxLines = 1, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) } }
        }
    }
    r("radar") {
        val labels = props.list("labels").take(24).map { it.asText() }; val series = props.list("series").take(12).map { it.asMap() }; val n = labels.size; val grid = MaterialTheme.colorScheme.outlineVariant; val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant); val measurer = rememberTextMeasurer()
        val data = series.mapIndexed { i, s -> nums(s["values"], 24) to (weftColor(s["color"]) ?: PALETTE[i % PALETTE.size]) }; val top = props.number("max")?.takeIf { it > 0 }?.toFloat() ?: niceMax(data.maxOfOrNull { it.first.maxOrNull() ?: 0f } ?: 0f)
        val summary = series.joinToString("; ") { s -> s["name"].asText() + " " + nums(s["values"], 24).mapIndexed { i, v -> "${labels.getOrNull(i) ?: ""} ${v.toDouble().asText()}" }.joinToString() }
        Canvas(modifier.size((dp(props.values["size"]) ?: 240.dp).coerceAtLeast(40.dp)).semantics { if (node.a11y?.label == null) contentDescription = "Radar chart. $summary" }) {
            if (n < 3) return@Canvas
            val radius = size.minDimension / 2 - 24.dp.toPx(); if (radius <= 0) return@Canvas
            fun at(i: Int, f: Float): Offset { val a = -PI / 2 + 2 * PI * i / n; return center + Offset((cos(a) * radius * f).toFloat(), (sin(a) * radius * f).toFloat()) }
            fun ring(f: (Int) -> Float) = Path().apply { repeat(n) { i -> at(i, f(i)).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
            for (g in 1..4) drawPath(ring { g / 4f }, grid, style = Stroke(1f)); repeat(n) { drawLine(grid, center, at(it, 1f), 1f); val t = measurer.measure(labels[it], style, maxLines = 1); val p = at(it, 1f + 12.dp.toPx() / radius); drawText(t, topLeft = Offset(p.x - t.size.width / 2, p.y - t.size.height / 2)) }
            data.forEach { (values, c) -> val p = ring { ((values.getOrNull(it) ?: 0f) / top).coerceIn(0f, 1f) }; drawPath(p, c.copy(alpha = 0.2f)); drawPath(p, c, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round)) }
        }
    }
    r("candlestick") {
        val candles = props.list("items").take(500).map { raw -> val m = raw.asMap(); listOf("open", "high", "low", "close").map { finite(m[it]) } }; val up = weftColor(props.values["upColor"]) ?: Color(0xFF2A9D74); val down = weftColor(props.values["downColor"]) ?: MaterialTheme.colorScheme.error
        val low = candles.minOfOrNull { it.min() } ?: 0f; val high = candles.maxOfOrNull { it.max() } ?: 0f
        Canvas(modifier.fillMaxWidth().height((dp(props.values["height"]) ?: 200.dp).coerceAtLeast(20.dp)).semantics { if (node.a11y?.label == null) contentDescription = if (candles.isEmpty()) "Price chart" else "Price chart. From ${candles.first()[0].toDouble().asText()} to ${candles.last()[3].toDouble().asText()}, low ${low.toDouble().asText()}, high ${high.toDouble().asText()}" }) {
            if (candles.isEmpty()) return@Canvas; val span = (high - low).takeIf { it > 0 } ?: 1f; val w = size.width / candles.size; fun y(v: Float) = size.height - 4 - (size.height - 8) * (v - low) / span
            candles.forEachIndexed { i, (o, h, l, c) -> val color = if (c >= o) up else down; val x = w * (i + 0.5f); drawLine(color, Offset(x, y(h)), Offset(x, y(l)), 1.dp.toPx()); val body = (w * 0.65f).coerceIn(1f, 20.dp.toPx()); drawRect(color, Offset(x - body / 2, min(y(o), y(c))), Size(body, abs(y(o) - y(c)).coerceAtLeast(1f))) }
        }
    }
    r("scatter") {
        class Dot(val x: Float, val y: Float, val r: Float, val color: Color); val points = props.list("points").take(2_000).map { raw -> val m = raw.asMap(); Dot(finite(m["x"]), finite(m["y"]), (m["size"].asNumber()?.takeIf { it.isFinite() } ?: 5.0).coerceIn(1.0, 60.0).toFloat(), weftColor(m["color"]) ?: PALETTE[0]) }
        val grid = MaterialTheme.colorScheme.outlineVariant; val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant); val measurer = rememberTextMeasurer()
        Canvas(modifier.fillMaxWidth().height((dp(props.values["height"]) ?: 200.dp).coerceAtLeast(20.dp)).semantics { if (node.a11y?.label == null) contentDescription = "Scatter chart with ${points.size} points" }) {
            if (points.isEmpty()) return@Canvas
            val pad = 24.dp.toPx(); val area = Rect(pad, 4f, size.width - 4, size.height - pad); if (area.width <= 0 || area.height <= 0) return@Canvas
            val x0 = points.minOf { it.x }; val x1 = points.maxOf { it.x }; val y0 = points.minOf { it.y }; val y1 = points.maxOf { it.y }; fun f(v: Float, a: Float, b: Float) = if (b > a) 0.04f + 0.92f * (v - a) / (b - a) else 0.5f
            drawLine(grid, area.bottomLeft, area.bottomRight, 1f); drawLine(grid, area.topLeft, area.bottomLeft, 1f)
            points.forEach { drawCircle(it.color.copy(alpha = 0.7f), it.r.dp.toPx(), Offset(area.left + area.width * f(it.x, x0, x1), area.bottom - area.height * f(it.y, y0, y1))) }
            listOf(props.text("xLabel") to Offset(area.center.x, area.bottom + 4), props.text("yLabel") to Offset(area.left + 6, area.top)).forEach { (t, p) -> if (t.isNotEmpty()) { val m = measurer.measure(t, style, maxLines = 1); drawText(m, topLeft = if (p.y > area.center.y) p - Offset(m.size.width / 2f, 0f) else p) } }
        }
    }
    r("funnel") {
        val values = nums(props.values["values"], 20).map { it.coerceAtLeast(0f) }; val labels = props.list("labels").map { it.asText() }; val top = values.maxOrNull()?.takeIf { it > 0 } ?: 1f
        Column(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { values.forEachIndexed { i, v ->
            val c = PALETTE[i % PALETTE.size]
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${labels.getOrNull(i) ?: "Step ${i + 1}"}: ${v.toDouble().asText()}" + if (i > 0 && values[0] > 0) " (${session.evaluate("percent(p)", mapOf("p" to (v / values[0]).toDouble())).asText()})" else "", style = MaterialTheme.typography.labelMedium)
                Box(Modifier.fillMaxWidth((v / top).coerceIn(0.02f, 1f)).height(28.dp).background(c, MaterialTheme.shapes.small))
            }
        } }
    }
}
