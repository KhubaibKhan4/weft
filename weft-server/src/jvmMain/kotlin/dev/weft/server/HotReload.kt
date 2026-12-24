package dev.weft.server

import dev.weft.core.*
import java.io.*
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/** The screens to reload while you edit them. Implement it with an `object`, or a class whose constructor takes nothing. */
public interface HotScreens {
    public fun screens(): List<Document>
}

/**
 * Loads your compiled screens again whenever they change, and publishes them to [live]. A running app receives only the difference, so it
 * keeps what the user typed. For development only.
 *
 * Something else has to compile, such as `./gradlew -t classes` in a second terminal, or your editor. Your classes are loaded anew each
 * time, so anything they keep in memory starts over. Weft and libraries are not reloaded.
 */
public class HotReload(
    private val className: String,
    public val live: LiveDocuments = LiveDocuments(),
    /** Class folders and jars to watch. */
    private val watch: List<File> = buildOutput(),
    private val log: (String) -> Unit = ::println,
) {
    public constructor(screens: Class<out HotScreens>, live: LiveDocuments = LiveDocuments(), log: (String) -> Unit = ::println) : this(screens.name, live, buildOutput(), log)

    private var loaded: Map<String, Long>? = null
    private var pending: Map<String, Long>? = null
    private var shown = emptySet<String>()

    /** Loads the screens now, then watches until the result is closed. */
    public fun start(intervalMs: Long = 300): AutoCloseable {
        check()
        val watcher = thread(isDaemon = true, name = "weft-hot-reload") {
            try { while (true) { Thread.sleep(intervalMs); check() } } catch (_: InterruptedException) { /* closed */ }
        }
        return AutoCloseable { watcher.interrupt() }
    }

    /** Looks once. Returns true if the screens were loaded again. A change counts once it has settled, since a compiler writes many files. */
    @Synchronized internal fun check(): Boolean {
        val now = fingerprint()
        if (now == loaded) { pending = null; return false }
        if (loaded != null && now != pending) { pending = now; return false }
        val first = loaded == null
        loaded = now; pending = null
        try {
            val documents = load()
            // Everything is built and encoded before anything is published, so a broken screen does not leave half an update behind.
            documents.forEach { it.encode() }
            val before = shown.associateWith { live.current(it)?.revision }
            documents.forEach { live.publish(it) }
            val ids = documents.map { it.id }.toSet(); (shown - ids).forEach(live::remove); shown = ids
            val changed = ids.filter { live.current(it)?.revision != before[it] }
            if (first) log("Showing ${ids.joinToString()}.") else if (changed.isNotEmpty()) log("Reloaded ${changed.joinToString()}.")
            return true
        } catch (e: Exception) { failed(e) } catch (e: LinkageError) { failed(e) } catch (e: StackOverflowError) { failed(e) }
        return false
    }

    private fun failed(e: Throwable) {
        val cause = generateSequence(e) { it.cause }.last()
        val at = cause.stackTrace.firstOrNull { it.className.substringBefore('$').let { c -> !c.startsWith("dev.weft.") && !c.startsWith("java.") && !c.startsWith("kotlin.") } }
        log("Kept the last working screens: $cause${at?.let { " at $it" }.orEmpty()}")
    }

    private fun load(): List<Document> {
        val type = Reloaded(contents(), HotScreens::class.java.classLoader).loadClass(className)
        val screens = type.fields.find { it.name == "INSTANCE" }?.get(null) ?: type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        return (screens as? HotScreens ?: error("$className does not implement HotScreens")).screens()
    }

    private fun files(): Sequence<File> = watch.asSequence().flatMap { if (it.isDirectory) it.walkTopDown().filter(File::isFile) else sequenceOf(it).filter(File::isFile) }
    private fun fingerprint() = files().associate { it.path to it.lastModified() * 31 + it.length() }

    /** Read at once, so a compiler that runs meanwhile cannot mix old and new classes. */
    private fun contents(): Map<String, ByteArray> = buildMap {
        watch.forEach { root ->
            if (root.isDirectory) root.walkTopDown().filter(File::isFile).forEach { put(it.relativeTo(root).invariantSeparatorsPath, it.readBytes()) }
            else if (root.isFile) ZipInputStream(root.inputStream().buffered()).use { zip -> generateSequence { zip.nextEntry }.forEach { if (!it.isDirectory) put(it.name, zip.readBytes()) } }
        }
    }

    /** Prefers the new classes over the ones the program started with. */
    private class Reloaded(private val files: Map<String, ByteArray>, parent: ClassLoader?) : ClassLoader(parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(name)) {
            val own = if (name.startsWith("dev.weft.")) null else files[name.replace('.', '/') + ".class"]
            if (own == null) super.loadClass(name, resolve) else findLoadedClass(name) ?: defineClass(name, own, 0, own.size)
        }
        override fun getResourceAsStream(name: String): InputStream? = files[name]?.inputStream() ?: super.getResourceAsStream(name)
    }

    public companion object {
        /** The parts of the class path that a build on this computer writes, rather than libraries. */
        public fun buildOutput(): List<File> = System.getProperty("java.class.path").orEmpty().split(File.pathSeparator).map(::File)
            .filter { f -> f.isDirectory || f.extension == "jar" && f.absoluteFile.invariantSeparatorsPath.let { "/build/" in it || "/target/" in it || "/out/" in it } }
    }
}
