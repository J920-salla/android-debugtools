package io.debugtools.hosts

import io.debugtools.TestTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BetaUrlParserTest {

    private val parser = BetaUrlParser(TestTargets.ALL)
    private val hash = "81babdbf0c1a4e6f9d2c3b4a5e6f7a8b"

    @Test
    fun `a storefront web host keeps its api routes`() {
        val parsed = parser.parse("https://web-$hash.beta.example.com/api/v1/")

        assertEquals("https://web-$hash.beta.example.com/api/v1/", parsed.urls[TestTargets.STORE])
        assertNull(parsed.urls[TestTargets.CONTENT])
    }

    @Test
    fun `a storefront host pasted without a path gets the api routes`() {
        val parsed = parser.parse("web-$hash.beta.example.com")

        assertEquals("https://web-$hash.beta.example.com/api/v1/", parsed.urls[TestTargets.STORE])
    }

    @Test
    fun `an api host gets the store routes`() {
        val parsed = parser.parse("https://api-$hash.beta.example.com/store/v1/cart")

        assertEquals("https://api-$hash.beta.example.com/store/v1/", parsed.urls[TestTargets.STORE])
    }

    @Test
    fun `a gist host is the Content API at its root, whatever version was pasted`() {
        val parsed = parser.parse("https://gist-$hash.beta.example.com/v1/home")

        assertEquals("https://gist-$hash.beta.example.com/", parsed.urls[TestTargets.CONTENT])
        assertNull(parsed.urls[TestTargets.STORE])
    }

    @Test
    fun `a fragment without the domain is completed`() {
        assertEquals("https://gist-$hash.beta.example.com/", parser.parse("gist-$hash").urls[TestTargets.CONTENT])
        assertEquals("https://web-$hash.beta.example.com/api/v1/", parser.parse("web-$hash").urls[TestTargets.STORE])
        assertEquals("https://api-$hash.beta.example.com/store/v1/", parser.parse("api-$hash").urls[TestTargets.STORE])
    }

    @Test
    fun `both urls in one paste, in any order and with other words around them`() {
        val parsed = parser.parse(
            "content: https://gist-$hash.beta.example.com/\nstore -> \"https://web-$hash.beta.example.com/api/v1/\".",
        )

        assertEquals("https://gist-$hash.beta.example.com/", parsed.urls[TestTargets.CONTENT])
        assertEquals("https://web-$hash.beta.example.com/api/v1/", parsed.urls[TestTargets.STORE])
        assertNull(parsed.ambiguousHash)
    }

    @Test
    fun `a bare hash is not guessed`() {
        val parsed = parser.parse("  ${hash.uppercase()} ")

        assertEquals(hash, parsed.ambiguousHash)
        assertNull(parsed.urls[TestTargets.STORE])
        assertNull(parsed.urls[TestTargets.CONTENT])
    }

    @Test
    fun `a bare hash next to a url is ignored`() {
        val parsed = parser.parse("$hash https://gist-$hash.beta.example.com/")

        assertNull(parsed.ambiguousHash)
        assertEquals("https://gist-$hash.beta.example.com/", parsed.urls[TestTargets.CONTENT])
    }

    @Test
    fun `a hash becomes the beta url of the server the tester picked`() {
        assertEquals("https://api-$hash.beta.example.com/store/v1/", parser.betaUrl(hash, TestTargets.STORE))
        assertEquals("https://gist-$hash.beta.example.com/", parser.betaUrl(hash, TestTargets.CONTENT))
        assertNull(parser.betaUrl(hash, TestTargets.AI_FEED))
    }

    @Test
    fun `production urls are cut to their base`() {
        val parsed = parser.parse("https://api.example.com/store/v1/products/1 https://api.example.com/content/v2/home")

        assertEquals("https://api.example.com/store/v1/", parsed.urls[TestTargets.STORE])
        assertEquals("https://api.example.com/content/", parsed.urls[TestTargets.CONTENT])
    }

    @Test
    fun `a pasted store version is kept`() {
        assertEquals("https://api.example.com/store/v2/", parser.parse("https://api.example.com/store/v2/").urls[TestTargets.STORE])
    }

    @Test
    fun `a port is kept`() {
        assertEquals("http://10.0.2.2:8080/store/v1/", parser.parse("http://10.0.2.2:8080/store/v1/").urls[TestTargets.STORE])
    }

    @Test
    fun `words that are no server give nothing`() {
        assertTrue(parser.parse("hello v1 api store tester@example.com https://google.com/").isEmpty)
        assertTrue(parser.parse("").isEmpty)
        assertTrue(parser.parse("abc123").isEmpty)
    }

    @Test
    fun `a beta prefix on another domain is not a beta host`() {
        assertTrue(parser.parse("https://web-$hash.example.com/").isEmpty)
    }

    @Test
    fun `another app's APIs and beta prefixes come from its own targets`() {
        val merchant = ApiTarget(
            key = "merchant",
            label = "Merchant API",
            isServer = true,
            beta = BetaHost(domain = "beta.example.com", prefixes = mapOf("dash-" to "api/v2/"), pathSegment = "admin", versioned = true),
        )
        val other = BetaUrlParser(listOf(merchant, ApiTarget("cdn", "CDN")))

        assertEquals(listOf(merchant), other.hashTargets)
        assertEquals(mapOf(merchant to "https://dash-$hash.beta.example.com/api/v2/"), other.parse("dash-$hash").urls)
        assertEquals("https://api.example.com/admin/v3/", other.parse("https://api.example.com/admin/v3/orders").urls[merchant])
        assertTrue("Content's prefixes mean nothing to it", other.parse("gist-$hash").isEmpty)
    }

    @Test
    fun `two APIs on one beta host are told apart by the pasted path`() {
        val admin = ApiTarget(
            key = "admin",
            label = "Admin API",
            beta = BetaHost(domain = "example.group", prefixes = mapOf("api-" to "admin/v2/"), pathSegment = "admin", versioned = true),
        )
        val ui = ApiTarget(
            key = "ui",
            label = "UI API",
            beta = BetaHost(domain = "example.group", prefixes = mapOf("api-" to "ui/v1/"), pathSegment = "ui", versioned = true),
        )
        val parser = BetaUrlParser(listOf(admin, ui))
        val hash = "5580bac7720f86a0e4a5b94dfab6ccfc"

        assertEquals(
            mapOf(ui to "https://api-$hash.example.group/ui/v1/"),
            parser.parse("https://api-$hash.example.group/ui/v1/").urls,
        )
        assertEquals(
            mapOf(admin to "https://api-$hash.example.group/admin/v2/"),
            parser.parse("https://api-$hash.example.group/admin/v2/orders").urls,
        )
        assertEquals("the host alone names the first", mapOf(admin to "https://api-$hash.example.group/admin/v2/"), parser.parse("api-$hash").urls)
    }
}
