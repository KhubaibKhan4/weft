package playground

import dev.weft.core.*
import kotlinx.serialization.json.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** What happens in the recording of a template: [touches], and changes to the open screen, such as typed letters or an update from the server. */
private class Scene(val length: Int, val touches: List<Touch>, val steps: List<Step> = emptyList())
private class Step(val at: Int, val change: (WeftSession, Document) -> Unit)

private fun typed(path: String, text: String, from: Int) = text.indices.map { i -> Step(from + i * FRAME) { session, _ -> session[path] = text.take(i + 1) } }

private val scenes = mapOf(
    "welcome" to Scene(3_600, listOf(Touch(900, .5 to .593))),
    "offer" to Scene(3_600, listOf(Touch(900, .5 to .735))),
    "sign-in" to Scene(4_800, listOf(Touch(3_000, .5 to .695)), typed("email", "ada@example.com", 400) + typed("password", "•".repeat(12), 1_800)),
    "plans" to Scene(3_600, listOf(Touch(700, .4 to .44), Touch(2_000, .4 to .58))),
    // The server says that the parcel arrived, and the open screen shows it.
    "order" to Scene(4_000, emptyList(), listOf(Step(1_400) { session, before ->
        val after = before.encode().replace("Arrives today between 4 and 6.", "It is at your door.").replace("On its way", "Delivered").replace("4 stops before you", "Handed over at 16:20").replace("\"With the driver\"", "\"With the driver\",\"done\":true")
        session.apply(Diff.between(before, Document.decode(after).copy(revision = before.revision + 1)))
    })),
    "activity" to Scene(3_200, listOf(Touch(1_400, .5 to .811))),
    "settings" to Scene(3_200, listOf(Touch(700, .48 to .482), Touch(1_700, .68 to .372))),
    "help" to Scene(3_600, listOf(Touch(700, .5 to .372), Touch(2_300, .5 to .372))),
    "feedback" to Scene(4_600, listOf(Touch(500, .68 to .415), Touch(3_000, .5 to .664)), typed("words", "Lovely service", 1_300)),
    "splash" to Scene(2_600, emptyList()),
    "short-videos" to Scene(4_200, listOf(Touch(900, .4 to .7, .4 to .2, 320), Touch(2_400, .4 to .7, .4 to .2, 320))),
    "social-feed" to Scene(3_800, listOf(Touch(800, .5 to .75, .5 to .35, 500), Touch(2_500, .5 to .35, .5 to .75, 500))),
    "photo-profile" to Scene(2_800, listOf(Touch(900, .3 to .43))),
    "chats" to Scene(3_000, listOf(Touch(1_000, .5 to .945))),
    "conversation" to Scene(4_200, listOf(Touch(3_000, .91 to .94)), typed("message", "On my way", 900)),
)

/** Draws the templates of the website on a phone. The first argument is a file with their documents, which `templates.cjs` writes. */
object TemplatePictures {
    @JvmStatic fun main(args: Array<String>) {
        val documents = Json.parseToJsonElement(File(args[0]).readText()).jsonArray.map { Document.decode(it.toString()) }; val out = File(args[1]).apply { mkdirs() }; val frames = File(args[2])
        val missing = documents.map { it.id } - scenes.keys; check(missing.isEmpty()) { "Add a recording for $missing" }
        val only = args.getOrNull(3)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        for (document in documents) if (only.isEmpty() || document.id in only) for (dark in listOf(false, true)) {
            val scene = scenes.getValue(document.id); val name = "t-${document.id}${if (dark) "-dark" else ""}"
            fun stage(density: Float) = Stage(document, Shot("", emptyMap(), true, 1f, emptyList(), scene.length, scene.touches) {}, density, dark, 320, 560)
            stage(2f).use { it.settle(1_800); File(out, "$name.webp").writeBytes(it.step(20).encodeToData(EncodedImageFormat.WEBP, 88)!!.bytes) }
            stage(1.25f).use { stage ->
                if (document.id != "activity") stage.settle(1_600)
                val folder = File(frames, name).apply { deleteRecursively(); mkdirs() }
                for (i in 0 until scene.length / FRAME) {
                    val now = i * FRAME; scene.steps.filter { it.at in now until now + FRAME }.forEach { it.change(stage.session, document) }
                    stage.touch(scene.touches, now); File(folder, "%03d.png".format(i)).writeBytes(stage.step(FRAME).encodeToData(EncodedImageFormat.PNG)!!.bytes)
                }
            }
        }
        kotlin.system.exitProcess(0)
    }
}
