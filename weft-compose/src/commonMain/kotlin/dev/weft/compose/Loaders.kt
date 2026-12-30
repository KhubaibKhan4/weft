package dev.weft.compose

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.delay
import kotlin.math.*

internal val loaderRenderers: Map<String, Renderer> = renderers {
    r("loader") {
        val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary; val text = props.textOrNull("text")
        Column(modifier.semantics(mergeDescendants = true) { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate; if (text == null) contentDescription = "Loading" }, Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Loader(props.text("style"), color, (dp(props.values["size"]) ?: 48.dp).coerceIn(8.dp, 400.dp), props.number("speed", 1.0, 0.1..10.0))
            if (text != null) Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
    r("splash") {
        val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary; val end = weftColor(props.values["endColor"]); val on = weftColor(props.values["contentColor"]) ?: onColor(color)
        val how = props.text("animation").ifEmpty { "rise" }; val still = reducedMotion() || how == "none"
        var shown by remember { mutableStateOf(still) }; val enter by animateFloatAsState(if (shown) 1f else 0f, if (still) snap() else tween(700, easing = CubicBezierEasing(.2f, .8f, .2f, 1f)))
        val wait = props.number("durationMs", 1_800.0, 0.0..60_000.0).toLong()
        LaunchedEffect(Unit) { shown = true }
        LaunchedEffect(wait) { if (wait > 0 && handles("finish")) { delay(wait); fire("finish") } }
        BoxWithConstraints(modifier) {
            // Inside a scroller there is no height to fill.
            val fill = if (maxHeight == Dp.Infinity) Modifier.fillMaxWidth().height(480.dp) else Modifier.fillMaxSize()
            Box(fill.background(Brush.linearGradient(listOf(color, end ?: color))).then(if (handles("click")) Modifier.clickable { fire("click") } else Modifier).padding(32.dp), Alignment.Center) {
                CompositionLocalProvider(LocalContentColor provides on) {
                    Column(Modifier.graphicsLayer {
                        alpha = enter
                        when (how) { "scale" -> { scaleX = .7f + .3f * enter; scaleY = scaleX }; "rise" -> translationY = (1f - enter) * 28.dp.toPx() }
                    }, Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                        val size = (dp(props.values["imageSize"]) ?: 96.dp).coerceIn(16.dp, 400.dp); val image = props.textOrNull("image")
                        if (image != null) Picture(image, null, Modifier.size(size)) else props.textOrNull("icon")?.let { WeftIcon(it, null, Modifier.size(size), on) }
                        props.textOrNull("title")?.let { Text(it, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center) }
                        props.textOrNull("subtitle")?.let { Text(it, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
                        Children()
                    }
                    val loader = props.text("loader"); if (loader.isNotEmpty() && loader != "none") Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).semantics { contentDescription = "Loading" }) { Loader(loader, on, 36.dp, 1.0) }
                }
            }
        }
    }
}

/** One turn of [style] every second or so. Without movement it shows a single moment, so it still reads as loading. */
@Composable
private fun Loader(style: String, color: Color, size: Dp, speed: Double) {
    if (style.isEmpty() || style == "spinner") {
        if (reducedMotion()) CircularProgressIndicator({ .7f }, Modifier.size(size), color) else CircularProgressIndicator(Modifier.size(size), color); return
    }
    val turn = if (reducedMotion()) null else rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween((1_200 / speed).toInt().coerceIn(100, 12_000), easing = LinearEasing)))
    val wide = style == "dots" || style == "bounce"
    Canvas(Modifier.size(size, if (wide) size * .5f else size)) { shape(style, color, turn?.value ?: .3f) }
}

/** From 0 to 1 and back, once per turn, [late] by a part of the turn. */
private fun wave(t: Float, late: Float): Float = (1f - cos(2 * PI.toFloat() * (t - late))) / 2

private fun DrawScope.shape(style: String, color: Color, t: Float) {
    val s = size.minDimension; val middle = Offset(size.width / 2, size.height / 2)
    when (style) {
        "dots" -> repeat(3) { i -> val w = wave(t, i * .16f); drawCircle(color.copy(alpha = color.alpha * (.3f + .7f * w)), size.width * (.09f + .04f * w), Offset(size.width * (.17f + .33f * i), middle.y)) }
        "bounce" -> { val r = size.width * .11f; repeat(3) { i -> drawCircle(color, r, Offset(size.width * (.17f + .33f * i), size.height - r - (size.height - 2 * r) * wave(t, i * .14f).pow(2))) } }
        "bars" -> repeat(5) { i -> val w = size.width * .11f; val h = size.height * (.3f + .7f * wave(t, i * .12f)); drawRoundRect(color, Offset(size.width * (.045f + .2f * i), (size.height - h) / 2), Size(w, h), CornerRadius(w / 2)) }
        "pulse" -> { val w = wave(t, 0f); drawCircle(color.copy(alpha = color.alpha * .25f), s / 2 * (.6f + .4f * w), middle); drawCircle(color, s / 2 * (.35f + .15f * w), middle) }
        "ripple" -> repeat(2) { i -> val p = (t + i * .5f) % 1f; drawCircle(color.copy(alpha = color.alpha * (1f - p)), (s / 2 - s * .04f) * p, middle, style = Stroke(s * .07f)) }
        "orbit" -> repeat(8) { i -> val a = 2 * PI.toFloat() * i / 8; drawCircle(color.copy(alpha = color.alpha * (.18f + .82f * ((i / 8f - t + 1f) % 1f).let { 1f - it }.pow(2))), s * .075f, middle + Offset(sin(a), -cos(a)) * (s * .41f)) }
        "grid" -> { val g = s * .06f; val c = (s - 2 * g) / 3; repeat(9) { i -> val x = i % 3; val y = i / 3; drawRoundRect(color.copy(alpha = color.alpha * (.2f + .8f * wave(t, (x + y) * .11f))), Offset(middle.x - s / 2 + x * (c + g), middle.y - s / 2 + y * (c + g)), Size(c, c), CornerRadius(c * .25f)) } }
        else -> { val w = s * .1f; val at = Offset(middle.x - s / 2 + w / 2, middle.y - s / 2 + w / 2); val box = Size(s - w, s - w); drawArc(color.copy(alpha = color.alpha * .18f), 0f, 360f, false, at, box, style = Stroke(w)); drawArc(color, 360f * t - 90f, 90f, false, at, box, style = Stroke(w, cap = StrokeCap.Round)) }
    }
}
