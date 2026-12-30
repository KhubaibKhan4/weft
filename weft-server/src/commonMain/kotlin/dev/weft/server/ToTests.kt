package dev.weft.server

import dev.weft.core.*
import kotlinx.serialization.json.*

/**
 * A Kotlin test file for this screen, for `weft-test` on a desktop JVM. It compares pictures in light, dark and on a tablet, taps everything
 * that can be tapped, and types into each field. The replies of the server are empty until you fill them in.
 */
public fun Document.toTests(): String {
    val name = functionName(id); val type = name.replaceFirstChar(Char::uppercase) + "Test"; val all = mutableListOf<Node>(); val calls = linkedSetOf<String>(); val hosts = linkedSetOf<String>()
    fun walk(n: Node) { all += n; n.children.forEach(::walk); n.slots.values.forEach(::walk); n.fallback?.let(::walk) }
    walk(root); templates.values.forEach(::walk)
    fun reply(method: String, url: String) {
        if ("://" in url) url.substringAfter("://").substringBefore('/').substringBefore(':').takeIf { "{{" !in it }?.let(hosts::add)
        // `{{id}}` stands for one part of the path. A test cannot guess an address that is an expression as a whole.
        val path = (if ("://" in url) "/" + url.substringAfter("://").substringAfter('/', "") else url).replace(Regex("\\{\\{.*?\\}\\}"), "{any}").substringBefore('?').substringBefore('#')
        if (path.startsWith("/")) calls += "${method.uppercase()} " + path.split('/').joinToString("/") { if ("{any}" in it) "{any}" else it }
    }
    sources.values.forEach { reply(it.method, it.url) }
    fun look(e: JsonElement) { when (e) {
        is JsonArray -> e.forEach(::look)
        is JsonObject -> { val args = e["args"] as? JsonObject; if ((e["do"] as? JsonPrimitive)?.content.let { it == "request" || it == "loadPage" }) (args?.get("url") as? JsonPrimitive)?.content?.let { reply((args["method"] as? JsonPrimitive)?.content ?: "GET", it) }; e.values.forEach(::look) }
        is JsonPrimitive -> Unit
    } }
    look(WeftJson.encodeToJsonElement(Document.serializer(), this))
    val fields = all.filter { it.type == "textField" && it.repeat == null && it.condition == null }.mapNotNull { n ->
        val bind = (n.props["bind"] as? JsonPrimitive)?.content ?: return@mapNotNull null; val target = n.id?.let { "#$it" } ?: (n.props["label"] as? JsonPrimitive)?.content ?: return@mapNotNull null
        val kind = (n.props["kind"] as? JsonPrimitive)?.content ?: "text"; if ("{{" in bind || "{{" in target || kind !in setOf("text", "email", "password", "search", "multiline")) null else Triple(target, bind, if (kind == "email") "ann@example.com" else "Weft")
    }.distinctBy { it.first }.filter { f -> all.count { (it.props["label"] as? JsonPrimitive)?.content == f.first } <= 1 }
    fun quote(s: String) = JsonPrimitive(s).toString().replace("$", "\\$")
    val json = Json { prettyPrint = true; prettyPrintIndent = "  " }.encodeToString(JsonElement.serializer(), JsonObject(Json.parseToJsonElement(copy(revision = 0).encode()).jsonObject - "revision")).replace("$", "\${'$'}").replace("\"\"\"", "\\u0022\\u0022\\u0022")
    val policy = if (hosts.isEmpty()) "" else ", policy = Policy(allowedHosts = setOf(${hosts.joinToString { quote(it) }}))"
    return buildString {
        appendLine("// Made by Weft from the screen ${quote(id)}. It is yours to change."); appendLine("// The first run needs WEFT_RECORD=1, which saves the pictures. Look at them before you commit them."); appendLine()
        appendLine("import dev.weft.core.*"); appendLine("import dev.weft.test.*"); appendLine("import kotlin.test.*"); appendLine(); appendLine("class $type {")
        appendLine("    private fun network() = FakeNetwork().apply {"); if (calls.isEmpty()) appendLine("        // This screen asks no server.") else calls.forEach { appendLine("        on(${quote(it)}, \"{}\") // what your server answers") }; appendLine("    }"); appendLine()
        for ((test, args, picture) in listOf(Triple("looksTheSame", "", name), Triple("looksTheSameInTheDark", ", dark = true", "$name-dark"), Triple("looksTheSameOnATablet", ", size = androidx.compose.ui.unit.DpSize(androidx.compose.ui.unit.Dp(840f), androidx.compose.ui.unit.Dp(1100f))", "$name-tablet")))
            appendLine("    @Test fun $test() { weftTest(screen, network()$args$policy) { assertImage(\"$picture\") } }")
        appendLine("    @Test fun everythingCanBeTapped() { weftTest(screen, network()$policy) { tapEverything() } }")
        fields.forEachIndexed { i, (target, bind, value) -> appendLine("    @Test fun field${i + 1}KeepsWhatIsTyped() { weftTest(screen, network()$policy) { fill(${quote(target)}, ${quote(value)}); assertEquals(${quote(value)}, this[${quote(bind)}]) } }") }
        appendLine(); appendLine("    private val screen = Document.decode(\"\"\""); json.lines().forEach { appendLine("        $it") }; appendLine("    \"\"\")"); append("}\n")
    }
}
