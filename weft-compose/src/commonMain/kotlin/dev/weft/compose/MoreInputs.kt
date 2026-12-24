@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.weft.compose

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun hueOf(argb: Long): Float {
    val r = ((argb shr 16) and 255).toFloat(); val g = ((argb shr 8) and 255).toFloat(); val b = (argb and 255).toFloat(); val high = maxOf(r, g, b); val span = high - minOf(r, g, b)
    if (span == 0f) return 0f
    return (60 * when (high) { r -> (g - b) / span; g -> (b - r) / span + 2; else -> (r - g) / span + 4 } + 360) % 360
}

private const val DAY_MS = 86_400_000L
private fun two(n: Int) = n.toString().padStart(2, '0')
internal fun isoDate(ms: Long): String { val (y, m, d) = civilFromDays(ms.floorDiv(DAY_MS)); return "${y.toString().padStart(4, '0')}-${two(m.toInt())}-${two(d.toInt())}" }

/** Limits a date picker to the `min` and `max` props. */
@Composable
internal fun NodeScope.selectable(): SelectableDates {
    val low = dayOf(props.text("min")); val high = dayOf(props.text("max"))
    return remember(low, high) { object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long): Boolean { val d = utcTimeMillis.floorDiv(DAY_MS); return (low == null || d >= low) && (high == null || d <= high) }
        override fun isSelectableYear(year: Int): Boolean = (low == null || year >= civilFromDays(low).first.toInt()) && (high == null || year <= civilFromDays(high).first.toInt())
    } }
}

@Composable
private fun NodeScope.support(): (@Composable () -> Unit)? { val problem = error(); val helper = props.textOrNull("helper"); return if (problem != null) ({ ErrorText(problem) }) else helper?.let { { Text(it) } } }

/** Shows digits inside a pattern such as `(###) ###-####`. `#` is a digit, `A` a letter and `*` either. */
private class Mask(val pattern: String) : VisualTransformation {
    val slots = pattern.count { it in "#A*" }
    fun clean(text: String): String {
        val kinds = pattern.filter { it in "#A*" }; val out = StringBuilder()
        for (c in text) { if (out.length >= kinds.length) break; if (when (kinds[out.length]) { '#' -> c in '0'..'9'; 'A' -> c.isLetter(); else -> c.isLetterOrDigit() }) out.append(c) }
        return out.toString()
    }
    override fun filter(text: AnnotatedString): TransformedText {
        val out = StringBuilder(); val ends = IntArray(text.length + 1); var used = 0
        for (c in pattern) { if (used >= text.length) break; if (c in "#A*") { out.append(text[used++]); ends[used] = out.length } else out.append(c) }
        while (used < text.length) { out.append(text[used++]); ends[used] = out.length }
        return TransformedText(AnnotatedString(out.toString()), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = ends[offset.coerceIn(0, ends.lastIndex)]
            override fun transformedToOriginal(offset: Int) = ends.indexOfLast { it <= offset }.coerceAtLeast(0)
        })
    }
    override fun equals(other: Any?) = other is Mask && other.pattern == pattern
    override fun hashCode() = pattern.hashCode()
}

internal val moreInputRenderers: Map<String, Renderer> = renderers {
    r("filePicker") {
        val picker = LocalFilePicker.current ?: rememberFilePicker(); val pick = rememberCoroutineScope(); val enabled = props.bool("enabled", true)
        val path = props.text("bind"); val value = bound(); val key = remember(path) { StatePath.parse(path).toString() }
        val status by remember(weft, key) { derivedStateOf { weft.snapshot.uploads[key] } }
        var refused by remember { mutableStateOf<String?>(null) }; var picking by remember { mutableStateOf(false) }
        val accept = props.text("accept").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val limit = minOf(props.number("maxBytes")?.toLong() ?: Long.MAX_VALUE, session.config.policy.maxUploadBytes)
        // The system's dialog can take a moment to appear, and a second tap must not open another.
        fun choose() { if (!picking) { picking = true; pick.launch {
            refused = null
            val file = try { picker?.pick(accept, limit) } catch (e: WeftException) { refused = e.message; null } finally { picking = false } ?: return@launch
            session.upload(path, file, UploadTarget(props.text("url"), props.textOrNull("field") ?: "file", accept, limit, props.bool("offline")), node.on["change"].orEmpty(), node.on["error"].orEmpty(), locals)
        } } }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            props.textOrNull("label")?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
            val s = status; val problem = refused ?: s?.get("error")?.asText() ?: error()
            if (s == null && value == null) OutlinedButton(::choose, enabled = enabled && picker != null) { WeftIcon("upload", null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(props.textOrNull("text") ?: "Choose a file") }
            else Row(verticalAlignment = Alignment.CenterVertically) {
                val state = s?.get("status").asText(); val progress = s?.get("progress").asNumber() ?: 0.0
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // After a restart only the server's answer is left.
                    Text(s?.get("name")?.asText() ?: value.asMap()["name"]?.asText() ?: "File added", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state == "uploading") { if (progress > 0) LinearProgressIndicator({ progress.toFloat() }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (state == "queued" || state.isEmpty() && value.asMap()["queued"] == true) Text("Will be sent when you are online", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state == "error") TextButton({ session.retryUpload(path) }, enabled = enabled) { Text("Retry") }
                IconButton({ refused = null; session.removeUpload(path); fire("change", mapOf("value" to null)) }, enabled = enabled) { WeftIcon("close", if (state == "uploading") "Cancel upload" else "Remove file") }
            }
            problem?.let { ErrorText(it) }
        }
    }
    r("autocomplete") {
        val (value, change) = editing { it.take(1_000) }; var open by remember { mutableStateOf(false) }; val enabled = props.bool("enabled", true)
        val matches = if (props.bool("remote")) choices().take(50) else choices().filter { it.label.contains(value.text, ignoreCase = true) && it.label != value.text }.take(20); val show = open && enabled && matches.isNotEmpty()
        ExposedDropdownMenuBox(show, { }, modifier) {
            OutlinedTextField(value, { change(it); open = it.text.isNotEmpty() }, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled).fillMaxWidth(), enabled, label = props.textOrNull("label")?.let { { Text(it) } }, placeholder = props.textOrNull("placeholder")?.let { { Text(it) } }, supportingText = support(), isError = error() != null, singleLine = true)
            ExposedDropdownMenu(show, { open = false }) { matches.forEach { c -> DropdownMenuItem({ Column { Text(c.label); c.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) } } }, { open = false; change(TextFieldValue(c.label, TextRange(c.label.length))); fire("select", mapOf("value" to c.value)) }) } }
        }
    }
    r("tagsInput") {
        val tags = bound().asList().map { it.asText() }; var text by remember { mutableStateOf("") }; val most = props.int("max", 50, 1..500); val enabled = props.bool("enabled", true)
        fun add(raw: String) { val t = raw.trim().take(200); if (t.isNotEmpty() && t !in tags && tags.size < most) update(tags + t); text = "" }
        Column(modifier) {
            if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { tags.take(500).forEachIndexed { i, t -> InputChip(false, { update(tags.filterIndexed { n, _ -> n != i }) }, { Text(t) }, enabled = enabled, trailingIcon = { WeftIcon("close", "Remove $t", Modifier.size(18.dp)) }) } }
            OutlinedTextField(text, { if (it.endsWith(',') || it.endsWith('\n')) add(it.dropLast(1)) else text = it }, Modifier.fillMaxWidth().onPreviewKeyEvent { if (it.key == Key.Backspace && it.type == KeyEventType.KeyDown && text.isEmpty() && tags.isNotEmpty()) { update(tags.dropLast(1)); true } else false }, enabled, label = props.textOrNull("label")?.let { { Text(it) } }, placeholder = props.textOrNull("placeholder")?.let { { Text(it) } }, supportingText = support(), isError = error() != null, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add(text) }))
        }
    }
    r("colorPicker") {
        val value = bound().asText(); val colors = props.list("colors").take(100).map { it.asText() }.ifEmpty { listOf("#D93B3B", "#E07B39", "#C9A227", "#2A9D74", "#3B6FD9", "#8A6FDF", "#B5478F", "#1C1B1F") }; val enabled = props.bool("enabled", true)
        Field {
            FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { colors.forEach { c -> val color = weftColor(c) ?: Color.Transparent; val on = value.equals(c, true)
                Box(Modifier.size(44.dp).clip(CircleShape).selectable(on, enabled, Role.RadioButton) { update(c) }.semantics { contentDescription = c }.padding(4.dp).background(color, CircleShape).border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, CircleShape), Alignment.Center) { if (on) WeftIcon("check", null, Modifier.size(20.dp), if (color.luminance() > 0.4f) Color.Black else Color.White) }
            } }
            if (props.bool("custom")) { var hue by remember { mutableFloatStateOf(parseColor(value)?.let(::hueOf) ?: 0f) }
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { Box(Modifier.fillMaxWidth().height(12.dp).background(Brush.horizontalGradient(List(7) { Color.hsv((it * 60f) % 360f, 0.75f, 0.85f) }), CircleShape)); Slider(hue, { hue = it; update("#" + (Color.hsv(it.coerceIn(0f, 360f), 0.75f, 0.85f).toArgb() and 0xffffff).toString(16).uppercase().padStart(6, '0')) }, Modifier.semantics { contentDescription = "Hue" }, enabled, 0f..360f, colors = SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent)) }
            }
        }
    }
    r("dateRange") {
        val pair = bound().asList().map { it.asText() }; var open by remember { mutableStateOf(false) }
        PickerField(pair.filter { it.isNotEmpty() }.joinToString(" – "), "calendar") { open = true }
        if (open) {
            val from = dayOf(pair.getOrNull(0)); val to = dayOf(pair.getOrNull(1)).takeIf { from != null && it != null && it >= from }
            val state = rememberDateRangePickerState(from?.times(DAY_MS), to?.times(DAY_MS), selectableDates = selectable())
            DatePickerDialog({ open = false }, { TextButton({ open = false; val a = state.selectedStartDateMillis; if (a != null) update(listOf(isoDate(a), isoDate(state.selectedEndDateMillis ?: a))) }, enabled = state.selectedStartDateMillis != null) { Text("OK") } }, dismissButton = { TextButton({ open = false }) { Text("Cancel") } }) { DateRangePicker(state, Modifier.weight(1f)) }
        }
    }
    r("dateTimePicker") {
        val value = bound().asText(); var step by remember { mutableIntStateOf(0) }; var day by remember { mutableStateOf("") }
        PickerField(value.take(16).replace('T', ' '), "calendar") { step = 1 }
        if (step == 1) { val state = rememberDatePickerState(dayOf(value)?.times(DAY_MS), selectableDates = selectable()); DatePickerDialog({ step = 0 }, { TextButton({ state.selectedDateMillis?.let { day = isoDate(it); step = 2 } }, enabled = state.selectedDateMillis != null) { Text("Next") } }, dismissButton = { TextButton({ step = 0 }) { Text("Cancel") } }) { DatePicker(state) } }
        if (step == 2) { val parts = value.drop(11).take(5).split(':').map { it.toIntOrNull() }; val state = rememberTimePickerState(parts.getOrNull(0)?.coerceIn(0, 23) ?: 9, parts.getOrNull(1)?.coerceIn(0, 59) ?: 0)
            AlertDialog({ step = 0 }, { TextButton({ step = 0; update("${day}T${two(state.hour)}:${two(state.minute)}") }) { Text("OK") } }, dismissButton = { TextButton({ step = 1 }) { Text("Back") } }, text = { TimePicker(state) }) }
    }
    r("choiceList") {
        val picked = bound().let { if (it is List<*>) it else listOfNotNull(it) }; val multiple = props.bool("multiple"); val enabled = props.bool("enabled", true); var query by remember { mutableStateOf("") }
        val shown = choices().filter { query.isBlank() || it.label.contains(query.trim(), true) }
        // The value is always a list, so switching between one and many does not change its type.
        fun pick(v: Any?) = update(if (!multiple) listOf(v) else if (v in picked) picked - v else picked + v)
        Field {
            if (props.bool("filterable")) OutlinedTextField(query, { query = it.take(200) }, Modifier.fillMaxWidth(), placeholder = { Text("Filter") }, leadingIcon = { WeftIcon("search", null) }, singleLine = true)
            if (props.text("style") == "chips") FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { shown.forEach { c -> FilterChip(c.value in picked, { pick(c.value) }, { Text(c.label) }, enabled = enabled) } }
            else shown.forEach { c -> val on = c.value in picked; val m = if (multiple) Modifier.toggleable(on, enabled, Role.Checkbox) { pick(c.value) } else Modifier.selectable(on, enabled, Role.RadioButton) { pick(c.value) }
                Row(Modifier.fillMaxWidth().then(m).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { if (multiple) Checkbox(on, null, enabled = enabled) else RadioButton(on, null, enabled = enabled); Text(c.label, Modifier.padding(start = 12.dp)) } }
        }
    }
    r("slideToConfirm") {
        var width by remember { mutableIntStateOf(0) }; val x = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); val thumb = 56.dp; val px = with(androidx.compose.ui.platform.LocalDensity.current) { thumb.toPx() }; val room = (width - px).coerceAtLeast(1f); val enabled = props.bool("enabled", true); val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.primary
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(modifier.fillMaxWidth().height(thumb).clip(CircleShape).background(color.copy(alpha = 0.18f)).onSizeChanged { width = it.width }.semantics(mergeDescendants = true) { role = Role.Button; onClick(props.text("text")) { if (enabled) fire("confirm"); enabled }; if (!enabled) disabled() }, Alignment.CenterStart) {
            Text(props.text("text"), Modifier.fillMaxWidth().padding(horizontal = 64.dp).alpha(1 - (x.value / room).coerceIn(0f, 1f)), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.offset { IntOffset(x.value.roundToInt(), 0) }.size(thumb).draggable(rememberDraggableState { d -> scope.launch { x.snapTo((x.value + if (rtl) -d else d).coerceIn(0f, room)) } }, Orientation.Horizontal, enabled, onDragStopped = { val done = x.value >= room * 0.9f; if (done) fire("confirm"); x.animateTo(0f) }).padding(4.dp).background(if (enabled) color else MaterialTheme.colorScheme.outline, CircleShape), Alignment.Center) { WeftIcon("forward", null, tint = if (color.luminance() > 0.5f) Color.Black else Color.White) }
        }
    }
    r("holdButton") {
        val fill = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); val ms = props.int("holdMs", 1_000, 200..10_000); val enabled = props.bool("enabled", true); val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.error
        Box(modifier.heightIn(min = 48.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)).drawBehind { drawRect(color.copy(alpha = 0.45f), size = size.copy(width = size.width * fill.value)) }.pointerInput(enabled, ms) {
            if (enabled) detectTapGestures(onPress = { val job = scope.launch { fill.animateTo(1f, tween(((1 - fill.value) * ms).toInt(), easing = LinearEasing)); fire("confirm"); fill.snapTo(0f) }; tryAwaitRelease(); if (fill.value < 1f) { job.cancel(); scope.launch { fill.animateTo(0f, tween(200)) } } })
        }.semantics(mergeDescendants = true) { role = Role.Button; onClick(props.text("text")) { if (enabled) fire("confirm"); enabled }; if (!enabled) disabled() }.padding(horizontal = 24.dp, vertical = 12.dp), Alignment.Center) { Text(props.text("text"), fontWeight = FontWeight.Medium) }
    }
    r("poll") {
        val value = bound(); val raw = props.list("options"); val all = choices(); val votes = raw.map { ((it as? Map<*, *>)?.get("votes").asNumber()?.takeIf { v -> v.isFinite() } ?: 0.0).coerceIn(0.0, 1e12) }
        val counted = all.mapIndexed { i, c -> (votes.getOrNull(i) ?: 0.0) + if (value != null && value == c.value) 1 else 0 }; val total = counted.sum(); val done = value != null && value != ""
        Field { all.forEachIndexed { i, c ->
            val share = if (total > 0) (counted[i] / total).toFloat() else 0f; val shown by animateFloatAsState(if (done) share else 0f); val on = value == c.value; val bar = MaterialTheme.colorScheme.primaryContainer
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).border(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium).drawBehind { drawRect(bar, size = size.copy(width = size.width * shown)) }.selectable(on, props.bool("enabled", true) && (!done || props.bool("changeable")), Role.RadioButton) { update(c.value) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text(c.label, Modifier.weight(1f)); if (done) Text("${(share * 100).roundToInt()}%", fontWeight = FontWeight.SemiBold) }
        } }
    }
    r("choiceCards") {
        val value = bound(); val raw = props.list("options"); val enabled = props.bool("enabled", true)
        Field { Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) { choices().forEachIndexed { i, c -> val m = raw.getOrNull(i) as? Map<*, *>; val on = value == c.value; val s = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (on) s.secondaryContainer else s.surface).border(if (on) 2.dp else 1.dp, if (on) s.primary else s.outlineVariant, MaterialTheme.shapes.medium).selectable(on, enabled, Role.RadioButton) { update(c.value) }.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                m?.get("icon")?.let { WeftIcon(it.asText(), null) }; Column(Modifier.weight(1f)) { Text(c.label, style = MaterialTheme.typography.titleMedium); c.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant) } }; m?.get("trailing")?.let { Text(it.asText(), style = MaterialTheme.typography.titleMedium) }
            } } } }
    }
    r("maskedField") {
        val mask = Mask(props.text("mask").take(100).ifEmpty { "*".repeat(50) }); val (value, change) = editing { t -> mask.clean(t) }
        OutlinedTextField(value, { next -> val before = value.text; change(next); val now = mask.clean(next.text); if (now.length == mask.slots && now != before) fire("complete", mapOf("value" to now)) }, modifier, props.bool("enabled", true), label = props.textOrNull("label")?.let { { Text(it) } }, placeholder = props.textOrNull("placeholder")?.let { { Text(it) } }, supportingText = support(), isError = error() != null, visualTransformation = mask, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = if ('A' in mask.pattern || '*' in mask.pattern) KeyboardType.Text else KeyboardType.Number))
    }
    r("passwordStrength") {
        val text = bound().asText(); val kinds = listOf(text.any { it.isLowerCase() }, text.any { it.isUpperCase() }, text.any { it.isDigit() }, text.any { !it.isLetterOrDigit() }).count { it }
        // Length matters most; repeated characters do not count twice.
        val real = minOf(text.length, text.toSet().size * 2); val score = when { text.isEmpty() -> 0; real < 8 -> 1; real < 12 && kinds < 3 -> 2; real < 14 -> 3; else -> 4 }
        val name = listOf("", "Weak", "Fair", "Good", "Strong")[score]; val colors = listOf(Color.Transparent, MaterialTheme.colorScheme.error, Color(0xFFC98A00), Color(0xFF6FA82E), Color(0xFF2A9D74))
        Column(modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(4.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (i in 1..4) Box(Modifier.weight(1f).height(6.dp).background(if (i <= score) colors[score] else MaterialTheme.colorScheme.surfaceVariant, CircleShape)) }; if (name.isNotEmpty()) Text(name, style = MaterialTheme.typography.labelMedium) }
    }
    r("matrix") {
        val answers = bound().asMap(); val rows = props.list("rows").take(100).map { val m = it as? Map<*, *>; (m?.get("label") ?: it).asText() to (m?.get("value") ?: it).asText() }; val columns = choices().take(12); val enabled = props.bool("enabled", true)
        Field {
            Row(Modifier.clearAndSetSemantics { }) { Spacer(Modifier.weight(2f)); columns.forEach { Text(it.label, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
            rows.forEach { (label, id) -> Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(2f)); columns.forEach { c -> val on = id in answers && answers[id] == c.value; Box(Modifier.weight(1f).height(48.dp).selectable(on, enabled, Role.RadioButton) { update(answers + (id to c.value)) }.semantics { contentDescription = "$label: ${c.label}" }, Alignment.Center) { RadioButton(on, null, enabled = enabled) } } } }
        }
    }
}
