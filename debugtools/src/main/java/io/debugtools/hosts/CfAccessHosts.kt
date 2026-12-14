package io.debugtools.hosts

/**
 * The hosts behind Cloudflare Access. Only these get the `CF-Access-Client-*` headers, so the values never reach
 * production or a third party. The app names them by their domain suffix; give only domains the app's team owns: a shared
 * suffix such as `workers.dev` is open to anyone, and a host there would receive the token.
 */
class CfAccessHosts(suffixes: List<String> = emptyList()) {

    private val suffixes = suffixes.map { suffix -> if (suffix.startsWith(".")) suffix.lowercase() else ".${suffix.lowercase()}" }

    fun isCfAccessHost(host: String?): Boolean {
        val lower = host?.lowercase() ?: return false
        return suffixes.any { lower.endsWith(it) }
    }
}
