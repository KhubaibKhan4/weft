package dev.weft.core

import java.io.File
import kotlin.test.*

/** Keeps the docs honest. Run with `WEFT_UPDATE_DOCS=1` to rewrite docs/components.md. */
class DocsTest {
    private val docs = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs") }.first { File(it, "protocol.md").exists() }

    @Test fun componentsPageIsCurrent() {
        val specs = Catalog.Default.components.values
        val page = buildString {
            appendLine("# Components\n")
            appendLine("Generated from `Catalog.Default`: ${specs.size} components. `*` marks a required prop.")
            appendLine("Every component also accepts the events `click`, `longPress`, `doubleClick`, `hoverStart`, `hoverEnd`, `appear` and `disappear`.\n")
            appendLine("| Component | What it does | Props | Events | Slots |\n|---|---|---|---|---|")
            specs.sortedBy { it.name }.forEach { c ->
                fun list(items: List<String>) = items.joinToString(" ") { "`$it`" }
                appendLine("| `${c.name}` | ${c.description.replace("|", "\\|")} | ${list(c.props.map { it.name + if (it.required) "*" else "" })} | ${list(c.events.toList())} | ${list(c.slots.toList())} |")
            }
        }
        val file = File(docs, "components.md")
        if (System.getenv("WEFT_UPDATE_DOCS") != null) file.writeText(page)
        assertEquals(page, file.takeIf { it.exists() }?.readText(), "Run WEFT_UPDATE_DOCS=1 ./gradlew :weft-core:jvmTest")
    }

    @Test fun protocolPageNamesEveryActionAndFunction() {
        val text = File(docs, "protocol.md").readText()
        fun missing(names: Collection<String>) = names.filter { "`$it`" !in text }.sorted()
        // `answer` is how a confirm dialog replies; documents do not write it.
        assertEquals(emptyList(), missing(BuiltInActions.keys - "answer"), "of ${BuiltInActions.size} actions")
        assertEquals(emptyList(), missing(FunctionRegistry.Default.names), "of ${FunctionRegistry.Default.names.size} functions")
    }
}
