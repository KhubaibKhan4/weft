package dev.weft.dashboard

import dev.weft.core.*
import dev.weft.server.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import java.nio.file.Files
import kotlin.test.*

class ServicesTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private val payload = """{"event":"purchase","platform":"Android","session":"private","device":"Pixel","revenueCents":299,"token":"once","durationMs":145}"""
    private val update = """{"version":0,"entries":[
        {"kind":"flag","key":"promo","value":"true","platform":"Android","percent":100},
        {"kind":"text","key":"title","value":"hello","platform":"All","percent":100},
        {"kind":"number","key":"count","value":"5","platform":"All","percent":100},
        {"kind":"message","key":"notice","value":"news","platform":"iOS","percent":100},
        {"kind":"update","key":"update.Android","value":"upgrade","platform":"Android","percent":100,
            "latest":10,"minimum":6,"url":"https://play.google.com/store/apps/details?id=dev.weft.sample"}
    ]}"""

    @Test fun sessionsAreAnonymousAndFiltered() {
        var now = 1000000L
        val buffer = Insights { now }
        assertTrue(buffer.add("private",json(payload)))
        assertFalse(buffer.add("private",json(payload)))
        assertTrue(buffer.add("other",json(payload)))
        assertTrue(buffer.add("other",json("""{"event":"crash","code":"Render","platform":"Android"}""")))
        assertTrue(buffer.add("other",json("""{"event":"crash","code":"Render","platform":"Android"}""")))
        val result = buffer.snapshot(5, mapOf("platform" to "Android"))
        assertEquals(4L,result.long("events"))
        assertEquals(2L,result.long("sessions"))
        assertEquals(1L,result.long("crashed"))
        assertEquals(2L,result.long("crashes"))
        assertEquals(598L,result.long("revenue"))
        assertEquals(145L,result.long("p95"))
        assertFalse("private" in result.toString())
        assertEquals(0L,buffer.snapshot(5,mapOf("platform" to "iOS")).long("events"))
        assertEquals(4,result.getValue("timeline").jsonArray.sumOf { it.jsonPrimitive.int })
        now += 301000
        assertEquals(0L,buffer.snapshot(5,emptyMap()).long("events"))
    }

    @Test fun funnelCountsOrderedStepsOncePerSession() {
        val buffer = Insights()
        fun hit(session:String,name:String) {
            buffer.add(session,buildJsonObject { put("event",name) })
        }
        hit("a","tap"); hit("a","screen_view"); hit("a","purchase")
        hit("b","screen_view"); hit("b","screen_view"); hit("b","tap"); hit("b","purchase"); hit("b","purchase")
        val result = buffer.snapshot(5,emptyMap())
        assertEquals(listOf(2L,1L,1L),result.getValue("funnel").jsonArray.map { it.jsonObject.long("sessions") })
    }

    @Test fun durableEventsKeepCountsAndRetryIdentityWithoutRawKeys() {
        val dir = Files.createTempDirectory("weft-analytics")
        val file = dir.resolve("events.jsonl")
        try {
            fun restart() = DashboardWorkspace("QA").apply { persistAnalytics(file) }
            val event = json(payload)
            val first = restart()
            assertTrue(first.capture("private-session",event))
            val disk = Files.readString(file)
            assertFalse("private" in disk)
            assertFalse("once" in disk)
            val next = restart()
            assertFalse(next.capture("private-session",event))
            assertTrue(next.capture("private-session",json("""{"event":"tap","device":"Pixel"}""")))
            assertTrue(next.capture("another",event))
            val result = restart().insights.snapshot(60,mapOf("device" to "Pixel"))
            assertEquals(3L,result.long("events"))
            assertEquals(2L,result.long("sessions"))
            assertEquals(598L,result.long("revenue"))
            assertFailsWith<IllegalArgumentException> { DashboardWorkspace("Other").persistAnalytics(file) }
            Files.delete(file)
            assertEquals(503,assertFailsWith<Refused> { next.ingest("third",event) }.status)
            assertTrue(next.details().getValue("analyticsError").jsonPrimitive.boolean)
            assertTrue(next.ingest("third",event))
            assertEquals(4L,restart().insights.snapshot(60,emptyMap()).long("events"))
        } finally {
            Files.deleteIfExists(file)
            Files.deleteIfExists(dir)
        }
    }

    @Test fun expiredEventsAreRemovedWhenReopeningAnalytics() {
        val dir = Files.createTempDirectory("weft-expire")
        val file = dir.resolve("events.jsonl")
        try {
            var now = 1000L
            fun restart() = Insights { now }.apply { attach(AnalyticsLog(file,"QA")) }
            restart().add("session",json(payload))
            now += 86400001
            val restored = restart()
            assertEquals(0L,restored.snapshot(1440,emptyMap()).long("events"))
            assertFalse("Pixel" in Files.readString(file))
            assertTrue(restored.add("session",json(payload)))
        } finally {
            Files.deleteIfExists(file)
            Files.deleteIfExists(dir)
        }
    }

    @Test fun operationsSurviveRestartWithoutSessions() {
        val dir = Files.createTempDirectory("weft-ops")
        val file = dir.resolve("history.json")
        try {
            fun restart() = DashboardWorkspace("QA").apply { persistOperations(file) }
            val space = restart()
            val event = json("""{"event":"bug","code":"Layout","device":"PrivateDevice"}""")
            space.ingest("private-session", event)
            val last = space.insights.snapshot(60,emptyMap()).getValue("issues").jsonArray.single().jsonObject.long("last")
            space.insights.triage("bug/Layout","Resolved",last,0,"P1","claim","Sam")
            space.record("", "Sam", "Resolved")
            val restored = restart()
            assertEquals("Sam",restored.insights.tracked().single().jsonObject.str("owner"))
            assertEquals(409,assertFailsWith<Refused> { restored.insights.triage("bug/Layout","Open",last) }.status)
            restored.ingest("private-session",event)
            val reopened = restart().insights.tracked().single().jsonObject
            assertEquals("Open",reopened.str("status"))
            assertEquals("P1",reopened.str("priority"))
            assertFalse(Files.readString(file).contains("private",ignoreCase=true))
            assertFailsWith<IllegalArgumentException> { DashboardWorkspace("Other").persistOperations(file) }
        } finally {
            Files.deleteIfExists(file)
            Files.deleteIfExists(dir)
        }
    }

    @Test fun triageReopensOnNewReportAndRejectsStaleWrites() {
        var now = 1000L
        val buffer = Insights { now }
        val report = json("""{"event":"bug","code":"Layout"}""")
        buffer.add("one",report)
        buffer.triage("bug/Layout","Resolved",now)
        fun status() = buffer.snapshot(60,emptyMap()).getValue("issues").jsonArray.single().jsonObject.str("status")
        assertEquals("Resolved",status())
        now++
        buffer.add("two",report)
        assertEquals("Open",status())
        assertEquals(409,assertFailsWith<Refused> { buffer.triage("bug/Layout","Resolved",now - 1) }.status)
        assertFailsWith<Refused> { buffer.add("x",json("""{"event":"error","code":"with sensitive details"}""")) }
    }

    @Test fun configurationTargetsAudiencesAndPersists() {
        val path = Files.createTempDirectory("weft-test").resolve("remote.json")
        try {
            val first = DashboardWorkspace("Test").apply { persistConfiguration(path) }
            first.delivery.publish(json(update),"tester")
            val next = DashboardWorkspace("Test").apply { persistConfiguration(path) }
            fun config(platform:String,build:Long) = next.configuration("a",platform,build)
            fun required(build:Long) = config("Android",build)["update"]?.jsonObject?.get("required")?.jsonPrimitive?.boolean
            assertEquals(true,required(5))
            assertEquals(false,required(6))
            assertNull(required(10))
            assertEquals(1,config("iOS",2).getValue("messages").jsonArray.size)
            assertNull(config("iOS",1).getValue("values").jsonObject["promo"])
            assertEquals(true,config("Android",1).getValue("values").jsonObject.getValue("promo").jsonPrimitive.boolean)
            assertEquals(409,assertFailsWith<Refused> { next.delivery.publish(json(update),"other") }.status)
            assertEquals(2,next.delivery.history()["versions"]!!.jsonArray.size)
        } finally { Files.deleteIfExists(path); Files.deleteIfExists(path.parent) }
    }

    @Test fun invalidPoliciesDoNotReplaceGoodOnes() {
        val service = Delivery()
        for (bad in listOf(update.replace("play.google.com","other.example"),update.replace("\"minimum\":6","\"minimum\":12"),
            update.replace("100","101"),update.replace("promo","title"),update.replace("\"true\"","\"unknown\""))) {
            assertFailsWith<Refused> { service.publish(json(bad),"user") }
        }
        assertEquals(0L,service.resolve("one","Android",1).long("version"))
        service.publish(json(update.replace("100","0")),"user")
        assertTrue(service.resolve("one","Android",1).getValue("values").jsonObject.isEmpty())
    }

    @Test fun appAndOperatorCredentialsCannotBeExchanged() = testApplication {
        val workspace = DashboardWorkspace("Test")
        val store = MemoryScreenStore()
        routing {
            route("/app") { weftAppServices(workspace) { it.request.headers["Client"] } }
            route("/staff") { weftDashboard(workspace,SavedRollouts(store),store) {
                it.request.headers["Operator"]?.let { name -> DashboardUser(name,canRelease = name == "lead") }
            } }
        }
        suspend fun send(who:String) = client.post("/staff/api/delivery") {
            header("Weft-Dashboard","1"); header("Operator",who); setBody(update)
        }
        assertEquals(401,client.get("/staff/api/insights") { header("Client","user") }.status.value)
        assertEquals(403,send("reader").status.value)
        assertEquals(200,send("lead").status.value)
        assertEquals(401,client.get("/app/config?build=1") { header("Operator","lead") }.status.value)
        val result = client.get("/app/config?build=7&platform=Android") { header("Client","user") }.bodyAsText()
        assertContains(result,"\"required\":false")
        assertFalse("lead" in result)
        suspend fun event() = client.post("/app/events") {
            header("Client","user"); header("Weft-App","1"); setBody(payload)
        }.bodyAsText()
        assertContains(event(),"\"accepted\":true")
        assertContains(event(),"\"accepted\":false")
        val report = client.get("/staff/api/insights") { header("Operator","reader") }.bodyAsText()
        assertEquals(1L,json(report).long("events"))
        assertFalse("private" in report)
    }

    @Test fun restoreIsVersionedAndKeepsDraft() = testApplication {
        val store = MemoryScreenStore()
        val rollouts = SavedRollouts(store)
        val first = rollouts.publish(document("shop") { content { text("old") } })
        val second = rollouts.publish(document("shop") { content { text("new") } })
        store.saveDraft(ScreenDraft("shop","unfinished","writer",12L))
        routing { route("/staff") { weftDashboard(rollouts,store) { DashboardUser("editor", canRelease = it.request.headers["Release"] != null) } } }
        suspend fun restore(mayRelease:Boolean) = client.post("/staff/api/screens/shop/restore") {
            header("Weft-Dashboard","1"); if (mayRelease) header("Release","yes")
            setBody("""{"version":2,"revision":${first.revision}}""")
        }.status.value
        assertEquals(403,restore(false))
        assertEquals(200,restore(true))
        assertEquals(409,restore(true))
        val restored = store.load("shop")!!.published
        assertTrue(restored.revision > second.revision)
        assertEquals(first.root,restored.root)
        assertEquals("unfinished",store.draft("shop")!!.text)
    }
}
