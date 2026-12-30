@file:OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
package dev.weft.compose

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlin.math.*

/** 1200 as 1.2K. A server that wants other words sends text instead of a number. */
internal fun short(value: Any?): String {
    val n = value.asNumber()?.takeIf { it.isFinite() } ?: return value.asText(); val size = abs(n)
    fun cut(by: Double, unit: String): String { val tenths = (n / by * 10).let { if (it < 0) ceil(it) else floor(it) } / 10; return (if (tenths % 1.0 == 0.0 || abs(tenths) >= 100) tenths.toLong().toString() else tenths.toString()) + unit }
    return when { size < 1_000 -> n.toLong().toString(); size < 1_000_000 -> cut(1e3, "K"); size < 1e9 -> cut(1e6, "M"); else -> cut(1e9, "B") }
}

private fun initials(name: String) = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

/** A round picture, or the first letters of [name]. The text beside it already says whose it is. */
@Composable
private fun NodeScope.Face(name: String, url: String, size: Dp, modifier: Modifier = Modifier) {
    val m = modifier.size(size).clip(CircleShape)
    if (url.isNotEmpty() && weft.images != null) Picture(url, null, m)
    else Box(m.background(MaterialTheme.colorScheme.primaryContainer).clearAndSetSemantics { }, Alignment.Center) { Text(initials(name), color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * .36f).toSp() }, fontWeight = FontWeight.Medium, maxLines = 1) }
}

private val HEART = Color(0xFFE5304F)

@Composable
private fun NodeScope.Like(count: Any?, vertical: Boolean, size: Dp, tint: Color, alt: String) {
    val on = bound().asBool(); val still = reducedMotion(); val scale = remember { Animatable(1f) }; var before by remember { mutableStateOf(on) }
    LaunchedEffect(on) { if (on && !before && !still) { scale.snapTo(.6f); scale.animateTo(1f, spring(.35f, 500f)) }; before = on }
    val number = count.asNumber()?.takeIf { it.isFinite() }?.let { short(it + if (on) 1 else 0) } ?: count.asText()
    val m = Modifier.clip(CircleShape).toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { update(it) }.semantics(mergeDescendants = true) { contentDescription = alt }.defaultMinSize(48.dp, 48.dp).padding(6.dp)
    val heart: @Composable () -> Unit = { WeftIcon(if (on) "favorite" else "heartOutline", null, Modifier.size(size).graphicsLayer { scaleX = scale.value; scaleY = scale.value }, if (on) HEART else tint) }
    val words: @Composable () -> Unit = { if (number.isNotEmpty()) Text(number, color = tint, style = MaterialTheme.typography.labelLarge) }
    if (vertical) Column(m, Arrangement.Center, Alignment.CenterHorizontally) { heart(); words() } else Row(m, Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { heart(); words() }
}

@Composable
private fun NodeScope.Tool(icon: String, alt: String, text: String, event: String) {
    if (handles(event)) Row(Modifier.clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { fire(event) }.semantics(mergeDescendants = true) { contentDescription = alt }.defaultMinSize(48.dp, 48.dp).padding(6.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        WeftIcon(icon, null, Modifier.size(24.dp)); if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

private fun NodeScope.count(name: String) = props.values[name]?.let { short(it) }.orEmpty()

internal val socialRenderers: Map<String, Renderer> = renderers {
    r("storyRow") {
        val size = (dp(props.values["size"]) ?: 64.dp).coerceIn(32.dp, 160.dp); val first = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary; val second = MaterialTheme.colorScheme.tertiary; val quiet = MaterialTheme.colorScheme.outlineVariant
        val all = props.list("items").take(100).map { it.asMap() }
        val one: @Composable (Map<String, Any?>) -> Unit = { m ->
            val name = m["name"].asText(); val seen = m["seen"].asBool(); val live = m["live"].asBool()
            Column(Modifier.width(size + 12.dp).clip(RoundedCornerShape(12.dp)).clickable { fire("open", mapOf("value" to (m["value"] ?: name))) }.padding(vertical = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.BottomCenter) {
                    Face(name, m["url"].asText(), size, Modifier.border(2.5.dp, if (seen) SolidColor(quiet) else Brush.linearGradient(listOf(first, second)), CircleShape).padding(5.dp))
                    if (live) Text("LIVE", Modifier.background(HEART, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp), Color.White, style = MaterialTheme.typography.labelSmall)
                }
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (LocalScrollsHorizontally.current) Row(modifier, Arrangement.spacedBy(6.dp)) { all.forEach { one(it) } }
        else LazyRow(modifier, contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(all.size) { one(all[it]) } }
    }
    r("post") {
        val name = props.text("name")
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f).then(if (handles("author")) Modifier.clickable { fire("author") } else Modifier), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Face(name, props.text("avatar"), 40.dp)
                    Column { Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); props.textOrNull("time")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                }
                Tool("moreHoriz", "More", "", "more")
            }
            props.textOrNull("text")?.let { Text(it, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium) }
            props.textOrNull("image")?.let { Picture(it, props.textOrNull("alt"), Modifier.fillMaxWidth().aspectRatio(props.number("ratio", 1.25, .3..4.0).toFloat()).clipToBounds().then(if (handles("open")) Modifier.clickable { fire("open") } else Modifier)) }
            if (node.children.isNotEmpty()) Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) { Children() }
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (props.textOrNull("bind") != null) Like(props.values["likes"], false, 24.dp, LocalContentColor.current, "Like")
                Tool("chat", "Comment", count("comments"), "comment"); Tool("send", "Share", count("shares"), "share")
            }
        }
    }
    r("likeButton") { Box(modifier) { Like(props.values["count"], props.bool("vertical"), (dp(props.values["size"]) ?: 26.dp).coerceIn(12.dp, 120.dp), weftColor(props.values["color"]) ?: LocalContentColor.current, props.textOrNull("alt") ?: "Like") } }
    r("actionRail") {
        val size = (dp(props.values["size"]) ?: 30.dp).coerceIn(16.dp, 80.dp); val tint = weftColor(props.values["color"]) ?: LocalContentColor.current
        Column(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            props.list("items").take(12).forEach { raw -> val m = raw.asMap(); val label = m["label"].asText()
                Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button) { fire("select", mapOf("value" to (m["value"] ?: label))) }.semantics(mergeDescendants = true) { contentDescription = label }.defaultMinSize(48.dp, 48.dp).padding(4.dp), Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    WeftIcon(m["icon"].asText(), null, Modifier.size(size), weftColor(m["color"]) ?: tint); val text = m["text"]?.let { short(it) }.orEmpty(); if (text.isNotEmpty()) Text(text, color = tint, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    r("chatRow") {
        val name = props.text("name"); val unread = props.int("unread", 0, 0..1_000_000); val scheme = MaterialTheme.colorScheme
        Row(modifier.fillMaxWidth().then(if (handles("click") || handles("longPress")) Modifier.combinedClickable(onLongClick = if (handles("longPress")) ({ fire("longPress") }) else null) { fire("click") } else Modifier).semantics(mergeDescendants = true) { }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.BottomEnd) { Face(name, props.text("avatar"), 52.dp); if (props.bool("online")) Box(Modifier.size(15.dp).background(scheme.surface, CircleShape).padding(2.5.dp).background(Color(0xFF23A566), CircleShape).semantics { contentDescription = "Online" }) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    props.textOrNull("time")?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = if (unread > 0) scheme.primary else scheme.onSurfaceVariant) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val receipt = props.text("receipt"); if (receipt in setOf("sent", "delivered", "read")) Ticks(receipt != "sent", if (receipt == "read") Color(0xFF2F9BE0) else scheme.onSurfaceVariant, receipt)
                    Text(props.text("message"), Modifier.weight(1f), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (unread > 0) FontWeight.Medium else null)
                    if (props.bool("muted")) WeftIcon("notificationsOff", "Muted", Modifier.size(16.dp), scheme.onSurfaceVariant)
                    if (props.bool("pinned")) WeftIcon("bookmark", "Pinned", Modifier.size(16.dp), scheme.onSurfaceVariant)
                    if (unread > 0) Badge(containerColor = scheme.primary, contentColor = scheme.onPrimary) { Text(if (unread > 999) "999+" else "$unread") }
                }
            }
        }
    }
    r("chatInput") {
        val text = bound().asText(); val on = props.bool("enabled", true); val ready = text.isNotBlank(); val voice = props.bool("voice")
        fun send() { if (ready && on) fire("send", mapOf("value" to text)) }
        Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            Surface(Modifier.weight(1f), RoundedCornerShape(26.dp), MaterialTheme.colorScheme.surfaceVariant) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(text, { update(it) }, Modifier.weight(1f), on, placeholder = { Text(props.textOrNull("placeholder") ?: "Message") }, maxLines = 5, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent))
                    if (props.bool("attach")) IconButton({ fire("attach") }, enabled = on) { WeftIcon("attachFile", "Attach a file") }
                }
            }
            val mic = voice && !ready
            FilledIconButton({ if (mic) fire("voice") else send() }, Modifier.size(52.dp), on && (ready || mic)) { WeftIcon(if (mic) "mic" else "send", if (mic) "Record a message" else "Send") }
        }
    }
    r("photoGrid") {
        val all = props.list("items").take(300).map { it.asMap() }; val columns = props.int("columns", 3, 1..8); val space = (dp(props.values["spacing"]) ?: 2.dp).coerceIn(0.dp, 64.dp); val corner = (dp(props.values["radius"]) ?: 0.dp).coerceIn(0.dp, 200.dp); val ratio = props.number("ratio", 1.0, .3..4.0).toFloat()
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(space)) {
            all.chunked(columns).forEach { line -> Row(horizontalArrangement = Arrangement.spacedBy(space)) {
                line.forEach { m -> Box(Modifier.weight(1f).aspectRatio(ratio).clip(RoundedCornerShape(corner)).then(if (handles("open")) Modifier.clickable { fire("open", mapOf("value" to (m["value"] ?: m["url"]))) } else Modifier)) {
                    Picture(m["url"].asText(), m["alt"].asText().ifEmpty { null }, Modifier.fillMaxSize())
                    m["icon"]?.asText()?.takeIf { it.isNotEmpty() }?.let { Box(Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.Black.copy(alpha = .45f), CircleShape).padding(4.dp)) { WeftIcon(it, null, Modifier.size(16.dp), Color.White) } }
                    m["text"]?.let { short(it) }?.takeIf { it.isNotEmpty() }?.let { Text(it, Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = .45f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp), Color.White, style = MaterialTheme.typography.labelMedium) }
                } }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            } }
        }
    }
    r("profileHeader") {
        val name = props.text("name"); val middle = props.bool("centered"); val side = if (middle) Alignment.CenterHorizontally else Alignment.Start; val cover = props.textOrNull("cover"); val scheme = MaterialTheme.colorScheme
        val stats: @Composable (Modifier) -> Unit = { m -> Row(m, Arrangement.SpaceEvenly) { props.list("stats").take(5).forEach { raw -> val s = raw.asMap(); val label = s["label"].asText()
            Column(Modifier.clip(RoundedCornerShape(10.dp)).then(if (handles("stat")) Modifier.clickable { fire("stat", mapOf("value" to (s["value"] ?: label), "label" to label)) } else Modifier).semantics(mergeDescendants = true) { }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(short(s["value"]), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1) } } } }
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), side) {
            if (cover != null) Box(Modifier.fillMaxWidth(), if (middle) Alignment.BottomCenter else Alignment.BottomStart) { Picture(cover, null, Modifier.padding(bottom = 44.dp).fillMaxWidth().height(140.dp)); Face(name, props.text("avatar"), 96.dp, Modifier.padding(start = if (middle) 0.dp else 16.dp).background(scheme.surface, CircleShape).padding(4.dp)) }
            else if (middle) Face(name, props.text("avatar"), 96.dp)
            else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(name, props.text("avatar"), 84.dp); stats(Modifier.weight(1f)) }
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(2.dp), side) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.weight(1f, false).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (props.bool("verified")) Box(Modifier.size(18.dp).background(scheme.primary, CircleShape).padding(3.dp)) { WeftIcon("check", "Verified", Modifier.fillMaxSize(), scheme.onPrimary) } }
                props.textOrNull("handle")?.let { Text(it, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                props.textOrNull("about")?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, textAlign = if (middle) TextAlign.Center else null) }
            }
            if ((middle || cover != null) && props.list("stats").isNotEmpty()) stats(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            if (node.children.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { Children() }
        }
    }
    r("voiceNote") {
        val playing = bound().asBool(); val mine = props.bool("mine"); val scheme = MaterialTheme.colorScheme; val fg = if (mine) scheme.onPrimary else scheme.onSurfaceVariant; val done = props.number("progress", 0.0, 0.0..1.0).toFloat()
        val levels = props.list("levels").take(120).map { (it.asNumber()?.takeIf { n -> n.isFinite() } ?: 0.0).coerceIn(0.0, 1.0).toFloat() }.ifEmpty { List(32) { .3f + .5f * abs(sin(it * 1.7f) * cos(it * .6f)) } }
        Surface(modifier, RoundedCornerShape(22.dp), if (mine) scheme.primary else scheme.surfaceVariant, fg) { Row(Modifier.padding(end = 14.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            IconButton({ update(!playing) }) { WeftIcon(if (playing) "pause" else "play", if (playing) "Pause" else "Play") }
            Canvas(Modifier.weight(1f, false).width(180.dp).height(30.dp).clearAndSetSemantics { }) { val step = size.width / levels.size; levels.forEachIndexed { i, l -> val h = (size.height * l).coerceAtLeast(step * .5f); drawRoundRect(fg.copy(alpha = if ((i + .5f) / levels.size <= done) 1f else .4f), Offset(i * step + step * .2f, (size.height - h) / 2), Size(step * .6f, h), CornerRadius(step * .3f)) } }
            props.textOrNull("time")?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
        } }
    }
    r("reactions") {
        val chosen = bound(); val scheme = MaterialTheme.colorScheme
        FlowRow(modifier, Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
            props.list("items").take(30).forEach { raw -> val m = raw.asMap(); val emoji = m["emoji"].asText(); val value = m["value"] ?: emoji; val on = chosen != null && chosen == value; val n = (m["count"].asNumber()?.takeIf { it.isFinite() } ?: 0.0) + if (on) 1 else 0
                Surface(Modifier.clip(CircleShape).toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { update(if (on) null else value) }, CircleShape, if (on) scheme.primaryContainer else scheme.surfaceVariant, border = if (on) BorderStroke(1.dp, scheme.primary) else null) { Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Text(emoji); if (n > 0) Text(short(n), style = MaterialTheme.typography.labelLarge) } }
            }
            if (props.bool("add")) Surface(Modifier.clip(CircleShape).clickable { fire("add") }, CircleShape, scheme.surfaceVariant) { Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) { WeftIcon("add", "Add a reaction", Modifier.size(20.dp)) } }
        }
    }
}

/** One check for sent, two for delivered. */
@Composable
private fun Ticks(two: Boolean, color: Color, words: String) {
    Canvas(Modifier.size(if (two) 20.dp else 14.dp, 12.dp).semantics { contentDescription = words }) {
        val h = size.height; val w = h * 1.1f
        fun tick(x: Float) { val p = Path().apply { moveTo(x, h * .55f); lineTo(x + w * .33f, h * .9f); lineTo(x + w * .95f, h * .12f) }; drawPath(p, color, style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        tick(1f); if (two) tick(size.width - w)
    }
}
