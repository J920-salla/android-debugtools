package io.debugtools.hosts

import io.debugtools.TestTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostOverridesTest {

    @Test
    fun `a typed host gets a scheme and a trailing slash`() {
        assertEquals("https://algolia.example.workers.dev/", BaseUrls.normalize(" algolia.example.workers.dev "))
        assertEquals("http://10.0.2.2:8080/v1/", BaseUrls.normalize("http://10.0.2.2:8080/v1"))
        assertNull(BaseUrls.normalize("   "))
    }

    @Test
    fun `clearing a url goes back to the default`() {
        val overrides = HostOverrides().with(TestTargets.STORE, "https://a.example/").with(TestTargets.STORE, "")

        assertNull(overrides.url(TestTargets.STORE))
        assertTrue(overrides.isEmpty)
    }

    @Test
    fun `only a host change is a change of backend`() {
        val saved = HostOverrides().with(TestTargets.CONTENT, "https://m.example/")

        assertFalse(saved.copy(cfAccessClientId = "id").hostsDifferFrom(saved))
        assertTrue(saved.with(TestTargets.AI_FEED, "https://feed.example/").hostsDifferFrom(saved))
        assertTrue(saved.with(TestTargets.CONTENT, null).hostsDifferFrom(saved))
    }

    @Test
    fun `the setup text lists the changed hosts and reads back`() {
        val overrides = HostOverrides(cfAccessClientId = "id", cfAccessClientSecret = "secret")
            .with(TestTargets.STORE, "https://s.example/store/v1/")
            .with(TestTargets.ALGOLIA_PROXY, "https://algolia.example/")

        val text = SetupText.format(overrides, TestTargets.ALL)

        assertEquals("store: https://s.example/store/v1/\nalgolia_proxy: https://algolia.example/", text)
        assertEquals(overrides.urls, SetupText.parse(text, TestTargets.ALL))
    }

    @Test
    fun `the setup text never carries the Cloudflare values`() {
        val text = SetupText.format(HostOverrides(cfAccessClientId = "the-id", cfAccessClientSecret = "the-secret"), TestTargets.ALL)

        assertFalse("the-id" in text)
        assertFalse("the-secret" in text)
    }

    @Test
    fun `text without key lines is not a setup`() {
        assertNull(SetupText.parse("https://web-81babdbf0c1a4e6f9d2c3b4a5e6f7a8b.beta.example.com/api/v1/", TestTargets.ALL))
        assertNull(SetupText.parse("unknown: https://x.example/", TestTargets.ALL))
    }

    @Test
    fun `the switch off keeps the hosts but makes none of them active`() {
        val overrides = HostOverrides(enabled = false, noCache = setOf(TestTargets.STORE))
            .with(TestTargets.STORE, "https://s.example/store/v1/")

        assertEquals("https://s.example/store/v1/", overrides.url(TestTargets.STORE))
        assertNull(overrides.activeUrl(TestTargets.STORE))
        assertFalse(overrides.skipsCache(TestTargets.STORE))
        assertFalse(overrides.isEmpty)
    }

    @Test
    fun `turning the switch on or off changes the hosts the app calls`() {
        val on = HostOverrides().with(TestTargets.CONTENT, "https://m.example/")

        assertTrue(on.copy(enabled = false).hostsDifferFrom(on))
        assertFalse(HostOverrides(enabled = false).hostsDifferFrom(HostOverrides()))
    }
}
