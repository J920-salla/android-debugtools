package io.debugtools.cases

import org.json.JSONArray
import org.json.JSONObject
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.ResponseMock

/** One response a use case gives again, and the request it answered. */
data class CaseResponse(
    val method: String,
    val path: String,
    /** The query as sent, encoded; null when there was none. */
    val query: String? = null,
    /** The request's body as sent (a search's JSON), to tell apart two calls to the same path. */
    val requestBody: String? = null,
    val code: Int,
    val contentType: String = ResponseMock.JSON,
    val body: String,
) {
    companion object {
        /** The logged exchange as a response to give again, or null when it has no body to give. */
        fun of(exchange: LoggedExchange): CaseResponse? {
            val body = exchange.responseBody ?: return null
            val code = exchange.code ?: return null
            val query = exchange.url.substringAfter('?', "").takeIf { it.isNotEmpty() }
            return CaseResponse(
                method = exchange.method,
                path = exchange.path,
                query = query,
                requestBody = exchange.requestBody,
                code = code,
                contentType = exchange.responseContentType ?: ResponseMock.JSON,
                body = body,
            )
        }
    }
}

/**
 * A screen frozen with the responses it got: opening it goes to the same screen through its deep
 * link, and these responses answer its requests until the tester leaves it. Kept as one JSON file per case in
 * the folder the tester picked, so it survives a reinstall and another build can open it.
 */
data class SavedCase(
    val id: String,
    val name: String,
    val screen: DebugScreen,
    val savedAt: Long,
    /** The app version and build that saved it, shown beside the case. */
    val appVersion: String,
    val responses: List<CaseResponse>,
) {
    companion object {
        private const val FORMAT = 1

        fun toJson(case: SavedCase): String = JSONObject()
            .put("format", FORMAT)
            .put("id", case.id)
            .put("name", case.name)
            .put("saved_at", case.savedAt)
            .put("app_version", case.appVersion)
            .put(
                "screen",
                JSONObject()
                    .put("kind", case.screen.kind.name)
                    .put("name", case.screen.name)
                    .putOpt("detail", case.screen.detail)
                    .putOpt("link", case.screen.link),
            )
            .put(
                "responses",
                JSONArray(
                    case.responses.map { response ->
                        JSONObject()
                            .put("method", response.method)
                            .put("path", response.path)
                            .putOpt("query", response.query)
                            .putOpt("request_body", response.requestBody)
                            .put("code", response.code)
                            .put("content_type", response.contentType)
                            .put("body", response.body)
                    },
                ),
            )
            .toString(2)

        /** [cases] as one file: `{"format": 1, "cases": [...]}`, each case as its own file holds it. */
        fun toBundle(cases: List<SavedCase>): String = JSONObject()
            .put("format", FORMAT)
            .put("cases", JSONArray(cases.map { JSONObject(toJson(it)) }))
            .toString(2)

        /** Every case in [text]: a case file holds one, a "share all" file many; none when it is neither. */
        fun allFrom(text: String): List<SavedCase> {
            val bundle = runCatching { JSONObject(text).optJSONArray("cases") }.getOrNull()
                ?: return listOfNotNull(fromJson(text))
            return (0 until bundle.length()).mapNotNull { index -> bundle.optJSONObject(index)?.let { fromJson(it.toString()) } }
        }

        /** The case in [text], or null when it is not a case file this version can read. */
        fun fromJson(text: String): SavedCase? = runCatching {
            val json = JSONObject(text)
            val screen = json.getJSONObject("screen")
            val responses = json.getJSONArray("responses")
            SavedCase(
                id = json.getString("id"),
                name = json.getString("name"),
                savedAt = json.getLong("saved_at"),
                appVersion = json.optString("app_version"),
                screen = DebugScreen(
                    kind = ScreenKind.entries.firstOrNull { it.name == screen.optString("kind") } ?: ScreenKind.OTHER,
                    name = screen.getString("name"),
                    detail = screen.optStringOrNull("detail"),
                    link = screen.optStringOrNull("link"),
                ),
                responses = (0 until responses.length()).map { index ->
                    val item = responses.getJSONObject(index)
                    CaseResponse(
                        method = item.getString("method"),
                        path = item.getString("path"),
                        query = item.optStringOrNull("query"),
                        requestBody = item.optStringOrNull("request_body"),
                        code = item.getInt("code"),
                        contentType = item.optString("content_type", ResponseMock.JSON),
                        body = item.getString("body"),
                    )
                },
            )
        }.getOrNull()

        /** The text at [key]; null when the key is missing or holds null. */
        private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key)
    }
}
