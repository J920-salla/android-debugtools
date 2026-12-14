package io.debugtools.hosts

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Turns whatever a tester pasted into the base URLs of the app's APIs that have a [BetaHost].
 *
 * It accepts one URL or several in any order (spaces or new lines between them), a `<prefix><hash>` fragment
 * (`web-<hash>`, `api-<hash>`), or a bare beta hash. Words it does not recognise are skipped, so a pasted
 * message with other text in it still works.
 *
 * The beta builds of different APIs use hashes of the same shape, so a bare hash says nothing about which API it
 * is: it comes back as [Parsed.ambiguousHash] for the screen to ask about, never guessed.
 */
class BetaUrlParser(targets: List<ApiTarget>) {

    data class Parsed(
        val urls: Map<ApiTarget, String> = emptyMap(),
        val ambiguousHash: String? = null,
    ) {
        val isEmpty: Boolean get() = urls.isEmpty() && ambiguousHash == null
    }

    /** The APIs a bare hash can stand for, in the app's order: the screen asks which one it is. */
    val hashTargets: List<ApiTarget> = targets.filter { it.beta != null }

    /** Every host prefix with its API, longest first so `api-v2-` is never read as the shorter `api-`. */
    private val prefixes: List<Pair<String, ApiTarget>> = hashTargets
        .flatMap { target -> target.beta!!.prefixes.keys.map { it.lowercase() to target } }
        .sortedByDescending { it.first.length }

    fun parse(text: String): Parsed {
        val urls = linkedMapOf<ApiTarget, String>()
        var hash: String? = null

        text.split(Regex("\\s+")).forEach { word ->
            when (val resolved = resolve(word.trim { it in TRIMMED }.trimEnd('.'))) {
                is Resolution.Url -> urls.putIfAbsent(resolved.target, resolved.url)
                is Resolution.BareHash -> if (hash == null) hash = resolved.hash
                null -> Unit
            }
        }

        return Parsed(urls = urls, ambiguousHash = hash.takeIf { urls.isEmpty() })
    }

    /** The base URL a bare [hash] stands for once the tester said which API it is; null for an API with no beta. */
    fun betaUrl(hash: String, target: ApiTarget): String? {
        val beta = target.beta ?: return null
        val (prefix, path) = beta.prefixes.entries.first()
        return "https://$prefix${hash.lowercase()}.${beta.domain}/$path"
    }

    private sealed interface Resolution {
        data class Url(val target: ApiTarget, val url: String) : Resolution
        data class BareHash(val hash: String) : Resolution
    }

    private fun resolve(word: String): Resolution? {
        if (word.isEmpty() || '@' in word) return null
        if (isHash(word)) return Resolution.BareHash(word.lowercase())

        if ('.' !in word) {
            val lower = word.lowercase()
            val (prefix, target) = prefixes.firstOrNull { lower.startsWith(it.first) } ?: return null
            val hash = lower.removePrefix(prefix)
            if (!isHash(hash)) return null
            return fromHost("$prefix$hash.${target.beta!!.domain}", scheme = "https", port = "")
        }

        val url = (if ("://" in word) word else "https://$word").toHttpUrlOrNull() ?: return null
        return fromUrl(url)
    }

    private fun fromUrl(url: HttpUrl): Resolution? {
        val port = if (url.port == HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        fromHost(url.host, url.scheme, port, segments)?.let { return it }

        val origin = "${url.scheme}://${url.host}$port/"
        for (target in hashTargets) {
            val beta = target.beta!!
            val index = beta.pathSegment?.let(segments::indexOf)?.takeIf { it >= 0 } ?: continue
            val prefix = segments.take(index + 1).joinToString("/")
            if (!beta.versioned) return Resolution.Url(target, "$origin$prefix/")
            val pastedVersion = segments.getOrNull(index + 1)?.takeIf { version.matches(it) }
            return Resolution.Url(target, "$origin$prefix/${pastedVersion ?: beta.defaultVersion}/")
        }
        return null
    }

    /**
     * A beta host says by its prefix which API it is, whatever path was pasted after it. When several APIs share
     * that prefix (`api-` for two APIs on one host), the one whose path word is in [segments] wins, else the first.
     */
    private fun fromHost(host: String, scheme: String, port: String, segments: List<String> = emptyList()): Resolution? {
        val lower = host.lowercase()
        val matches = prefixes.filter { (prefix, target) ->
            lower.startsWith(prefix) && lower.endsWith(".${target.beta!!.domain}") &&
                isHash(lower.removePrefix(prefix).substringBefore('.'))
        }
        val longest = matches.firstOrNull()?.first?.length ?: return null
        val sameLength = matches.filter { it.first.length == longest }
        val (prefix, target) = sameLength.firstOrNull { (_, target) -> target.beta!!.pathSegment in segments } ?: sameLength.first()
        val path = target.beta!!.prefixes.entries.first { it.key.lowercase() == prefix }.value
        return Resolution.Url(target, "$scheme://$lower$port/$path")
    }

    private fun isHash(text: String): Boolean =
        text.length >= MIN_HASH_LENGTH && text.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }

    private companion object {
        // The hashes are 32 hex characters today, but the length is not a contract: only require enough
        // that a path word like `v1` or `api` can never pass for one.
        const val MIN_HASH_LENGTH = 16
        val version = Regex("^v\\d+$")
        const val TRIMMED = "\"'`<>,;()[]{}"
    }
}
