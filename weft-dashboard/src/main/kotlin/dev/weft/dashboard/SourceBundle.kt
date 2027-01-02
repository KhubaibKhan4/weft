package dev.weft.dashboard

import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Screen content stays data, including arbitrary Kotlin-looking strings from AI or pasted documents. */
internal fun sourceBundle(export: JsonObject): ByteArray {
    val screens = export.getValue("screens").jsonArray.map { it.jsonObject.getValue("document").jsonObject }
    require(screens.isNotEmpty())
    val start = screens.indexOfFirst { it["id"] == JsonPrimitive("home") }.coerceAtLeast(0)
    val result = ByteArrayOutputStream()
    ZipOutputStream(result).use { zip ->
        fun write(name: String, bytes: ByteArray) {
            zip.putNextEntry(ZipEntry("weft-app/$name"))
            zip.write(bytes)
            zip.closeEntry()
        }
        fun text(name: String, value: String) = write(name, value.toByteArray())
        val resource = checkNotNull(Dashboard::class.java.getResourceAsStream("app-skeleton.zip"))
        ZipInputStream(resource).use { skeleton ->
            while (true) {
                val entry = skeleton.nextEntry ?: break
                if (entry.isDirectory) continue
                val bytes = skeleton.readBytes()
                if (entry.name.endsWith("/starter/App.kt")) {
                    text(entry.name, bytes.decodeToString().replace("\"home\", routes", "firstScreens[$start].id, routes"))
                } else write(entry.name, bytes)
            }
        }
        val dir = "screens/src/commonMain/kotlin/starter"
        screens.forEachIndexed { index, document ->
            val payload = Base64.getEncoder().encodeToString(document.toString().toByteArray())
            val parts = payload.chunked(16000).joinToString(",\n") { "    \"$it\"" }
            text("$dir/Screen$index.kt", """
package starter

import dev.weft.core.Document
import kotlin.io.encoding.Base64

internal fun screen$index(): Document = Document.decode(Base64.Default.decode(listOf(
$parts
).joinToString("")).decodeToString())
""".trimStart())
        }
        text("$dir/Screens.kt", """
package starter

const val LOCAL_PORT = 8090
const val APP_ID = "starter"
const val APP_KEY = "starter-key-on-this-computer"

val firstScreens = listOf(
${screens.indices.joinToString(",\n") { "    screen$it()" }}
)
""".trimStart())
        text("screens.weft.json", export.toString())
        text("README.md", """
# Weft application

This project contains ${screens.size} bundled screen(s) including drafts. Inspect screens.weft.json before sharing.
It uses a local development portal and sample identifiers. No Weft account session is required.

1. With JDK 21 and the Android SDK installed, run `sh gradlew :portal:run` from this directory.
2. Open http://localhost:8090 with the development credentials in portal/src/main/kotlin/starter/Portal.kt.
3. Open the project in Android Studio and run androidApp. On macOS open iosApp/Starter.xcodeproj in Xcode.
   Run `chmod +x gradlew` on macOS before using the Xcode build phase.
4. The start screen is entry $start in the zero-based screens array. Edit the bundled definitions in the local
   portal or replace the generated screen functions with your own Weft Kotlin DSL.
5. Configure the host transport, production portal and application identifiers before deployment.
   Supply your own custom components and external assets. Review all data endpoints and actions.

If the pinned Weft artifacts are unavailable in Maven Central, place this folder directly inside a compatible
Weft checkout. The included Gradle settings then resolve the SDK from the checkout.
""".trimStart())
    }
    return result.toByteArray()
}
