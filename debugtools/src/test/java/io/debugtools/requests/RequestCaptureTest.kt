package io.debugtools.requests

import io.debugtools.TestTargets
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import io.debugtools.cases.CaseReplay
import io.debugtools.cases.CaseResponse
import io.debugtools.cases.DebugScreen
import io.debugtools.cases.SavedCase
import io.debugtools.cases.ScreenKind
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.HostOverrides
import io.debugtools.network.ActiveHosts
import io.debugtools.network.HostRewriteInterceptor
import java.io.IOException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RequestCaptureTest {

    private val server = MockWebServer()
    private val log = RequestLog()
    private val mocks = ResponseMockStore(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("mocks", Context.MODE_PRIVATE),
    )
    private val replay = CaseReplay()
    private var toolsOn = true
    private var overrides = HostOverrides()

    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server.start()
        val base = server.url("/api/").toString()
        client = OkHttpClient.Builder()
            .addInterceptor(
                HostRewriteInterceptor(setOf(TestTargets.STORE), { mocks }, { log }, replay = { replay }) {
                    ActiveHosts(mapOf(TestTargets.STORE to base), overrides, "", "", TestTargets.IDENTITY).takeIf { toolsOn }
                },
            )
            // Stands for the app's auth interceptor, which runs after the tools'.
            .addInterceptor(Interceptor { it.proceed(it.request().newBuilder().header("Authorization", "Bearer t").build()) })
            .build()
    }

    @After
    fun tearDown() = server.close()

    private fun call(path: String, body: String? = null): Pair<Int, String> {
        val builder = Request.Builder().url(server.url(path))
        if (body != null) builder.post(body.toRequestBody("application/json".toMediaType()))
        return client.newCall(builder.build()).execute().use { it.code to it.body.string() }
    }

    @Test
    fun `an exchange is logged with the headers that really went out and both bodies`() {
        server.enqueue(MockResponse.Builder().code(201).setHeader("Content-Type", "application/json").body("""{"ok":true}""").build())

        val (code, body) = call("/api/cart?id=1", body = """{"qty":2}""")

        val logged = log.entries.value.single()
        assertEquals(201 to """{"ok":true}""", code to body)
        assertEquals("POST", logged.method)
        assertEquals("/api/cart", logged.path)
        assertEquals(201, logged.code)
        assertEquals("""{"qty":2}""", logged.requestBody)
        assertEquals("""{"ok":true}""", logged.responseBody)
        assertTrue("Authorization" to "Bearer t" in logged.requestHeaders)
        assertFalse(logged.mocked)
    }

    @Test
    fun `a saved mock answers without reaching the server, from the next request on`() {
        mocks.put(ResponseMock("GET", "/api/home", 200, """{"title":"mocked"}"""))

        val (code, body) = call("/api/home?page=2")

        assertEquals(200 to """{"title":"mocked"}""", code to body)
        assertEquals(0, server.requestCount)
        assertTrue(log.entries.value.single().mocked)
    }

    @Test
    fun `a mock switched off, or the tools switched off, lets the server answer`() {
        mocks.put(ResponseMock("GET", "/api/home", 200, "{}", enabled = false))
        server.enqueue(MockResponse.Builder().body("real").build())
        assertEquals("real", call("/api/home").second)

        mocks.setEnabled(ResponseMock.keyOf("GET", "/api/home"), true)
        toolsOn = false
        server.enqueue(MockResponse.Builder().body("real again").build())
        assertEquals("real again", call("/api/home").second)
    }

    @Test
    fun `a failed request is logged with its error and still fails`() {
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())

        val failure = runCatching { call("/api/home") }.exceptionOrNull()

        assertTrue(failure is IOException)
        val logged = log.entries.value.single()
        assertNull(logged.code)
        assertNotNull(logged.error)
    }

    @Test
    fun `the log keeps the newest requests only`() {
        val small = RequestLog(capacity = 2)
        (1..3).forEach { small.add(LoggedExchange(small.nextId(), 0, "GET", "https://x/$it", "/$it", emptyList(), null, 200)) }

        assertEquals(listOf("/3", "/2"), small.entries.value.map { it.path })
    }

    @Test
    fun `mocks survive a restart and can be removed`() {
        mocks.put(ResponseMock("POST", "/api/cart", 500, "boom", contentType = "text/plain"))

        val again = ResponseMockStore(
            ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("mocks", Context.MODE_PRIVATE),
        )
        assertEquals(500, again.find("post", "/api/cart")?.code)

        again.remove(ResponseMock.keyOf("POST", "/api/cart"))
        assertTrue(again.mocks.value.isEmpty())
    }

    @Test
    fun `a request reads as a cURL command with its headers and body`() {
        val exchange = LoggedExchange(
            id = 1,
            startedAt = 0,
            method = "POST",
            url = "https://api.example/cart?id=1",
            path = "/cart",
            requestHeaders = listOf("Authorization" to "Bearer t", "Host" to "api.example", "X-Note" to "it's"),
            requestBody = """{"qty":2}""",
            code = 200,
        )

        assertEquals(
            "curl -X POST 'https://api.example/cart?id=1' \\\n" +
                "  -H 'Authorization: Bearer t' \\\n" +
                "  -H 'X-Note: it'\\''s' \\\n" +
                "  --data-raw '{\"qty\":2}' \\\n" +
                "  --compressed",
            Curl.of(exchange),
        )
    }

    @Test
    fun `each request is logged with its endpoint, and the endpoint counts its calls`() {
        repeat(2) { server.enqueue(MockResponse.Builder().body("{}").build()) }

        call("/api/products/123?page=1")
        call("/api/products/456")

        val endpoint = log.entries.value.first().endpoint
        assertEquals(TestTargets.STORE, endpoint?.target)
        assertEquals("products/{id}", endpoint?.template)
        assertEquals(RequestKind.PRODUCT, log.entries.value.first().kind)
        assertEquals(2, log.endpoints.value.getValue("store products/{id}").calls)
    }

    @Test
    fun `with force update on, the update check answers urgent and never reaches the server`() {
        overrides = HostOverrides(forceUpdate = true)

        val (code, body) = call("/api/v1/app-version", body = """{"App-Version":"4.13.2"}""")

        assertEquals(200, code)
        assertTrue("urgent" in body)
        assertEquals(0, server.requestCount)
        assertTrue(log.entries.value.single().mocked)
    }

    @Test
    fun `a saved version replaces the build's in the update check's header and body`() {
        overrides = HostOverrides(appVersion = "1.0.0", appBuild = "7")
        server.enqueue(MockResponse.Builder().body("{}").build())

        client.newCall(
            Request.Builder()
                .url(server.url("/api/v1/app-version"))
                .header("App-Version", "4.13.2")
                .post("""{"App-OS":"android","App-Version":"4.13.2"}""".toRequestBody("application/json".toMediaType()))
                .build(),
        ).execute().close()

        val sent = server.takeRequest()
        assertEquals("1.0.0", sent.headers["App-Version"])
        assertEquals("1.0.0", sent.headers["X-App-Version"])
        assertEquals("7", sent.headers["X-App-Build"])
        assertEquals("""{"App-OS":"android","App-Version":"1.0.0"}""", sent.body?.utf8())
    }

    @Test
    fun `an opened use case answers its saved request without the server, with the tools switched off too`() {
        toolsOn = false
        val screen = DebugScreen(ScreenKind.PRODUCT, "ProductDetails", "9", "myapp://?type=products&id=9")
        replay.open(
            SavedCase(
                "c1", "Sold out", screen, 0, "4.14.0",
                listOf(CaseResponse("GET", "/api/products/9", code = 200, body = """{"sold_out":true}""")),
            ),
        )

        val body = client.newCall(Request.Builder().url(server.url("/api/products/9")).build()).execute().use { it.body.string() }

        assertEquals("""{"sold_out":true}""", body)
        assertEquals(0, server.requestCount)
        assertTrue(log.entries.value.single().replayed)

        replay.onScreen(screen)
        replay.onScreen(screen.copy(kind = ScreenKind.HOME, link = null))
        server.enqueue(MockResponse.Builder().body("live").build())
        val live = client.newCall(Request.Builder().url(server.url("/api/products/9")).build()).execute().use { it.body.string() }
        assertEquals("the same screen opened the normal way gets the server's answer", "live", live)
    }
}
