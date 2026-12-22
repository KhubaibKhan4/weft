package dev.weft.core

import kotlin.math.*

/** [args] are unevaluated, so functions such as `filter(items, it.price > 10)` can bind `it` per item. */
public fun interface WeftFunction {
    public fun invoke(scope: Scope, args: List<Expr>): Any?
}

public class FunctionRegistry private constructor(private val functions: Map<String, WeftFunction>) {
    public val names: Set<String> get() = functions.keys

    public fun call(scope: Scope, name: String, args: List<Expr>): Any? =
        (functions[name] ?: throw ExpressionException("Unknown function '$name'")).invoke(scope, args)

    /** Adds a host function that receives evaluated arguments. */
    public fun plus(name: String, function: (List<Any?>) -> Any?): FunctionRegistry =
        FunctionRegistry(functions + (name to WeftFunction { s, a -> normalize(function(a.map { s.eval(it) })) }))

    /** Adds a function that controls how its own arguments are evaluated. */
    public fun plusLazy(name: String, function: WeftFunction): FunctionRegistry = FunctionRegistry(functions + (name to function))

    public companion object {
        public val Default: FunctionRegistry = FunctionRegistry(builtIns())
    }
}

private fun builtIns(): Map<String, WeftFunction> = buildMap {
    fun fn(name: String, body: (List<Any?>) -> Any?) {
        put(name, WeftFunction { s, a ->
            val values = a.map { s.eval(it) }
            values.forEach { if (it is List<*>) s.budget.spend(it.size) else if (it is String) s.budget.spend(it.length / 64) }
            body(values).also { if (it is List<*>) s.budget.spend(it.size) }
        })
    }
    /** For functions whose result can be far larger than their input. [cost] is charged before any of it is built. */
    fun growing(name: String, cost: (List<Any?>) -> Long, body: (List<Any?>) -> Any?) {
        put(name, WeftFunction { s, a ->
            val values = a.map { s.eval(it) }
            s.budget.spend(cost(values).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
            body(values)
        })
    }
    fun num(name: String, body: (Double) -> Double) = fn(name) { a -> a.getOrNull(0).asNumber()?.let(body) }
    fun text(name: String, body: (String, List<Any?>) -> Any?) = fn(name) { a -> body(a.getOrNull(0).asText(), a.drop(1)) }
    /** Runs the second argument once per item with `it` and `index` bound. */
    fun each(name: String, body: (List<Any?>, (Int) -> Any?) -> Any?) {
        put(name, WeftFunction { s, a ->
            val items = a.getOrNull(0)?.let { s.eval(it) }.asList()
            val lambda = a.getOrNull(1)
            s.budget.spend(items.size)
            body(items) { i -> if (lambda == null) items[i] else s.with(mapOf("it" to items[i], "index" to i.toDouble())).eval(lambda) }
        })
    }

    // Numbers
    num("abs") { abs(it) }; num("floor") { floor(it) }; num("ceil") { ceil(it) }; num("sqrt") { sqrt(it) }
    fn("round") { a ->
        val factor = 10.0.pow((a.getOrNull(1).asNumber() ?: 0.0).coerceIn(0.0, 10.0).toInt())
        a[0].asNumber()?.let { floor(it * factor + 0.5) / factor }
    }
    fn("min") { a -> (a.singleOrNull() as? List<*> ?: a).mapNotNull { it.asNumber() }.minOrNull() }
    fn("max") { a -> (a.singleOrNull() as? List<*> ?: a).mapNotNull { it.asNumber() }.maxOrNull() }
    fn("clamp") { a ->
        val lo = a.getOrNull(1).asNumber() ?: 0.0
        a[0].asNumber()?.coerceIn(lo, max(lo, a.getOrNull(2).asNumber() ?: 1.0))
    }
    fn("number") { a -> a.getOrNull(0).asNumber() }
    fn("formatNumber") { a -> a.getOrNull(0).asNumber()?.let { n ->
        val group = if (a.getOrNull(2) == false) null else ','
        // An explicit null keeps the number's own decimals, up to three.
        if (a.size > 1 && a[1] == null) formatNumber(n, 3, group).trimEnd('0').trimEnd('.') else formatNumber(n, a.getOrNull(1).asNumber()?.toInt() ?: 0, group)
    }.orEmpty() }
    fn("currency") { a ->
        val n = a.getOrNull(0).asNumber() ?: return@fn ""
        val code = (a.getOrNull(1) ?: "USD").asText()
        val digits = a.getOrNull(2).asNumber()?.toInt() ?: if (code in setOf("JPY", "KRW", "VND")) 0 else 2
        val symbol = CURRENCY[code] ?: "$code "
        (if (n < 0) "-" else "") + symbol + formatNumber(abs(n), digits, if (a.getOrNull(3) == false) null else ',')
    }
    fn("percent") { a -> a.getOrNull(0).asNumber()?.let { formatNumber(it * 100, a.getOrNull(1).asNumber()?.toInt() ?: 0, ',') + "%" }.orEmpty() }
    fn("compact") { a ->
        val n = a.getOrNull(0).asNumber() ?: return@fn ""
        val (div, suffix) = when { abs(n) >= 1e9 -> 1e9 to "B"; abs(n) >= 1e6 -> 1e6 to "M"; abs(n) >= 1e3 -> 1e3 to "K"; else -> 1.0 to "" }
        formatNumber(n / div, if (div == 1.0) 0 else 1, ',').removeSuffix(".0") + suffix
    }

    // Text
    text("upper") { s, _ -> s.uppercase() }
    text("lower") { s, _ -> s.lowercase() }
    text("trim") { s, _ -> s.trim() }
    text("capitalize") { s, _ -> s.replaceFirstChar { it.uppercase() } }
    text("string") { s, _ -> s }
    text("startsWith") { s, a -> s.startsWith(a.getOrNull(0).asText()) }
    text("endsWith") { s, a -> s.endsWith(a.getOrNull(0).asText()) }
    growing("replace", { a ->
        val from = a.getOrNull(1).asText().length; val length = a.getOrNull(0).asText().length.toLong()
        if (from == 0) 0 else (length + length / from * a.getOrNull(2).asText().length) / 64
    }) { a -> val s = a.getOrNull(0).asText(); a.getOrNull(1).asText().let { if (it.isEmpty()) s else s.replace(it, a.getOrNull(2).asText()) } }
    text("split") { s, a -> s.split((a.getOrNull(0) ?: ",").asText()) }
    text("truncate") { s, a -> (a.getOrNull(0).asNumber()?.toInt() ?: 80).coerceAtLeast(0).let { if (s.length <= it) s else s.take(it).trimEnd() + "…" } }
    text("initials") { s, _ -> s.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() } }
    text("mask") { s, a -> (a.getOrNull(0).asNumber()?.toInt() ?: 4).coerceAtLeast(0).let { "•".repeat(max(0, s.length - it)) + s.takeLast(it) } }
    text("isEmail") { s, _ -> isEmail(s) }
    fn("padStart") { a -> a[0].asText().padStart((a.getOrNull(1).asNumber() ?: 0.0).toInt().coerceIn(0, 200), (a.getOrNull(2) ?: "0").asText().firstOrNull() ?: '0') }

    text("matches") { s, a -> s.length <= SafePattern.MAX_TEXT && SafePattern.of(a.getOrNull(0).asText()).containsMatchIn(s) }
    text("slug") { s, _ -> s.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").split('-').filter { it.isNotEmpty() }.joinToString("-") }
    text("words") { s, _ -> s.split(' ', '\n', '\t').count { it.isNotBlank() }.toDouble() }
    text("lines") { s, _ -> s.lines() }
    text("urlEncode") { s, _ -> s.encodeToByteArray().joinToString("") { b -> val c = (b.toInt() and 0xff); if (c.toChar().let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-._~" }) c.toChar().toString() else "%" + c.toString(16).uppercase().padStart(2, '0') } }
    text("initial") { s, _ -> s.trim().take(1).uppercase() }
    // plural(count, {one: '# item', other: '# items'}) follows the rules of the current language.
    put("plural", WeftFunction { s, a ->
        val n = a.getOrNull(0)?.let { s.eval(it) }.asNumber() ?: 0.0
        val forms = a.getOrNull(1)?.let { s.eval(it) }.asMap()
        val locale = s.lookup("env").asMap()["locale"].asText().ifEmpty { "en" }
        ((if (n == 0.0) forms["zero"] else null) ?: forms[pluralCategory(locale, n)] ?: forms["other"]).asText().replace("#", n.asText())
    })

    // Collections
    growing("flatten", { a -> a.getOrNull(0).asList().sumOf { (it as? List<*>)?.size?.toLong() ?: 1L } }) { a -> a.getOrNull(0).asList().flatMap { it as? List<*> ?: listOf(it) } }
    fn("slice") { a -> a.getOrNull(0).asList().let { l -> val from = (a.getOrNull(1).asNumber() ?: 0.0).toInt().coerceIn(0, l.size); l.subList(from, (a.getOrNull(2).asNumber()?.toInt() ?: l.size).coerceIn(from, l.size)) } }
    fn("zip") { a -> a.getOrNull(0).asList().zip(a.getOrNull(1).asList()) { x, y -> listOf(x, y) } }
    fn("union") { a -> (a.getOrNull(0).asList() + a.getOrNull(1).asList()).distinct() }
    fn("without") { a -> val drop = (a.getOrNull(1) as? List<*> ?: listOf(a.getOrNull(1))).toSet(); a.getOrNull(0).asList().filter { it !in drop } }
    fn("entries") { a -> a.getOrNull(0).asMap().map { (k, v) -> mapOf("key" to k, "value" to v) } }
    fn("median") { a -> a.getOrNull(0).asList().mapNotNull { it.asNumber() }.sorted().let { l -> if (l.isEmpty()) null else (l[(l.size - 1) / 2] + l[l.size / 2]) / 2 } }
    fn("size") { a -> when (val v = a.getOrNull(0)) { is String -> v.length; is List<*> -> v.size; is Map<*, *> -> v.size; else -> 0 }.toDouble() }
    fn("isEmpty") { a -> when (val v = a.getOrNull(0)) { null -> true; is String -> v.isEmpty(); is List<*> -> v.isEmpty(); is Map<*, *> -> v.isEmpty(); else -> false } }
    fn("contains") { a -> when (val v = a.getOrNull(0)) { is String -> v.contains(a.getOrNull(1).asText(), ignoreCase = true); is List<*> -> a.getOrNull(1) in v; is Map<*, *> -> v.containsKey(a.getOrNull(1).asText()); else -> false } }
    fn("first") { a -> a.getOrNull(0).asList().firstOrNull() }
    fn("last") { a -> a.getOrNull(0).asList().lastOrNull() }
    fn("take") { a -> a[0].asList().take(max(0, a.getOrNull(1).asNumber()?.toInt() ?: 0)) }
    fn("drop") { a -> a[0].asList().drop(max(0, a.getOrNull(1).asNumber()?.toInt() ?: 0)) }
    fn("reverse") { a -> a[0].asList().reversed() }
    fn("distinct") { a -> a[0].asList().distinct() }
    growing("join", { a -> a[0].asList().let { l -> l.size + l.size.toLong() * (a.getOrNull(1) ?: ", ").asText().length / 64 } }) { a -> a[0].asList().joinToString((a.getOrNull(1) ?: ", ").asText()) { it.asText() } }
    fn("keys") { a -> a[0].asMap().keys.toList() }
    fn("values") { a -> a[0].asMap().values.toList() }
    fn("get") { a -> a[0].getPath(StatePath.parse(a.getOrNull(1).asText())) ?: a.getOrNull(2) }
    fn("merge") { a -> a.fold(emptyMap<String, Any?>()) { acc, m -> acc + m.asMap() } }
    fn("range") { a ->
        val from = if (a.size > 1) a[0].asNumber() ?: 0.0 else 0.0
        val to = a.lastOrNull().asNumber() ?: 0.0
        if (to - from > 10_000) throw ExpressionException("range() is limited to 10000 items")
        (from.toInt() until to.toInt()).map { it.toDouble() }
    }
    fn("chunk") { a -> a[0].asList().chunked((a.getOrNull(1).asNumber() ?: 1.0).toInt().coerceAtLeast(1)) }
    each("map") { l, f -> l.indices.map(f) }
    each("filter") { l, f -> l.filterIndexed { i, _ -> f(i).asBool() } }
    each("find") { l, f -> l.indices.firstOrNull { f(it).asBool() }?.let { l[it] } }
    each("indexOf") { l, f -> l.indices.firstOrNull { f(it).asBool() }?.toDouble() ?: -1.0 }
    each("any") { l, f -> l.indices.any { f(it).asBool() } }
    each("all") { l, f -> l.indices.all { f(it).asBool() } }
    each("count") { l, f -> l.indices.count { f(it).asBool() }.toDouble() }
    each("sum") { l, f -> l.indices.sumOf { f(it).asNumber() ?: 0.0 } }
    each("avg") { l, f -> if (l.isEmpty()) null else l.indices.sumOf { f(it).asNumber() ?: 0.0 } / l.size }
    each("sortBy") { l, f -> sorted(l, f) }
    each("sortByDesc") { l, f -> sorted(l, f).reversed() }
    each("groupBy") { l, f -> l.indices.groupBy { f(it).asText() }.map { (k, v) -> mapOf("key" to k, "items" to v.map { l[it] }) } }

    // Logic and dates
    fn("coalesce") { a -> a.firstOrNull { it != null && it != "" } }
    put("when", WeftFunction { s, a ->
        // when(test1, value1, test2, value2, ..., default)
        var i = 0
        while (i + 1 < a.size) { if (s.eval(a[i]).asBool()) return@WeftFunction s.eval(a[i + 1]); i += 2 }
        a.getOrNull(i)?.let { s.eval(it) }
    })
    fn("formatDate") { a -> instant(a.getOrNull(0))?.let { formatDate(it, (a.getOrNull(1) ?: "yyyy-MM-dd").asText(), a.getOrNull(2).asNumber()?.toInt() ?: 0) }.orEmpty() }
    // Dates are epoch milliseconds or ISO text such as 2026-05-01 or 2026-05-01T09:30:00Z.
    fn("parseDate") { a -> instant(a.getOrNull(0))?.toDouble() }
    fn("addDays") { a -> instant(a.getOrNull(0))?.let { it + (a.getOrNull(1).asNumber() ?: 0.0) * DAY } }
    fn("daysBetween") { a -> val x = instant(a.getOrNull(0)); val y = instant(a.getOrNull(1)); if (x == null || y == null) null else (y.floorDiv(DAY) - x.floorDiv(DAY)).toDouble() }
    // relativeTime(then, now): "5 minutes ago", "in 2 days".
    fn("relativeTime") { a ->
        val then = instant(a.getOrNull(0)); val now = instant(a.getOrNull(1))
        if (then == null || now == null) "" else {
            val seconds = abs(now - then) / 1000
            val (n, unit) = when { seconds < 45 -> 0L to ""; seconds < 3_600 -> max(1, seconds / 60) to "minute"; seconds < 86_400 -> seconds / 3_600 to "hour"; seconds < 2_592_000 -> seconds / 86_400 to "day"; seconds < 31_536_000 -> seconds / 2_592_000 to "month"; else -> seconds / 31_536_000 to "year" }
            if (n == 0L) "just now" else "$n $unit${if (n == 1L) "" else "s"}".let { if (then <= now) "$it ago" else "in $it" }
        }
    }
    // Great-circle distance in kilometres between two latitude and longitude pairs.
    fn("distance") { a ->
        val d = (0..3).map { (a.getOrNull(it).asNumber() ?: return@fn null) * PI / 180 }
        val h = sin((d[2] - d[0]) / 2).pow(2) + cos(d[0]) * cos(d[2]) * sin((d[3] - d[1]) / 2).pow(2)
        2 * 6371.0088 * asin(min(1.0, sqrt(h)))
    }
    fn("duration") { a ->
        val s = max(0.0, (a.getOrNull(0).asNumber() ?: 0.0) / 1000).toLong()
        val h = s / 3600
        (if (h > 0) "$h:" else "") + (s / 60 % 60).toString().padStart(2, '0') + ":" + (s % 60).toString().padStart(2, '0')
    }
}

private fun sorted(list: List<Any?>, key: (Int) -> Any?): List<Any?> =
    list.indices.map { it to key(it) }
        .sortedWith { x, y -> compareValuesLoosely(x.second, y.second) ?: compareValues(x.second == null, y.second == null) }
        .map { list[it.first] }

private val CURRENCY = mapOf("USD" to "$", "EUR" to "€", "GBP" to "£", "JPY" to "¥", "INR" to "₹", "PKR" to "Rs ", "KRW" to "₩", "BRL" to "R$", "TRY" to "₺", "NGN" to "₦")

internal fun isEmail(s: String): Boolean {
    val at = s.indexOf('@')
    val domain = s.substring(at + 1)
    return at > 0 && s.lastIndexOf('@') == at && s.none { it.isWhitespace() } &&
        '.' in domain && !domain.startsWith('.') && !domain.endsWith('.') && ".." !in domain
}

internal fun formatNumber(value: Double, decimals: Int, group: Char?): String {
    if (value.isNaN() || value.isInfinite()) return ""
    val d = decimals.coerceIn(0, 10)
    if (abs(value) >= 1e15) return value.toString()
    val factor = 10.0.pow(d)
    // Round half away from zero. The nudge compensates for binary fractions such as 1.005.
    val scaled = floor(abs(value) * factor * (1 + 1e-15) + 0.5)
    val whole = floor(scaled / factor).toLong()
    val fraction = (scaled - whole * factor).toLong()
    val digits = if (group == null) whole.toString() else whole.toString().reversed().chunked(3).joinToString(group.toString()).reversed()
    return (if (value < 0 && scaled > 0) "-" else "") + digits + if (d > 0) "." + fraction.toString().padStart(d, '0') else ""
}

private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private val DAYS = listOf("Thursday", "Friday", "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday")

/** Year, month (1-12) and day for a count of days since 1970-01-01. */
public fun civilFromDays(days: Long): Triple<Int, Int, Int> {
    val z = days + 719468
    val era = z.floorDiv(146097L)
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val month = if (mp < 10) mp + 3 else mp - 9
    return Triple((yoe + era * 400 + if (month <= 2) 1 else 0).toInt(), month.toInt(), (doy - (153 * mp + 2) / 5 + 1).toInt())
}

internal fun formatDate(epochMs: Long, pattern: String, offsetMinutes: Int): String {
    val local = epochMs + offsetMinutes * 60_000L
    val days = local.floorDiv(86_400_000L)
    val ms = local.mod(86_400_000L)
    val (y, m, d) = civilFromDays(days)
    val hour = ms / 3_600_000
    val hour12 = if (hour % 12 == 0L) 12L else hour % 12
    val minute = ms / 60_000 % 60; val second = ms / 1000 % 60; val weekday = DAYS[days.mod(7L).toInt()]
    fun two(n: Number) = n.toString().padStart(2, '0')
    // Text in single quotes is copied as it is.
    return Regex("'[^']*'|y+|M+|E+|d+|H+|h+|m+|s+|a").replace(pattern) {
        val t = it.value
        when (t[0]) {
            '\'' -> if (t.length == 2) "'" else t.substring(1, t.length - 1)
            'y' -> if (t.length == 2) two(y % 100) else y.toString().padStart(4, '0')
            'M' -> when (t.length) { 1 -> m.toString(); 2 -> two(m); 3 -> MONTHS[m - 1].take(3); else -> MONTHS[m - 1] }
            'E' -> if (t.length > 3) weekday else weekday.take(3)
            'd' -> if (t.length > 1) two(d) else d.toString()
            'H' -> if (t.length > 1) two(hour) else hour.toString()
            'h' -> if (t.length > 1) two(hour12) else hour12.toString()
            'm' -> if (t.length > 1) two(minute) else minute.toString()
            's' -> if (t.length > 1) two(second) else second.toString()
            else -> if (hour < 12) "AM" else "PM"
        }
    }
}

private const val DAY = 86_400_000L

/** Epoch milliseconds from a number or ISO text. Text without an offset is read as UTC. */
internal fun instant(value: Any?): Long? {
    if (value is Double) return value.takeIf { it.isFinite() && abs(it) < 1e15 }?.toLong()
    val s = (value as? String)?.trim() ?: return null
    val full = when {
        s.length == 5 && s[2] == ':' -> "1970-01-01T$s:00Z"
        s.length == 10 -> "${s}T00:00:00Z"
        s.length == 16 -> "$s:00Z"
        s.length == 17 && s.endsWith("Z") -> s.dropLast(1) + ":00Z"
        s.length > 10 && !s.endsWith("Z", true) && s.drop(10).none { it == '+' || it == '-' } -> s + "Z"
        else -> s
    }
    return runCatching { kotlin.time.Instant.parse(full).toEpochMilliseconds() }.getOrNull() ?: s.toDoubleOrNull()?.takeIf { it.isFinite() && abs(it) < 1e15 }?.toLong()
}
