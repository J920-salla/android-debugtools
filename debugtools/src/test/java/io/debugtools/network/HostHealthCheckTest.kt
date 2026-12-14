package io.debugtools.network

import io.debugtools.TestTargets
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import io.debugtools.hosts.HostOverrides

class HostHealthCheckTest {

    private val server = MockWebServer()
    private val dispatcher = StandardTestDispatcher()
    private val active = ActiveHosts(emptyMap(), HostOverrides(), "the-id", "the-secret", cfAccessHosts = TestTargets.CF_ACCESS_HOSTS)

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    private fun check(client: OkHttpClient = OkHttpClient.Builder().followRedirects(false).build()) =
        HostHealthCheck(client, dispatcher)

    @Test
    fun `an empty 404 is a sleeping beta`() = runTest(dispatcher) {
        server.enqueue(MockResponse.Builder().code(404).build())

        assertEquals(HostStatus.Asleep, check().check(server.url("/").toString(), active))
    }

    @Test
    fun `a 404 with a body is a server that answers`() = runTest(dispatcher) {
        server.enqueue(MockResponse.Builder().code(404).body("{\"status\":404}").build())

        assertEquals(HostStatus.Answers(404), check().check(server.url("/").toString(), active))
    }

    @Test
    fun `any other answer is a server that answers`() = runTest(dispatcher) {
        server.enqueue(MockResponse.Builder().code(401).body("{}").build())

        assertEquals(HostStatus.Answers(401), check().check(server.url("/").toString(), active))
    }

    @Test
    fun `a 403 or a redirect to the Cloudflare login is blocked`() = runTest(dispatcher) {
        server.enqueue(MockResponse.Builder().code(403).build())
        server.enqueue(
            MockResponse.Builder().code(302)
                .addHeader("Location", "https://example.cloudflareaccess.com/cdn-cgi/access/login")
                .build(),
        )

        assertEquals(HostStatus.Blocked, check().check(server.url("/").toString(), active))
        assertEquals(HostStatus.Blocked, check().check(server.url("/").toString(), active))
    }

    @Test
    fun `a server that is down is unreachable`() = runTest(dispatcher) {
        val url = server.url("/").toString()
        server.close()

        assertTrue(check().check(url, active) is HostStatus.Unreachable)
    }

    @Test
    fun `text that is no url is unreachable`() = runTest(dispatcher) {
        assertTrue(check().check("not a url", active) is HostStatus.Unreachable)
    }

    @Test
    fun `a host outside Cloudflare Access gets no CF headers`() = runTest(dispatcher) {
        server.enqueue(MockResponse.Builder().code(200).body("ok").build())

        check().check(server.url("/").toString(), active)

        assertNull(server.takeRequest().headers[HostRewriteInterceptor.CF_ACCESS_CLIENT_ID])
    }

    @Test
    fun `a Cloudflare Access host gets the CF headers`() = runTest(dispatcher) {
        var sent: Request? = null
        // Answers in place of the network, so the beta host need not resolve.
        val client = OkHttpClient.Builder().addInterceptor(
            Interceptor { chain ->
                sent = chain.request()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body("ok".toResponseBody())
                    .build()
            },
        ).build()

        check(client).check("https://gist-81babdbf0c1a4e6f9d2c3b4a5e6f7a8b.beta.example.com/", active)

        assertEquals("the-id", sent?.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID))
        assertEquals("the-secret", sent?.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_SECRET))
    }
}
