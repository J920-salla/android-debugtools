package io.debugtools.hosts

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What the tester saved. An absent or blank value means "the build's default", so a reset clears values
 * rather than writing the production URLs back, and nothing saved can be mistaken for a choice.
 *
 * [enabled] is the master switch: off, the app runs on the build's hosts and cache as if nothing were
 * saved, and the values stay for the next time it is turned on.
 */
data class HostOverrides(
    val urls: Map<ApiTarget, String> = emptyMap(),
    val cfAccessClientId: String = "",
    val cfAccessClientSecret: String = "",
    val enabled: Boolean = true,
    /** APIs whose requests skip the app's HTTP cache and always reach the server. */
    val noCache: Set<ApiTarget> = emptySet(),
    /** Single endpoints that skip the cache ([io.debugtools.requests.Endpoint.key]). */
    val noCacheEndpoints: Set<String> = emptySet(),
    /** The version name and build number the app's requests say they come from; blank means the build's. */
    val appVersion: String = "",
    val appBuild: String = "",
    /** The update check answers "update required", so the app shows its force-update sheet. */
    val forceUpdate: Boolean = false,
    /** The environment the requests carry in the app's environment header; null means the build's. */
    val environment: ApiEnvironment? = null,
    /** The platform the requests say they come from; null means the build's (Android). */
    val platform: AppPlatform? = null,
) {
    /** What was saved for [target], whether the switch is on or off: what the screen shows. */
    fun url(target: ApiTarget): String? = urls[target]?.takeIf { it.isNotBlank() }

    /** The host [target] really calls instead of its default: none while the switch is off. */
    fun activeUrl(target: ApiTarget): String? = url(target)?.takeIf { enabled }

    fun skipsCache(target: ApiTarget, endpointKey: String? = null): Boolean =
        enabled && (target in noCache || (endpointKey != null && endpointKey in noCacheEndpoints))

    /** The version name requests carry instead of the build's: none while the switch is off. */
    val activeAppVersion: String? get() = appVersion.trim().takeIf { enabled && it.isNotEmpty() }

    val activeAppBuild: String? get() = appBuild.trim().takeIf { enabled && it.isNotEmpty() }

    val activeForceUpdate: Boolean get() = enabled && forceUpdate

    /** The environment requests carry instead of the build's: none while the switch is off or it is the build's. */
    val activeEnvironment: ApiEnvironment? get() = environment?.takeIf { enabled && it != ApiEnvironment.BUILD }

    /** The platform requests claim instead of Android: none while the switch is off or it is Android. */
    val activePlatform: AppPlatform? get() = platform?.takeIf { enabled && it != AppPlatform.BUILD }

    fun with(target: ApiTarget, url: String?): HostOverrides {
        val cleaned = url?.let(BaseUrls::normalize)
        return copy(urls = if (cleaned == null) urls - target else urls + (target to cleaned))
    }

    /** True when any API host differs, which is what makes the old session meaningless. */
    fun hostsDifferFrom(other: HostOverrides): Boolean =
        (urls.keys + other.urls.keys).any { activeUrl(it) != other.activeUrl(it) }

    /**
     * True when the app must sign out and start again: another host, or another platform (the server answers
     * a platform's carts, sections and products differently, so nothing of the old one may stay).
     */
    fun sessionDiffersFrom(other: HostOverrides): Boolean =
        hostsDifferFrom(other) || activePlatform != other.activePlatform

    val isEmpty: Boolean
        get() = urls.values.all { it.isBlank() } && cfAccessClientId.isBlank() && cfAccessClientSecret.isBlank() &&
            enabled && noCache.isEmpty() && noCacheEndpoints.isEmpty() && appVersion.isBlank() && appBuild.isBlank() &&
            !forceUpdate && environment == null && platform == null
}

/** Turns what a tester typed into a base URL Retrofit would accept: a scheme and a trailing slash. */
object BaseUrls {

    /** null for blank text, so clearing a field means "back to the default". */
    fun normalize(text: String): String? {
        val trimmed = text.trim().trim('"', '\'', '`', '<', '>')
        if (trimmed.isEmpty()) return null
        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
    }

    /**
     * True for an http or https URL OkHttp can call. The interceptor drops a URL it cannot parse and sends the
     * request to the build's own server, so a broken one must not be saved.
     */
    fun isValid(url: String): Boolean = url.toHttpUrlOrNull()?.scheme in setOf("http", "https")
}
