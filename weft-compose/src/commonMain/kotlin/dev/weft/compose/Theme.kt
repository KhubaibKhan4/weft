package dev.weft.compose

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

internal val LocalPalette = staticCompositionLocalOf<Map<String, Color>> { emptyMap() }

/** The colors the system made from the wallpaper, or null where there are none. */
/** `android`, `ios`, `desktop` or `web`. */
internal expect val PLATFORM: String
@Composable
internal expect fun dynamicScheme(dark: Boolean): ColorScheme?

/** Applies a document's colors on top of the app's own theme, so a payload without a theme looks native. */
@Composable
internal fun WeftTheme(spec: ThemeSpec?, dark: Boolean, chosen: Boolean, content: @Composable () -> Unit) {
    // A user who picked light or dark in the app expects it even on screens without a theme.
    if (spec == null) { if (chosen) MaterialTheme(remember(dark) { if (dark) darkColorScheme() else lightColorScheme() }) { Surface { content() } } else content(); return }
    val custom = remember(spec, dark) { (if (dark) spec.dark.ifEmpty { spec.light } else spec.light).mapNotNull { (k, v) -> parseColor(v)?.let { k to Color(it) } }.toMap() }
    val base = MaterialTheme.colorScheme
    val hasDark = !dark || spec.dark.isNotEmpty()
    val scheme = remember(custom, base) { if (custom.isEmpty()) base else (if (dark && hasDark) darkColorScheme() else if (dark) base else lightColorScheme()).override(custom) }
    val own = if (spec.dynamic) dynamicScheme(dark) else null
    val density = LocalDensity.current
    val scaled = remember(density, spec.fontScale) { Density(density.density, density.fontScale * spec.fontScale.coerceIn(0.5f, 3f)) }
    CompositionLocalProvider(LocalPalette provides if (own == null) custom else custom.filterKeys { it !in ROLES }, LocalDensity provides scaled) { MaterialTheme(own ?: scheme, corners(spec.radius, MaterialTheme.shapes), content = content) }
}

/** `small`, `medium` and `large` in the theme's `radius` also shape cards, menus and the other built-in parts. */
@Composable
private fun corners(radius: Map<String, Float>, base: Shapes): Shapes = remember(radius, base) {
    fun of(name: String) = radius[name]?.takeIf { it.isFinite() }?.let { RoundedCornerShape(it.coerceIn(0f, MAX_DP.toFloat()).dp) }
    base.copy(small = of("small") ?: base.small, medium = of("medium") ?: base.medium, large = of("large") ?: base.large)
}

private val ROLES = listOf("primary", "primaryContainer", "secondary", "secondaryContainer", "tertiary", "tertiaryContainer", "background", "surface", "surfaceVariant", "error", "outline", "surfaceContainer", "surfaceContainerHigh", "surfaceContainerHighest", "surfaceContainerLow").flatMapTo(mutableSetOf()) { listOf(it, "on" + it.replaceFirstChar(Char::uppercase)) }

private fun ColorScheme.override(c: Map<String, Color>): ColorScheme {
    /** A brand color without its `on` partner gets readable black or white text. */
    fun on(role: String, fallback: Color): Color {
        c["on" + role.replaceFirstChar { it.uppercase() }]?.let { return it }
        val background = c[role] ?: return fallback
        val argb = background.toArgb().toLong() and 0xffffffffL
        return if (contrast(argb, 0xffffffff) >= contrast(argb, 0xff000000)) Color.White else Color.Black
    }
    return copy(
        primary = c["primary"] ?: primary, onPrimary = on("primary", onPrimary),
        primaryContainer = c["primaryContainer"] ?: primaryContainer, onPrimaryContainer = on("primaryContainer", onPrimaryContainer),
        secondary = c["secondary"] ?: secondary, onSecondary = on("secondary", onSecondary),
        secondaryContainer = c["secondaryContainer"] ?: secondaryContainer, onSecondaryContainer = on("secondaryContainer", onSecondaryContainer),
        tertiary = c["tertiary"] ?: tertiary, onTertiary = on("tertiary", onTertiary),
        tertiaryContainer = c["tertiaryContainer"] ?: tertiaryContainer, onTertiaryContainer = on("tertiaryContainer", onTertiaryContainer),
        background = c["background"] ?: background, onBackground = on("background", onBackground),
        surface = c["surface"] ?: surface, onSurface = on("surface", onSurface),
        surfaceVariant = c["surfaceVariant"] ?: surfaceVariant, onSurfaceVariant = on("surfaceVariant", onSurfaceVariant),
        error = c["error"] ?: error, onError = on("error", onError), outline = c["outline"] ?: outline,
        surfaceContainer = c["surfaceContainer"] ?: surfaceContainer, surfaceContainerHigh = c["surfaceContainerHigh"] ?: surfaceContainerHigh,
        surfaceContainerHighest = c["surfaceContainerHighest"] ?: surfaceContainerHighest, surfaceContainerLow = c["surfaceContainerLow"] ?: surfaceContainerLow,
    )
}

/** Resolves a hex value, a document color name or a Material role. Unknown names give null. */
@Composable
public fun weftColor(value: Any?): Color? {
    val name = value as? String ?: return null
    parseColor(name)?.let { return Color(it) }
    LocalPalette.current[name]?.let { return it }
    val s = MaterialTheme.colorScheme
    return when (name) {
        "primary" -> s.primary; "onPrimary" -> s.onPrimary; "primaryContainer" -> s.primaryContainer; "onPrimaryContainer" -> s.onPrimaryContainer
        "secondary" -> s.secondary; "onSecondary" -> s.onSecondary; "secondaryContainer" -> s.secondaryContainer; "onSecondaryContainer" -> s.onSecondaryContainer
        "tertiary" -> s.tertiary; "onTertiary" -> s.onTertiary; "tertiaryContainer" -> s.tertiaryContainer; "onTertiaryContainer" -> s.onTertiaryContainer
        "background" -> s.background; "onBackground" -> s.onBackground; "surface" -> s.surface; "onSurface" -> s.onSurface
        "surfaceVariant" -> s.surfaceVariant; "onSurfaceVariant" -> s.onSurfaceVariant; "surfaceContainer" -> s.surfaceContainer
        "surfaceContainerLow" -> s.surfaceContainerLow; "surfaceContainerHigh" -> s.surfaceContainerHigh; "surfaceContainerHighest" -> s.surfaceContainerHighest
        "error" -> s.error; "onError" -> s.onError; "outline" -> s.outline; "outlineVariant" -> s.outlineVariant; "transparent" -> Color.Transparent
        else -> null
    }
}

/** Something readable on [color]: the theme's own pair where that can be read, and otherwise black or white. */
@Composable
internal fun onColor(color: Color): Color {
    val own = contentColorFor(color); val a = color.luminance() + .05f; val b = own.luminance() + .05f
    return if (own != Color.Unspecified && maxOf(a, b) / minOf(a, b) >= 4.5f) own else if (a > .23f) Color(0xFF17201C) else Color.White
}

@Composable
internal fun textStyle(name: String?, default: TextStyle = LocalTextStyle.current): TextStyle {
    val t = MaterialTheme.typography
    return when (name) {
        "displayLarge" -> t.displayLarge; "displayMedium" -> t.displayMedium; "displaySmall" -> t.displaySmall
        "headlineLarge" -> t.headlineLarge; "headlineMedium" -> t.headlineMedium; "headlineSmall" -> t.headlineSmall
        "titleLarge" -> t.titleLarge; "titleMedium" -> t.titleMedium; "titleSmall" -> t.titleSmall
        "bodyLarge" -> t.bodyLarge; "bodyMedium" -> t.bodyMedium; "bodySmall" -> t.bodySmall
        "labelLarge" -> t.labelLarge; "labelMedium" -> t.labelMedium; "labelSmall" -> t.labelSmall
        else -> default
    }
}

private const val MAX_DP = 5_000.0

/** A size in dp, or a token from the theme's `spacing` or `radius`. Negative and absurd values are clamped, not thrown on. */
@Composable
internal fun dp(value: Any?, tokens: (ThemeSpec) -> Map<String, Float> = { it.spacing }): Dp? {
    if (value is Boolean) return null
    val n = value.asNumber() ?: (value as? String)?.let { LocalWeft.current.current.theme?.let(tokens)?.get(it)?.toDouble() } ?: return null
    return if (n.isNaN()) null else n.coerceIn(0.0, MAX_DP).dp
}

@Composable
private fun padding(value: Any?): PaddingValues? {
    if (value !is Map<*, *>) return dp(value)?.let { PaddingValues(it) }
    val all = dp(value["all"]) ?: 0.dp
    val h = dp(value["horizontal"]) ?: all; val v = dp(value["vertical"]) ?: all
    return PaddingValues(dp(value["start"]) ?: h, dp(value["top"]) ?: v, dp(value["end"]) ?: h, dp(value["bottom"]) ?: v)
}

@Composable
internal fun shape(value: Any?): Shape? {
    if (value is List<*>) { val c = value.map { dp(it, ThemeSpec::radius) ?: 0.dp }; return if (c.size == 4) RoundedCornerShape(c[0], c[1], c[2], c[3]) else null }
    if (value == "full") return RoundedCornerShape(50)
    return dp(value, ThemeSpec::radius)?.let { RoundedCornerShape(it) }
}

@Composable
private fun brush(value: Any?): Brush? {
    val m = value as? Map<*, *> ?: return null
    val colors = m["colors"].asList().map { weftColor(it) ?: Color.Transparent }
    if (colors.size < 2) return null
    if (m["type"] == "radial") return Brush.radialGradient(colors)
    val angle = (m["angle"].asNumber()?.takeIf { it.isFinite() } ?: 90.0) * kotlin.math.PI / 180
    return remember(colors, angle) {
        object : ShaderBrush() {
            override fun createShader(size: androidx.compose.ui.geometry.Size): Shader {
                val dx = (cos(angle) * size.width / 2).toFloat(); val dy = (sin(angle) * size.height / 2).toFloat()
                val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
                return LinearGradientShader(androidx.compose.ui.geometry.Offset(c.x - dx, c.y - dy), androidx.compose.ui.geometry.Offset(c.x + dx, c.y + dy), colors)
            }
        }
    }
}

/** Animates a number when the node has an `animate` block. */
@Composable
private fun animated(value: Float, on: Boolean): Float = if (on) animateFloatAsState(value, tween(300)).value else value

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun nodeModifier(scope: NodeScope, m: Map<String, Any?>, label: String?, stateText: String?, outer: Modifier, gestures: Boolean): Modifier {
    val node = scope.node
    val motion = node.animate != null && !reducedMotion()
    val latest by rememberUpdatedState(scope)
    var r = outer
    padding(m["margin"])?.let { r = r.padding(it) }
    if (m["safeArea"].asBool()) r = r.safeDrawingPadding()
    m["offset"].asMap().takeIf { it.isNotEmpty() }?.let { o ->
        val x = animated((o["x"].asNumber() ?: 0.0).coerceIn(-MAX_DP, MAX_DP).toFloat(), motion); val y = animated((o["y"].asNumber() ?: 0.0).coerceIn(-MAX_DP, MAX_DP).toFloat(), motion)
        r = r.offset(x.dp, y.dp)
    }
    fun fraction(v: Any?): Float? = when (v) { true -> 1f; is Double -> v.takeIf { it > 0 }?.coerceAtMost(1.0)?.toFloat(); else -> null }
    val min = dp(m["minWidth"]) to dp(m["minHeight"]); val max = dp(m["maxWidth"]) to dp(m["maxHeight"])
    if (min.first != null || max.first != null) r = r.widthIn(min.first ?: Dp.Unspecified, max.first ?: Dp.Unspecified)
    if (min.second != null || max.second != null) r = r.heightIn(min.second ?: Dp.Unspecified, max.second ?: Dp.Unspecified)
    (fraction(m["fill"]) ?: fraction(m["fillWidth"]))?.let { r = r.fillMaxWidth(it) }
    (fraction(m["fill"]) ?: fraction(m["fillHeight"]))?.let { r = r.fillMaxHeight(it) }
    dp(m["size"])?.let { r = r.size(it) }
    dp(m["width"])?.let { r = r.width(it) }
    dp(m["height"])?.let { r = r.height(it) }
    m["aspectRatio"].asNumber()?.takeIf { it in 0.01..100.0 }?.let { r = r.aspectRatio(it.toFloat()) }
    val shape = shape(m["radius"])
    dp(m["shadow"])?.takeIf { it > 0.dp }?.let { r = r.shadow(it.coerceAtMost(100.dp), shape ?: RectangleShape) }
    m["alpha"].asNumber()?.takeIf { !it.isNaN() }?.let { r = r.alpha(animated(it.coerceIn(0.0, 1.0).toFloat(), motion)) }
    m["rotate"].asNumber()?.takeIf { it.isFinite() }?.let { r = r.rotate(animated(it.toFloat(), motion)) }
    m["scale"].asNumber()?.takeIf { it.isFinite() }?.let { r = r.scale(animated(it.coerceIn(0.0, 20.0).toFloat(), motion)) }
    // Capped: a huge radius under an animation freezes browsers for half a minute.
    dp(m["blur"])?.takeIf { it > 0.dp }?.let { r = r.blur(it.coerceAtMost(100.dp)) }
    if (shape != null) r = r.clip(shape)
    val gradient = brush(m["background"])
    if (gradient != null) r = r.background(gradient) else weftColor(m["background"])?.let { c -> r = r.background(if (motion) animateColorAsState(c, tween(300)).value else c) }
    m["border"].asMap().takeIf { it.isNotEmpty() }?.let { b -> r = r.border(dp(b["width"])?.coerceAtMost(100.dp) ?: 1.dp, weftColor(b["color"]) ?: MaterialTheme.colorScheme.outline, shape ?: RectangleShape) }
    if (gestures && (scope.handles("click") || scope.handles("longPress") || scope.handles("doubleClick"))) {
        r = r.combinedClickable(
            role = role(node.a11y?.role) ?: Role.Button,
            onLongClick = if (scope.handles("longPress")) ({ scope.fire("longPress") }) else null,
            onDoubleClick = if (scope.handles("doubleClick")) ({ scope.fire("doubleClick") }) else null,
        ) { scope.fire("click") }
    }
    padding(m["padding"])?.let { r = r.padding(it) }
    node.id?.let { r = r.then(target(scope, it)).testTag(it) }
    if (scope.handles("hoverStart") || scope.handles("hoverEnd")) r = r.pointerInput(scope.key) { awaitPointerEventScope { while (true) when (awaitPointerEvent().type) { PointerEventType.Enter -> latest.fire("hoverStart"); PointerEventType.Exit -> latest.fire("hoverEnd") } } }
    node.a11y?.let { a ->
        r = if (a.hidden) r.clearAndSetSemantics { } else r.semantics {
            label?.let { contentDescription = it }
            stateText?.let { stateDescription = it }
            role(a.role)?.let { role = it }
            if (a.heading) heading()
            when (a.live) { "polite" -> liveRegion = LiveRegionMode.Polite; "assertive" -> liveRegion = LiveRegionMode.Assertive }
        }
    }
    if (node.track != null || scope.handles("appear") || scope.handles("disappear")) r = r.then(visibility(scope))
    return r
}

/** Makes a node with an id reachable by the `scrollTo` and `focus` actions. */
@Composable
private fun target(scope: NodeScope, id: String): Modifier {
    val target = remember { Target(BringIntoViewRequester(), FocusRequester()) }
    DisposableEffect(id) { scope.weft.targets[id] = target; onDispose { if (scope.weft.targets[id] === target) scope.weft.targets.remove(id) } }
    return Modifier.bringIntoViewRequester(target.view).focusRequester(target.focus)
}

private fun role(name: String?): Role? = when (name) {
    "button" -> Role.Button; "checkbox" -> Role.Checkbox; "switch" -> Role.Switch; "radio" -> Role.RadioButton; "tab" -> Role.Tab; "image" -> Role.Image; "dropdown" -> Role.DropdownList; else -> null
}

/** Measures how much of the node is really on screen, after clipping by scrollers and the window. */
@Composable
private fun visibility(scope: NodeScope): Modifier {
    var fraction by remember { mutableFloatStateOf(0f) }
    val track = scope.node.track
    val threshold = track?.threshold?.coerceIn(0.01f, 1f) ?: 0.01f
    // Rounding in layout can leave a fully visible node at 0.999.
    val visible by remember(threshold) { derivedStateOf { fraction >= threshold - 0.005f } }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            if (track != null) { delay(track.dwellMs.coerceIn(0, 600_000)); scope.session.impression(scope.key, track, scope.locals) }
            if (!shown) { shown = true; scope.fire("appear") }
        } else if (shown) { shown = false; scope.fire("disappear") }
    }
    return Modifier.onGloballyPositioned { c ->
        val area = c.size.width.toFloat() * c.size.height
        val b = c.boundsInWindow()
        fraction = if (area <= 0f) 0f else (b.width.coerceAtLeast(0f) * b.height.coerceAtLeast(0f) / area)
    }
}
