package io.debugtools.requests

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import io.debugtools.events.EventLog
import io.debugtools.events.EventSource

/** The WebView a call comes from, as the app saw it at that moment. */
data class WebViewPage(
    /** Tells one WebView from another while both are alive, so a page's load is matched to its own request. */
    val viewId: Int,
    /** The URL the app opened in this WebView (the checkout, a payment page, the address form). */
    val openedUrl: String? = null,
    /** The page on screen when the call came: the opened URL, or where the page has gone since. */
    val pageUrl: String? = null,
    val userAgent: String? = null,
)

/** One request a WebView is about to make, as `WebViewClient.shouldInterceptRequest` sees it. */
data class WebViewRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val mainFrame: Boolean,
    val redirect: Boolean,
    val userGesture: Boolean,
)

/** A call a page made with `fetch` or `XMLHttpRequest`, as the page's script saw it come back. */
data class WebViewPageCall(
    val method: String,
    val url: String,
    /** Null when the call got no answer. */
    val status: Int?,
    val requestBody: String? = null,
    val responseHeaders: Map<String, String> = emptyMap(),
    val responseBody: String? = null,
    val tookMs: Long = 0,
    val error: String? = null,
)

/** What a WebView said about one request, shown on the request's page. */
data class WebViewInfo(
    val openedUrl: String?,
    val pageUrl: String?,
    val userAgent: String?,
    /** The page itself, not something the page loaded (a call, a frame's document). */
    val mainFrame: Boolean,
    val redirect: Boolean,
    val userGesture: Boolean,
    /** For a page: true once the WebView finished loading it. */
    val loaded: Boolean = false,
    /** The page's own script reported the response: status, headers and body are the page's. */
    val captured: Boolean = false,
)

/**
 * Turns what the app's WebViews report into entries of the request log and the event log.
 *
 * A WebView does not hand the app its responses. A call the page made with `fetch` or `XMLHttpRequest` gets its
 * status, headers and body from the page's own script ([pageCall], debug builds only); any other request has a status
 * only when it failed (`onReceivedHttpError`, `onReceivedError`), and a time only for a page, from its request to the
 * WebView's `onPageFinished`. Images, styles, scripts and fonts are left out: a checkout page loads dozens of them and
 * they would push the app's own requests out of the log.
 *
 * Every call may come on a WebView thread, not the main one.
 */
class WebViewRecorder(
    private val log: RequestLog,
    private val events: EventLog,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** The log id of each WebView's latest request to a URL, to find it again when its page loads or fails. */
    private val recent = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > MAX_RECENT
    }

    fun request(page: WebViewPage, request: WebViewRequest) {
        val url = request.url.toHttpUrlOrNull() ?: return
        if (!request.mainFrame && isAsset(url, request.headers)) return
        val id = log.nextId()
        log.add(
            LoggedExchange(
                id = id,
                startedAt = clock(),
                method = request.method,
                url = request.url,
                path = url.encodedPath,
                requestHeaders = request.headers.toList(),
                requestBody = null,
                code = null,
                webView = WebViewInfo(
                    openedUrl = page.openedUrl,
                    pageUrl = page.pageUrl,
                    userAgent = page.userAgent,
                    mainFrame = request.mainFrame,
                    redirect = request.redirect,
                    userGesture = request.userGesture,
                ),
            ),
        )
        synchronized(recent) { recent[key(page.viewId, request.method, request.url)] = id }
    }

    /** The WebView finished loading the page at [url]: its entry gets its time. */
    fun pageFinished(page: WebViewPage, url: String) {
        val id = idOf(page, GET, url) ?: return
        log.update(id) { entry ->
            val info = entry.webView
            if (info == null || info.loaded) {
                entry
            } else {
                // The user agent is read on the main thread, after the page's own request went out.
                entry.copy(
                    tookMs = clock() - entry.startedAt,
                    webView = info.copy(loaded = true, userAgent = info.userAgent ?: page.userAgent),
                )
            }
        }
    }

    /** The server answered [url] with an error [code]: the only status a WebView reports. */
    fun httpError(page: WebViewPage, method: String, url: String, code: Int, headers: Map<String, String>) {
        settle(page, method, url) { it.copy(code = code, responseHeaders = headers.toList()) }
    }

    /** [url] never got an answer (no connection, a TLS error, a blocked host). */
    fun failed(page: WebViewPage, method: String, url: String, description: String) {
        settle(page, method, url) { it.copy(error = description) }
    }

    /**
     * A page's `fetch` or `XMLHttpRequest` call came back: its response lands on the request's entry (logged by
     * [request]), or on a new entry when the log has none for it.
     */
    fun pageCall(page: WebViewPage, call: WebViewPageCall) {
        val contentType = call.responseHeaders.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
        val change = { entry: LoggedExchange ->
            entry.copy(
                code = call.status,
                error = if (call.status == null) call.error ?: entry.error else null,
                requestBody = call.requestBody ?: entry.requestBody,
                responseHeaders = call.responseHeaders.toList(),
                responseBody = call.responseBody,
                responseContentType = contentType,
                tookMs = call.tookMs,
                webView = entry.webView?.copy(captured = true),
            )
        }
        val id = idOf(page, call.method, call.url)
        if (id != null) {
            log.update(id, change)
            return
        }
        val parsed = call.url.toHttpUrlOrNull() ?: return
        log.add(
            change(
                LoggedExchange(
                    id = log.nextId(),
                    startedAt = clock() - call.tookMs,
                    method = call.method,
                    url = call.url,
                    path = parsed.encodedPath,
                    requestHeaders = emptyList(),
                    requestBody = null,
                    code = null,
                    webView = WebViewInfo(page.openedUrl, page.pageUrl, page.userAgent, mainFrame = false, redirect = false, userGesture = false),
                ),
            ),
        )
    }

    /** An event a WebView page sent through the app's bridge, with its data as JSON. */
    fun event(page: WebViewPage, name: String, data: String) {
        events.add(name, propertiesOf(data), EventSource.WEBVIEW, page.pageUrl ?: page.openedUrl)
    }

    private fun settle(page: WebViewPage, method: String, url: String, change: (LoggedExchange) -> LoggedExchange) {
        val id = idOf(page, method, url)
        if (id != null) {
            log.update(id) { change(it.copy(tookMs = clock() - it.startedAt)) }
            return
        }
        // An asset the log left out, or a request older than the log: the failure still shows.
        val parsed = url.toHttpUrlOrNull() ?: return
        val entry = LoggedExchange(
            id = log.nextId(),
            startedAt = clock(),
            method = method,
            url = url,
            path = parsed.encodedPath,
            requestHeaders = emptyList(),
            requestBody = null,
            code = null,
            webView = WebViewInfo(page.openedUrl, page.pageUrl, page.userAgent, mainFrame = false, redirect = false, userGesture = false),
        )
        log.add(change(entry))
    }

    private fun idOf(page: WebViewPage, method: String, url: String): Long? =
        synchronized(recent) { recent[key(page.viewId, method, url)] }

    private fun key(viewId: Int, method: String, url: String) = "$viewId $method $url"

    internal companion object {
        private const val GET = "GET"
        private const val MAX_RECENT = 300

        private val ASSET_EXTENSIONS = setOf(
            "js", "mjs", "css", "map",
            "png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico", "bmp",
            "woff", "woff2", "ttf", "otf", "eot",
            "mp4", "webm", "mp3", "m4a",
        )
        private val ASSET_ACCEPTS = listOf("image/", "text/css", "video/", "audio/", "font/")

        /** An image, a style sheet, a script, a font or a media file: what a page loads, not what it asks. */
        fun isAsset(url: HttpUrl, headers: Map<String, String>): Boolean {
            val extension = url.pathSegments.lastOrNull().orEmpty().substringAfterLast('.', "").lowercase()
            if (extension in ASSET_EXTENSIONS) return true
            val accept = headers.entries.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value.orEmpty().lowercase()
            return ASSET_ACCEPTS.any { accept.startsWith(it) }
        }

        /** The bridge's data as the event's JSON: as sent when it is an object or a list, under `data` when not. */
        fun propertiesOf(data: String): String {
            val parsed = runCatching { JsonTree.parse(data) }.getOrNull()
            if (parsed is JsonValue.Obj || parsed is JsonValue.Arr) return data
            return JsonTree.write(JsonValue.Obj(listOf("data" to JsonValue.Str(data))), indent = 0)
        }
    }
}
