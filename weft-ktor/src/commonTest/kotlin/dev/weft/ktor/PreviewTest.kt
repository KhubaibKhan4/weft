package dev.weft.ktor

import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PreviewTest {
    private val secret = "abcdefghijklmnopqrstuvwxyz_-0123"

    @Test fun previewAssetsStayOnThePreviewOriginAndPath() {
        val link = PreviewLink.parse("https://weft.example.com/preview/#abcdefghijklmnopqrst")!!
        assertTrue(link.allowsImage("https://weft.example.com/preview/pictures/demo/cover.webp"))
        assertFalse(link.allowsImage("https://other.example.com/preview/pictures/demo/cover.webp"))
        assertFalse(link.allowsImage("https://weft.example.com/preview/pictures/demo/%2e%2e/cover.webp"))
        assertFalse(link.allowsImage("https://weft.example.com/preview/pictures/demo/cover.webp?url=other"))
    }

    @Test fun onlyPreviewLinksCount() {
        assertEquals("192.168.1.20", PreviewLink.parse("http://192.168.1.20:8798/preview/#$secret")!!.host)
        assertEquals("weft.example.com", PreviewLink.parse("weft://preview?link=https%3A%2F%2Fweft.example.com%2Fpreview%2F%23$secret")!!.host)
        for (bad in listOf("", "https://a.co/", "https://a.co/preview/", "https://a.co/preview/#short", "ftp://a.co/preview/#$secret", "https://a@b.co/preview/#$secret", "https://a.co/preview/?x=/preview/#$secret", "weft://preview?link=%zz", "javascript:alert(1)")) assertNull(PreviewLink.parse(bad), bad)
    }

    @Test fun distinctViewersRetryWhenBusy() = runTest {
        val viewers = mutableListOf<String>()
        val client = HttpClient(MockEngine { r ->
            viewers += r.headers["Weft-Phone"]!!
            respond("", if (viewers.size % 2 == 1) HttpStatusCode.TooManyRequests else HttpStatusCode.NotFound)
        })
        val link = PreviewLink.parse("https://weft.example.com/preview/#$secret")!!
        repeat(2) { client.previewDrafts(link).toList() }
        assertEquals(4, viewers.size)
        assertEquals(viewers[0], viewers[1])
        assertNotEquals(viewers[1], viewers[2])
        client.close()
    }

    @Test fun draftsArriveUntilTheLinkEnds() = runTest {
        fun screen(text: String) = """{\"schema\":1,\"id\":\"home\",\"root\":{\"type\":\"text\",\"props\":{\"text\":\"$text\"}}}"""
        val answers = ArrayDeque(listOf("""{"mark":"a","text":"${screen("One")}"}""" to 200, "" to 204, "" to 500, """{"mark":"b"}""" to 200, """{"mark":"c","text":"${screen("Two")}"}""" to 200, "This link has ended." to 404))
        val asked = mutableListOf<String?>(); val problems = mutableListOf<String?>()
        val client = HttpClient(MockEngine { r -> assertEquals(secret, r.headers["Weft-Preview"]); assertFalse(secret in r.url.toString()); asked += r.url.parameters["after"]; answers.removeFirst().let { (body, status) -> respond(body, HttpStatusCode.fromValue(status)) } })
        val got = client.previewDrafts(PreviewLink.parse("https://weft.example.com/preview/#$secret")!!) { problems += it.message }.toList()
        assertEquals(listOf("One", "Two"), got.map { it.root.props.getValue("text").toString().trim('"') })
        assertEquals(listOf<String?>("", "a", "a", "a", "b", "c"), asked); assertEquals(3, problems.size)
    }
}
