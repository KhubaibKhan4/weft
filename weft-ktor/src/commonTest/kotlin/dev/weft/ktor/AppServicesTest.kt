package dev.weft.ktor

import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class AppServicesTest {
    @Test fun retriesWithTheSameTokenAndNoExceptionMessage() = runTest {
        val events = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/app/config") {
                assertEquals("Android",request.url.parameters["platform"])
                assertEquals("9",request.url.parameters["build"])
                respond("""{"version":5,"values":{}}""")
            } else {
                assertEquals("1",request.headers["Weft-App"])
                events.add(request.body.toByteArray().decodeToString())
                if (events.size == 1) respondError(HttpStatusCode.ServiceUnavailable) else respond("""{"accepted":true}""")
            }
        })
        val app = WeftAppClient(client,"https://example.test/app/","Android",9)
        assertTrue(app.report(IllegalStateException("private"),false,"shop",1))
        assertEquals(2,events.size)
        assertEquals(events[0],events[1])
        assertFalse(events.first().contains("private"))
        assertEquals(5,app.configuration().getValue("version").jsonPrimitive.int)
        client.close()
    }
}
