package playground

import dev.weft.core.*
import dev.weft.server.toKotlin
import playground.generated.generatedScreens
import java.io.File
import kotlin.test.*

/**
 * "Copy as Kotlin" writes code, so the honest test is to compile it. The code for every sample is checked in next to this test, compiled
 * with it, and run. Run with `WEFT_UPDATE_DOCS=1` to write it again.
 */
class KotlinSourceTest {
    private val everything = """{ "id": "all things", "revision": 4, "expiresAt": 99, "requires": { "components": ["text"] }, "state": { "a.b": 1, "o": { "x": [1, 2.5, null, "${'$'}{no} \"q\" \\ \n"] }, "f": false, "e": [], "m": {} },
        "computed": { "d": "o.x[0] * 2" }, "watch": [ { "when": "d > 1", "do": [ { "do": "log", "args": { "message": "hi" } } ] } ],
        "sources": { "s": { "url": "/s" }, "p": { "url": "/p", "method": "POST", "headers": { "A": "b" }, "body": { "q": "{{d}}" }, "auto": false } },
        "timers": { "t": { "everyMs": 1000, "times": 3, "autoStart": false, "do": [ { "do": "increment", "args": { "path": "f", "by": 2 } } ] } },
        "machines": { "pay": { "initial": "idle", "states": { "idle": { "on": { "GO": [ { "target": "busy", "if": "d > 1", "do": [ { "do": "toggle", "args": { "path": "f" } } ] } ] } }, "busy": { "entry": [ { "do": "back" } ], "after": { "ms": 500, "target": "idle" } } } } },
        "experiments": { "x": { "variants": { "a": 1, "b": 2 } }, "y": { "variants": { "a": 1 }, "salt": "s" } }, "templates": { "line": { "type": "text", "props": { "text": "{{item}}" } } },
        "strings": { "en": { "k": "v" } }, "icons": { "dot": "M0,0h1z" }, "persist": ["f", "o.x"], "undoable": ["o"], "sensitive": ["m.secret"], "meta": { "note": { "n": 1 } },
        "theme": { "light": { "primary": "#112233" }, "spacing": { "big": 20 }, "fontScale": 1.25 }, "onLoad": [ { "do": "track", "args": { "event": "open" } } ],
        "root": { "type": "column", "id": "r", "if": "d > 0", "modifier": { "padding": { "top": 4 } }, "adaptive": { "medium": { "props": { "spacing": 9 }, "modifier": { "padding": 1 } } }, "animate": { "enter": "fade", "loop": "pulse" }, "a11y": { "label": "L", "heading": true }, "track": { "event": "seen", "params": { "a": 1 }, "dwellMs": 5 },
          "props": { "spacing": "big" }, "children": [
            { "type": "map", "props": { "lat": 1.5 }, "fallback": { "type": "text", "props": { "text": "No map" } } }, { "type": "row" }, { "type": "row", "props": { "align": "top" } }, { "type": "flowRow", "props": { "spacing": 4 } }, { "type": "form", "id": "f", "children": [ { "type": "textField", "props": { "bind": "t", "label": "T", "rules": [ { "rule": "min", "value": 3, "message": "M" }, { "expr": "value > 1", "message": "E" }, { "rule": "email" } ] } } ] },
            { "type": "use", "props": { "template": "line", "with": { "item": 1 } }, "repeat": { "items": "e", "as": "x", "key": "x.id" } }, { "type": "spacer", "id": "s" }, { "type": "column", "repeat": { "items": "e" }, "slots": {} },
            { "type": "button", "props": { "text": "Go", "enabled": "{{d > 1}}" }, "on": { "longPress": [ { "do": "dismiss" } ], "click": [
              { "do": "validate", "args": { "form": "f" }, "then": [ { "do": "back" } ], "catch": [ { "do": "toast", "args": { "text": "No" } } ] },
              { "do": "request", "args": { "url": "/go", "method": "POST", "body": { "a": [1] }, "offline": "queue", "retry": 2, "into": "o.y" }, "then": [ { "do": "set", "args": { "path": "f", "value": null } } ] },
              { "do": "optimistic", "args": { "apply": [ { "do": "append", "args": { "path": "e", "value": 1 } } ], "commit": [ { "do": "request", "args": { "url": "/x" } } ] } },
              { "do": "when", "args": { "test": "d > 1", "do": [ { "do": "navigate", "args": { "route": "a", "params": { "id": 1 } } } ], "else": [ { "do": "reload" } ] } },
              { "do": "remove", "args": { "path": "e", "where": "it == 1" } }, { "do": "emit", "args": { "name": "n" }, "if": "f", "finally": [ { "do": "undo" } ] } ] } } ] } }"""

    private val all = samples.values.map(Document::decode) + sample.screens() + Document.decode(everything)

    private val source = all.map { it.toKotlin() }.let { code ->
        "@file:Suppress(\"RedundantVisibilityModifier\")\n\npackage playground.generated\n\nimport dev.weft.core.*\nimport dev.weft.server.*\n\n// Written by KotlinSourceTest. Do not edit.\n\n" +
            code.mapIndexed { i, c -> c.substringAfter("server.*\n\n").replaceFirst(Regex("fun \\w+"), "private fun screen$i") }.joinToString("\n") +
            "\nval generatedScreens = listOf(${all.indices.joinToString { "screen$it()" }})\n"
    }
    private val file = File("src/jvmTest/kotlin/playground/generated/Screens.kt")

    @Test fun theCodeIsCurrent() {
        if (System.getenv("WEFT_UPDATE_DOCS") != null) file.writeText(source)
        assertEquals(source, file.readText(), "Run WEFT_UPDATE_DOCS=1 ./gradlew :playground:jvmTest")
    }
    @Test fun theCodeMakesTheSameScreens() {
        assertEquals(all.size, generatedScreens.size, "Run WEFT_UPDATE_DOCS=1 ./gradlew :playground:jvmTest, then again without it")
        all.zip(generatedScreens).forEach { (a, b) -> assertEquals(a.same(), b.same(), a.id) }
    }

    /** The DSL writes some defaults out: `by: 1`, `method: GET` and empty `params`. */
    private fun Document.same(): String = encode().replace(",\"by\":1", "").replace(",\"method\":\"GET\"", "").replace(",\"params\":{}", "").let { kotlinx.serialization.json.Json.parseToJsonElement(it) }.sorted().toString()
    private fun kotlinx.serialization.json.JsonElement.sorted(): kotlinx.serialization.json.JsonElement = when (this) {
        is kotlinx.serialization.json.JsonObject -> kotlinx.serialization.json.JsonObject(entries.filter { it.value != kotlinx.serialization.json.JsonNull }.sortedBy { it.key }.associate { it.key to it.value.sorted() })
        is kotlinx.serialization.json.JsonArray -> kotlinx.serialization.json.JsonArray(map { it.sorted() })
        else -> this
    }
}
