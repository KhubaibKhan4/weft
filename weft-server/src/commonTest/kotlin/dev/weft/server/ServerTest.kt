package dev.weft.server

import dev.weft.core.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.*

class ServerTest {
    private val doc = document("shop", revision = 2) {
        state("cart", listOf(mapOf("id" to "a", "name" to "Tea <b>", "price" to 4)), undoable = true)
        state("email", "", sensitive = true)
        computed("total", "sum(cart, it.price)")
        machine("pay", "idle") { state("idle") { on("GO", "busy") }; state("busy") { after(500, "idle") } }
        template("line") { row { text("{{item.name}}"); text("{{currency(item.price)}}") } }
        content {
            column(spacing = 12) {
                text("Total {{currency(total)}}", style = "titleLarge", color = "#112233") { modifier("background" to "red;position:fixed") }
                use("line", "item" to "{{entry}}") { repeat("cart", "entry", key = "entry.id") }
                image("javascript:alert(1)", alt = "x"); image("https://a.test/i.png", alt = "\"q\"")
                form("f") { textField("email", "Email", kind = "email") { rules(rule("required"), rule("email")) } }
                button("Pay") { onClick { validate("f") { optimistic({ set("cart", emptyList<Any>()) }, { request("/pay", "POST", queueOffline = true) }) { toast("Failed") } } } }
            }
        }
    }

    @Test fun dslRoundTripsAndLintsClean() {
        assertEquals(doc, Document.decode(doc.encode()))
        assertEquals("textField", doc.root.find("f")!!.children.single().type)
        assertEquals(emptyList(), Linter().lint(doc).filter { it.severity == Severity.Error })
        assertEquals(setOf("validate", "optimistic", "set", "request", "toast"), Usage.of(doc).actions)
    }
    @Test fun htmlEscapesEverything() {
        val html = HtmlRenderer(WeftSession(doc, scope = CoroutineScope(Dispatchers.Default))).page("A & B")
        assertTrue("Tea &lt;b&gt;" in html); assertTrue("$4.00" in html); assertTrue("Total $4.00" in html); assertTrue("<title>A &amp; B</title>" in html)
        assertFalse("javascript:" in html); assertFalse("position:fixed" in html); assertTrue("alt=\"&quot;q&quot;\"" in html); assertTrue("rgba(17,34,51,1)" in html)
    }
}
