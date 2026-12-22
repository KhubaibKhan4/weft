package dev.weft.core

import kotlin.test.*

class ExpressionTest {
    private val scope get() = MapScope(mapOf(
        "n" to 3.0, "name" to "Ada", "none" to null, "price" to 1234.5,
        "items" to listOf(mapOf("name" to "A", "qty" to 2.0, "price" to 5.0), mapOf("name" to "B", "qty" to 1.0, "price" to 20.0)),
        "user" to mapOf("tags" to listOf("x", "y")),
    ))
    private fun eval(s: String) = scope.eval(s)

    @Test fun arithmeticAndPrecedence() {
        assertEquals(7.0, eval("1 + 2 * 3")); assertEquals(9.0, eval("(1 + 2) * 3")); assertEquals(1.0, eval("10 - 5 - 4"))
        assertEquals(-3.0, eval("-n")); assertEquals(2.0, eval("-1 % 3")); assertNull(eval("1 / 0"))
    }
    @Test fun logic() {
        assertEquals(true, eval("n > 2 && name == 'Ada'")); assertEquals("x", eval("none ?? 'x'")); assertEquals("b", eval("n < 2 ? 'a' : 'b'"))
        assertEquals("c", eval("n<2?'a':n<3?'b':'c'")); assertEquals(true, eval("!none")); assertEquals(false, eval("none > 1"))
    }
    @Test fun paths() {
        assertEquals("B", eval("items[1].name")); assertEquals("B", eval("items.1.name")); assertEquals("y", eval("user.tags[1]"))
        assertEquals("y", eval("user['tags'][n - 2]")); assertNull(eval("user.missing.deep")); assertEquals(2.0, eval("items.size"))
    }
    @Test fun lambdasAndPipes() {
        assertEquals(30.0, eval("sum(items, it.qty * it.price)")); assertEquals(listOf("B"), eval("items |> filter(it.price > 10) |> map(it.name)"))
        assertEquals("$1,234.50", eval("price |> currency('USD')")); assertEquals("B, A", eval("items |> sortByDesc(it.price) |> map(it.name) |> join(', ')"))
        assertEquals(true, eval("any(items, it.name == 'A')")); assertEquals(1.0, eval("indexOf(items, it.name == 'B')"))
    }
    @Test fun literals() {
        assertEquals(mapOf("a" to 1.0, "b" to listOf(1.0, 2.0)), eval("{a: 1, 'b': [1, 2]}")); assertEquals("it's\n", eval("'it\\'s\\n'"))
    }
    @Test fun templatesKeepTypes() {
        assertEquals(3.0, scope.resolve("{{n}}")); assertEquals("n=3!", scope.resolve("n={{n}}!"))
        assertEquals("a}}b", scope.resolve("{{'a}}b'}}")); assertEquals(1.0, scope.resolve("{{ {a: {b: 1}}.a.b }}"))
    }
    @Test fun formatting() {
        assertEquals("1.01", formatNumber(1.005, 2, ',')); assertEquals("-1,234,567.9", formatNumber(-1234567.89, 1, ',')); assertEquals("0", formatNumber(-0.2, 0, ','))
        assertEquals("1.5K", eval("compact(1500)")); assertEquals("-$5.00", eval("currency(-5)")); assertEquals("45%", eval("percent(0.45)"))
        assertEquals("2024-02-29", eval("formatDate(1709164800000)")); assertEquals("Thu, Jan 1 1970 12:05 AM", eval("formatDate(300000, 'EEE, MMM d yyyy hh:mm a')"))
        assertEquals("1:01:05", eval("duration(3665000)")); assertEquals("1969-12-31", eval("formatDate(0, 'yyyy-MM-dd', -60)"))
    }
    @Test fun badInputFailsCleanly() {
        listOf("1 +", "(1", "foo(", "'abc", "1 2", "a.", "@", "{a 1}", "", "[1,").forEach { assertFailsWith<ExpressionException>(it) { Expressions.parse(it) } }
        assertFailsWith<ExpressionException> { eval("nope(1)") }; assertFailsWith<ExpressionException> { Expressions.template("{{a") }
        assertFailsWith<ExpressionException> { Expressions.parse("(".repeat(5000)) }; assertFailsWith<ExpressionException> { Expressions.parse("!".repeat(5000) + "1") }
    }
    @Test fun budgetStopsRunawayWork() {
        assertFailsWith<ExpressionException> { eval("range(1000) |> map(range(1000) |> map(range(1000)))") }
        assertFailsWith<ExpressionException> { eval("range(100000000)") }
        // Work that grows inside a function counts too, before it is done.
        val big = "x".repeat(200_000)
        fun scope() = MapScope(mapOf("big" to big, "rows" to List(1000) { List(1000) { 1.0 } }, "many" to List(20_000) { it.toDouble() }))
        assertFailsWith<ExpressionException> { scope().eval("replace(big, 'x', big)") }
        assertFailsWith<ExpressionException> { scope().eval("join(many, big)") }
        assertFailsWith<ExpressionException> { scope().eval("flatten(rows)") }
        assertEquals(0.0, scope().eval("size(without(many, many))"))
        assertEquals("a-b-c", eval("replace('a b c', ' ', '-')")); assertEquals(listOf(1.0, 3.0), eval("without([1, 2, 3], 2)"))
        // Once spent, a budget stays spent.
        Budget(10).let { b -> assertFailsWith<ExpressionException> { b.spend(Int.MAX_VALUE) }; assertFailsWith<ExpressionException> { b.spend() } }
    }
    @Test fun conditionsAreOneExpression() {
        val scope = MapScope(mapOf("n" to 2.0))
        assertTrue(scope.test("n == 2")); assertTrue(scope.test(" {{n == 2}} ")); assertFalse(scope.test("{{n == 3}}"))
        assertFailsWith<ExpressionException> { scope.test("n == {{n}}") }
        val broken = Document("a", Node("text", props = kotlinx.serialization.json.JsonObject(mapOf("text" to "x".toJson()) as Map<String, kotlinx.serialization.json.JsonElement>), condition = "n == {{n}}"))
        assertTrue("n == {{n}}" in Usage.of(broken).invalid)
    }
    @Test fun pathsParseTheSame() {
        val p = StatePath(listOf("a", "0", "b"))
        listOf("a[0].b", "a.0.b", "/a/0/b", "a['0'].b").forEach { assertEquals(p, StatePath.parse(it)) }
        assertEquals(StatePath(listOf("a/b", "c~d")), StatePath.parse("/a~1b/c~0d"))
    }
    @Test fun updatesCopyOnWrite() {
        val before = mapOf("a" to listOf(1.0, 2.0), "b" to mapOf("c" to 1.0))
        val after = before.withPath(StatePath.parse("a[1]"), 9.0)
        assertEquals(listOf(1.0, 9.0), after.getPath(StatePath.parse("a"))); assertEquals(2.0, before.getValue("a").getPath(StatePath.parse("1")))
        assertSame(before["b"], after.asMap()["b"]); assertFailsWith<WeftException> { before.withPath(StatePath.parse("a[999999999]"), 1.0) }
        assertEquals(mapOf("x" to mapOf("y" to 1.0)), emptyMap<String, Any?>().withPath(StatePath.parse("x.y"), 1.0))
    }
}
