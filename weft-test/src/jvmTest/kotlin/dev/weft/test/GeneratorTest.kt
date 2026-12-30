package dev.weft.test

import dev.weft.server.*
import java.io.File
import kotlin.test.*

class GeneratorTest {
    private val screen = document("sign-in") {
        state("mail", ""); state("price", "5$"); state("open", false); source("offers", "https://api.example.com/offers/{{size(mail)}}?a=1")
        content { column(spacing = 12) { modifier("padding" to 16); text("Sign in", "headlineMedium"); textField("mail", "Email", kind = "email"); text("Costs {{price}}")
            button("Send") { onClick { request("/sign-in", method = "POST", then = { toast("Sent") }) } }
            button("Help") { onClick { confirm("Call us?", "We are here") { set("open", true) } } }
            button("Terms") { onClick { navigate("terms") } } } }
    }
    /** SignInTest.kt is what the generator writes, so this file compiles and its tests run with all others. Set WEFT_UPDATE_DOCS=1 to write it again. */
    @Test fun theGeneratedFileIsUpToDate() {
        val file = File("src/jvmTest/kotlin/dev/weft/test/SignInTest.kt"); val now = screen.toTests()
        if (System.getenv("WEFT_UPDATE_DOCS") == "1") file.writeText(now); assertEquals(file.readText(), now)
    }
    @Test fun tappingEverythingFindsWhatBreaks() {
        val bad = document("bad") { state("list", listOf(1)); content { column { button("Fine") { onClick { set("list[0]", 2) } }; button("Broken") { onClick { action("fail", "message" to "It broke") } } } } }
        assertContains(assertFailsWith<AssertionError> { weftTest(bad) { tapEverything() } }.message!!, "Tapping \"Broken\""); weftTest(bad) { tapEverything(except = setOf("Broken")); assertEquals(2.0, this["list[0]"]) }
    }
}
