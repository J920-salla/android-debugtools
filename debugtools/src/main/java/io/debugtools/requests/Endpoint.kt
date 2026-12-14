package io.debugtools.requests

import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.byKey

/**
 * One endpoint of one API, as the tools group requests: the path after the API's base URL with its ids
 * replaced by `{id}` (`v2/products/{id}`), so every product page is one endpoint and the key stays the same
 * whichever host the tester points the API at.
 */
data class Endpoint(val target: ApiTarget, val template: String) {

    /** What the tools save for "this endpoint skips the cache". */
    val key: String get() = "${target.key} $template"

    val kind: RequestKind get() = RequestKind.of(template)

    companion object {
        /** [url]'s endpoint when it starts with [baseUrl], the API's default base URL; null otherwise. */
        fun of(target: ApiTarget, baseUrl: String, url: String): Endpoint? {
            if (!url.startsWith(baseUrl)) return null
            return Endpoint(target, template(url.removePrefix(baseUrl)))
        }

        /** The path without its query, with ids and hashes as `{id}`. */
        fun template(relativePath: String): String = relativePath
            .substringBefore('?')
            .substringBefore('#')
            .trim('/')
            .split('/')
            .filter { it.isNotEmpty() }
            .joinToString("/") { segment -> if (isId(segment)) ID else segment }
            .ifEmpty { "/" }

        fun fromKey(key: String, targets: Collection<ApiTarget>): Endpoint? {
            val target = targets.byKey(key.substringBefore(' ')) ?: return null
            return Endpoint(target, key.substringAfter(' ', "/"))
        }

        private fun isId(segment: String): Boolean =
            segment.all(Char::isDigit) ||
                (segment.length >= LONG_ID && segment.any(Char::isDigit) && segment.all { it.isLetterOrDigit() || it == '-' })

        private const val ID = "{id}"
        private const val LONG_ID = 16
    }
}

/** What a request is about, read from its path, so the list shows an icon a tester recognises at a glance. */
enum class RequestKind(private vararg val words: String) {
    SETTINGS("app-version", "settings", "config", "remote"),
    CART("cart", "checkout"),
    ORDER("order"),
    WISHLIST("wishlist", "favorite", "favourite"),
    WALLET("wallet", "balance"),
    NOTIFICATION("notification", "reminder"),
    COUPON("coupon"),
    OFFER("offer", "promotion", "discount", "deal", "bundle"),
    REVIEW("review", "rating"),
    SHIPPING("shipping", "shipment", "tracking"),
    GIFT("gift"),
    PRODUCT("product"),
    STORE("store", "merchant", "brand"),
    CATEGORY("categor"),
    SEARCH("search", "indexes", "queries", "recommend", "suggest", "feed"),
    HOME("home", "section", "banner", "landing"),
    LOCATION("address", "cities", "countr", "location", "geo"),
    USER("customer", "auth", "profile", "user", "login", "otp", "account", "sign in", "signup", "sign up", "logout"),
    OTHER,
    ;

    companion object {
        fun of(path: String): RequestKind {
            val lower = path.lowercase()
            return entries.firstOrNull { kind -> kind.words.any { it in lower } } ?: OTHER
        }
    }
}
