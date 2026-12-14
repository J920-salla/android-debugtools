package io.debugtools.requests

import okhttp3.Headers
import okhttp3.MediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.Buffer
import java.io.IOException

/** Turns an OkHttp exchange into a [LoggedExchange], reading bodies without consuming them. */
internal object ExchangeCapture {

    private const val MAX_BODY = 512L * 1024

    @Suppress("LongParameterList")
    fun of(
        id: Long,
        request: Request,
        response: Response,
        startedAt: Long,
        mocked: Boolean = false,
        endpoint: Endpoint? = null,
    ): LoggedExchange {
        // The request that reached the network carries the headers the app's own interceptors added.
        val sent = response.networkResponse?.request ?: response.cacheResponse?.request ?: request
        return LoggedExchange(
            id = id,
            startedAt = startedAt,
            method = request.method,
            url = request.url.toString(),
            path = request.url.encodedPath,
            requestHeaders = sent.headers.pairs(),
            requestBody = bodyText(request.body),
            code = response.code,
            responseHeaders = response.headers.pairs(),
            responseBody = responseText(response),
            responseContentType = response.body.contentType()?.toString(),
            tookMs = System.currentTimeMillis() - startedAt,
            fromCache = response.networkResponse == null && response.cacheResponse != null,
            mocked = mocked,
            endpoint = endpoint,
        )
    }

    fun failed(id: Long, request: Request, startedAt: Long, error: IOException, endpoint: Endpoint? = null) = LoggedExchange(
        id = id,
        startedAt = startedAt,
        method = request.method,
        url = request.url.toString(),
        path = request.url.encodedPath,
        requestHeaders = request.headers.pairs(),
        requestBody = bodyText(request.body),
        code = null,
        tookMs = System.currentTimeMillis() - startedAt,
        error = error.message ?: error.javaClass.simpleName,
        endpoint = endpoint,
    )

    private fun Headers.pairs(): List<Pair<String, String>> = map { (name, value) -> name to value }

    /** The request's body as text, read without consuming it; null when it has none or cannot be read twice. */
    fun requestBodyText(request: Request): String? = bodyText(request.body)

    private fun bodyText(body: RequestBody?): String? {
        if (body == null || body.isOneShot() || body.isDuplex()) return null
        val length = body.contentLength()
        if (!isText(body.contentType())) return "(${body.contentType()} body, $length bytes)"
        if (length > MAX_BODY) return "($length bytes, too long to show)"
        return Buffer().also(body::writeTo).readUtf8()
    }

    private fun responseText(response: Response): String? {
        val type = response.body.contentType()
        if (!isText(type) || type?.subtype == "event-stream") return null
        return response.peekBody(MAX_BODY).string()
    }

    private fun isText(type: MediaType?): Boolean {
        if (type == null) return true
        return type.type == "text" || listOf("json", "xml", "x-www-form-urlencoded", "javascript").any { it in type.subtype }
    }
}
