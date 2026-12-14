package io.debugtools.requests

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import io.debugtools.events.EventLog
import io.debugtools.events.EventSource

/** Robolectric for Android's own org.json, which reads the bridge's data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WebViewRecorderTest {

    private var now = 1_000L
    private val log = RequestLog()
    private val events = EventLog(clock = { now })
    private val recorder = WebViewRecorder(log, events, clock = { now })
    private val page = WebViewPage(
        viewId = 7,
        openedUrl = "https://checkout.example.com/c/abc",
        pageUrl = "https://checkout.example.com/c/abc",
        userAgent = "myapp",
    )

    private fun request(
        url: String,
        method: String = "GET",
        mainFrame: Boolean = false,
        headers: Map<String, String> = emptyMap(),
    ) = WebViewRequest(method, url, headers, mainFrame = mainFrame, redirect = false, userGesture = mainFrame)

    @Test
    fun `a page and the calls it makes are logged as WebView requests, with what the WebView said`() {
        recorder.request(page, request("https://checkout.example.com/c/abc", mainFrame = true, headers = mapOf("Accept-Language" to "ar")))
        recorder.request(page, request("https://api.example.com/store/v1/cart", method = "POST", headers = mapOf("Accept" to "application/json")))

        val (call, document) = log.entries.value
        assertEquals("POST", call.method)
        assertEquals("/store/v1/cart", call.path)
        assertNull(call.code)
        assertFalse(call.webView!!.mainFrame)
        assertEquals(listOf("Accept-Language" to "ar"), document.requestHeaders)
        val info = document.webView!!
        assertTrue(info.mainFrame)
        assertTrue(info.userGesture)
        assertEquals("https://checkout.example.com/c/abc", info.openedUrl)
        assertEquals("myapp", info.userAgent)
        assertNull("a WebView request has no API of the tools", document.endpoint)
    }

    @Test
    fun `images, styles, scripts and fonts are left out, by extension or by what the request accepts`() {
        recorder.request(page, request("https://cdn.example.com/app.js"))
        recorder.request(page, request("https://cdn.example.com/theme.CSS?v=3"))
        recorder.request(page, request("https://cdn.example.com/logo.webp"))
        recorder.request(page, request("https://cdn.example.com/font", headers = mapOf("accept" to "font/woff2")))
        recorder.request(page, request("https://cdn.example.com/image", headers = mapOf("Accept" to "image/avif,image/webp")))
        recorder.request(page, request("data:text/plain,hello"))

        assertEquals(emptyList<LoggedExchange>(), log.entries.value)
    }

    @Test
    fun `a page is never left out, whatever its address ends with`() {
        recorder.request(page, request("https://store.example.com/receipt.png", mainFrame = true))

        assertEquals(1, log.entries.value.size)
    }

    @Test
    fun `a page gets its time once the WebView finished loading it, the first time only`() {
        recorder.request(page, request("https://checkout.example.com/c/abc", mainFrame = true))
        now = 1_850L
        recorder.pageFinished(page, "https://checkout.example.com/c/abc")
        now = 9_000L
        recorder.pageFinished(page, "https://checkout.example.com/c/abc")

        val entry = log.entries.value.single()
        assertEquals(850L, entry.tookMs)
        assertTrue(entry.webView!!.loaded)
    }

    @Test
    fun `a page's user agent, read only once it starts, reaches its entry when it finishes`() {
        recorder.request(page.copy(userAgent = null), request("https://checkout.example.com/c/abc", mainFrame = true))

        recorder.pageFinished(page, "https://checkout.example.com/c/abc")

        assertEquals("myapp", log.entries.value.single().webView!!.userAgent)
    }

    @Test
    fun `a page loaded in another WebView does not finish this one's`() {
        recorder.request(page, request("https://checkout.example.com/c/abc", mainFrame = true))

        recorder.pageFinished(page.copy(viewId = 8), "https://checkout.example.com/c/abc")

        assertFalse(log.entries.value.single().webView!!.loaded)
    }

    @Test
    fun `an error status lands on its request with the response headers`() {
        recorder.request(page, request("https://api.example.com/store/v1/cart", method = "POST"))
        now = 1_300L

        recorder.httpError(page, "POST", "https://api.example.com/store/v1/cart", 422, mapOf("Content-Type" to "application/json"))

        val entry = log.entries.value.single()
        assertEquals(422, entry.code)
        assertEquals(listOf("Content-Type" to "application/json"), entry.responseHeaders)
        assertEquals(300L, entry.tookMs)
    }

    @Test
    fun `a failure of a request the log left out is still logged`() {
        recorder.request(page, request("https://cdn.example.com/app.js"))

        recorder.failed(page, "GET", "https://cdn.example.com/app.js", "net::ERR_NAME_NOT_RESOLVED")

        val entry = log.entries.value.single()
        assertEquals("net::ERR_NAME_NOT_RESOLVED", entry.error)
        assertEquals("/app.js", entry.path)
        assertTrue(entry.webView != null)
    }

    @Test
    fun `a bridge event goes to the event log as a WebView event, with the page it came from`() {
        recorder.event(page.copy(pageUrl = "https://checkout.example.com/c/abc/payment"), "checkout_step", """{"step":"payment"}""")

        val event = events.entries.value.single()
        assertEquals("checkout_step", event.name)
        assertEquals("""{"step":"payment"}""", event.properties)
        assertEquals(EventSource.WEBVIEW, event.source)
        assertEquals("https://checkout.example.com/c/abc/payment", event.page)
    }

    @Test
    fun `bridge data that is not a JSON object or list is kept under data`() {
        assertEquals("""{"data":"thank-you"}""", WebViewRecorder.propertiesOf("thank-you"))
        assertEquals("""{"data":"42"}""", WebViewRecorder.propertiesOf("42"))
        assertEquals("""[1,2]""", WebViewRecorder.propertiesOf("[1,2]"))
        assertEquals("""{"data":""}""", WebViewRecorder.propertiesOf(""))
    }

    @Test
    fun `update changes only the entry it names`() {
        log.add(LoggedExchange(1, 0, "GET", "https://a/x", "/x", emptyList(), null, code = 200))
        log.add(LoggedExchange(2, 0, "GET", "https://a/y", "/y", emptyList(), null, code = 200))

        log.update(1) { it.copy(code = 500) }

        assertEquals(listOf(200, 500), log.entries.value.map { it.code })
    }

    @Test
    fun `a page's fetch call gets its status, headers and body on the request's entry`() {
        recorder.request(page, request("https://api.example.com/store/v1/cart", method = "POST", headers = mapOf("Accept" to "application/json")))

        recorder.pageCall(
            page,
            WebViewPageCall(
                method = "POST",
                url = "https://api.example.com/store/v1/cart",
                status = 200,
                requestBody = """{"qty":1}""",
                responseHeaders = mapOf("content-type" to "application/json"),
                responseBody = """{"ok":true}""",
                tookMs = 140,
            ),
        )

        val entry = log.entries.value.single()
        assertEquals(200, entry.code)
        assertEquals("""{"ok":true}""", entry.responseBody)
        assertEquals("""{"qty":1}""", entry.requestBody)
        assertEquals("application/json", entry.responseContentType)
        assertEquals(140L, entry.tookMs)
        assertTrue(entry.webView!!.captured)
        assertEquals(listOf("Accept" to "application/json"), entry.requestHeaders)
    }

    @Test
    fun `a page call the log never saw is added, and one with no answer is a failure`() {
        recorder.pageCall(page, WebViewPageCall("GET", "https://api.example.com/x", status = null, error = "TypeError: Failed to fetch", tookMs = 30))

        val entry = log.entries.value.single()
        assertNull(entry.code)
        assertEquals("TypeError: Failed to fetch", entry.error)
        assertEquals("/x", entry.path)
    }
}
