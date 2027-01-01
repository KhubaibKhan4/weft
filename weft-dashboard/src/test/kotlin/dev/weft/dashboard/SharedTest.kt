package dev.weft.dashboard

import dev.weft.server.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import java.nio.file.Files
import kotlin.test.*

class SharedTest {
    private val store = MemoryScreenStore(); private val rollouts = SavedRollouts(store); private val workspace = DashboardWorkspace("shop")
    private val people = listOf(DashboardUser("vera"), DashboardUser("ed", canEdit = true), DashboardUser("rita", canEdit = true, canRelease = true)).associateBy { it.name }
    private val clip = """{"weft":"part","node":{"type":"card","children":[{"type":"text","props":{"text":"Tea shop"}},{"type":"text","props":{"text":"Open"}}]}}"""
    private fun make(clip: String = this.clip, version: Int = 0, name: String = "Header", more: String = "") = """{"name":"$name","version":$version,"clip":$clip$more}"""
    private val pick = ""","texts":[{"at":"/0","prop":"text","label":"Title"}]"""
    private fun screen(id: String, more: String = "") = """{"schema":1,"id":"$id","root":{"type":"column","children":[{"type":"use","props":{"template":"shared:header","with":{"title":"$id"}}}$more]}}"""

    private fun test(approval: Boolean = false, block: suspend (suspend (String, HttpMethod, String, String?) -> Pair<Int, JsonObject>) -> Unit) = testApplication {
        routing { route("/weft") { weftDashboards { Dashboard(rollouts, store, workspace = workspace, needsApproval = approval) to people.getValue(it.request.headers["User"]!!) } } }
        block { who, method, path, body -> client.request("/weft/api$path") { this.method = method; header("User", who); header("Weft-Dashboard", "1"); body?.let { setBody(it) } }.let { it.status.value to Json.parseToJsonElement(it.bodyAsText()).jsonObject } }
    }
    private fun JsonObject.names(key: String) = getValue(key).jsonArray.map { (it as? JsonPrimitive)?.content ?: it.jsonObject.getValue("id").jsonPrimitive.content }

    @Test fun oneChangeReachesEveryScreen() = test { ask ->
        assertEquals(403, ask("vera", HttpMethod.Put, "/shared/header", make()).first)
        val made = ask("ed", HttpMethod.Put, "/shared/header", make(more = pick)); assertEquals(200, made.first, made.second.toString()); assertEquals(1, made.second.getValue("parts").jsonArray.single().jsonObject.getValue("version").jsonPrimitive.int); assertEquals(409, ask("ed", HttpMethod.Put, "/shared/header", make()).first); assertEquals(409, ask("ed", HttpMethod.Put, "/shared/other", make()).first)
        for (id in listOf("a", "b", "c")) { assertEquals(200, ask("rita", HttpMethod.Put, "/screens/$id", """{"release":true,"document":${Json.parseToJsonElement(screen(id)).jsonObject.let { SharedParts.refresh(it, library()) }}}""").first) }
        // Someone is in the middle of something on c, and d was never released.
        val c = store.load("c")!!.published.encode(); ask("ed", HttpMethod.Put, "/screens/c/draft", buildJsonObject { put("text", c.replace("\"schema\"", "\"description\":\"mine\",\"schema\"").let { t -> JsonObject(Json.parseToJsonElement(t).jsonObject - "description" + ("state" to buildJsonObject { put("mine", 1) })).toString() }); put("version", 0) }.toString())
        val node = library().getValue("header").node.toString().replace("Open", "Closed")
        val (status, next) = ask("ed", HttpMethod.Put, "/shared/header", make("""{"weft":"part","node":$node}""", 1, more = ""","keep":["title"],"except":"b"""")); assertEquals(200, status, next.toString())
        assertEquals(listOf("a", "c"), next.names("changed")); assertEquals(listOf("a"), next.names("ready")); assertEquals(listOf("c"), next.names("mixed"))
        assertTrue("Closed" in store.draft("a")!!.text && "\"a\"" in store.draft("a")!!.text); assertTrue("mine" in store.draft("c")!!.text && "Closed" in store.draft("c")!!.text); assertNull(store.draft("b"))
        assertFalse("Closed" in store.load("a")!!.published.encode(), "nothing goes out by itself")
        assertEquals(403, ask("ed", HttpMethod.Post, "/shared-release", """{"screens":[{"id":"a","draft":1}]}""").first)
        val out = ask("rita", HttpMethod.Post, "/shared-release", """{"screens":[{"id":"a","draft":1},{"id":"c","draft":2}]}""").second; assertEquals(listOf("a"), out.names("released")); assertEquals(listOf("c"), out.names("left"))
        assertTrue("Closed" in store.load("a")!!.published.encode()); assertNull(store.draft("a"))
        assertEquals(409, ask("ed", HttpMethod.Put, "/shared/header", make(version = 1)).first, "an old version")
        assertEquals(200, ask("ed", HttpMethod.Put, "/shared/header", """{"name":"Top","version":2}""").first)
        val gone = ask("ed", HttpMethod.Delete, "/shared/header", """{"version":3}"""); assertEquals(200, gone.first); assertEquals(emptyList(), gone.second.names("parts")); assertTrue("Closed" in store.load("a")!!.published.encode())
    }

    @Test fun approvalStillCounts() = test(approval = true) { ask ->
        ask("ed", HttpMethod.Put, "/shared/header", make(more = pick)); rollouts.publish(dev.weft.core.Document.decode(SharedParts.refresh(Json.parseToJsonElement(screen("a")).jsonObject, library()).toString()))
        ask("ed", HttpMethod.Put, "/shared/header", make(clip.replace("Open", "Closed"), 1, more = pick))
        val out = ask("rita", HttpMethod.Post, "/shared-release", """{"screens":[{"id":"a","draft":1}]}""").second; assertEquals(listOf("a"), out.names("left")); assertTrue("approve" in out.getValue("left").toString()); assertFalse("Closed" in store.load("a")!!.published.encode())
    }

    @Test fun brokenOnesAndCirclesAreRefused() = test { ask ->
        assertEquals(400, ask("ed", HttpMethod.Put, "/shared/Header!", make()).first); assertEquals(422, ask("ed", HttpMethod.Put, "/shared/header", make("""{"weft":"part","node":{"type":"text"}}""")).first)
        assertEquals(200, ask("ed", HttpMethod.Put, "/shared/header", make()).first)
        assertEquals(200, ask("ed", HttpMethod.Put, "/shared/page", make("""{"weft":"part","node":{"type":"column","children":[{"type":"use","props":{"template":"shared:header"}}]}}""", name = "Page")).first)
        val circle = ask("ed", HttpMethod.Put, "/shared/header", make("""{"weft":"part","node":{"type":"column","children":[{"type":"use","props":{"template":"shared:page"}}]}}""", 1)); assertEquals(422, circle.first); assertTrue("itself" in circle.second.toString())
        assertEquals(409, ask("ed", HttpMethod.Delete, "/shared/header", """{"version":1}""").first)
    }

    @Test fun aFileKeepsThem() = kotlinx.coroutines.test.runTest {
        val file = Files.createTempDirectory("weft").resolve("shared.json"); val one = DashboardWorkspace("x").apply { persistShared(file) }; val part = SharedParts.pack("header", "Header", Json.parseToJsonElement(clip).jsonObject, emptyList(), emptySet(), null, "ed", 1)
        assertTrue(one.saveShared(listOf(part), 0)); assertFalse(one.saveShared(emptyList(), 0)); assertEquals(listOf(part), DashboardWorkspace("x").apply { persistShared(file) }.shared().first)
    }
    private suspend fun library() = workspace.shared().first.associateBy { it.id }
}
