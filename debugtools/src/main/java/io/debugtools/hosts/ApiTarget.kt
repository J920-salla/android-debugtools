package io.debugtools.hosts

/**
 * One backend the app lets a tester move. The app makes one per base URL and passes them, with their default base
 * URLs, in [io.debugtools.DebugToolsConfig.defaults], in the order the screen lists them; each OkHttp client
 * asks [io.debugtools.DebugTools.interceptor] for the ones it serves.
 *
 * Two targets are the same when their [key]s are: the key is what the tools save, so it never changes once testers
 * have used it.
 */
class ApiTarget(
    /** The key in the prefs file, a shared setup text and an endpoint's key. Never rename it: saved setups use it. */
    val key: String,
    /** Shown on the screen as is: an API's name, the same in both languages. */
    val label: String,
    /** One of the app's main backends: listed first, under "Servers", and kept in a recent setup. */
    val isServer: Boolean = false,
    /** How a beta build of this API is named, so a pasted beta URL or hash fills this field; null when it has none. */
    val beta: BetaHost? = null,
) {
    override fun equals(other: Any?): Boolean = other is ApiTarget && other.key == key

    override fun hashCode(): Int = key.hashCode()

    override fun toString(): String = "ApiTarget($key)"
}

/**
 * How the beta builds of one API are named: `https://<prefix><hash>.<domain>/<path>`. A host with one of
 * [prefixes] is this API whatever path was pasted after it; a full URL elsewhere is this API when its path holds
 * [pathSegment].
 */
data class BetaHost(
    /** The domain the beta builds live under (`beta.example.com`). */
    val domain: String,
    /**
     * Each host prefix (`api-`, `web-`) and the path the API's base URL has on such a host (`shop/v1/`, or
     * empty for the host's root). The first is what a bare hash becomes once the tester says it is this API.
     */
    val prefixes: Map<String, String>,
    /** The path word that names this API in any URL (`shop` in `…/shop/v1/`); null when there is none. */
    val pathSegment: String? = null,
    /** A version word (`v1`) follows [pathSegment]; when the paste has none, [defaultVersion]. */
    val versioned: Boolean = false,
    val defaultVersion: String = "v1",
) {
    init {
        require(prefixes.isNotEmpty()) { "A beta host needs at least one host prefix" }
    }
}

/** The target named [key] among these, as read back from what the tools saved. */
fun Collection<ApiTarget>.byKey(key: String): ApiTarget? = firstOrNull { it.key == key }
