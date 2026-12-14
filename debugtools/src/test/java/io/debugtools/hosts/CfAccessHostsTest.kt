package io.debugtools.hosts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CfAccessHostsTest {

    @Test
    fun `by default no host gets the headers`() {
        assertFalse(CfAccessHosts().isCfAccessHost("gist-81babdbf.beta.example.com"))
    }

    @Test
    fun `only the app's domains get the headers`() {
        val hosts = CfAccessHosts(listOf(".beta.example.com"))

        assertTrue(hosts.isCfAccessHost("gist-81babdbf.beta.example.com"))
        assertFalse(hosts.isCfAccessHost("api.example.com"))
        assertFalse(hosts.isCfAccessHost("beta.example.com.evil.example"))
        assertFalse(hosts.isCfAccessHost(null))
    }

    @Test
    fun `an app names its own domains, with or without the leading dot`() {
        val hosts = CfAccessHosts(listOf(".beta.example.com", "Staging.Example.Com"))

        assertTrue(hosts.isCfAccessHost("dev.staging.example.com"))
        assertFalse("a look-alike domain is not one of them", hosts.isCfAccessHost("evilstaging.example.com"))
    }
}
