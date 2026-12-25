package starter

import dev.weft.core.*
import dev.weft.server.*

/** Where the portal on this computer listens. */
const val LOCAL_PORT = 8090

/** The app's id and key on its **Settings** page in the portal. The key is in every copy of the app, so it is no secret. */
const val APP_ID = "starter"
const val APP_KEY = "starter-key-on-this-computer"

// Above the screens, because Kotlin fills in a file from top to bottom.
private val colors = ThemeSpec(
    light = mapOf("primary" to "#3B4CCA", "primaryContainer" to "#DFE2FF", "surface" to "#FCFBFF", "background" to "#F5F5FB"),
    dark = mapOf("primary" to "#BCC2FF", "primaryContainer" to "#2A3699", "surface" to "#13131A", "background" to "#0E0E14"),
)

/**
 * The screens the app starts with. They are inside the app, so its first start works without a network, and a new local portal gets them too.
 * After that the portal decides: change them there, not here.
 */
val firstScreens: List<Document> = listOf(home(), notes())

private fun home() = document("home", 1) {
    theme = colors
    state("done", mapOf("run" to true, "change" to false, "copy" to false), persist = true)
    content {
        scaffold {
            slot("topBar") { topBar("My app") }
            column(spacing = 16, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                text("Hello!", "headlineMedium")
                text("This screen comes from your portal. Change it there, and it changes here.", "bodyLarge")
                card("outlined", spacing = 4) {
                    modifier("fillWidth" to true)
                    text("First steps", "titleMedium")
                    node("checkbox", "bind" to "done.run", "label" to "Run the app")
                    node("checkbox", "bind" to "done.change", "label" to "Change this text in the portal")
                    node("checkbox", "bind" to "done.copy", "label" to "Add a screen of your own")
                }
                button("Open notes", icon = "edit") { modifier("fillWidth" to true); onClick { navigate("notes") } }
            }
        }
    }
}

/** Shows what a screen does without a server: it checks a field, and keeps a list on the phone. */
private fun notes() = document("notes", 1) {
    theme = colors
    state("text", ""); state("next", 1, persist = true); state("notes", emptyList<Any>(), persist = true)
    content {
        scaffold {
            slot("topBar") { topBar("Notes") { slot("leading") { iconButton("back", "Back") { onClick { back() } } } } }
            column(spacing = 12, scroll = true) {
                modifier("padding" to 16, "fillWidth" to true)
                form("new") {
                    modifier("fillWidth" to true)
                    textField("text", "New note") { modifier("fillWidth" to true); rules(rule("required", "Write something first")) }
                    button("Add note") {
                        modifier("fillWidth" to true)
                        onClick { validate("new") { append("notes", mapOf("id" to "{{next}}", "text" to "{{text}}")); increment("next"); track("note_added"); action("reset", "path" to "text") } }
                    }
                }
                node("emptyState", "title" to "No notes yet", "icon" to "edit") { visibleIf = "isEmpty(notes)" }
                card("outlined") {
                    repeat("notes", "note", "note.id"); modifier("fillWidth" to true)
                    node("listItem", "title" to "{{note.text}}") { slot("trailing") { iconButton("delete", "Delete {{note.text}}") { onClick { removeWhere("notes", "it.id == note.id") } } } }
                }
            }
        }
    }
}
