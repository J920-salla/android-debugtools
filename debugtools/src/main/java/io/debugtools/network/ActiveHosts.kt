package io.debugtools.network

import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.CfAccessHosts
import io.debugtools.hosts.HostOverrides
import io.debugtools.hosts.RequestIdentity

/**
 * Everything a request needs to be rewritten: the build's base URLs, what the tester saved, and the
 * Cloudflare Access values in effect (a pasted one wins over the build's).
 */
data class ActiveHosts(
    val defaults: Map<ApiTarget, String>,
    val overrides: HostOverrides,
    val cfAccessClientId: String,
    val cfAccessClientSecret: String,
    /** The app's header and endpoint names for what the tester can change about the requests. */
    val identity: RequestIdentity = RequestIdentity(),
    /** The hosts that get the Cloudflare Access headers. */
    val cfAccessHosts: CfAccessHosts = CfAccessHosts(),
) {
    /** The base URL [target] calls now: the saved override, else the build's default. */
    fun baseUrl(target: ApiTarget): String? = overrides.activeUrl(target) ?: defaults[target]

    val hasCfAccess: Boolean get() = cfAccessClientId.isNotBlank() && cfAccessClientSecret.isNotBlank()

    /** True when a request to [host] carries the Cloudflare Access headers. */
    fun sendsCfAccessTo(host: String): Boolean = hasCfAccess && cfAccessHosts.isCfAccessHost(host)
}
