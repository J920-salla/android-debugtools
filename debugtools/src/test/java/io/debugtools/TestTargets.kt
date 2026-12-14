package io.debugtools

import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.BetaHost
import io.debugtools.hosts.PlatformHeaders
import io.debugtools.hosts.RequestIdentity
import io.debugtools.hosts.UpdateCheck

/** The APIs and request names the tests use: an example shop app with a store API and a content API. */
object TestTargets {
    const val BETA_DOMAIN = "beta.example.com"

    /** The domains behind Cloudflare Access in the tests. */
    val CF_ACCESS_HOSTS = io.debugtools.hosts.CfAccessHosts(listOf(".$BETA_DOMAIN"))

    val STORE = ApiTarget(
        key = "store",
        label = "Store API",
        isServer = true,
        beta = BetaHost(domain = BETA_DOMAIN, prefixes = linkedMapOf("api-" to "store/v1/", "web-" to "api/v1/"), pathSegment = "store", versioned = true),
    )
    val CONTENT = ApiTarget(
        key = "content",
        label = "Content API",
        isServer = true,
        beta = BetaHost(domain = BETA_DOMAIN, prefixes = mapOf("gist-" to ""), pathSegment = "content"),
    )
    val ALGOLIA_PROXY = ApiTarget("algolia_proxy", "Algolia proxy")
    val AI_FEED = ApiTarget("ai_feed", "AI feed")
    val RECOMMENDS = ApiTarget("recommends", "Recommendations")
    val AFFILIATES = ApiTarget("affiliates", "Affiliates")

    val ALL = listOf(STORE, CONTENT, ALGOLIA_PROXY, AI_FEED, RECOMMENDS, AFFILIATES)

    val IDENTITY = RequestIdentity(
        environmentHeader = "X-Environment",
        platform = PlatformHeaders(osHeader = "X-App-OS", sourceHeader = "X-Source", searchFilterKey = "visible_on"),
        versionHeaders = listOf("X-App-Version", "X-Platform-Version"),
        buildHeaders = listOf("X-App-Build"),
        updateCheck = UpdateCheck(
            endpointSuffix = "app-version",
            versionKey = "App-Version",
            forceUpdateBody = "{\"data\":{\"status\":\"urgent\",\"title\":null,\"message\":null}}",
        ),
    )
}
