package dev.weft.core

/**
 * Regular expressions that always finish in time proportional to pattern size times text length. Platform engines
 * backtrack, so a pattern such as `(a+)+$` from a server could freeze the app.
 *
 * Supports literals, `.`, classes, `\d \w \s \b` and their negations, groups, `|`, `^`, `$` and `* + ? {m,n}`.
 * Lookaround and backreferences are rejected.
 */
public class SafePattern(private val source: String) {
    private sealed interface Step
    private class One(val test: (Char) -> Boolean) : Step
    private class Split(var a: Int, var b: Int) : Step
    private class Jump(var to: Int) : Step
    private class Assert(val kind: Char) : Step
    private data object Done : Step

    private sealed interface Ast
    private class Leaf(val step: Step) : Ast
    private class Seq(val items: List<Ast>) : Ast
    private class Alt(val items: List<Ast>) : Ast
    private class Times(val item: Ast, val min: Int, val max: Int?) : Ast

    private val program = ArrayList<Step>()
    private var at = 0
    private var depth = 0

    init {
        if (source.length > 1_000) fail("is too long")
        val ast = alternatives()
        if (at < source.length) fail("has an unmatched ')'")
        emit(ast); add(Done)
    }

    private fun fail(why: String): Nothing = throw WeftException("Pattern \"${source.take(80)}\" $why")
    private fun add(s: Step): Int { if (program.size >= 2_000) fail("is too complex"); program += s; return program.size - 1 }

    private fun alternatives(): Ast {
        if (++depth > 50) fail("is nested too deeply")
        val options = mutableListOf<Ast>(sequence())
        while (source.getOrNull(at) == '|') { at++; options += sequence() }
        depth--
        return if (options.size == 1) options[0] else Alt(options)
    }

    private fun sequence(): Ast {
        val items = mutableListOf<Ast>()
        while (at < source.length && source[at] != '|' && source[at] != ')') items += repeated(atom())
        return Seq(items)
    }

    private fun repeated(atom: Ast): Ast {
        val c = source.getOrNull(at)
        val (min, max) = when (c) {
            '*' -> { at++; 0 to null }
            '+' -> { at++; 1 to null }
            '?' -> { at++; 0 to 1 }
            '{' -> {
                val end = source.indexOf('}', at); if (end < 0) fail("has an unclosed '{'")
                val parts = source.substring(at + 1, end).split(','); at = end + 1
                val low = parts[0].toIntOrNull() ?: fail("has a bad repeat count")
                val high = if (parts.size == 1) low else if (parts[1].isEmpty()) null else parts[1].toIntOrNull() ?: fail("has a bad repeat count")
                if (parts.size > 2 || low !in 0..1_000 || (high != null && (high < low || high > 1_000))) fail("has a bad repeat count")
                low to high
            }
            else -> return atom
        }
        // Lazy and greedy differ only in which match they pick, not in whether there is one.
        if (source.getOrNull(at) == '?') at++
        if (source.getOrNull(at)?.let { it in "*+?{" } == true) fail("repeats a repeat")
        return Times(atom, min, max)
    }

    private fun atom(): Ast = when (val c = source[at++]) {
        '(' -> {
            if (source.startsWith("?:", at)) at += 2 else if (source.getOrNull(at) == '?') fail("uses lookaround or a named group")
            alternatives().also { if (source.getOrNull(at) != ')') fail("has an unclosed '('"); at++ }
        }
        '[' -> Leaf(One(charClass()))
        '.' -> Leaf(One { it != '\n' && it != '\r' })
        '^', '$' -> Leaf(Assert(c))
        '\\' -> {
            val e = source.getOrNull(at++) ?: fail("ends with a backslash")
            when {
                e == 'b' || e == 'B' -> Leaf(Assert(e))
                e in '1'..'9' || e == 'k' || e == 'p' || e == 'P' -> fail("uses an unsupported escape")
                else -> Leaf(One(escape(e)))
            }
        }
        '*', '+', '?', '{' -> fail("repeats nothing")
        else -> Leaf(One { it == c })
    }

    private fun escape(e: Char): (Char) -> Boolean = when (e) {
        'd' -> { c -> c in '0'..'9' }; 'D' -> { c -> c !in '0'..'9' }
        'w' -> { c -> word(c) }; 'W' -> { c -> !word(c) }
        's' -> { c -> c.isWhitespace() }; 'S' -> { c -> !c.isWhitespace() }
        'n' -> { c -> c == '\n' }; 'r' -> { c -> c == '\r' }; 't' -> { c -> c == '\t' }
        'u' -> { val code = source.substring(at, (at + 4).coerceAtMost(source.length)).takeIf { it.length == 4 }?.toIntOrNull(16) ?: fail("has a bad \\u escape"); at += 4; { c -> c.code == code } }
        else -> if (e.isLetterOrDigit()) fail("uses an unsupported escape") else { c -> c == e }
    }

    private fun charClass(): (Char) -> Boolean {
        val negate = source.getOrNull(at) == '^'; if (negate) at++
        val tests = mutableListOf<(Char) -> Boolean>()
        var first = true
        while (true) {
            val c = source.getOrNull(at++) ?: fail("has an unclosed '['")
            if (c == ']' && !first) break
            first = false
            if (c == '\\') { tests += escape(source.getOrNull(at++) ?: fail("ends with a backslash")); continue }
            if (source.getOrNull(at) == '-' && source.getOrNull(at + 1).let { it != null && it != ']' && it != '\\' }) {
                val high = source[at + 1]; at += 2
                if (high < c) fail("has a reversed range")
                tests += { it in c..high }
            } else tests += { it == c }
        }
        return { ch -> tests.any { it(ch) } != negate }
    }

    private fun emit(a: Ast) {
        when (a) {
            is Leaf -> add(a.step)
            is Seq -> a.items.forEach(::emit)
            is Alt -> {
                val ends = mutableListOf<Jump>()
                a.items.forEachIndexed { i, item ->
                    if (i == a.items.lastIndex) emit(item) else {
                        val split = Split(0, 0); add(split); split.a = program.size
                        emit(item); ends += Jump(0).also { add(it) }; split.b = program.size
                    }
                }
                ends.forEach { it.to = program.size }
            }
            is Times -> {
                repeat(a.min) { emit(a.item) }
                if (a.max == null) {
                    val split = Split(0, 0); val start = add(split); split.a = program.size
                    emit(a.item); add(Jump(start)); split.b = program.size
                } else {
                    val splits = List(a.max - a.min) { Split(0, 0).also { add(it); it.a = program.size; emit(a.item) } }
                    splits.forEach { it.b = program.size }
                }
            }
        }
    }

    /** True when the pattern matches anywhere in [text]. Anchor it with `^` and `$` to test the whole text. */
    public fun containsMatchIn(text: String): Boolean {
        if (text.length > MAX_TEXT) throw WeftException("Text is too long to match against a pattern")
        var current = IntArray(program.size); var next = IntArray(program.size)
        var count = 0; var nextCount = 0
        val mark = IntArray(program.size) { -1 }
        val stack = ArrayDeque<Int>()
        for (i in 0..text.length) {
            fun follow(start: Int, into: IntArray, size: Int, position: Int): Int {
                var n = size
                stack.addLast(start)
                while (stack.isNotEmpty()) {
                    val pc = stack.removeLast()
                    if (mark[pc] == position) continue
                    mark[pc] = position
                    when (val s = program[pc]) {
                        is Jump -> stack.addLast(s.to)
                        is Split -> { stack.addLast(s.b); stack.addLast(s.a) }
                        is Assert -> if (holds(s.kind, text, position)) stack.addLast(pc + 1)
                        else -> into[n++] = pc
                    }
                }
                return n
            }
            // A match may start at every position.
            count = follow(0, current, count, i)
            nextCount = 0
            for (k in 0 until count) {
                when (val s = program[current[k]]) {
                    Done -> return true
                    is One -> if (i < text.length && s.test(text[i])) nextCount = follow(current[k] + 1, next, nextCount, i + 1)
                    else -> Unit
                }
            }
            val swap = current; current = next; next = swap
            count = nextCount
        }
        return false
    }

    private fun holds(kind: Char, text: String, i: Int): Boolean = when (kind) {
        '^' -> i == 0
        '$' -> i == text.length
        else -> ((i > 0 && word(text[i - 1])) != (i < text.length && word(text[i]))) == (kind == 'b')
    }

    private fun word(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    public companion object {
        public const val MAX_TEXT: Int = 4_096
        private val cache = kotlinx.coroutines.flow.MutableStateFlow<Map<String, SafePattern>>(emptyMap())

        /** Compiles [source], reusing recent patterns. */
        public fun of(source: String): SafePattern = cache.value[source] ?: SafePattern(source).also { cache.value = (if (cache.value.size > 200) emptyMap() else cache.value) + (source to it) }
    }
}
