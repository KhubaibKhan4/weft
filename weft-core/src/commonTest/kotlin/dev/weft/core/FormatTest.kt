package dev.weft.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.random.Random
import kotlin.test.*

class FormatTest {
    private fun randomNode(r: Random, depth: Int, ids: MutableSet<String>): Node {
        val id = if (r.nextInt(3) == 0) "n${r.nextInt(40)}".takeIf(ids::add) else null
        return Node(listOf("column", "row", "text", "card").random(r), id, JsonObject(List(r.nextInt(3)) { "p${r.nextInt(3)}" to JsonPrimitive(r.nextInt(4)) }.toMap()),
            children = if (depth == 0) emptyList() else List(r.nextInt(5)) { randomNode(r, depth - 1, ids) },
            slots = if (depth > 0 && r.nextInt(5) == 0) mapOf("s" to randomNode(r, depth - 1, ids)) else emptyMap(), condition = if (r.nextInt(6) == 0) "a" else null)
    }
    private fun randomDoc(r: Random, rev: Long) = Document("d", randomNode(r, 3, mutableSetOf()), revision = rev, computed = if (r.nextBoolean()) mapOf("x" to "${r.nextInt(3)}") else emptyMap())

    @Test fun diffThenApplyAlwaysReproducesTheTarget() {
        val r = Random(7)
        repeat(1_000) { val a = randomDoc(r, 1); val b = randomDoc(r, 2); assertEquals(b, Patch.decode(Diff.between(a, b).encode()).applyTo(a), "case $it"); assertEquals(b, Patch.decode(Diff.full(a.revision, b).encode()).applyTo(a), "full $it") }
    }
    @Test fun diffIsSmall() {
        val a = Document("d", Node("column", children = List(100) { Node("text", "t$it", JsonObject(mapOf("text" to JsonPrimitive("Row number $it")))) }), revision = 1)
        val moved = a.copy(revision = 2, root = a.root.copy(children = a.root.children.drop(1) + a.root.children.first()))
        assertTrue(Diff.between(a, moved).ops.size <= 99); assertEquals(moved, Diff.between(a, moved).applyTo(a))
        val edited = a.copy(revision = 2, root = a.root.copy(children = a.root.children.mapIndexed { i, n -> if (i == 50) n.copy(props = JsonObject(mapOf("text" to JsonPrimitive("New")))) else n }))
        assertEquals(1, Diff.between(a, edited).ops.size)
    }
    @Test fun binaryRoundTripsExactly() {
        val r = Random(3)
        repeat(300) { val d = randomDoc(r, it.toLong()); assertEquals(d, WeftBinary.decodeDocument(WeftBinary.encode(d))) }
        listOf("""{"a":[1,-1,1.50,1e3,9223372036854775807,-9223372036854775808,true,false,null,"1","","é😀"]}""", "[]", "\"x\"", "0").forEach { val j = WeftJson.parseToJsonElement(it); assertEquals(j, WeftBinary.decode(WeftBinary.encode(j))) }
    }
    @Test fun binaryRejectsCorruption() {
        val good = WeftBinary.encode(randomDoc(Random(1), 1)); val r = Random(5)
        for (n in 0 until good.size) assertFailsWith<WeftException> { WeftBinary.decode(good.copyOf(n)) }
        repeat(2_000) { val bad = good.copyOf().also { it[r.nextInt(it.size)] = r.nextInt().toByte() }; try { WeftBinary.decode(bad) } catch (_: WeftException) { } }
    }
    @Test fun everyPrefixOfAStreamIsRenderable() {
        val full = """{"id":"s","state":{"n":1},"root":{"type":"column","children":[{"type":"text","props":{"text":"Hi \"you\" \u00e9 {{n}} done"}},{"type":"button","props":{"text":"Go"},"on":{"click":[{"do":"set","args":{"path":"n","value":2}}]}}]}}"""
        for (cut in 0..full.length) StreamingDocument().append(full.substring(0, cut))?.let { d ->
            d.root.walk { n -> assertTrue(n.type in setOf("column", "text", "button"), n.type) }; assertTrue(Usage.of(d).invalid.isEmpty(), full.substring(0, cut))
        }
        val s = StreamingDocument(); var last: Document? = null; full.forEach { c -> s.append(c.toString())?.let { last = it } }
        assertEquals(Document.decode(full), last)
        assertEquals("text", StreamingDocument().append("Sure! ```json\n{\"type\":\"text\",\"props\":{\"text\":\"Hel")?.root?.type)
    }
    @Test fun limits() {
        assertFailsWith<LimitException> { Limits(maxDepth = 5).check(Document("d", (0..9).fold(Node("box")) { n, _ -> Node("box", children = listOf(n)) })) }
        assertFailsWith<LimitException> { Limits(maxNodes = 5).check(Document("d", Node("box", children = List(9) { Node("text") }))) }
        assertFailsWith<WeftException> { Document.decode("nope") }; assertFailsWith<WeftException> { Document.decode("""{"id":"x"}""") }
    }
    @Test fun a2ui() {
        val a = A2uiAdapter()
        a.accept(WeftJson.parseToJsonElement("""{"version":"1.0","createSurface":{"surfaceId":"s","catalogId":"c","components":[{"id":"root","component":"Column","children":["name","late","btn"]},{"id":"name","component":"Text","text":{"@path":"/user/name"}},
          {"id":"l","component":"Text","text":"Send {{evil()}}"},{"id":"btn","component":"Button","child":"l","action":{"event":{"name":"go","context":{"who":{"@path":"/user/name"}}}}}],"dataModel":{"user":{"name":"Ada"}}}}""").jsonObject)
        val d = a.document("s")!!
        assertEquals(listOf("text", "skeleton", "button"), d.root.children.map { it.type }); assertTrue(Usage.of(d).functions.isEmpty(), "agent text must not run")
        assertEquals("Ada", MapScope(mapOf("state" to d.state.toValue())).resolve(d.root.children[0].props["text"]!!.toValue()))
        a.accept(WeftJson.parseToJsonElement("""{"updateDataModel":{"surfaceId":"s","path":"/user/name","value":"Bo"}}""").jsonObject); assertEquals("Bo", a.data("s").getPath(StatePath.parse("user.name")))
        a.accept(WeftJson.parseToJsonElement("""{"deleteSurface":{"surfaceId":"s"}}""").jsonObject); assertNull(a.document("s"))
    }
    @Test fun linterFindsRealMistakes() {
        val d = Document.decode("""{"id":"t","state":{"a":1},"machines":{"m":{"initial":"x","states":{"y":{"on":{"E":[{"target":"zz"}]}}}}},"templates":{"p":{"type":"use","props":{"template":"q"}},"q":{"type":"use","props":{"template":"p"}}},
          "strings":{"en":{"a":"A","b":"B"},"fr":{"a":"A"}},"root":{"type":"column","id":"r","modifier":{"background":"#FFFFFF"},"children":[{"type":"text","id":"r","props":{"text":"{{a +}}","color":"#CCCCCC"}},{"type":"hologram"},{"type":"iconButton","props":{"icon":"x"}},
          {"type":"button","props":{"text":"{{missing}}","style":"loud","colour":1},"on":{"click":[{"do":"when","args":{"test":"nope(1)","do":[{"do":"explode"}]}}]}}]}}""")
        val rules = Linter().lint(d).map { it.rule }.toSet()
        assertEquals(emptySet(), setOf("expression", "unknown-action", "unknown-function", "unknown-component", "a11y-label", "a11y-contrast", "duplicate-id", "template-cycle", "machine", "missing-translation", "unknown-state", "bad-value", "unknown-prop") - rules)
        assertEquals(emptyList(), Linter().lint(Document.decode("""{"id":"t","state":{"q":""},"root":{"type":"column","children":[{"type":"search","props":{"bind":"q"}},{"type":"text","props":{"text":"{{upper(q)}}"}}]}}""")))
    }
    @Test fun linterLooksAtDarkModeButtonsAndLongTranslations() {
        fun lint(root: String, more: String = "") = Linter().lint(Document.decode("""{"id":"t",$more"root":$root}""")).map { it.rule to it.message }
        val theme = """"theme":{"light":{"ink":"#111111","paper":"#FFFFFF"},"dark":{"ink":"#333333","paper":"#111111"}},"""
        val text = """{"type":"column","modifier":{"background":"paper"},"children":[{"type":"text","props":{"text":"Hi","color":"ink"}}]}"""
        assertEquals("Contrast in dark mode is 1.5:1; aim for 4.5:1", lint(text, theme).single { it.first == "a11y-contrast" }.second); assertEquals(emptyList(), lint(text, theme.replace("#333333", "#EEEEEE")))
        fun button(front: String, back: String, label: String = "Buy") = lint("""{"type":"button","props":{"text":"$label","color":"$back","contentColor":"$front"},"on":{"click":[{"do":"back"}]}}""").map { it.first }
        assertEquals(listOf("a11y-contrast"), button("#FFFFFF", "#FFDD00")); assertEquals(emptyList(), button("#000000", "#FFDD00")); assertEquals(listOf("a11y-label"), button("#000000", "#FFDD00", " ")); assertEquals(emptyList(), button("#80FFFFFF", "#FFDD00"), "how it looks depends on what is behind")
        val strings = """"strings":{"en":{"buy":"Buy"},"de":{"buy":"Jetzt kostenpflichtig bestellen"},"fr":{"buy":"Acheter"}},"""
        fun part(type: String, props: String = "") = lint("""{"type":"$type","props":{"text":"{{t('buy')}}"$props}}""", strings).filter { it.first == "long-translation" }.map { it.second }
        assertEquals(listOf("'buy' is much longer in 'de' and may be cut off"), part("badge")); assertEquals(emptyList(), part("text"), "it wraps"); assertEquals(1, part("text", ""","maxLines":1""").size)
    }
    @Test fun capabilitiesHonourFallbacks() {
        val c = Capabilities(actions = setOf("set"), functions = setOf("upper"))
        assertEquals(emptyList(), c.missing(Document("d", Node("ar", fallback = Node("text"))))); assertEquals(listOf("component ar"), c.missing(Document("d", Node("ar"))))
        assertEquals(listOf("protocol 9"), c.missing(Document("d", Node("text"), protocol = 9)))
    }
    @Test fun capabilitiesNameEverythingTheyHave() {
        // Without the names, a newer server would read its own components instead of this client's.
        val sent = WeftJson.parseToJsonElement(Capabilities().encode()).jsonObject
        assertEquals(setOf("protocol", "components", "actions", "functions"), sent.keys)
        assertEquals(Capabilities().components.size, sent.getValue("components").jsonArray.size)
    }
    @Test fun sha512Vectors() {
        fun hex(b: ByteArray) = b.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        assertEquals("ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f", hex(Ed25519.sha512("abc".encodeToByteArray())))
        assertTrue(hex(Ed25519.sha512(ByteArray(0))).startsWith("cf83e1357eefb8bdf1542850d66d8007"))
    }
    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    @Test fun ed25519Rfc8032Vectors() {
        val key = bytes("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val sig = bytes("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")
        assertTrue(Ed25519.verify(key, byteArrayOf(0x72), sig)); assertFalse(Ed25519.verify(key, byteArrayOf(0x73), sig))
        assertTrue(Ed25519.verify(bytes("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"), ByteArray(0), bytes("e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b")))
        for (i in sig.indices) assertFalse(Ed25519.verify(key, byteArrayOf(0x72), sig.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }))
    }
}
