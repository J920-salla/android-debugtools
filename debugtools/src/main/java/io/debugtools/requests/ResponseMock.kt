package io.debugtools.requests

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A response the tools give in place of the server's for every request with [method] and [path], whatever
 * the host and the query. It applies from the next request on, without a restart.
 */
data class ResponseMock(
    val method: String,
    val path: String,
    val code: Int,
    val body: String,
    val contentType: String = JSON,
    val enabled: Boolean = true,
) {
    val key: String get() = keyOf(method, path)

    companion object {
        const val JSON = "application/json; charset=utf-8"

        fun keyOf(method: String, path: String) = "${method.uppercase()} $path"
    }
}

/**
 * The saved mocks, in the tools' own prefs file, served from memory. [onChange] runs after every write, so the
 * app's screen can ask again and show the new answer.
 */
class ResponseMockStore(private val prefs: SharedPreferences, private val onChange: () -> Unit = {}) {

    private val _mocks = MutableStateFlow(read())
    val mocks: StateFlow<List<ResponseMock>> = _mocks.asStateFlow()

    fun find(method: String, path: String): ResponseMock? =
        _mocks.value.firstOrNull { it.enabled && it.key == ResponseMock.keyOf(method, path) }

    fun put(mock: ResponseMock) = write(_mocks.value.filterNot { it.key == mock.key } + mock)

    fun remove(key: String) = write(_mocks.value.filterNot { it.key == key })

    fun setEnabled(key: String, enabled: Boolean) =
        write(_mocks.value.map { if (it.key == key) it.copy(enabled = enabled) else it })

    private fun write(mocks: List<ResponseMock>) {
        val array = JSONArray()
        mocks.forEach { mock ->
            array.put(
                JSONObject()
                    .put("method", mock.method)
                    .put("path", mock.path)
                    .put("code", mock.code)
                    .put("body", mock.body)
                    .put("content_type", mock.contentType)
                    .put("enabled", mock.enabled),
            )
        }
        prefs.edit(commit = true) { putString(KEY, array.toString()) }
        _mocks.value = mocks
        onChange()
    }

    private fun read(): List<ResponseMock> {
        val text = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                ResponseMock(
                    method = item.getString("method"),
                    path = item.getString("path"),
                    code = item.getInt("code"),
                    body = item.getString("body"),
                    contentType = item.optString("content_type", ResponseMock.JSON),
                    enabled = item.optBoolean("enabled", true),
                )
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY = "response_mocks"
    }
}
