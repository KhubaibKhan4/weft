package dev.weft.compose

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.delay

private fun align(name: String) = when (name) { "center" -> TextAlign.Center; "end" -> TextAlign.End; "justify" -> TextAlign.Justify; else -> null }
private fun decoration(underline: Boolean, strike: Boolean) = TextDecoration.combine(listOfNotNull(TextDecoration.Underline.takeIf { underline }, TextDecoration.LineThrough.takeIf { strike }))
private fun size(n: Double?) = n?.takeIf { it > 0 }?.coerceAtMost(500.0)?.sp ?: TextUnit.Unspecified
private fun weight(n: Double?) = n?.toInt()?.coerceIn(1, 1000)?.let(::FontWeight)

@Composable
internal fun NodeScope.Picture(url: String, description: String?, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val loader = weft.images
    if (loader != null && url.isNotEmpty()) loader(url, description, scale, modifier)
    else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant).semantics { if (!description.isNullOrEmpty()) { contentDescription = description; role = Role.Image } }.defaultMinSize(48.dp, 48.dp), Alignment.Center) {
        if (!description.isNullOrEmpty()) Text(description, Modifier.padding(8.dp).clearAndSetSemantics { }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Links go through the action policy, so a payload cannot open a scheme the app did not allow. */
private fun NodeScope.open(url: String) {
    if (handles("link")) fire("link", mapOf("url" to url)) else session.dispatch(listOf(Action("openUrl", mapOf("url" to url.replace("{{", "")).toJson() as kotlinx.serialization.json.JsonObject)))
}

// JavaScript needs the `]` escaped too.
private val INLINE = Regex("""`([^`]+)`|\*\*(.+?)\*\*|\*([^*\s][^*]*)\*|_([^_\s][^_]*)_|~~(.+?)~~|\[([^\]]+)\]\(([^)\s]+)\)""")

private fun AnnotatedString.Builder.inline(text: String, accent: Color, code: Color, open: (String) -> Unit, depth: Int = 0) {
    var at = 0
    if (depth < 6) INLINE.findAll(text).forEach { m ->
        append(text.substring(at, m.range.first)); at = m.range.last + 1
        val g = m.groupValues
        fun styled(style: SpanStyle, inner: String) = withStyle(style) { inline(inner, accent, code, open, depth + 1) }
        when {
            g[1].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code)) { append(g[1]) }
            g[2].isNotEmpty() -> styled(SpanStyle(fontWeight = FontWeight.Bold), g[2])
            g[3].isNotEmpty() -> styled(SpanStyle(fontStyle = FontStyle.Italic), g[3])
            g[4].isNotEmpty() -> styled(SpanStyle(fontStyle = FontStyle.Italic), g[4])
            g[5].isNotEmpty() -> styled(SpanStyle(textDecoration = TextDecoration.LineThrough), g[5])
            else -> withLink(LinkAnnotation.Clickable(g[7], TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline))) { open(g[7]) }) { append(g[6]) }
        }
    }
    append(text.substring(at))
}

@Composable
private fun NodeScope.Markdown(text: String) {
    val accent = MaterialTheme.colorScheme.primary; val codeColor = MaterialTheme.colorScheme.surfaceVariant
    @Composable fun line(s: String, style: TextStyle, m: Modifier = Modifier) = Text(remember(s, accent, codeColor) { buildAnnotatedString { inline(s, accent, codeColor, { open(it) }) } }, m, style = style)
    val body = MaterialTheme.typography.bodyLarge
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]; val t = l.trim()
            val number = Regex("^(\\d+)[.)] (.*)").find(t)
            when {
                t.isEmpty() -> Unit
                t.startsWith("```") -> {
                    val block = lines.drop(i + 1).takeWhile { !it.trim().startsWith("```") }
                    i += block.size + 1
                    Code(block.joinToString("\n"), Modifier)
                }
                t.startsWith("#") && t.trimStart('#').startsWith(" ") -> line(t.trimStart('#').trim(), when (t.takeWhile { it == '#' }.length) { 1 -> MaterialTheme.typography.headlineMedium; 2 -> MaterialTheme.typography.titleLarge; else -> MaterialTheme.typography.titleMedium }, Modifier.semantics { heading() })
                t == "---" || t == "***" -> HorizontalDivider()
                t.startsWith("> ") -> Row(Modifier.height(IntrinsicSize.Min)) { Box(Modifier.width(3.dp).fillMaxHeight().background(accent)); line(t.drop(2), body, Modifier.padding(start = 12.dp)) }
                t.startsWith("- ") || t.startsWith("* ") -> Row(Modifier.padding(start = ((l.length - l.trimStart().length).coerceAtMost(12) * 8).dp)) { Text("•  ", style = body); line(t.drop(2), body) }
                number != null -> Row { Text(number.groupValues[1] + ".  ", style = body); line(number.groupValues[2], body) }
                else -> {
                    // Consecutive plain lines form one paragraph.
                    val paragraph = lines.drop(i).takeWhile { p -> p.trim().let { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("- ") && !it.startsWith("* ") && !it.startsWith("> ") && !it.startsWith("```") } }.ifEmpty { listOf(l) }
                    i += paragraph.size - 1
                    line(paragraph.joinToString(" ") { it.trim() }, body)
                }
            }
            i++
        }
    }
}

@Composable
private fun Code(text: String, modifier: Modifier) {
    val scrolls = !LocalScrollsHorizontally.current
    Box(modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant).then(if (scrolls) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(12.dp)) {
        Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, softWrap = !scrolls)
    }
}

internal val displayRenderers: Map<String, Renderer> = renderers {
    r("text") {
        val content: @Composable (Modifier) -> Unit = { m ->
            Text(
                props.text("text"), m, weftColor(props.values["color"]) ?: Color.Unspecified, fontSize = size(props.number("size")), fontStyle = if (props.bool("italic")) FontStyle.Italic else null, fontWeight = weight(props.number("weight")),
                textDecoration = if (props.bool("underline") || props.bool("strike")) decoration(props.bool("underline"), props.bool("strike")) else null, textAlign = align(props.text("align")),
                overflow = TextOverflow.Ellipsis, maxLines = props.int("maxLines", Int.MAX_VALUE, 1..Int.MAX_VALUE), style = textStyle(props.textOrNull("style")).let { if (props.number("size") != null) it.copy(lineHeight = TextUnit.Unspecified) else it },
            )
        }
        if (props.bool("selectable")) SelectionContainer(modifier) { content(Modifier) } else content(modifier)
    }
    r("richText") {
        val accent = MaterialTheme.colorScheme.primary; val code = MaterialTheme.colorScheme.surfaceVariant
        val text = buildAnnotatedString {
            props.list("spans").forEach { raw ->
                val s = raw as? Map<*, *> ?: mapOf("text" to raw)
                val event = s["event"]
                val style = SpanStyle(weftColor(s["color"]) ?: if (event != null) accent else Color.Unspecified, size(s["size"].asNumber()), if (s["bold"].asBool()) FontWeight.Bold else null, if (s["italic"].asBool()) FontStyle.Italic else null,
                    fontFamily = if (s["code"].asBool()) FontFamily.Monospace else null, background = if (s["code"].asBool()) code else Color.Unspecified, textDecoration = decoration(s["underline"].asBool(), s["strike"].asBool()))
                if (event != null) withLink(LinkAnnotation.Clickable(event.asText(), TextLinkStyles(style)) { fire("span", mapOf("value" to event)) }) { append(s["text"].asText()) } else withStyle(style) { append(s["text"].asText()) }
            }
        }
        Text(text, modifier, textAlign = align(props.text("align")), style = textStyle(props.textOrNull("style")))
    }
    r("markdown") { Markdown(props.text("text")) }
    r("codeBlock") { Code(props.text("text"), modifier) }
    r("image") {
        val scale = when (props.text("fit")) { "contain" -> ContentScale.Fit; "fill" -> ContentScale.FillBounds; "none" -> ContentScale.None; else -> ContentScale.Crop }
        Picture(props.text("url"), props.textOrNull("alt"), props.number("ratio")?.takeIf { it in 0.01..100.0 }?.let { modifier.aspectRatio(it.toFloat()) } ?: modifier, scale)
    }
    r("icon") { WeftIcon(props.text("name"), props.textOrNull("alt"), modifier.size((dp(props.values["size"]) ?: 24.dp)), weftColor(props.values["color"]) ?: LocalContentColor.current) }
    r("avatar") {
        val size = dp(props.values["size"]) ?: 40.dp; val name = props.text("name"); val m = modifier.size(size).clip(CircleShape)
        if (props.textOrNull("url") != null && weft.images != null) Picture(props.text("url"), name, m) else {
            val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primaryContainer
            Box(m.background(color).semantics(mergeDescendants = true) { contentDescription = name }, Alignment.Center) {
                Text(name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }, Modifier.clearAndSetSemantics { }, contentColorFor(color), fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.4f).toSp() }, maxLines = 1)
            }
        }
    }
    r("badge") { Badge(modifier, weftColor(props.values["color"]) ?: BadgeDefaults.containerColor, weftColor(props.values["contentColor"]) ?: onColor(weftColor(props.values["color"]) ?: BadgeDefaults.containerColor)) { if (props.text("text").isNotEmpty()) Text(props.text("text")) } }
    r("progress") {
        val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary
        val value = props.number("value")?.coerceIn(0.0, 1.0)?.toFloat()
        val shown by animateFloatAsState(value ?: 0f)
        if (props.text("style") == "circular") { val m = modifier.size(dp(props.values["size"]) ?: 40.dp); if (value == null) CircularProgressIndicator(m, color) else CircularProgressIndicator({ shown }, m, color) }
        else if (value == null) LinearProgressIndicator(modifier.fillMaxWidth(), color) else LinearProgressIndicator({ shown }, modifier.fillMaxWidth(), color)
    }
    r("gauge") {
        val max = props.number("max", 100.0, 0.0001..1e12); val value = props.number("value", 0.0, 0.0..1e12)
        val sweep by animateFloatAsState((value / max).coerceIn(0.0, 1.0).toFloat() * 270f, calm(tween(600)))
        val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary; val track = MaterialTheme.colorScheme.surfaceVariant
        Box(modifier.size(dp(props.values["size"]) ?: 140.dp).semantics(mergeDescendants = true) { progressBarRangeInfo = ProgressBarRangeInfo((value / max).coerceIn(0.0, 1.0).toFloat(), 0f..1f) }, Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val w = size.minDimension * 0.1f; val inset = Offset(w / 2, w / 2); val s = Size((size.width - w).coerceAtLeast(0f), (size.height - w).coerceAtLeast(0f)); val stroke = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round)
                drawArc(track, 135f, 270f, false, inset, s, style = stroke); if (sweep > 0) drawArc(color, 135f, sweep, false, inset, s, style = stroke)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(value.asText(), style = MaterialTheme.typography.headlineMedium); props.textOrNull("label")?.let { Text(it, style = MaterialTheme.typography.labelMedium) } }
        }
    }
    r("rating") {
        val max = props.int("max", 5, 1..20); val editable = props.textOrNull("bind") != null
        val value = (if (editable) bound().asNumber() else props.number("value")) ?: 0.0
        val color = weftColor(props.values["color"]) ?: Color(0xFFE8A200); val off = MaterialTheme.colorScheme.outlineVariant; val size = dp(props.values["size"]) ?: 24.dp
        Row(modifier.semantics { stateDescription = "${value.asText()} of $max" }) {
            for (i in 1..max) {
                val part = (value - (i - 1)).coerceIn(0.0, 1.0).toFloat()
                val m = if (editable) Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp).clickable(role = Role.Button, onClickLabel = "Rate $i") { update(i) } else Modifier
                Box(m, Alignment.Center) {
                    WeftIcon("star", null, Modifier.size(size), off)
                    if (part > 0) WeftIcon("star", null, Modifier.size(size).drawWithContent { val content = this; clipRect(right = this.size.width * part) { content.drawContent() } }, color)
                }
            }
        }
    }
    r("stat") {
        Column(modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(2.dp)) {
            Text(props.text("label"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(props.text("value"), style = MaterialTheme.typography.headlineSmall)
                props.number("delta")?.let { d ->
                    val good = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF7BD99A) else Color(0xFF1B7F3B)
                    val color = if (d >= 0) good else MaterialTheme.colorScheme.error
                    WeftIcon(if (d >= 0) "up" else "down", null, Modifier.padding(start = 4.dp, bottom = 2.dp).size(20.dp), color)
                    Text((if (d >= 0) "+" else "-") + session.evaluate("percent(abs(d), 1)", mapOf("d" to d)).asText(), Modifier.padding(bottom = 4.dp), color, style = MaterialTheme.typography.labelLarge)
                }
            }
            props.textOrNull("caption")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    r("banner") {
        val kind = props.text("kind"); var open by remember { mutableStateOf(true) }
        if (open) {
            val (bg, fg) = when (kind) { "success" -> Color(0xFFD7F5DF) to Color(0xFF0B4F22); "warning" -> Color(0xFFFFEFC7) to Color(0xFF5C3F00); "error" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer; else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer }
            Surface(modifier, MaterialTheme.shapes.medium, bg, fg) { Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                WeftIcon(if (kind in setOf("success", "warning", "error")) kind else "info", null)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { props.textOrNull("title")?.let { Text(it, fontWeight = FontWeight.SemiBold) }; Text(props.text("text"), style = MaterialTheme.typography.bodyMedium) }
                if (props.bool("dismissible")) IconButton({ open = false; fire("dismiss") }) { WeftIcon("close", "Dismiss") }
            } }
        }
    }
    r("emptyState") {
        Column(modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            props.textOrNull("icon")?.let { WeftIcon(it, null, Modifier.size(48.dp), MaterialTheme.colorScheme.outline) }
            Text(props.text("title"), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            props.textOrNull("text")?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            Children()
        }
    }
    r("skeleton") {
        val alpha = if (reducedMotion()) 0.6f else rememberInfiniteTransition().animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse)).value
        val lines = props.int("lines", 1, 1..50); val height = dp(props.values["height"]) ?: 16.dp; val width = dp(props.values["width"]); val radius = dp(props.values["radius"]) ?: 6.dp
        Column(modifier.semantics { contentDescription = "Loading" }, Arrangement.spacedBy(8.dp)) {
            repeat(lines) { i -> Box((if (width != null) Modifier.width(width) else Modifier.fillMaxWidth(if (lines > 1 && i == lines - 1) 0.6f else 1f)).height(height).alpha(alpha).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(radius))) }
        }
    }
    r("countdown") {
        val until = props.number("until")?.toLong() ?: 0L
        var left by remember(until) { mutableLongStateOf((until - session.config.clock()).coerceAtLeast(0)) }
        LaunchedEffect(until) { val pending = left > 0; while (left > 0) { delay(left % 1000 + 1); left = (until - session.config.clock()).coerceAtLeast(0) }; if (pending) fire("finish") }
        val s = (left + 999) / 1000
        val text = if (props.text("format") == "units") listOf(s / 86400 to "d", s / 3600 % 24 to "h", s / 60 % 60 to "m", s % 60 to "s").dropWhile { it.first == 0L && it.second != "s" }.joinToString(" ") { "${it.first}${it.second}" } else session.evaluate("duration(ms)", mapOf("ms" to (s * 1000).toDouble())).asText()
        Text(text, modifier, weftColor(props.values["color"]) ?: Color.Unspecified, style = textStyle(props.textOrNull("style")))
    }
    r("timeline") {
        val items = props.list("items").map { it.asMap() }; val line = MaterialTheme.colorScheme.outlineVariant
        Column(modifier) { items.forEachIndexed { i, item ->
            val color = weftColor(item["color"]) ?: if (item["done"].asBool()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            Row(Modifier.height(IntrinsicSize.Min)) {
                Column(Modifier.width(24.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.padding(top = 6.dp).size(12.dp).background(color, CircleShape)); if (i < items.lastIndex) Box(Modifier.width(2.dp).weight(1f).background(line)) }
                Column(Modifier.padding(start = 12.dp, bottom = 16.dp)) { Text(item["title"].asText(), style = MaterialTheme.typography.titleSmall); item["text"]?.let { Text(it.asText(), style = MaterialTheme.typography.bodyMedium) }; item["time"]?.let { Text(it.asText(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            }
        } }
    }
    r("stepper") {
        val steps = props.list("steps").map { it.asText() }; val current = props.int("current", 0)
        Row(modifier.fillMaxWidth().semantics { stateDescription = "Step ${(current + 1).coerceAtMost(steps.size)} of ${steps.size}" }) { steps.forEachIndexed { i, label ->
            Column(Modifier.weight(1f).then(if (handles("change") && i <= current) Modifier.clickable { fire("change", mapOf("value" to i)) } else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
                val on = i <= current; val c = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                Box(Modifier.size(28.dp).background(c, CircleShape), Alignment.Center) { if (i < current) WeftIcon("check", null, Modifier.size(18.dp), contentColorFor(c)) else Text("${i + 1}", color = contentColorFor(c), style = MaterialTheme.typography.labelMedium) }
                Text(label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
        } }
    }
    r("listItem") {
        val m = if (handles("click") || handles("longPress")) Modifier.combinedClickable(onLongClick = if (handles("longPress")) ({ fire("longPress") }) else null) { fire("click") } else Modifier
        ListItem(
            headlineContent = { Text(props.text("title")) }, modifier = modifier.then(m), overlineContent = props.textOrNull("overline")?.let { { Text(it) } }, supportingContent = props.textOrNull("subtitle")?.let { { Text(it) } },
            leadingContent = if ("leading" in node.slots) ({ Slot("leading") }) else null, trailingContent = if ("trailing" in node.slots) ({ Slot("trailing") }) else null, colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}
