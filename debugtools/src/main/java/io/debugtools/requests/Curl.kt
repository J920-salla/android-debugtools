package io.debugtools.requests

/**
 * A request as a cURL command another person can run, with every header the app sent (auth included: the
 * tester shares it on purpose) and the body.
 */
object Curl {

    /** Headers OkHttp sets for the connection; cURL sets its own. */
    private val skipped = setOf("host", "content-length", "connection", "accept-encoding")

    fun of(exchange: LoggedExchange): String = buildString {
        append("curl")
        if (exchange.method != "GET" || exchange.requestBody != null) append(" -X ").append(exchange.method)
        append(" ").append(quote(exchange.url))
        exchange.requestHeaders
            .filterNot { (name, _) -> name.lowercase() in skipped }
            .forEach { (name, value) -> append(" \\\n  -H ").append(quote("$name: $value")) }
        exchange.requestBody?.let { append(" \\\n  --data-raw ").append(quote(it)) }
        append(" \\\n  --compressed")
    }

    /** Single quotes for the shell; a quote inside closes, escapes and reopens. */
    private fun quote(text: String) = "'" + text.replace("'", "'\\''") + "'"
}
