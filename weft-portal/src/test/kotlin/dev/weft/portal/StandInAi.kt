package dev.weft.portal

import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*

/**
 * Takes the place of an AI service in the demo and in the browser tests. It answers by simple rules, so it understands nothing: it only shows how
 * the windows work. Connect it under AI and tools, as "Another service", with the address http://localhost:8792/stand-in/ai and any model.
 */
internal fun Route.standInAi() {
    get("/stand-in/ai/models") { call.respondText("""{"data":[{"id":"stand-in"}]}""", ContentType.Application.Json) }
    post("/stand-in/ai/chat/completions") {
        val messages = Json.parseToJsonElement(call.receiveText()).jsonObject.getValue("messages").jsonArray.map { it.jsonObject }
        fun words(e: JsonElement): String = if (e is JsonPrimitive) e.content else e.jsonArray.joinToString("\n") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
        val rules = words(messages.first().getValue("content")); val ask = words(messages.last().getValue("content")); val picture = messages.last().getValue("content") is JsonArray
        delay(if ("slowly" in ask) 20_000 else 500)
        if ("break down" in ask) return@post call.respondText("{}", ContentType.Application.Json, HttpStatusCode.InternalServerError)
        call.respondText(buildJsonObject { putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", answer(rules, ask, picture)) } } } }.toString(), ContentType.Application.Json)
    }
}

private fun answer(rules: String, ask: String, picture: Boolean): String {
    fun text(words: String, style: String = "bodyLarge") = buildJsonObject { put("type", "text"); putJsonObject("props") { put("text", words); put("style", style) } }
    fun opens(words: String, route: String?) = buildJsonObject { put("type", "button"); putJsonObject("props") { put("text", words) }; putJsonObject("on") { putJsonArray("click") { addJsonObject { put("do", if (route == null) "back" else "navigate"); if (route != null) putJsonObject("args") { put("route", route) } } } } }
    fun screen(id: String, vararg parts: JsonElement) = buildJsonObject { put("id", id); putJsonObject("root") { put("type", "column"); putJsonObject("props") { put("spacing", 16); put("scroll", true) }; putJsonObject("modifier") { put("padding", 16); put("fillWidth", true) }; putJsonArray("children") { parts.forEach { add(it) } } } }.toString()
    val now = Regex("This (?:is the screen now|screen does not work):\n(\\{.*})\n").find(ask)?.groupValues?.get(1)?.let { Json.parseToJsonElement(it).jsonObject }
    return when {
        rules.startsWith("You plan") -> """{"screens":[{"id":"teas","title":"Teas","about":"A list of teas with their prices.","opens":["tea","cart"]},{"id":"tea","title":"One tea","about":"Picture, description and a button to add it.","opens":["cart"]},{"id":"cart","title":"Cart","about":"What someone chose, and the total.","opens":["thanks"]},{"id":"thanks","title":"Thank you","about":"The order is on its way.","opens":["teas"]}]}"""
        rules.startsWith("You translate") -> { val to = Regex("to \"(.+?)\"").find(rules)!!.groupValues[1]; buildJsonObject { putJsonArray("texts") { Json.parseToJsonElement(ask).jsonObject.getValue("texts").jsonArray.forEach { add("${it.jsonPrimitive.content} ($to)") } } }.toString() }
        now != null && "does not work" in ask -> Json.encodeToString(mapped(now) { if ((it["type"] as? JsonPrimitive)?.content == "hologram") JsonObject(mapOf("type" to JsonPrimitive("divider"))) else it })
        now != null && "accessibility" in ask -> Json.encodeToString(mapped(now) { n -> val p = n["props"] as? JsonObject ?: return@mapped n; JsonObject(n + ("props" to JsonObject(p - "color" + (if (n["type"] == JsonPrimitive("image")) mapOf("alt" to JsonPrimitive("A cup of tea")) else emptyMap()) + (if (p["text"] == JsonPrimitive("Click here")) mapOf("text" to JsonPrimitive("See all teas")) else emptyMap())))) })
        now != null && "forget" in ask -> screen("x", text("Only this is left", "headlineSmall"))
        now != null -> { val root = now.getValue("root").jsonObject; val wish = Regex("Change it like this: ([^\n]*(?:\nAlso: [^\n]*)?)").find(ask)?.groupValues?.get(1).orEmpty().replace("\n", " "); JsonObject(now + ("root" to JsonObject(root + ("children" to JsonArray(listOf(text("Changed: $wish", "headlineSmall")) + root["children"]?.jsonArray.orEmpty()))))).toString() }
        "Write only" in ask -> { val id = Regex("Write only \"(.+?)\"").find(ask)!!.groupValues[1]; val to = Regex("\"name\"}}: (.+)\\.\n").find(ask)?.groupValues?.get(1)?.split(", ").orEmpty(); screen(id, text(Regex("- $id: (.+?)\\. ").find(ask)!!.groupValues[1], "headlineSmall"), text("The stand-in wrote this."), *to.map { opens("Open $it", it) }.toTypedArray(), opens("Back", null)) }
        picture -> screen("from-picture", text("From your picture", "headlineSmall"), buildJsonObject { put("type", "image"); putJsonObject("props") { put("url", "https://example.com/made-up.png"); put("alt", "Tea") } }, opens("Back", null))
        else -> "Here it is:\n```json\n" + screen("described", text(ask.lineSequence().first(), "headlineSmall"), opens("Go", null)) + "\n```"
    }
}
private fun mapped(e: JsonElement, work: (JsonObject) -> JsonObject): JsonElement = when (e) { is JsonArray -> JsonArray(e.map { mapped(it, work) }); is JsonObject -> work(JsonObject(e.mapValues { mapped(it.value, work) })); else -> e }
