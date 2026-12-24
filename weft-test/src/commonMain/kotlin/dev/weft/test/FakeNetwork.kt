package dev.weft.test

import dev.weft.core.*

/**
 * Stands in for your server. Replies are matched on method and path, and the newest match wins, so a test can change
 * an answer halfway. A request nothing matches gets a 404 and fails the test, unless the test is not `strict`.
 */
public class FakeNetwork : Transport {
    private class Route(val method: String?, val pattern: List<String>, val reply: suspend (FakeRequest) -> HttpResponse)

    private val routes = mutableListOf<Route>()
    private val received = mutableListOf<HttpRequest>()
    private val unmatched = mutableListOf<HttpRequest>()

    /** Turn off to behave as if the device had no connection. */
    public var online: Boolean = true

    /** Every request that reached the server, oldest first. */
    public val requests: List<HttpRequest> get() = received.toList()

    /** Requests that no [on] matched. */
    public val unexpected: List<HttpRequest> get() = unmatched.toList()

    /** [route] is a path such as `/items/{id}`, optionally after a method: `POST /orders`. */
    public fun on(route: String, reply: suspend (FakeRequest) -> HttpResponse) {
        val method = route.substringBefore(' ', "").uppercase().ifEmpty { null }
        routes += Route(method, segments(route.substringAfter(' ')), reply)
    }

    public fun on(route: String, json: String, status: Int = 200) { on(route) { HttpResponse(status, json) } }

    /** Requests to [route], written as in [on]. */
    public fun requestsTo(route: String): List<HttpRequest> {
        val method = route.substringBefore(' ', "").uppercase().ifEmpty { null }
        val pattern = segments(route.substringAfter(' '))
        return received.filter { (method == null || it.method.uppercase() == method) && match(pattern, segments(it.url)) != null }
    }

    override suspend fun send(request: HttpRequest): HttpResponse = answer(request, null)

    override suspend fun upload(request: HttpRequest, file: PickedFile, field: String, onProgress: (Float) -> Unit): HttpResponse {
        if (online) onProgress(0.5f)
        return answer(request, file)
    }

    private suspend fun answer(request: HttpRequest, file: PickedFile?): HttpResponse {
        if (!online) throw OfflineException("The test is offline")
        received += request
        for (route in routes.asReversed().toList()) {
            if (route.method != null && route.method != request.method.uppercase()) continue
            val params = match(route.pattern, segments(request.url)) ?: continue
            return route.reply(FakeRequest(request, params, file))
        }
        unmatched += request
        return HttpResponse(404)
    }

    private fun segments(url: String): List<String> {
        val path = if ("://" in url) url.substringAfter("://").let { "/" + it.substringAfter('/', "") } else url
        return path.substringBefore('?').substringBefore('#').split('/').filter { it.isNotEmpty() }
    }

    private fun match(pattern: List<String>, path: List<String>): Map<String, String>? {
        if (pattern.size != path.size) return null
        val params = mutableMapOf<String, String>()
        pattern.zip(path).forEach { (p, s) -> if (p.startsWith("{") && p.endsWith("}")) params[p.drop(1).dropLast(1)] = s else if (p != s) return null }
        return params
    }
}

/** A request with the `{name}` parts of its path in [params]. */
public class FakeRequest(public val request: HttpRequest, public val params: Map<String, String>, /** For an upload. */ public val file: PickedFile? = null) {
    public val body: String get() = request.body.orEmpty()
}
