package io.debugtools.requests

/** One request the app made and what came back, as the tools show and share it. */
data class LoggedExchange(
    val id: Long,
    val startedAt: Long,
    val method: String,
    val url: String,
    /** The URL's path, what a mock matches on: hosts change with the tools, the path does not. */
    val path: String,
    /** The headers that went out, the app's auth and header interceptors included. */
    val requestHeaders: List<Pair<String, String>>,
    val requestBody: String?,
    val code: Int?,
    val responseHeaders: List<Pair<String, String>> = emptyList(),
    val responseBody: String? = null,
    val responseContentType: String? = null,
    val tookMs: Long = 0,
    val fromCache: Boolean = false,
    val mocked: Boolean = false,
    val error: String? = null,
    /** The API and endpoint the request belongs to; null for a URL outside the tools' APIs. */
    val endpoint: Endpoint? = null,
    /** Set when one of the app's WebViews made the request, not OkHttp: what the WebView said about it. */
    val webView: WebViewInfo? = null,
    /** The screen visit it was made in ([io.debugtools.cases.ScreenLog]); null before any screen showed. */
    val visitId: Long? = null,
    /** A use case answered it with a saved response. */
    val replayed: Boolean = false,
) {
    val kind: RequestKind get() = endpoint?.kind ?: RequestKind.of(path)

    val mockKey: String get() = ResponseMock.keyOf(method, path)
}
