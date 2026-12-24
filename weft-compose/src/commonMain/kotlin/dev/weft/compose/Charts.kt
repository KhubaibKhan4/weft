package dev.weft.compose

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import dev.weft.core.*

private class Series(val name: String, val values: List<Float>, val color: Color)
internal val PALETTE = listOf(0xFF3B6FD9, 0xFFE07B39, 0xFF2A9D74, 0xFFB5478F, 0xFF8A6FDF, 0xFFC9A227).map { Color(it) }
internal fun finite(v: Any?) = (v.asNumber()?.takeIf { it.isFinite() } ?: 0.0).coerceIn(-1e12, 1e12).toFloat()

/** A round axis maximum: 1, 2, 2.5, 5 or 10 times a power of ten. */
internal fun niceMax(v: Float): Float {
    if (v <= 0f) return 1f
    var p = 1f; while (p * 10 <= v) p *= 10; while (p > v) p /= 10
    return listOf(1f, 2f, 2.5f, 5f, 10f).first { it * p >= v * 0.9999f } * p
}

private fun line(values: List<Float>, area: Rect, min: Float, max: Float, progress: Float): Path = Path().apply {
    val span = (max - min).takeIf { it > 0 } ?: 1f
    values.forEachIndexed { i, v ->
        val x = if (values.size < 2) area.center.x else area.left + area.width * i / (values.size - 1)
        val y = area.bottom - area.height * ((v - min) / span) * progress
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
}

internal val chartRenderers: Map<String, Renderer> = renderers {
    r("chart") {
        val kind = props.text("kind")
        val palette = props.list("colors").mapNotNull { weftColor(it) }.ifEmpty { PALETTE }
        val labels = props.list("labels").map { it.asText() }
        val series = props.list("series").map { it.asMap() }.mapIndexed { i, s -> Series(s["name"].asText(), s["values"].asList().take(2_000).map(::finite), weftColor(s["color"]) ?: palette[i % palette.size]) }
            .ifEmpty { listOf(Series("", props.list("values").take(2_000).map(::finite), palette[0])) }
        val pie = kind == "pie" || kind == "donut"
        val slices = if (pie) series[0].values.map { it.coerceAtLeast(0f) } else emptyList()
        val summary = if (pie) slices.mapIndexed { i, v -> "${labels.getOrNull(i) ?: "Item ${i + 1}"} ${v.toDouble().asText()}" }.joinToString() else series.joinToString("; ") { s -> s.name + " " + s.values.take(20).joinToString { it.toDouble().asText() } }
        val anim = remember { Animatable(0f) }
        val move = calm<Float>(tween(600)); LaunchedEffect(Unit) { anim.animateTo(1f, move) }
        val grid = MaterialTheme.colorScheme.outlineVariant; val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant); val measurer = rememberTextMeasurer()
        val top = niceMax(series.maxOfOrNull { it.values.maxOrNull() ?: 0f } ?: 0f); val low = series.minOfOrNull { it.values.minOrNull() ?: 0f } ?: 0f; val bottom = if (low < 0) -niceMax(-low) else 0f
        Column(modifier.semantics(mergeDescendants = true) { if (node.a11y?.label == null) contentDescription = "Chart. $summary" }) {
            Canvas(Modifier.fillMaxWidth().height((dp(props.values["height"]) ?: 200.dp).coerceAtLeast(40.dp))) {
                if (pie) {
                    val total = slices.sum(); if (total <= 0f) return@Canvas
                    val d = size.minDimension; val w = d * 0.22f; var start = -90f
                    slices.forEachIndexed { i, v ->
                        val sweep = v / total * 360f * anim.value; val c = palette[i % palette.size]
                        if (kind == "donut") drawArc(c, start, sweep, false, Offset((size.width - d + w) / 2, w / 2), Size(d - w, d - w), style = Stroke(w)) else drawArc(c, start, sweep, true, Offset((size.width - d) / 2, 0f), Size(d, d))
                        start += sweep
                    }
                    return@Canvas
                }
                val ticks = (0..4).map { bottom + (top - bottom) * it / 4 }
                val names = ticks.map { measurer.measure(formatTick(it), style) }
                val gutter = names.maxOf { it.size.width } + 8.dp.toPx(); val foot = if (labels.isEmpty()) 4.dp.toPx() else 20.dp.toPx(); val head = names[0].size.height / 2f
                if (size.width <= gutter || size.height <= foot + head) return@Canvas
                val area = Rect(gutter, head, size.width, size.height - foot)
                fun y(v: Float) = area.bottom - area.height * (v - bottom) / (top - bottom)
                ticks.forEachIndexed { i, t -> drawLine(grid, Offset(area.left, y(t)), Offset(area.right, y(t)), 1f); drawText(names[i], topLeft = Offset(gutter - 8.dp.toPx() - names[i].size.width, y(t) - names[i].size.height / 2)) }
                val count = series.maxOf { it.values.size }; if (count == 0) return@Canvas
                if (kind == "bar") {
                    val slot = area.width / count; val bar = slot * 0.7f / series.size
                    series.forEachIndexed { s, data -> data.values.forEachIndexed { i, v ->
                        val zero = y(0f); val end = zero + (y(v) - zero) * anim.value
                        drawRect(data.color, Offset(area.left + slot * i + slot * 0.15f + bar * s, minOf(zero, end)), Size((bar - 1f).coerceAtLeast(0.5f), kotlin.math.abs(end - zero)))
                    } }
                } else series.filter { it.values.isNotEmpty() }.forEach { s ->
                    val p = line(s.values, area, bottom, top, 1f)
                    clipRect(right = area.left + area.width * anim.value + 2f) {
                        if (kind == "area") drawPath(Path().apply { addPath(p); lineTo(area.right, y(0f)); lineTo(area.left, y(0f)); close() }, s.color.copy(alpha = 0.18f))
                        drawPath(p, s.color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        if (s.values.size == 1) drawCircle(s.color, 4.dp.toPx(), Offset(area.center.x, y(s.values[0])))
                    }
                }
                // Skip labels that would collide.
                var free = area.left
                labels.take(count).forEachIndexed { i, l ->
                    val t = measurer.measure(l, style); val x = if (kind == "bar") area.left + area.width * (i + 0.5f) / count else if (count == 1) area.center.x else area.left + area.width * i / (count - 1)
                    val left = (x - t.size.width / 2).coerceIn(area.left, (area.right - t.size.width).coerceAtLeast(area.left))
                    if (left >= free) { drawText(t, topLeft = Offset(left, area.bottom + 4.dp.toPx())); free = left + t.size.width + 6.dp.toPx() }
                }
            }
            if (props.bool("legend", pie || series.size > 1)) @OptIn(ExperimentalLayoutApi::class) FlowRow(Modifier.padding(top = 8.dp).clearAndSetSemantics { }, Arrangement.spacedBy(12.dp)) {
                val entries = if (pie) slices.indices.map { (labels.getOrNull(it) ?: "") to palette[it % palette.size] } else series.map { it.name to it.color }
                entries.take(30).forEach { (n, c) -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).background(c, CircleShape)); Text(n, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium) } }
            }
        }
    }
    r("sparkline") {
        val values = props.list("values").take(2_000).map(::finite); val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary
        Canvas(modifier.height((dp(props.values["height"]) ?: 32.dp).coerceAtLeast(8.dp)).width(96.dp).semantics { if (node.a11y?.label == null) contentDescription = "Trend" }) {
            if (values.size > 1) drawPath(line(values, Rect(0f, 2f, size.width, size.height - 2f), values.min(), values.max(), 1f), color, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        }
    }
    r("canvas") {
        val w = props.number("width", 100.0, 1.0..100_000.0).toFloat(); val h = props.number("height", 100.0, 1.0..100_000.0).toFloat()
        val measurer = rememberTextMeasurer(); val base = LocalContentColor.current
        class Op(val m: Map<String, Any?>, val fill: Color?, val stroke: Color?, val path: Path?)
        val ops = props.list("ops").take(2_000).map { o -> val m = o.asMap(); Op(m, weftColor(m["fill"]), weftColor(m["stroke"]), if (m["op"] == "path") remember(m["d"]) { runCatching { PathParser().parsePathString(m["d"].asText()).toPath() }.getOrNull() } else null) }
        Canvas(modifier.aspectRatio((w / h).coerceIn(0.01f, 100f)).size(w.coerceIn(1f, 5_000f).dp, h.coerceIn(1f, 5_000f).dp)) {
            scale(size.width / w, size.height / h, Offset.Zero) { ops.forEach { op ->
                fun n(k: String): Float = finite(op.m[k])
                fun len(k: String) = n(k).coerceAtLeast(0f)
                fun paint(draw: (Color, DrawStyle) -> Unit) { val fill = op.fill ?: if (op.stroke == null) base else null; fill?.let { draw(it, Fill) }; op.stroke?.let { draw(it, Stroke(len("strokeWidth").takeIf { s -> s > 0 } ?: 1f)) } }
                when (op.m["op"]) {
                    "rect" -> paint { c, s -> drawRoundRect(c, Offset(n("x"), n("y")), Size(len("w"), len("h")), CornerRadius(len("r")), s) }
                    "circle" -> paint { c, s -> drawCircle(c, len("r"), Offset(n("x"), n("y")), style = s) }
                    "line" -> drawLine(op.stroke ?: base, Offset(n("x1"), n("y1")), Offset(n("x2"), n("y2")), len("strokeWidth").takeIf { it > 0 } ?: 1f, StrokeCap.Round)
                    "path" -> op.path?.let { p -> paint { c, s -> drawPath(p, c, style = s) } }
                    "text" -> drawText(measurer.measure(op.m["text"].asText(), TextStyle(op.fill ?: base, (len("size").takeIf { it > 0 } ?: 12f).coerceAtMost(500f).toSp())), topLeft = Offset(n("x"), n("y")))
                }
            } }
        }
    }
}

private fun formatTick(v: Float): String = MapScope(mapOf("v" to v.toDouble())).eval(if (kotlin.math.abs(v) >= 1000) "compact(v)" else "string(round(v, 2))").asText()
