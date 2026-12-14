package io.debugtools.hosts

/**
 * The setup as plain text, one `key: url` line per changed host, so a tester can share it and the next
 * one pastes it back. The Cloudflare Access values are never part of it: they are a secret.
 */
object SetupText {

    fun format(overrides: HostOverrides, targets: List<ApiTarget>): String =
        targets.mapNotNull { target -> overrides.url(target)?.let { "${target.key}: $it" } }
            .joinToString("\n")

    /**
     * The hosts named by `key: url` lines, or null when the text has none, so the caller can fall back to
     * [BetaUrlParser] for a plain pasted URL or hash.
     */
    fun parse(text: String, targets: List<ApiTarget>): Map<ApiTarget, String>? {
        val hosts = text.lines().mapNotNull { line ->
            val key = line.substringBefore(':', missingDelimiterValue = "").trim()
            val target = targets.byKey(key) ?: return@mapNotNull null
            val url = BaseUrls.normalize(line.substringAfter(':')) ?: return@mapNotNull null
            target to url
        }.toMap()
        return hosts.ifEmpty { null }
    }
}
