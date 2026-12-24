@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package dev.weft.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable private fun NodeScope.space(name: String = "spacing") = dp(props.values[name]) ?: 0.dp

@Composable
private fun NodeScope.SectionTitle(c: Expanded) {
    val header = c.node.slots["header"]
    if (header != null) RenderNodes(listOf(header), c.locals, c.key + "@header") else {
        val title = runCatching { session.scope(c.locals).resolve(c.node.props["title"]?.toValue()).asText() }.getOrDefault("")
        Text(title, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}

/** Items of {label, icon, value, badge}, as in `bottomBar`. */
private class Destination(val label: String, val icon: String, val value: Any?, val badge: String?)
private fun NodeScope.destinations() = props.list("items").take(50).map { raw -> val m = raw.asMap(); Destination(m["label"].asText(), m["icon"].asText(), m["value"] ?: m["label"], m["badge"]?.asText()?.takeIf { it.isNotEmpty() && it != "0" }) }

internal val moreLayoutRenderers: Map<String, Renderer> = renderers {
    r("masonry") {
        val items = children(); val columns = props.int("columns", 2, 1..24); val minCell = dp(props.values["minCell"])?.coerceAtLeast(24.dp); val spacing = space()
        if (LocalScrollsVertically.current) Row(modifier, Arrangement.spacedBy(spacing)) {
            for (c in 0 until columns) Column(Modifier.weight(1f), Arrangement.spacedBy(spacing)) { items.filterIndexed { i, _ -> i % columns == c }.forEach { key(it.key) { Child(it) } } }
        } else CompositionLocalProvider(LocalScrollsVertically provides true) {
            LazyVerticalStaggeredGrid(if (minCell != null) StaggeredGridCells.Adaptive(minCell) else StaggeredGridCells.Fixed(columns), modifier, rememberLazyStaggeredGridState(), PaddingValues(space("padding")), verticalItemSpacing = spacing, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                items(items.size, { items[it].key }, { items[it].node.type }) { Child(items[it]) }
            }
        }
    }
    r("section") { Column(modifier, Arrangement.spacedBy(space())) { SectionTitle(Expanded(node, locals, key)); Children() } }
    r("sections") {
        val groups = children()
        val rows = groups.map { g -> key(g.key) { if (g.node.type == "section") expanded(g.node.children, g.locals, g.key) else listOf(g) } }
        if (LocalScrollsVertically.current) Column(modifier, Arrangement.spacedBy(space())) { groups.forEachIndexed { i, g -> key(g.key) { if (g.node.type == "section") SectionTitle(g); rows[i].forEach { key(it.key) { Child(it) } } } } }
        else CompositionLocalProvider(LocalScrollsVertically provides true) {
            LazyColumn(modifier, contentPadding = PaddingValues(space("padding")), verticalArrangement = Arrangement.spacedBy(space())) {
                groups.forEachIndexed { i, g ->
                    if (g.node.type == "section") stickyHeader(g.key + "#title", "title") { SectionTitle(g) }
                    items(rows[i], { it.key }, { it.node.type }) { Child(it) }
                }
            }
        }
    }
    r("navigationRail") {
        val selected = bound()
        // The rail fills the height it is given, and there is none inside a scroller.
        BoxWithConstraints(modifier) { NavigationRail(if (maxHeight == Dp.Infinity) Modifier.height((destinations().size.coerceAtLeast(1) * 72).dp) else Modifier, header = if ("header" in node.slots) ({ Slot("header") }) else null) {
            destinations().take(7).forEach { d -> NavigationRailItem(selected == d.value, { update(d.value) }, { BadgedBox({ d.badge?.let { Badge { Text(it) } } }) { WeftIcon(d.icon, null) } }, label = { Text(d.label, maxLines = 1) }) }
        } }
    }
    r("drawer") {
        val open = bound("openBind").asBool(); val selected = bound(); val scope = rememberCoroutineScope()
        BoxWithConstraints(modifier) {
            if (maxHeight == Dp.Infinity || maxWidth == Dp.Infinity) Children() else {
                val state = rememberDrawerState(if (open) DrawerValue.Open else DrawerValue.Closed)
                LaunchedEffect(open) { if (open) state.open() else state.close() }
                LaunchedEffect(state) { snapshotFlow { state.currentValue }.collect { v -> props.textOrNull("openBind")?.let { path -> val now = v == DrawerValue.Open; if (session[path].asBool() != now && !state.isAnimationRunning) session.bind(path, now) } } }
                ModalNavigationDrawer({
                    ModalDrawerSheet(drawerState = state) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                            CompositionLocalProvider(LocalScrollsVertically provides true) { Slot("header") }
                            destinations().forEach { d -> NavigationDrawerItem({ Text(d.label) }, selected == d.value, { update(d.value); scope.launch { state.close() } }, icon = if (d.icon.isEmpty()) null else ({ WeftIcon(d.icon, null) }), badge = d.badge?.let { { Text(it) } }) }
                        }
                    }
                }, drawerState = state) { Children() }
            }
        }
    }
    r("listDetail") {
        val showing = bound().asBool()
        BoxWithConstraints(modifier) {
            val room = maxWidth; val tall = maxHeight != Dp.Infinity
            val wide = maxWidth != Dp.Infinity && maxWidth >= (dp(props.values["breakpoint"]) ?: 720.dp)
            if (wide) Row { Box(Modifier.width((dp(props.values["listWidth"]) ?: 320.dp).coerceIn(0.dp, room * 0.6f))) { Slot("list") }; if (tall) VerticalDivider(); Box(Modifier.weight(1f)) { if (showing) Slot("detail") else Slot("empty") } }
            else if (showing) { SystemBack { update(false) }; Slot("detail") } else Slot("list")
        }
    }
    r("collapsingHeader") {
        BoxWithConstraints(modifier) {
            if (maxHeight == Dp.Infinity) Column { Text(props.text("title"), Modifier.padding(16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium); Children() } else {
                val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
                Scaffold(Modifier.fillMaxSize().nestedScroll(behavior.nestedScrollConnection), {
                    LargeTopAppBar({ Text(props.text("title"), maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { Slot("leading") }, actions = { Slot("actions") }, scrollBehavior = behavior)
                }) { p -> Box(Modifier.padding(p)) { Children() } }
            }
        }
    }
    r("reorderable") {
        val items = children(); val path = props.text("bind"); val gap = with(androidx.compose.ui.platform.LocalDensity.current) { space().toPx() }
        val heights = remember { mutableStateMapOf<Int, Int>() }
        var held by remember { mutableStateOf<Int?>(null) }; var shift by remember { mutableFloatStateOf(0f) }
        val count by rememberUpdatedState(items.size)
        fun move(from: Int, to: Int): Boolean { val l = session[path].asList(); if (from !in l.indices || to !in l.indices) return false; session.bind(path, l.toMutableList().apply { add(to, removeAt(from)) }); return true }
        fun done() { held = null; shift = 0f; fire("change", mapOf("value" to session[path])) }
        // The gesture lives on the parent, so it survives rows changing places under the finger.
        Column(modifier.pointerInput(path, gap) {
            detectDragGesturesAfterLongPress(onDragStart = { at ->
                var y = 0f; held = (0 until count).firstOrNull { i -> val h = (heights[i] ?: 0) + gap; (at.y < y + h).also { y += h } }; shift = 0f
            }, onDragEnd = { if (held != null) done() }, onDragCancel = { if (held != null) done() }) { change, by ->
                val i = held ?: return@detectDragGesturesAfterLongPress; change.consume(); shift += by.y
                val next = heights[i + 1]; val before = heights[i - 1]
                if (next != null && i + 1 < count && shift > next / 2f + gap) { if (move(i, i + 1)) { shift -= next + gap; held = i + 1 } }
                else if (before != null && i > 0 && shift < -(before / 2f + gap)) { if (move(i, i - 1)) { shift += before + gap; held = i - 1 } }
            }
        }, Arrangement.spacedBy(space())) {
            items.forEachIndexed { i, c -> key(c.key) {
                val lifted = held == i
                Box(Modifier.zIndex(if (lifted) 1f else 0f).onSizeChanged { heights[i] = it.height }.offset { IntOffset(0, if (lifted) shift.roundToInt() else 0) }.shadow(if (lifted) 6.dp else 0.dp).semantics {
                    customActions = listOfNotNull(if (i > 0) CustomAccessibilityAction("Move up") { move(i, i - 1).also { done() } } else null, if (i < items.lastIndex) CustomAccessibilityAction("Move down") { move(i, i + 1).also { done() } } else null)
                }) { Child(c) }
            } }
        }
    }
    r("zoomable") {
        val most = props.number("max", 4.0, 1.0..20.0).toFloat(); var zoom by remember { mutableFloatStateOf(1f) }; var pan by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }; var size by remember { mutableStateOf(IntSize.Zero) }
        fun settle(z: Float, p: androidx.compose.ui.geometry.Offset) { zoom = z.coerceIn(1f, most); val x = size.width * (zoom - 1) / 2; val y = size.height * (zoom - 1) / 2; pan = androidx.compose.ui.geometry.Offset(p.x.coerceIn(-x, x), p.y.coerceIn(-y, y)) }
        val state = rememberTransformableState { z, p, _ -> settle(zoom * z, pan + p) }
        // A single finger still scrolls the page until the content is zoomed in.
        Box(modifier.clipToBounds().onSizeChanged { size = it }.transformable(state, { zoom > 1f }).pointerInput(Unit) { detectTapGestures(onDoubleTap = { settle(if (zoom > 1f) 1f else minOf(2f, most), androidx.compose.ui.geometry.Offset.Zero) }) }.semantics {
            customActions = listOf(CustomAccessibilityAction("Zoom in") { settle(zoom * 1.5f, pan); true }, CustomAccessibilityAction("Zoom out") { settle(zoom / 1.5f, pan); true })
        }) { Box(Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }) { Children() } }
    }
    r("flipCard") {
        val isBound = props.textOrNull("bind") != null; var local by remember { mutableStateOf(false) }; val back = if (isBound) bound().asBool() else local
        val turn by animateFloatAsState(if (back) 180f else 0f, calm(tween(450)))
        Box(modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClickLabel = "Flip") { if (isBound) update(!back) else { local = !back; fire("change", mapOf("value" to !back)) } }.graphicsLayer { rotationY = turn; cameraDistance = 12 * density }) {
            if (turn <= 90f) Slot("front") else Box(Modifier.graphicsLayer { rotationY = 180f }) { Slot("back") }
        }
    }
    r("tooltip") {
        TooltipBox(TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above), { PlainTooltip { Text(props.text("text")) } }, rememberTooltipState(), modifier) { Box { Children() } }
    }
    r("menu") {
        var open by remember { mutableStateOf(false) }; val label = props.textOrNull("text"); val icon = props.textOrNull("icon") ?: "moreVert"
        Box(modifier) {
            if (label != null) OutlinedButton({ open = true }) { Text(label); WeftIcon("expand", null, Modifier.padding(start = 8.dp).size(18.dp)) } else IconButton({ open = true }) { WeftIcon(icon, props.text("alt").ifEmpty { "More options" }) }
            DropdownMenu(open, { open = false }) { props.list("items").take(100).forEach { raw ->
                val m = raw as? Map<*, *> ?: mapOf("label" to raw); val color = if (m["danger"].asBool()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                if (m["divider"].asBool()) HorizontalDivider() else DropdownMenuItem({ Text(m["label"].asText(), color = color) }, { open = false; fire("select", mapOf("value" to (m["value"] ?: m["label"]))) }, leadingIcon = m["icon"]?.let { { WeftIcon(it.asText(), null, tint = color) } }, enabled = m["enabled"]?.asBool() ?: true)
            } }
        }
    }
}
