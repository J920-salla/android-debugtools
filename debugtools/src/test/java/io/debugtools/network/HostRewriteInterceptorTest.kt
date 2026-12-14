package io.debugtools.network

import io.debugtools.TestTargets
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import io.debugtools.hosts.ApiEnvironment
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.AppPlatform
import io.debugtools.hosts.HostOverrides

class HostRewriteInterceptorTest {

    private val defaults = mapOf(
        TestTargets.STORE to "https://api.example.com/store/v1/",
        TestTargets.CONTENT to "https://api.example.com/content/",
        TestTargets.AI_FEED to "https://api.example.com/",
        TestTargets.ALGOLIA_PROXY to "https://search.example.net/",
        TestTargets.AFFILIATES to "https://partners.example.net/partners/",
    )

    private val storeBeta = "https://web-81babdbf0c1a4e6f9d2c3b4a5e6f7a8b.beta.example.com/api/v1/"
    private val contentBeta = "https://gist-81babdbf0c1a4e6f9d2c3b4a5e6f7a8b.beta.example.com/"

    private fun active(overrides: HostOverrides = HostOverrides(), cfId: String = "", cfSecret: String = "") =
        ActiveHosts(defaults, overrides, cfId, cfSecret, TestTargets.IDENTITY, TestTargets.CF_ACCESS_HOSTS)

    private fun request(url: String) = Request.Builder().url(url).build()

    private fun interceptor(vararg targets: ApiTarget) = HostRewriteInterceptor(targets.toSet()) { null }

    @Test
    fun `with nothing saved the request is the very same object`() {
        val original = request("https://api.example.com/store/v1/cart?id=1")

        assertSame(original, interceptor(TestTargets.STORE).rewrite(original, active()))
    }

    @Test
    fun `the store base is replaced and the path and query kept`() {
        val overrides = HostOverrides().with(TestTargets.STORE, storeBeta)

        val rewritten = interceptor(TestTargets.STORE)
            .rewrite(request("https://api.example.com/store/v1/cart/latest?with=items&page=2"), active(overrides))

        assertEquals("${storeBeta}cart/latest?with=items&page=2", rewritten.url.toString())
    }

    @Test
    fun `a client only moves its own targets on a shared host`() {
        val overrides = HostOverrides().with(TestTargets.STORE, storeBeta)
        val contentRequest = request("https://api.example.com/content/v2/home")

        val rewritten = interceptor(TestTargets.CONTENT).rewrite(contentRequest, active(overrides))

        assertSame(contentRequest, rewritten)
    }

    @Test
    fun `a url outside every default base passes untouched`() {
        val overrides = HostOverrides().with(TestTargets.CONTENT, contentBeta)
        val search = request("https://mock.apidog.com/m1/457854-949744-default/search")

        assertSame(search, interceptor(TestTargets.CONTENT).rewrite(search, active(overrides)))
    }

    @Test
    fun `the Content base moves with its version in the path`() {
        val overrides = HostOverrides().with(TestTargets.CONTENT, contentBeta)

        val rewritten = interceptor(TestTargets.CONTENT)
            .rewrite(request("https://api.example.com/content/v2/home/12"), active(overrides))

        assertEquals("${contentBeta}v2/home/12", rewritten.url.toString())
    }

    @Test
    fun `a client serving two targets moves each one to its own host`() {
        val overrides = HostOverrides()
            .with(TestTargets.ALGOLIA_PROXY, "https://algolia.example.workers.dev/")
            .with(TestTargets.AFFILIATES, "https://aff.example/partners/")
        val algolia = interceptor(TestTargets.ALGOLIA_PROXY, TestTargets.AFFILIATES)

        assertEquals(
            "https://algolia.example.workers.dev/1/indexes/products/query",
            algolia.rewrite(request("https://search.example.net/1/indexes/products/query"), active(overrides)).url.toString(),
        )
        assertEquals(
            "https://aff.example/partners/links",
            algolia.rewrite(request("https://partners.example.net/partners/links"), active(overrides)).url.toString(),
        )
    }

    @Test
    fun `the longest matching default wins`() {
        val overrides = HostOverrides()
            .with(TestTargets.AI_FEED, "https://feed.example/")
            .with(TestTargets.STORE, storeBeta)

        val rewritten = interceptor(TestTargets.AI_FEED, TestTargets.STORE)
            .rewrite(request("https://api.example.com/store/v1/cart"), active(overrides))

        assertEquals("${storeBeta}cart", rewritten.url.toString())
    }

    @Test
    fun `a Cloudflare Access host gets the headers`() {
        val overrides = HostOverrides().with(TestTargets.STORE, storeBeta)

        val rewritten = interceptor(TestTargets.STORE)
            .rewrite(request("https://api.example.com/store/v1/cart"), active(overrides, "the-id", "the-secret"))

        assertEquals("the-id", rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID))
        assertEquals("the-secret", rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_SECRET))
    }

    @Test
    fun `the Cloudflare Access headers carry the names Cloudflare reads`() {
        val overrides = HostOverrides().with(TestTargets.STORE, storeBeta)

        val rewritten = interceptor(TestTargets.STORE)
            .rewrite(request("https://api.example.com/store/v1/cart"), active(overrides, "the-id", "the-secret"))

        assertEquals("the-id", rewritten.header("CF-Access-Client-Id"))
        assertEquals("the-secret", rewritten.header("CF-Access-Client-Secret"))
    }

    @Test
    fun `a CF host the build already points at gets the headers too`() {
        val original = request("${contentBeta}v1/home")

        val rewritten = interceptor(TestTargets.CONTENT).rewrite(original, active(cfId = "the-id", cfSecret = "the-secret"))

        assertEquals("the-id", rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID))
    }

    @Test
    fun `a host outside Cloudflare Access never gets the headers`() {
        val overrides = HostOverrides().with(TestTargets.STORE, "https://store.example/store/v1/")

        val rewritten = interceptor(TestTargets.STORE)
            .rewrite(request("https://api.example.com/store/v1/cart"), active(overrides, "the-id", "the-secret"))

        assertNull(rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID))
        assertNull(rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_SECRET))
    }

    @Test
    fun `a workers dev host never gets the headers, as anyone can own one`() {
        val overrides = HostOverrides().with(TestTargets.ALGOLIA_PROXY, "https://algolia.example.workers.dev/")

        val rewritten = interceptor(TestTargets.ALGOLIA_PROXY)
            .rewrite(request("https://search.example.net/1/indexes/products/query"), active(overrides, "the-id", "the-secret"))

        assertEquals("https://algolia.example.workers.dev/1/indexes/products/query", rewritten.url.toString())
        assertNull(rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID))
        assertNull(rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_SECRET))
    }

    @Test
    fun `headers the request already carries are kept`() {
        val original = Request.Builder().url("${contentBeta}v1/home")
            .header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID, "build-id")
            .header(HostRewriteInterceptor.CF_ACCESS_CLIENT_SECRET, "build-secret")
            .build()

        val rewritten = interceptor(TestTargets.CONTENT).rewrite(original, active(cfId = "pasted", cfSecret = "pasted"))

        assertEquals("build-id", rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_ID))
        assertEquals("build-secret", rewritten.header(HostRewriteInterceptor.CF_ACCESS_CLIENT_SECRET))
    }

    @Test
    fun `half of the Cloudflare values is no Cloudflare values`() {
        val original = request("${contentBeta}v1/home")

        assertSame(original, interceptor(TestTargets.CONTENT).rewrite(original, active(cfId = "only-the-id")))
    }

    @Test
    fun `a target off the cache asks the server every time, on its default host too`() {
        val rewritten = interceptor(TestTargets.STORE)
            .rewrite(request("https://api.example.com/store/v1/cart"), active(HostOverrides(noCache = setOf(TestTargets.STORE))))

        assertEquals("https://api.example.com/store/v1/cart", rewritten.url.toString())
        assertEquals(HostRewriteInterceptor.NO_CACHE, rewritten.header(HostRewriteInterceptor.CACHE_CONTROL))
    }

    @Test
    fun `only the targets off the cache skip it`() {
        val original = request("https://api.example.com/content/v2/home")
        val overrides = HostOverrides(noCache = setOf(TestTargets.STORE))

        assertSame(original, interceptor(TestTargets.CONTENT).rewrite(original, active(overrides)))
    }

    @Test
    fun `with the switch off nothing moves and the cache is used`() {
        val original = request("https://api.example.com/store/v1/cart")
        val overrides = HostOverrides(enabled = false, noCache = setOf(TestTargets.STORE)).with(TestTargets.STORE, storeBeta)

        assertSame(original, interceptor(TestTargets.STORE).rewrite(original, active(overrides)))
    }

    @Test
    fun `one endpoint off the cache leaves the API's other endpoints cached`() {
        val overrides = HostOverrides(noCacheEndpoints = setOf("content v2/products/{id}"))
        val interceptor = interceptor(TestTargets.CONTENT)

        val product = interceptor.rewrite(request("https://api.example.com/content/v2/products/42"), active(overrides))
        val home = request("https://api.example.com/content/v2/home")

        assertEquals(HostRewriteInterceptor.NO_CACHE, product.header(HostRewriteInterceptor.CACHE_CONTROL))
        assertSame(home, interceptor.rewrite(home, active(overrides)))
    }

    @Test
    fun `a saved version and build go in the app's version headers, and not while the tools are off`() {
        val overrides = HostOverrides(appVersion = "1.0.0", appBuild = "7")
        val original = request("https://api.example.com/content/v2/home")

        val rewritten = interceptor(TestTargets.CONTENT).rewrite(original, active(overrides))

        assertEquals("1.0.0", rewritten.header("X-App-Version"))
        assertEquals("1.0.0", rewritten.header("X-Platform-Version"))
        assertEquals("7", rewritten.header("X-App-Build"))
        assertSame(original, interceptor(TestTargets.CONTENT).rewrite(original, active(overrides.copy(enabled = false))))
    }

    @Test
    fun `a saved environment replaces the X-Environment header`() {
        val overrides = HostOverrides(environment = ApiEnvironment.PRODUCTION)
        val original = request("https://api.example.com/content/v2/home").newBuilder().header("X-Environment", "development").build()

        val rewritten = interceptor(TestTargets.CONTENT).rewrite(original, active(overrides))

        assertEquals("production", rewritten.header("X-Environment"))
    }

    @Test
    fun `a saved platform changes the platform headers and the search filter, body and query`() {
        val overrides = HostOverrides(platform = AppPlatform.WEB)
        val body = "{\"filters\":\"status: sale AND \\\"visible_on\\\":\\\"android\\\"\"}"
        val original = Request.Builder()
            .url("https://search.example.net/1/indexes/products/query?filters=visible_on:android")
            .header("X-App-OS", "android")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        val rewritten = interceptor(TestTargets.ALGOLIA_PROXY).rewrite(original, active(overrides))

        assertEquals("web", rewritten.header("X-App-OS"))
        assertEquals("web", rewritten.header("X-Source"))
        assertEquals("visible_on:web", rewritten.url.queryParameter("filters"))
        val sent = Buffer().also { rewritten.body!!.writeTo(it) }.readUtf8()
        assertEquals(body.replace("android", "web"), sent)
    }

    @Test
    fun `the platform rewrite keeps an encoded ampersand in another value`() {
        val overrides = HostOverrides(platform = AppPlatform.WEB)
        val original = request(
            "https://search.example.net/1/indexes/products/query?query=salt%26pepper&filters=visible_on:android%20AND%20a%3Db&page=2",
        )

        val url = interceptor(TestTargets.ALGOLIA_PROXY).rewrite(original, active(overrides)).url

        assertEquals(listOf("query", "filters", "page"), (0 until url.querySize).map(url::queryParameterName))
        assertEquals("salt&pepper", url.queryParameter("query"))
        assertEquals("visible_on:web AND a=b", url.queryParameter("filters"))
        assertEquals("2", url.queryParameter("page"))
    }

    @Test
    fun `the build's own platform and environment change nothing`() {
        val overrides = HostOverrides(environment = ApiEnvironment.DEVELOPMENT, platform = AppPlatform.ANDROID)
        val original = request("https://api.example.com/content/v2/home")

        assertSame(original, interceptor(TestTargets.CONTENT).rewrite(original, active(overrides)))
    }

    @Test
    fun `an app that names no environment or platform header gets its request untouched`() {
        val overrides = HostOverrides(environment = ApiEnvironment.PRODUCTION, platform = AppPlatform.WEB, appVersion = "9.9.9")
        val original = request("https://api.example.com/content/v2/home")

        val rewritten = interceptor(TestTargets.CONTENT).rewrite(original, ActiveHosts(defaults, overrides, "", ""))

        assertSame(original, rewritten)
    }
}
