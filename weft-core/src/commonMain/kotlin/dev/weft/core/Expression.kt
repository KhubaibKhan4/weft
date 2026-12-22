package dev.weft.core

/** A parsed expression. Expressions are data, never code: no loops, no reflection, no host access. */
public sealed interface Expr {
    public data class Literal(val value: Any?) : Expr
    public data class Ref(val name: String) : Expr
    public data class Member(val target: Expr, val key: Expr) : Expr
    public data class Unary(val op: String, val value: Expr) : Expr
    public data class Binary(val op: String, val left: Expr, val right: Expr) : Expr
    public data class Ternary(val test: Expr, val yes: Expr, val no: Expr) : Expr
    public data class Call(val name: String, val args: List<Expr>) : Expr
    public data class ListOf(val items: List<Expr>) : Expr
    public data class MapOf(val entries: List<Pair<String, Expr>>) : Expr
}

public class ExpressionException(message: String) : WeftException(message)

public fun Expr.walk(visit: (Expr) -> Unit) {
    visit(this)
    when (this) {
        is Expr.Literal, is Expr.Ref -> Unit
        is Expr.Member -> { target.walk(visit); key.walk(visit) }
        is Expr.Unary -> value.walk(visit)
        is Expr.Binary -> { left.walk(visit); right.walk(visit) }
        is Expr.Ternary -> { test.walk(visit); yes.walk(visit); no.walk(visit) }
        is Expr.Call -> args.forEach { it.walk(visit) }
        is Expr.ListOf -> items.forEach { it.walk(visit) }
        is Expr.MapOf -> entries.forEach { it.second.walk(visit) }
    }
}

private enum class T { NUM, STR, ID, OP, END }
private class Token(val type: T, val text: String, val at: Int)

internal class ExpressionParser(private val source: String) {
    private val tokens = tokenize()
    private var pos = 0
    private var depth = 0

    fun parse(): Expr {
        val e = pipe()
        if (peek().type != T.END) fail("Unexpected '${peek().text}'")
        return e
    }

    private fun fail(message: String): Nothing = throw ExpressionException("$message at ${peek().at} in \"$source\"")
    private fun peek() = tokens[pos]
    private fun next() = tokens[pos].also { if (it.type != T.END) pos++ }
    private fun isOp(text: String) = peek().type == T.OP && peek().text == text
    private fun eat(text: String): Boolean = isOp(text).also { if (it) pos++ }
    private fun expect(text: String) { if (!eat(text)) fail("Expected '$text'") }

    private fun tokenize(): List<Token> {
        val out = mutableListOf<Token>()
        var i = 0
        while (i < source.length) {
            val c = source[i]
            val start = i
            when {
                c.isWhitespace() -> i++
                c.isDigit() -> {
                    while (i < source.length && (source[i].isDigit() || source[i] == '.' && source.getOrNull(i + 1)?.isDigit() == true)) i++
                    out += Token(T.NUM, source.substring(start, i), start)
                }
                c == '\'' || c == '"' -> {
                    val sb = StringBuilder()
                    i++
                    while (true) {
                        val ch = source.getOrNull(i) ?: throw ExpressionException("Unterminated string at $start in \"$source\"")
                        i++
                        if (ch == c) break
                        if (ch == '\\') {
                            when (val e = source.getOrNull(i++)) {
                                'n' -> sb.append('\n')
                                't' -> sb.append('\t')
                                null -> throw ExpressionException("Unterminated string at $start in \"$source\"")
                                else -> sb.append(e)
                            }
                        } else sb.append(ch)
                    }
                    out += Token(T.STR, sb.toString(), start)
                }
                c.isLetter() || c == '_' || c == '$' -> {
                    while (i < source.length && (source[i].isLetterOrDigit() || source[i] == '_' || source[i] == '$')) i++
                    out += Token(T.ID, source.substring(start, i), start)
                }
                else -> {
                    val op = OPERATORS.firstOrNull { source.startsWith(it, i) }
                        ?: throw ExpressionException("Unexpected character '$c' at $i in \"$source\"")
                    i += op.length
                    out += Token(T.OP, op, start)
                }
            }
        }
        out += Token(T.END, "end", source.length)
        return out
    }

    /** `price |> currency('USD')` is `currency(price, 'USD')`. */
    private fun pipe(): Expr {
        if (++depth > MAX_DEPTH) fail("Expression is nested too deeply")
        var left = ternary()
        while (eat("|>")) {
            val name = next()
            if (name.type != T.ID) fail("Expected a function name after |>")
            left = Expr.Call(name.text, listOf(left) + if (eat("(")) list(")") else emptyList())
        }
        depth--
        return left
    }

    private fun ternary(): Expr {
        val test = binary(0)
        if (!eat("?")) return test
        val yes = pipe()
        expect(":")
        return Expr.Ternary(test, yes, pipe())
    }

    private fun binary(level: Int): Expr {
        if (level == LEVELS.size) return unary()
        var left = binary(level + 1)
        while (peek().type == T.OP && peek().text in LEVELS[level]) {
            left = Expr.Binary(next().text, left, binary(level + 1))
        }
        return left
    }

    private fun unary(): Expr {
        if (isOp("!") || isOp("-")) {
            if (++depth > MAX_DEPTH) fail("Expression is nested too deeply")
            return Expr.Unary(next().text, unary()).also { depth-- }
        }
        var e = primary()
        while (true) {
            e = when {
                eat(".") -> next().let { t ->
                    if (t.type != T.ID && t.type != T.NUM) fail("Expected a member name")
                    // `items.0.1` tokenizes as a decimal, so split it back into indexes.
                    t.text.split('.').fold(e) { acc, part -> Expr.Member(acc, Expr.Literal(part)) }
                }
                eat("[") -> Expr.Member(e, pipe()).also { expect("]") }
                else -> return e
            }
        }
    }

    private fun list(close: String): List<Expr> {
        val out = mutableListOf<Expr>()
        if (eat(close)) return out
        do out += pipe() while (eat(","))
        expect(close)
        return out
    }

    private fun primary(): Expr {
        val t = next()
        return when (t.type) {
            T.NUM -> Expr.Literal(t.text.toDoubleOrNull() ?: fail("Bad number '${t.text}'"))
            T.STR -> Expr.Literal(t.text)
            T.ID -> when (t.text) {
                "true" -> Expr.Literal(true)
                "false" -> Expr.Literal(false)
                "null" -> Expr.Literal(null)
                else -> if (eat("(")) Expr.Call(t.text, list(")")) else Expr.Ref(t.text)
            }
            T.OP -> when (t.text) {
                "(" -> pipe().also { expect(")") }
                "[" -> Expr.ListOf(list("]"))
                "{" -> {
                    val entries = mutableListOf<Pair<String, Expr>>()
                    if (!eat("}")) {
                        do {
                            val key = next()
                            if (key.type != T.ID && key.type != T.STR) fail("Expected a key")
                            expect(":")
                            entries += key.text to pipe()
                        } while (eat(","))
                        expect("}")
                    }
                    Expr.MapOf(entries)
                }
                else -> { pos--; fail("Unexpected '${t.text}'") }
            }
            T.END -> fail("Unexpected end")
        }
    }

    private companion object {
        const val MAX_DEPTH = 64
        val OPERATORS = listOf("|>", "==", "!=", "<=", ">=", "&&", "||", "??", "+", "-", "*", "/", "%", "<", ">", "!", "?", ":", ".", ",", "(", ")", "[", "]", "{", "}")
        val LEVELS = listOf(setOf("??"), setOf("||"), setOf("&&"), setOf("==", "!="), setOf("<", ">", "<=", ">="), setOf("+", "-"), setOf("*", "/", "%"))
    }
}

/** Parse cache. Bounded, so a hostile server cannot grow it forever. */
public object Expressions {
    private const val MAX_CACHED = 2_000
    private val cache = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Expr>>(emptyMap())

    public fun parse(source: String): Expr {
        cache.value[source]?.let { return it }
        val parsed = ExpressionParser(source).parse()
        cache.value = (if (cache.value.size >= MAX_CACHED) emptyMap() else cache.value) + (source to parsed)
        return parsed
    }

    /** Splits `Hi {{name}}!` into literal text and expression sources. */
    public fun template(text: String): List<TemplatePart> {
        if ("{{" !in text) return listOf(TemplatePart(text, false))
        val out = mutableListOf<TemplatePart>()
        var i = 0
        while (i < text.length) {
            val open = text.indexOf("{{", i)
            if (open < 0) { out += TemplatePart(text.substring(i), false); break }
            if (open > i) out += TemplatePart(text.substring(i, open), false)
            val close = closing(text, open + 2)
            if (close < 0) throw ExpressionException("Unclosed {{ in \"$text\"")
            out += TemplatePart(text.substring(open + 2, close).trim(), true)
            i = close + 2
        }
        return out
    }

    /** Finds the matching `}}`, ignoring braces inside strings and object literals. */
    private fun closing(text: String, from: Int): Int {
        var quote: Char? = null
        var braces = 0
        var i = from
        while (i < text.length) {
            val c = text[i]
            when {
                quote != null -> if (c == '\\') i++ else if (c == quote) quote = null
                c == '\'' || c == '"' -> quote = c
                c == '{' -> braces++
                c == '}' && braces > 0 -> braces--
                c == '}' && text.getOrNull(i + 1) == '}' -> return i
            }
            i++
        }
        return -1
    }
}

public data class TemplatePart(val text: String, val isExpression: Boolean)

/** Where names in an expression come from. */
public interface Scope {
    public fun lookup(name: String): Any?
    public val functions: FunctionRegistry
    public val budget: Budget

    public fun with(locals: Map<String, Any?>): Scope = LocalScope(this, locals)
}

private class LocalScope(val parent: Scope, val locals: Map<String, Any?>) : Scope {
    override fun lookup(name: String): Any? = if (locals.containsKey(name)) locals[name] else parent.lookup(name)
    override val functions get() = parent.functions
    override val budget get() = parent.budget
}

/** Caps the work one evaluation may do, so a bad payload cannot freeze the UI thread. */
public class Budget(private val max: Int = 50_000) {
    private var used = 0
    public fun spend(cost: Int = 1) {
        // Compared this way round because a huge cost must not overflow into a negative total.
        if (cost > max - used) { used = max; throw ExpressionException("Expression exceeded its budget of $max steps") }
        used += cost
    }
}

public class MapScope(
    private val values: Map<String, Any?>,
    override val functions: FunctionRegistry = FunctionRegistry.Default,
    override val budget: Budget = Budget(),
) : Scope {
    override fun lookup(name: String): Any? = values[name]
}

public fun Scope.eval(source: String): Any? = eval(Expressions.parse(source))

public fun Scope.eval(e: Expr): Any? {
    budget.spend()
    return when (e) {
        is Expr.Literal -> e.value
        is Expr.Ref -> lookup(e.name)
        is Expr.Member -> member(eval(e.target), eval(e.key))
        is Expr.Unary -> if (e.op == "!") !eval(e.value).asBool() else eval(e.value).asNumber()?.let { -it }
        is Expr.Ternary -> if (eval(e.test).asBool()) eval(e.yes) else eval(e.no)
        is Expr.ListOf -> e.items.map { eval(it) }
        is Expr.MapOf -> e.entries.associate { it.first to eval(it.second) }
        is Expr.Call -> functions.call(this, e.name, e.args)
        is Expr.Binary -> when (e.op) {
            "&&" -> eval(e.left).let { if (it.asBool()) eval(e.right) else it }
            "||" -> eval(e.left).let { if (it.asBool()) it else eval(e.right) }
            "??" -> eval(e.left) ?: eval(e.right)
            else -> operate(e.op, eval(e.left), eval(e.right))
        }
    }
}

private fun member(target: Any?, key: Any?): Any? = when (target) {
    is Map<*, *> -> target[key.asText()] ?: if (key == "size") target.size.toDouble() else null
    is List<*> -> if (key == "size") target.size.toDouble() else key.asNumber()?.toInt()?.let { target.getOrNull(it) }
    is String -> if (key == "length") target.length.toDouble() else null
    else -> null
}

private fun Scope.operate(op: String, l: Any?, r: Any?): Any? {
    when (op) {
        "==" -> return l == r
        "!=" -> return l != r
        "+" -> {
            if (l is List<*> && r is List<*>) { budget.spend(l.size + r.size); return l + r }
            if (l is String || r is String) return (l.asText() + r.asText()).also { budget.spend(it.length / 64) }
        }
        "<", ">", "<=", ">=" -> {
            val c = compareValuesLoosely(l, r) ?: return false
            return when (op) { "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 }
        }
    }
    val a = l.asNumber() ?: return null
    val b = r.asNumber() ?: return null
    return when (op) {
        "+" -> a + b
        "-" -> a - b
        "*" -> a * b
        "/" -> if (b == 0.0) null else a / b
        "%" -> if (b == 0.0) null else a.mod(b)
        else -> throw ExpressionException("Unknown operator $op")
    }
}

internal fun compareValuesLoosely(a: Any?, b: Any?): Int? {
    if (a is String && b is String) return a.compareTo(b)
    return (a.asNumber() ?: return null).compareTo(b.asNumber() ?: return null)
}

/** Resolves a property. `"{{count}}"` keeps its type; mixed text such as `"Hi {{name}}"` becomes a string. */
public fun Scope.resolve(value: Any?): Any? = when (value) {
    is String -> if ("{{" !in value) value else {
        val parts = Expressions.template(value)
        if (parts.size == 1 && parts[0].isExpression) eval(parts[0].text)
        else parts.joinToString("") { if (it.isExpression) eval(it.text).asText() else it.text }
    }
    is List<*> -> value.map { resolve(it) }
    is Map<*, *> -> value.entries.associate { it.key.toString() to resolve(it.value) }
    else -> value
}

/** Evaluates a condition written either as `count > 3` or as `{{count > 3}}`. */
public fun Scope.test(condition: String): Boolean {
    val parts = Expressions.template(condition.trim())
    // `id == {{x}}` would become a text, and a text counts as true whatever it says.
    if (parts.any { it.isExpression } && parts.size > 1) throw ExpressionException(MIXED_CONDITION)
    return eval(parts.firstOrNull()?.text ?: "").asBool()
}

internal const val MIXED_CONDITION = "A condition is one expression, so leave out the inner {{ }}"
