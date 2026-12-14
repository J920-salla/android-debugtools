package io.debugtools.hosts

/**
 * Servers one tap away: a flavor's set (production, development) from the build, or a setup the tester saved
 * before ([Kind.RECENT], named by its hosts on screen).
 */
data class ServerPreset(
    val kind: Kind,
    /** The base URL of each API the preset sets; the others keep what they had. */
    val urls: Map<ApiTarget, String>,
) {
    enum class Kind { PRODUCTION, DEVELOPMENT, RECENT }

    /** True when every API the preset names calls the preset's URL now. */
    fun isActive(overrides: HostOverrides, defaults: Map<ApiTarget, String>): Boolean = urls.isNotEmpty() &&
        urls.all { (target, url) ->
            BaseUrls.normalize(overrides.activeUrl(target) ?: defaults[target].orEmpty()) == BaseUrls.normalize(url)
        }
}
