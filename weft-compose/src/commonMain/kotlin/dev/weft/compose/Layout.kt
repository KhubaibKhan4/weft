@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.weft.compose

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private fun vertical(name: String, spacing: Dp): Arrangement.Vertical = when (name) {
    "center" -> Arrangement.spacedBy(spacing, Alignment.CenterVertically); "end" -> Arrangement.spacedBy(spacing, Alignment.Bottom)
    "spaceBetween" -> Arrangement.SpaceBetween; "spaceAround" -> Arrangement.SpaceAround; "spaceEvenly" -> Arrangement.SpaceEvenly
    else -> Arrangement.spacedBy(spacing)
}
private fun horizontal(name: String, spacing: Dp): Arrangement.Horizontal = when (name) {
    "center" -> Arrangement.spacedBy(spacing, Alignment.CenterHorizontally); "end" -> Arrangement.spacedBy(spacing, Alignment.End)
    "spaceBetween" -> Arrangement.SpaceBetween; "spaceAround" -> Arrangement.SpaceAround; "spaceEvenly" -> Arrangement.SpaceEvenly
    else -> Arrangement.spacedBy(spacing)
}
private fun boxAlign(name: String): Alignment? = when (name) {
    "topStart" -> Alignment.TopStart; "topCenter" -> Alignment.TopCenter; "topEnd" -> Alignment.TopEnd
    "centerStart" -> Alignment.CenterStart; "center" -> Alignment.Center; "centerEnd" -> Alignment.CenterEnd
    "bottomStart" -> Alignment.BottomStart; "bottomCenter" -> Alignment.BottomCenter; "bottomEnd" -> Alignment.BottomEnd
    else -> null
}

/** `weight` and `align` only mean something to the parent, so the parent reads them from the child. */
private fun NodeScope.hint(child: Expanded, name: String): Any? = child.node.modifier[name]?.let { runCatching { session.scope(child.locals).resolve(it.toValue()) }.getOrNull() }
private fun NodeScope.weight(child: Expanded): Float? = hint(child, "weight").asNumber()?.takeIf { it.isFinite() && it > 0 }?.toFloat()

@Composable private fun NodeScope.gap(name: String = "spacing") = dp(props.values[name]) ?: 0.dp

@Composable
private fun ColumnScope.Stack(scope: NodeScope) {
    scope.children().forEach { c -> key(c.key) {
        val align = when (scope.hint(c, "align")) { "start" -> Alignment.Start; "center" -> Alignment.CenterHorizontally; "end" -> Alignment.End; else -> null }
        var m: Modifier = Modifier
        scope.weight(c)?.let { m = m.weight(it) }
        align?.let { m = m.align(it) }
        scope.Child(c, m)
    } }
}

@Composable
private fun NodeScope.ColumnNode(outer: Modifier = modifier) {
    val align = when (props.text("align")) { "center" -> Alignment.CenterHorizontally; "end" -> Alignment.End; else -> Alignment.Start }
    val scrolls = props.bool("scroll") && !LocalScrollsVertically.current
    CompositionLocalProvider(LocalScrollsVertically provides (scrolls || LocalScrollsVertically.current)) {
        Column(if (scrolls) outer.verticalScroll(rememberScrollState()) else outer, vertical(props.text("arrange"), gap()), align) { Stack(this@ColumnNode) }
    }
}

@Composable
private fun NodeScope.EndReached(count: Int, last: () -> Int?) {
    if (!handles("endReached")) return
    LaunchedEffect(count) { snapshotFlow(last).collect { if (it != null && count > 0 && it >= count - 3) { fire("endReached"); return@collect } } }
}

/** Lets `scrollTo` and `focus` find nodes that a lazy list has not composed yet. */
@Composable
private fun NodeScope.Reachable(items: List<Expanded>, scroll: suspend (Int) -> Unit) {
    val latest by rememberUpdatedState(items)
    DisposableEffect(weft) {
        val finder: suspend (String) -> Boolean = { id -> val at = latest.indexOfFirst { e -> var hit = false; e.node.walk { if (it.id == id) hit = true }; hit }; if (at >= 0) scroll(at); at >= 0 }
        weft.lists += finder
        onDispose { weft.lists -= finder }
    }
}

/** Lays rows out eagerly. Used when a lazy list sits in a scroller, where Compose would throw. */
@Composable
private fun NodeScope.EagerGrid(items: List<Expanded>, columns: Int, spacing: Dp) {
    Column(modifier, Arrangement.spacedBy(spacing)) {
        items.chunked(columns).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(spacing)) {
            row.forEach { key(it.key) { Box(Modifier.weight(1f)) { Child(it) } } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        } }
    }
}

/** Collects renderers. The explicit type is what makes each lambda composable. */
internal class RendererMap { val map = linkedMapOf<String, Renderer>(); fun r(name: String, renderer: Renderer) { map[name] = renderer } }
internal fun renderers(build: RendererMap.() -> Unit): Map<String, Renderer> = RendererMap().apply(build).map

internal val layoutRenderers: Map<String, Renderer> = renderers {
    r("column") { ColumnNode() }
    r("form") { ColumnNode() }
    r("row") {
        val align = when (props.text("align")) { "top" -> Alignment.Top; "bottom" -> Alignment.Bottom; else -> Alignment.CenterVertically }
        val scrolls = props.bool("scroll") && !LocalScrollsHorizontally.current
        CompositionLocalProvider(LocalScrollsHorizontally provides (scrolls || LocalScrollsHorizontally.current)) {
            Row(if (scrolls) modifier.horizontalScroll(rememberScrollState()) else modifier, horizontal(props.text("arrange"), gap()), align) {
                children().forEach { c -> key(c.key) { Child(c, weight(c)?.let { Modifier.weight(it) } ?: Modifier) } }
            }
        }
    }
    r("box") {
        Box(modifier, boxAlign(props.text("align")) ?: Alignment.TopStart) {
            children().forEach { c -> key(c.key) { Child(c, boxAlign(hint(c, "align").asText())?.let { Modifier.align(it) } ?: Modifier) } }
        }
    }
    r("flowRow") { FlowRow(modifier, Arrangement.spacedBy(gap()), Arrangement.spacedBy(gap("runSpacing"))) { Children() } }
    r("flowColumn") { FlowColumn(modifier, Arrangement.spacedBy(gap()), Arrangement.spacedBy(gap("runSpacing"))) { Children() } }
    r("lazyColumn") {
        val items = children()
        if (LocalScrollsVertically.current) EagerGrid(items, 1, gap()) else {
            val state = rememberLazyListState()
            Reachable(items) { state.animateScrollToItem(it) }
            EndReached(items.size) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            CompositionLocalProvider(LocalScrollsVertically provides true) {
                LazyColumn(modifier, state, PaddingValues(gap("padding")), props.bool("reverse"), Arrangement.spacedBy(gap())) {
                    items(items, { it.key }, { it.node.type }) { Child(it, if (it.node.animate != null || node.animate != null) Modifier.animateItem() else Modifier) }
                }
            }
        }
    }
    r("lazyRow") {
        val items = children()
        if (LocalScrollsHorizontally.current) Row(modifier, Arrangement.spacedBy(gap())) { Children() } else {
            val state = rememberLazyListState()
            Reachable(items) { state.animateScrollToItem(it) }
            EndReached(items.size) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            CompositionLocalProvider(LocalScrollsHorizontally provides true) {
                LazyRow(modifier, state, PaddingValues(gap("padding")), horizontalArrangement = Arrangement.spacedBy(gap())) { items(items, { it.key }, { it.node.type }) { Child(it) } }
            }
        }
    }
    r("grid") {
        val items = children()
        val columns = props.int("columns", 2, 1..24)
        val minCell = dp(props.values["minCell"])?.coerceAtLeast(24.dp)
        val spacing = gap()
        if (LocalScrollsVertically.current) {
            if (minCell == null) EagerGrid(items, columns, spacing)
            else BoxWithConstraints(modifier) { copy(Modifier).EagerGrid(items, (if (maxWidth == Dp.Infinity) 2 else ((maxWidth + spacing) / (minCell + spacing)).toInt()).coerceIn(1, 24), spacing) }
        } else {
            val state = rememberLazyGridState()
            Reachable(items) { state.animateScrollToItem(it) }
            EndReached(items.size) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            CompositionLocalProvider(LocalScrollsVertically provides true) {
                LazyVerticalGrid(if (minCell != null) GridCells.Adaptive(minCell) else GridCells.Fixed(columns), modifier, state, PaddingValues(gap("padding")), verticalArrangement = Arrangement.spacedBy(spacing), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    items(items, { it.key }, contentType = { it.node.type }) { Child(it) }
                }
            }
        }
    }
    r("pager") {
        val pages = children()
        if (pages.isNotEmpty()) {
            val selected = bound().asNumber()?.takeIf { it.isFinite() }?.toInt()?.coerceIn(pages.indices)
            val state = rememberPagerState(selected ?: 0) { pages.size }; val still = reducedMotion()
            LaunchedEffect(selected) { if (selected != null && selected != state.currentPage) { if (still) state.scrollToPage(selected) else state.animateScrollToPage(selected) } }
            LaunchedEffect(state, pages.size) { snapshotFlow { state.settledPage }.collect { if (it != (selected ?: 0)) update(it) } }
            val auto = props.number("autoMs", 0.0)
            if (auto > 0 && pages.size > 1 && !still) LaunchedEffect(auto, pages.size) { while (true) { delay(auto.toLong().coerceAtLeast(500)); if (!state.isScrollInProgress) state.animateScrollToPage((state.currentPage + 1) % pages.size) } }
            if (props.bool("vertical")) BoxWithConstraints(modifier) {
                // Inside a scroller there is no height to fill.
                CompositionLocalProvider(LocalScrollsVertically provides true) { VerticalPager(state, if (maxHeight == Dp.Infinity) Modifier.fillMaxWidth().height(480.dp) else Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = gap("peek")), pageSpacing = gap(), key = { pages.getOrNull(it)?.key ?: it }) { pages.getOrNull(it)?.let { p -> Box(Modifier.fillMaxSize(), propagateMinConstraints = true) { Child(p) } } } }
                if (props.bool("indicator", true)) Column(Modifier.align(Alignment.CenterEnd).padding(6.dp).clearAndSetSemantics { }, Arrangement.spacedBy(6.dp)) {
                    pages.indices.forEach { i -> Box(Modifier.size(6.dp).background(if (i == state.currentPage) Color.White else Color.White.copy(alpha = .4f), CircleShape)) }
                }
            }
            else Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                CompositionLocalProvider(LocalScrollsHorizontally provides true) { HorizontalPager(state, contentPadding = PaddingValues(horizontal = gap("peek")), pageSpacing = gap(), key = { pages.getOrNull(it)?.key ?: it }) { pages.getOrNull(it)?.let { p -> Child(p) } } }
                if (props.bool("indicator", true)) Row(Modifier.padding(8.dp).clearAndSetSemantics { }, Arrangement.spacedBy(6.dp)) {
                    pages.indices.forEach { i -> Box(Modifier.size(8.dp).background(if (i == state.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)) }
                }
            }
        }
    }
    r("tabs") {
        val labels = props.list("labels").map { it.asText() }
        val pages = children()
        if (labels.isNotEmpty()) {
            val selected = (bound().asNumber()?.takeIf { it.isFinite() }?.toInt() ?: 0).coerceIn(labels.indices)
            Column(modifier) {
                val tabs: @Composable () -> Unit = { labels.forEachIndexed { i, l -> Tab(i == selected, { update(i) }, text = { Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis) }) } }
                if (props.bool("scrollable") && !LocalScrollsHorizontally.current) SecondaryScrollableTabRow(selected, tabs = tabs) else SecondaryTabRow(selected, tabs = tabs)
                pages.getOrNull(selected)?.let { key(it.key) { Child(it) } }
            }
        }
    }
    r("accordion") {
        val isBound = props.textOrNull("bind") != null
        var local by remember { mutableStateOf(props.bool("open")) }
        val open = if (isBound) bound().asBool() else local
        val turn by animateFloatAsState(if (open) 180f else 0f, calm(spring()))
        Column(modifier) {
            Row(Modifier.fillMaxWidth().clickable { if (isBound) update(!open) else { local = !open; fire("change", mapOf("value" to !open)) } }.semantics { stateDescription = if (open) "Expanded" else "Collapsed" }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(props.text("title"), style = MaterialTheme.typography.titleMedium)
                    props.textOrNull("subtitle")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                WeftIcon("expand", null, Modifier.rotate(turn))
            }
            AnimatedVisibility(open, enter = if (reducedMotion()) fadeIn() else fadeIn() + expandVertically(), exit = if (reducedMotion()) fadeOut() else fadeOut() + shrinkVertically()) { Column { Children() } }
        }
    }
    r("card") {
        val content: @Composable ColumnScope.() -> Unit = { Column(Modifier.padding(16.dp), Arrangement.spacedBy(gap())) { Stack(this@r) } }
        val colors = weftColor(props.values["color"])
        val tap = if (handles("click") || handles("longPress")) Modifier.clip(CardDefaults.shape).combinedClickable(onLongClick = if (handles("longPress")) ({ fire("longPress") }) else null) { fire("click") } else Modifier
        val m = modifier.then(tap)
        when (props.text("style")) {
            "outlined" -> OutlinedCard(m, colors = colors?.let { CardDefaults.outlinedCardColors(it, contentColorFor(it)) } ?: CardDefaults.outlinedCardColors(), content = content)
            "elevated" -> ElevatedCard(m, colors = colors?.let { CardDefaults.elevatedCardColors(it, contentColorFor(it)) } ?: CardDefaults.elevatedCardColors(), content = content)
            else -> Card(m, colors = colors?.let { CardDefaults.cardColors(it, contentColorFor(it)) } ?: CardDefaults.cardColors(), content = content)
        }
    }
    r("scaffold") {
        BoxWithConstraints(modifier) {
            val content: @Composable (Modifier) -> Unit = { m -> Box(m) { Children() } }
            // Scaffold needs a bounded height, which it lacks inside a scroller.
            if (maxHeight == Dp.Infinity) Column { Slot("topBar"); content(Modifier); Slot("fab"); Slot("bottomBar") }
            else Scaffold(Modifier.fillMaxSize(), { Slot("topBar") }, { Slot("bottomBar") }, floatingActionButton = { Slot("fab") }, containerColor = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.background) { content(Modifier.padding(it)) }
        }
    }
    r("topBar") {
        val color = weftColor(props.values["color"]); val on = weftColor(props.values["contentColor"]) ?: color?.let { onColor(it) }
        // Resolved here, so the bar keeps its own color while something scrolls under it.
        val base = TopAppBarDefaults.topAppBarColors()
        val colors = if (color == null && on == null) base else TopAppBarDefaults.topAppBarColors(color ?: MaterialTheme.colorScheme.surface, color ?: MaterialTheme.colorScheme.surface, on ?: MaterialTheme.colorScheme.onSurface, on ?: MaterialTheme.colorScheme.onSurface, on ?: MaterialTheme.colorScheme.onSurfaceVariant)
        val title: @Composable () -> Unit = { Column(horizontalAlignment = if (props.bool("centered")) Alignment.CenterHorizontally else Alignment.Start) { Text(props.text("title"), Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis); props.textOrNull("subtitle")?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) } } }
        val leading: @Composable () -> Unit = { Slot("leading") }; val actions: @Composable RowScope.() -> Unit = { Slot("actions") }
        Surface(modifier, color = Color.Transparent, shadowElevation = (dp(props.values["elevation"]) ?: 0.dp).coerceIn(0.dp, 24.dp)) {
            Column {
                when (props.text("size")) {
                    "medium" -> MediumTopAppBar(title, navigationIcon = leading, actions = actions, colors = colors)
                    "large" -> LargeTopAppBar(title, navigationIcon = leading, actions = actions, colors = colors)
                    else -> if (props.bool("centered")) CenterAlignedTopAppBar(title, navigationIcon = leading, actions = actions, colors = colors) else TopAppBar(title, navigationIcon = leading, actions = actions, colors = colors)
                }
                if (props.bool("divider")) HorizontalDivider()
            }
        }
    }
    r("bottomBar") {
        val selected = bound(); val floating = props.text("style") == "floating"; val labels = props.text("labels")
        val color = weftColor(props.values["color"]) ?: NavigationBarDefaults.containerColor; val on = weftColor(props.values["contentColor"]) ?: if (props.textOrNull("color") == null) null else onColor(color)
        val picked = weftColor(props.values["selectedColor"]); val mark = weftColor(props.values["indicatorColor"])
        val base = NavigationBarItemDefaults.colors()
        val colors = NavigationBarItemDefaults.colors(picked ?: mark?.let { onColor(it) } ?: base.selectedIconColor, picked ?: on ?: base.selectedTextColor, mark ?: base.selectedIndicatorColor, on ?: base.unselectedIconColor, on ?: base.unselectedTextColor)
        val elevation = (dp(props.values["elevation"]) ?: if (floating) 6.dp else 0.dp).coerceIn(0.dp, 24.dp)
        val bar: @Composable () -> Unit = {
            NavigationBar(containerColor = color, windowInsets = if (floating) WindowInsets(0, 0, 0, 0) else NavigationBarDefaults.windowInsets) {
                props.list("items").take(7).forEach { raw ->
                    val item = raw.asMap(); val value = item["value"] ?: item["label"]; val here = selected == value; val label = item["label"].asText()
                    NavigationBarItem(here, { update(value) }, {
                        BadgedBox({ if (item["badge"] == true) Badge() else item["badge"]?.asText()?.takeIf { it.isNotEmpty() && it != "0" && it != "false" }?.let { Badge { Text(it) } } }) {
                            // Without words below it, the icon has to say where it leads.
                            WeftIcon((if (here) item["selectedIcon"]?.asText()?.takeIf { it.isNotEmpty() } else null) ?: item["icon"].asText(), if (labels == "never") label else null)
                        }
                    }, label = if (labels == "never") null else ({ Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }), alwaysShowLabel = labels != "selected", colors = colors)
                }
            }
        }
        if (floating) Box(modifier.windowInsetsPadding(NavigationBarDefaults.windowInsets).padding(horizontal = 16.dp, vertical = 12.dp)) { Surface(shape = CircleShape, color = color, shadowElevation = elevation) { bar() } }
        else Surface(modifier, color = Color.Transparent, shadowElevation = elevation) { Column { if (props.bool("divider")) HorizontalDivider(); bar() } }
    }
    r("pullToRefresh") {
        // Inside another scroller the gesture belongs to that scroller.
        if (LocalScrollsVertically.current) Box(modifier) { Children() } else PullToRefreshBox(props.bool("refreshing"), { fire("refresh") }, modifier) { Children() }
    }
    r("swipe") {
        val offset = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val density = LocalDensity()
        val limit = with(density) { 96.dp.toPx() }
        val start = handles("swipeStart"); val end = handles("swipeEnd")
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
        fun fireSide(positive: Boolean) = fire(if (positive != rtl) "swipeStart" else "swipeEnd")
        val actions = buildList {
            if (start) add(CustomAccessibilityAction(props.text("startLabel").ifEmpty { "Swipe right" }) { fire("swipeStart"); true })
            if (end) add(CustomAccessibilityAction(props.text("endLabel").ifEmpty { "Swipe left" }) { fire("swipeEnd"); true })
        }
        Box(modifier.semantics { customActions = actions }) {
            val leading = (offset.value > 0) != rtl
            if (offset.value != 0f) Row(Modifier.matchParentSize().background(weftColor(props.values[if (leading) "startColor" else "endColor"]) ?: MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp), if (leading) Arrangement.Start else Arrangement.End, Alignment.CenterVertically) {
                props.textOrNull(if (leading) "startIcon" else "endIcon")?.let { WeftIcon(it, null, Modifier.padding(end = 8.dp)) }
                Text(props.text(if (leading) "startLabel" else "endLabel"), fontWeight = FontWeight.Medium)
            }
            Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }.draggable(rememberDraggableState { d ->
                scope.launch { val low = if (if (rtl) start else end) -limit * 1.5f else 0f; val high = if (if (rtl) end else start) limit * 1.5f else 0f; offset.snapTo((offset.value + d).coerceIn(low, high)) }
            }, Orientation.Horizontal, onDragStopped = { if (abs(offset.value) >= limit) fireSide(offset.value > 0); offset.animateTo(0f) }).background(MaterialTheme.colorScheme.surface)) { Children() }
        }
    }
    r("spacer") { val s = dp(props.values["size"]) ?: 0.dp; Spacer(modifier.size(s)) }
    r("divider") {
        val color = weftColor(props.values["color"]) ?: DividerDefaults.color; val t = dp(props.values["thickness"]) ?: 1.dp
        if (props.bool("vertical")) VerticalDivider(modifier, t, color) else HorizontalDivider(modifier, t, color)
    }
    r("table") {
        val columns = props.list("columns").map { it.asMap() }
        val sort = bound("sortBind").asMap()
        val sortKey = sort["key"].asText(); val descending = sort["desc"].asBool()
        val rows = remember(props.values["rows"], sortKey, descending) {
            val all = props.list("rows")
            if (sortKey.isEmpty()) all else session.evaluate(if (descending) "sortByDesc(rows, it[key])" else "sortBy(rows, it[key])", mapOf("rows" to all, "key" to sortKey)).asList()
        }
        val scrolls = !LocalScrollsHorizontally.current
        Column(if (scrolls) modifier.horizontalScroll(rememberScrollState()) else modifier) {
            @Composable fun cells(header: Boolean, m: Modifier, text: (Map<String, Any?>) -> String) = Row(m, verticalAlignment = Alignment.CenterVertically) {
                columns.forEach { c ->
                    val sortable = header && c["sortable"].asBool() && props.textOrNull("sortBind") != null
                    val arrow = if (header && c["key"] == sortKey && sortKey.isNotEmpty()) if (descending) " ↓" else " ↑" else ""
                    Text(text(c) + arrow, (if (sortable) Modifier.clickable { update(mapOf("key" to c["key"], "desc" to (c["key"] == sortKey && !descending)), "sortBind") } else Modifier).width(dp(c["width"]) ?: 120.dp).padding(12.dp),
                        fontWeight = if (header) FontWeight.SemiBold else null, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (c["align"] == "end") androidx.compose.ui.text.style.TextAlign.End else null, style = MaterialTheme.typography.bodyMedium)
                }
            }
            cells(true, Modifier) { it["label"].asText() }
            HorizontalDivider(Modifier.width(columns.fold(0.dp) { a, c -> a + (dp(c["width"]) ?: 120.dp) }))
            rows.take(500).forEachIndexed { i, row ->
                var m: Modifier = if (props.bool("striped") && i % 2 == 1) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow) else Modifier
                if (handles("rowClick")) m = m.clickable { fire("rowClick", mapOf("row" to row, "index" to i)) }
                cells(false, m) { row.asMap()[it["key"].asText()].asText() }
            }
        }
    }
}

@Composable private fun LocalDensity() = androidx.compose.ui.platform.LocalDensity.current
private inline fun Color.takeOrElse(other: () -> Color) = if (this == Color.Unspecified) other() else this
