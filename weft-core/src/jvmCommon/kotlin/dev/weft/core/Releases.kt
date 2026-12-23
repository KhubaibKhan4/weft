package dev.weft.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File

/** A [screen] that the app version [release] cannot show, and what that version lacks. */
public data class ReleaseProblem(val release: String, val screen: String, val missing: List<String>)

/**
 * What each released app version can show, one `<version>.json` per release in [directory]. Commit these files, and let a test
 * call [assertCompatible], so a screen that would fail on an app people still use fails the build instead.
 *
 * Keep [directory] in the test resources. Elsewhere Gradle does not see it change, and may skip the test.
 */
public class Releases(private val directory: File) {
    /** Every recorded release by version. */
    public fun all(): Map<String, Capabilities> =
        directory.listFiles { f -> f.isFile && f.extension == "json" }.orEmpty().sortedBy { it.name }.associate { it.nameWithoutExtension to read(it) }

    /**
     * Saves what this build can show as [version]. Does nothing without a version, so a test can always call it and only write
     * when you release: `WEFT_RELEASE=2.4.0 ./gradlew :app:jvmTest --rerun`. A recorded release is never replaced by a different one.
     */
    public fun record(capabilities: Capabilities, version: String? = System.getenv("WEFT_RELEASE")) {
        if (version.isNullOrEmpty()) return
        require(version.all { it.isLetterOrDigit() || it in "-_.+" } && !version.startsWith(".")) { "Use letters, digits, '-', '_', '+' and '.' in a version" }
        val file = File(directory, "$version.json")
        if (file.exists()) {
            if (read(file) != capabilities) throw WeftException("$file already describes $version and is different. Delete it first if $version was never released.")
            return
        }
        directory.mkdirs()
        val sorted = capabilities.copy(components = capabilities.components.sorted().toSet(), actions = capabilities.actions.sorted().toSet(), functions = capabilities.functions.sorted().toSet())
        file.writeText(Pretty.encodeToString(Capabilities.serializer(), sorted) + "\n")
    }

    /** What would fail. [screens] returns what your server sends to a client with the given capabilities. */
    public fun check(screens: (Capabilities) -> List<Document>): List<ReleaseProblem> = all().flatMap { (version, client) ->
        screens(client).mapNotNull { d -> client.missing(d).takeIf { it.isNotEmpty() }?.let { ReleaseProblem(version, d.id, it) } }
    }

    /** Fails unless every recorded release can show the [screens] your server sends it. */
    public fun assertCompatible(screens: (Capabilities) -> List<Document>) {
        if (all().isEmpty()) throw AssertionError("There are no releases in ${directory.absolutePath}. Record one with WEFT_RELEASE=<version>.")
        val problems = check(screens)
        if (problems.isNotEmpty()) throw AssertionError(buildString {
            appendLine("Some screens do not work on released apps:")
            problems.forEach { appendLine("  ${it.screen} on ${it.release} needs ${it.missing.joinToString()}") }
            append("Give a new component a fallback, send those versions another screen, or delete the file of a release you no longer support.")
        })
    }

    /** Fails unless every recorded release can show all [screens]. */
    public fun assertCompatible(screens: List<Document>): Unit = assertCompatible { screens }

    private fun read(file: File): Capabilities {
        val text = file.readText()
        // A missing list would silently become the list of this build.
        val keys = try { (WeftJson.parseToJsonElement(text) as? JsonObject)?.keys.orEmpty() } catch (_: IllegalArgumentException) { emptySet() }
        if (!keys.containsAll(listOf("protocol", "components", "actions", "functions"))) throw WeftException("$file does not describe a release")
        return try { Capabilities.decode(text) } catch (e: WeftException) { throw WeftException("$file does not describe a release", e) }
    }

    private companion object {
        @OptIn(ExperimentalSerializationApi::class)
        val Pretty = Json(WeftJson) { prettyPrint = true; prettyPrintIndent = "  " }
    }
}
