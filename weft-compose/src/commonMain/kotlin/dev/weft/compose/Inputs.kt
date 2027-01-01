@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.weft.compose

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import dev.weft.core.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal class Choice(val label: String, val value: Any?, val description: String?)
internal fun NodeScope.choices(): List<Choice> = props.list("options").take(500).map { o -> (o as? Map<*, *>)?.let { Choice((it["label"] ?: it["value"]).asText(), it["value"] ?: it["label"], it["description"]?.asText()) } ?: Choice(o.asText(), o, null) }

@Composable
internal fun NodeScope.Field(content: @Composable ColumnScope.() -> Unit) {
    val problem = error()
    Column(modifier, Arrangement.spacedBy(4.dp)) {
        props.textOrNull("label")?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
        content()
        problem?.let { ErrorText(it) }
    }
}
@Composable internal fun ErrorText(message: String) = Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite; error(message) }, MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

/** Keeps the cursor stable: the field owns its text and only takes outside changes that differ from what it sent. */
@Composable
internal fun NodeScope.editing(transform: (String) -> String): Pair<TextFieldValue, (TextFieldValue) -> Unit> {
    val external = bound().asText()
    var field by remember { mutableStateOf(TextFieldValue(external, TextRange(external.length))) }
    var sent by remember { mutableStateOf(external) }
    if (external != sent) { sent = external; field = TextFieldValue(external, TextRange(external.length)) }
    val wait = props.int("debounceMs", 0, 0..60_000)
    var fired by remember { mutableStateOf(external) }
    if (wait > 0) LaunchedEffect(field.text) { if (field.text != fired) { delay(wait.toLong()); fired = field.text; fire("change", mapOf("value" to field.text)) } }
    return field to { next ->
        val text = transform(next.text)
        val changedText = text != field.text
        field = if (text == next.text) next else TextFieldValue(text, TextRange(text.length))
        if (changedText) { sent = text; if (wait > 0) session.bind(props.text("bind"), text) else update(text) }
    }
}

internal fun parseDate(s: String): Long? {
    val p = s.split('-').mapNotNull { it.toIntOrNull() }; if (p.size != 3 || p[1] !in 1..12 || p[2] !in 1..31 || p[0] !in 1900..2100) return null
    // Days from civil, the inverse of civilFromDays.
    val y = if (p[1] <= 2) p[0] - 1 else p[0]; val era = y.floorDiv(400); val yoe = y - era * 400; val doy = (153 * (p[1] + if (p[1] > 2) -3 else 9) + 2) / 5 + p[2] - 1
    return (era * 146097L + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719468) * 86_400_000L
}

/** A read-only field that opens a dialog. */
@Composable
internal fun NodeScope.PickerField(value: String, icon: String, open: () -> Unit) {
    val problem = error()
    Box(modifier) {
        OutlinedTextField(value, {}, Modifier.fillMaxWidth(), readOnly = true, enabled = props.bool("enabled", true), label = props.textOrNull("label")?.let { { Text(it) } }, placeholder = props.textOrNull("placeholder")?.let { { Text(it) } }, trailingIcon = { WeftIcon(icon, null) }, isError = problem != null, supportingText = problem?.let { { ErrorText(it) } })
        if (props.bool("enabled", true)) Box(Modifier.matchParentSize().clickable(role = Role.Button, onClickLabel = props.text("label"), onClick = open))
    }
}

internal val inputRenderers: Map<String, Renderer> = renderers {
    r("button") {
        val loading = props.bool("loading"); val enabled = props.bool("enabled", true) && !loading
        val color = weftColor(props.values["color"]); val on = weftColor(props.values["contentColor"])
        val content: @Composable RowScope.() -> Unit = {
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), LocalContentColor.current, 2.dp) else props.textOrNull("icon")?.let { WeftIcon(it, null, Modifier.size(18.dp)) }
            if ((loading || props.textOrNull("icon") != null) && props.text("text").isNotEmpty()) Spacer(Modifier.width(8.dp))
            if (props.text("text").isNotEmpty() || props.textOrNull("icon") == null) Text(props.text("text"))
        }
        @Composable fun colors(base: ButtonColors) = if (color == null && on == null) base else base.copy(containerColor = color ?: base.containerColor, contentColor = on ?: color?.let { c -> contentColorFor(c).takeIf { it != Color.Unspecified } ?: if (c.luminance() < 0.4f) Color.White else Color.Black } ?: base.contentColor)
        val click = { fire("click") }
        // Without this, a smaller radius would only clip the round ends.
        val corners = shape(node.modifier["radius"]?.let { runCatching { session.scope(locals).resolve(it.toValue()) }.getOrNull() })
            ?: if (session.env.collectAsState().value["platform"] == "ios") androidx.compose.foundation.shape.RoundedCornerShape(12.dp) else null
        when (props.text("style")) {
            "tonal" -> FilledTonalButton(click, modifier, enabled, corners ?: ButtonDefaults.filledTonalShape, colors = colors(ButtonDefaults.filledTonalButtonColors()), content = content)
            "outlined" -> OutlinedButton(click, modifier, enabled, corners ?: ButtonDefaults.outlinedShape, colors = ButtonDefaults.outlinedButtonColors(contentColor = on ?: color ?: MaterialTheme.colorScheme.primary), content = content)
            "elevated" -> ElevatedButton(click, modifier, enabled, corners ?: ButtonDefaults.elevatedShape, colors = colors(ButtonDefaults.elevatedButtonColors()), content = content)
            "text" -> TextButton(click, modifier, enabled, corners ?: ButtonDefaults.textShape, colors = ButtonDefaults.textButtonColors(contentColor = on ?: color ?: MaterialTheme.colorScheme.primary), content = content)
            else -> Button(click, modifier, enabled, corners ?: ButtonDefaults.shape, colors = colors(ButtonDefaults.buttonColors()), content = content)
        }
    }
    r("iconButton") {
        val content: @Composable () -> Unit = { WeftIcon(props.text("icon"), props.text("alt"), tint = weftColor(props.values["color"]) ?: LocalContentColor.current) }
        val click = { fire("click") }; val enabled = props.bool("enabled", true)
        when (props.text("style")) {
            "filled" -> FilledIconButton(click, modifier, enabled, content = content); "tonal" -> FilledTonalIconButton(click, modifier, enabled, content = content)
            "outlined" -> OutlinedIconButton(click, modifier, enabled, content = content); else -> IconButton(click, modifier, enabled, content = content)
        }
    }
    r("fab") {
        val icon: @Composable () -> Unit = { WeftIcon(props.text("icon"), props.text("alt")) }
        props.textOrNull("text")?.let { t -> ExtendedFloatingActionButton({ fire("click") }, modifier) { WeftIcon(props.text("icon"), null); Spacer(Modifier.width(12.dp)); Text(t) } } ?: FloatingActionButton({ fire("click") }, modifier, content = icon)
    }
    r("textField") {
        val kind = props.text("kind"); val limit = props.int("maxLength", Int.MAX_VALUE, 1..Int.MAX_VALUE); val problem = error()
        val (value, change) = editing { it.take(limit) }
        var reveal by remember { mutableStateOf(false) }; var focused by remember { mutableStateOf(false) }
        val multiline = kind == "multiline"
        val helper = problem ?: props.textOrNull("helper")
        val m = modifier.onFocusChanged { if (it.isFocused != focused) { focused = it.isFocused; fire(if (focused) "focus" else "blur") } }
        val label: (@Composable () -> Unit)? = props.textOrNull("label")?.let { { Text(it) } }
        val placeholder: (@Composable () -> Unit)? = props.textOrNull("placeholder")?.let { { Text(it) } }
        val leading: (@Composable () -> Unit)? = props.textOrNull("icon")?.let { { WeftIcon(it, null) } }
        val trailing: (@Composable () -> Unit)? = if (kind == "password") ({ TextButton({ reveal = !reveal }) { Text(if (reveal) "Hide" else "Show") } }) else null
        val support: (@Composable () -> Unit)? = helper?.let { { if (problem != null) ErrorText(it) else Text(it) } }
        val visual = if (kind == "password" && !reveal) PasswordVisualTransformation() else VisualTransformation.None
        val options = KeyboardOptions(keyboardType = when (kind) { "email" -> KeyboardType.Email; "password" -> KeyboardType.Password; "number" -> KeyboardType.Decimal; "phone" -> KeyboardType.Phone; "url" -> KeyboardType.Uri; else -> KeyboardType.Text }, imeAction = if (multiline) ImeAction.Default else if (handles("submit")) ImeAction.Done else ImeAction.Next)
        val actions = KeyboardActions(onDone = { fire("submit", mapOf("value" to value.text)) }); val enabled = props.bool("enabled", true)
        if (props.text("style") == "filled") TextField(value, change, m, enabled, label = label, placeholder = placeholder, leadingIcon = leading, trailingIcon = trailing, supportingText = support, isError = problem != null, visualTransformation = visual, keyboardOptions = options, keyboardActions = actions, singleLine = !multiline, minLines = if (multiline) 3 else 1)
        else OutlinedTextField(value, change, m, enabled, label = label, placeholder = placeholder, leadingIcon = leading, trailingIcon = trailing, supportingText = support, isError = problem != null, visualTransformation = visual, keyboardOptions = options, keyboardActions = actions, singleLine = !multiline, minLines = if (multiline) 3 else 1)
    }
    r("search") {
        val (value, change) = editing { it }
        OutlinedTextField(value, change, modifier, placeholder = { Text(props.text("placeholder").ifEmpty { "Search" }) }, leadingIcon = { WeftIcon("search", null) }, trailingIcon = if (value.text.isEmpty()) null else ({ IconButton({ change(TextFieldValue("")) }) { WeftIcon("close", "Clear") } }), singleLine = true, shape = MaterialTheme.shapes.extraLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { fire("submit", mapOf("value" to value.text)) }))
    }
    r("otp") {
        val length = props.int("length", 6, 1..12)
        val (value, change) = editing { it.filter { c -> c in '0'..'9' }.take(length) }
        Field { BasicTextField(value, { val before = value.text; change(it); val now = it.text.filter { c -> c in '0'..'9' }.take(length); if (now.length == length && now != before) fire("complete", mapOf("value" to now)) }, enabled = props.bool("enabled", true), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, decorationBox = { inner ->
            Box { Box(Modifier.matchParentSize().alpha(0f)) { inner() }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(length) { i ->
                Box(Modifier.size(44.dp, 52.dp).border(if (i == value.text.length) 2.dp else 1.dp, if (i == value.text.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small), Alignment.Center) { Text(value.text.getOrNull(i)?.toString() ?: "", style = MaterialTheme.typography.titleLarge) }
            } } }
        }) }
    }
    r("checkbox") {
        val on = bound().asBool(); val enabled = props.bool("enabled", true); val problem = error()
        Column(modifier) {
            Row(Modifier.toggleable(on, enabled, Role.Checkbox) { update(it) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(on, null, enabled = enabled); Text(props.text("label"), Modifier.padding(start = 12.dp)) }
            problem?.let { ErrorText(it) }
        }
    }
    r("toggle") {
        val on = bound().asBool(); val enabled = props.bool("enabled", true)
        Row(modifier.toggleable(on, enabled, Role.Switch) { update(it) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(props.text("label"), Modifier.weight(1f, fill = false).padding(end = 12.dp))
            val env by session.env.collectAsState()
            if (env["platform"] == "ios") {
                val target = if (on) 20.dp else 0.dp
                val offset by animateDpAsState(target)
                val track = if (on) Color(0xFF248A3D) else MaterialTheme.colorScheme.outline.copy(alpha = .4f)
                Box(Modifier.size(51.dp, 31.dp).alpha(if (enabled) 1f else .5f).background(track, CircleShape).padding(2.dp)) {
                    Box(Modifier.offset(x = if (env["reducedMotion"] == true) target else offset)
                        .size(27.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape))
                }
            } else Switch(on, null, enabled = enabled)
        }
    }
    r("radioGroup") {
        val value = bound(); val enabled = props.bool("enabled", true)
        Field { Column(Modifier.selectableGroup()) { choices().forEach { c -> Row(Modifier.fillMaxWidth().selectable(value == c.value, enabled, Role.RadioButton) { update(c.value) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(value == c.value, null, enabled = enabled); Column(Modifier.padding(start = 12.dp)) { Text(c.label); c.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        } } } }
    }
    r("dropdown") {
        val value = bound(); val all = choices(); var open by remember { mutableStateOf(false) }; val problem = error(); val enabled = props.bool("enabled", true)
        val searchable = props.bool("searchable", false)
        var query by remember { mutableStateOf("") }
        val matching = if (!searchable || query.isBlank()) all else all.filter {
            it.label.contains(query, true) || it.description?.contains(query, true) == true
        }
        ExposedDropdownMenuBox(open && enabled, { if (enabled) { open = it; query = "" } }, modifier) {
            val current = all.firstOrNull { it.value == value }
            TextField(
                if (searchable && open) query else current?.label.orEmpty(),
                { query = it; open = true },
                Modifier.menuAnchor(if (searchable) ExposedDropdownMenuAnchorType.PrimaryEditable else ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled).fillMaxWidth(),
                readOnly = !searchable, enabled = enabled, singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                label = props.textOrNull("label")?.let { { Text(it) } },
                placeholder = props.textOrNull("placeholder")?.let { { Text(it) } },
                trailingIcon = { Text(if (open) "⌃" else "⌄", fontSize = 20.sp, color = MaterialTheme.colorScheme.primary) },
                isError = problem != null, supportingText = problem?.let { { ErrorText(it) } },
            )
            ExposedDropdownMenu(open && enabled, { open = false }, modifier = Modifier.heightIn(max = 320.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) {
                if (matching.isEmpty()) DropdownMenuItem({ Text(props.textOrNull("emptyText") ?: "No matches") }, {}, enabled = false)
                matching.forEach { c ->
                    val selected = c.value == value
                    DropdownMenuItem(
                        text = { Column {
                            Text(c.label, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            c.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } },
                        onClick = { open = false; query = ""; update(c.value) },
                        trailingIcon = if (selected) ({ Text("✓", color = MaterialTheme.colorScheme.primary) }) else null,
                        modifier = Modifier.semantics { this.selected = selected },
                    )
                }
            }
        }
    }
    r("segmented") {
        val value = bound(); val all = choices().take(8); val enabled = props.bool("enabled", true)
        Field { if (all.isNotEmpty()) BoxWithConstraints {
            // Material's segments are unreadable when squeezed, and near zero width their layout animates forever.
            if (maxWidth < 48.dp * all.size) FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) { all.forEach { c -> FilterChip(value == c.value, { update(c.value) }, { Text(c.label) }, enabled = enabled) } }
            else SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { all.forEachIndexed { i, c -> SegmentedButton(value == c.value, { update(c.value) }, SegmentedButtonDefaults.itemShape(i, all.size), enabled = enabled) { Text(c.label, maxLines = 1) } } }
        } }
    }
    r("chips") {
        val value = bound(); val multiple = props.bool("multiple"); val enabled = props.bool("enabled", true)
        Field { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { choices().forEach { c ->
            val on = if (multiple) c.value in value.asList() else value == c.value
            FilterChip(on, { update(if (!multiple) c.value else if (on) value.asList().filter { it != c.value } else value.asList() + c.value) }, { Text(c.label) }, enabled = enabled, leadingIcon = if (on) ({ WeftIcon("check", null, Modifier.size(18.dp)) }) else null)
        } } }
    }
    r("slider") {
        val low = props.number("min", 0.0, -1e9..1e9).toFloat(); val high = props.number("max", 1.0, -1e9..1e9).toFloat().coerceAtLeast(low + 0.0001f).let { if (it > low) it else low + kotlin.math.abs(low) * 0.01f + 1f }
        val value = (bound().asNumber()?.takeIf { it.isFinite() }?.toFloat() ?: low).coerceIn(low, high)
        Field { Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(value, { update(it.toDouble()) }, Modifier.weight(1f).semantics { props.textOrNull("label")?.let { contentDescription = it } }, props.bool("enabled", true), low..high, props.int("steps", 0, 0..1000))
            if (props.bool("showValue")) Text(session.evaluate("string(round(v, 2))", mapOf("v" to value.toDouble())).asText(), Modifier.padding(start = 12.dp))
        } }
    }
    r("rangeSlider") {
        val low = props.number("min", 0.0, -1e9..1e9).toFloat(); val high = props.number("max", 1.0, -1e9..1e9).toFloat().let { if (it > low) it else low + kotlin.math.abs(low) * 0.01f + 1f }
        val pair = bound().asList(); fun at(i: Int, d: Float) = (pair.getOrNull(i).asNumber()?.takeIf { it.isFinite() }?.toFloat() ?: d).coerceIn(low, high)
        val a = at(0, low); val b = at(1, high)
        Field { RangeSlider(minOf(a, b)..maxOf(a, b), { update(listOf(it.start.toDouble(), it.endInclusive.toDouble())) }, enabled = props.bool("enabled", true), valueRange = low..high, steps = props.int("steps", 0, 0..1000)) }
    }
    r("quantity") {
        val low = props.number("min", 0.0, -1e9..1e9); val high = props.number("max", 1e9, -1e9..1e9).coerceAtLeast(low); val step = props.number("step", 1.0, 0.0001..1e9)
        val value = bound().asNumber()?.takeIf { it.isFinite() } ?: low; val enabled = props.bool("enabled", true); val name = props.text("label")
        Field { Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ update((value - step).coerceIn(low, high)) }, enabled = enabled && value > low) { WeftIcon("remove", "Decrease $name".trim()) }
            Text(value.asText(), Modifier.widthIn(min = 40.dp).semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            FilledTonalIconButton({ update((value + step).coerceIn(low, high)) }, enabled = enabled && value < high) { WeftIcon("add", "Increase $name".trim()) }
        } }
    }
    r("datePicker") {
        val value = bound().asText(); var open by remember { mutableStateOf(false) }
        PickerField(value, "calendar") { open = true }
        if (open) {
            val state = rememberDatePickerState(parseDate(value.take(10)), selectableDates = selectable())
            DatePickerDialog({ open = false }, { TextButton({ open = false; state.selectedDateMillis?.let { ms -> val (y, m, d) = civilFromDays(ms.floorDiv(86_400_000L)); update("${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}") } }) { Text("OK") } }, dismissButton = { TextButton({ open = false }) { Text("Cancel") } }) { DatePicker(state) }
        }
    }
    r("timePicker") {
        val value = bound().asText(); var open by remember { mutableStateOf(false) }
        PickerField(value, "clock") { open = true }
        if (open) {
            val parts = value.split(':').map { it.toIntOrNull() }
            val state = rememberTimePickerState(parts.getOrNull(0)?.coerceIn(0, 23) ?: 9, parts.getOrNull(1)?.coerceIn(0, 59) ?: 0)
            AlertDialog({ open = false }, { TextButton({ open = false; update("${state.hour.toString().padStart(2, '0')}:${state.minute.toString().padStart(2, '0')}") }) { Text("OK") } }, dismissButton = { TextButton({ open = false }) { Text("Cancel") } }, text = { TimePicker(state) })
        }
    }
    r("signature") {
        val data = bound().asText(); val color = weftColor(props.values["color"]) ?: MaterialTheme.colorScheme.onSurface
        val path = remember(data) { runCatching { PathParser().parsePathString(data).toPath() }.getOrNull() }
        val current by rememberUpdatedState(data)
        Field { Box(Modifier.fillMaxWidth().height((dp(props.values["height"]) ?: 160.dp).coerceAtLeast(60.dp)).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium).clip(MaterialTheme.shapes.medium)) {
            Canvas(Modifier.matchParentSize().semantics { contentDescription = props.text("label").ifEmpty { "Signature" }; stateDescription = if (data.isEmpty()) "Empty" else "Signed" }.pointerInput(props.bool("enabled", true)) {
                // Stored in dp, so the same data draws the same signature on any screen density.
                fun p(o: androidx.compose.ui.geometry.Offset) = "${(o.x / density * 10).roundToInt() / 10.0} ${(o.y / density * 10).roundToInt() / 10.0}"
                if (props.bool("enabled", true)) detectDragGestures(onDragStart = { session.bind(props.text("bind"), current + "M" + p(it)) }, onDragEnd = { fire("change", mapOf("value" to current)) }) { c, _ -> if (current.length < 60_000) session.bind(props.text("bind"), session[props.text("bind")].asText() + "L" + p(c.position)) }
            }) { path?.let { scale(density, density, androidx.compose.ui.geometry.Offset.Zero) { drawPath(it, color, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)) } } }
            if (data.isNotEmpty()) IconButton({ update("") }, Modifier.align(Alignment.TopEnd)) { WeftIcon("close", "Clear signature") }
        } }
    }
}
