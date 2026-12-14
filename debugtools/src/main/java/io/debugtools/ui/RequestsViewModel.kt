package io.debugtools.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.debugtools.R
import io.debugtools.requests.Curl
import io.debugtools.requests.EndpointStats
import io.debugtools.requests.JsonParseException
import io.debugtools.requests.JsonTree
import io.debugtools.requests.JsonValue
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.PathStep
import io.debugtools.requests.RequestLog
import io.debugtools.requests.ResponseMock
import io.debugtools.requests.ResponseMockStore

enum class EditorMode { FIELDS, RAW }

/** A response being written: as fields of its JSON, or as raw text. */
data class MockEditor(
    val method: String,
    val path: String,
    val code: String,
    val contentType: String,
    val mode: EditorMode,
    val raw: String,
    /** The parsed document, while the fields are shown; null when the body is not JSON. */
    val root: JsonValue?,
    /** Number fields as typed, until they read as a number. */
    val numberDrafts: Map<String, String> = emptyMap(),
    val isJson: Boolean,
) {
    val fields get() = root?.let(JsonTree::leaves).orEmpty()
}

data class RequestsState(
    val entries: List<LoggedExchange> = emptyList(),
    val mocks: List<ResponseMock> = emptyList(),
    val query: String = "",
    val selectedId: Long? = null,
    val editor: MockEditor? = null,
    /** Requests the HTTP cache answered are hidden unless the tester asks for them: they never reached a server. */
    val showCached: Boolean = false,
    /** Every endpoint called in this run, by API, with its counts. */
    val endpoints: List<EndpointStats> = emptyList(),
    /** Only the requests the app's WebViews made. */
    val webViewOnly: Boolean = false,
) {
    val shownEntries: List<LoggedExchange>
        get() {
            val text = query.trim().lowercase()
            return entries.filter { entry ->
                (showCached || !entry.fromCache) &&
                    (!webViewOnly || entry.webView != null) &&
                    (text.isEmpty() || text in searchText(entry))
            }
        }

    val cachedCount: Int get() = entries.count { it.fromCache }

    val webViewCount: Int get() = entries.count { it.webView != null }

    /** A mock answers a request of the app's own clients only: a WebView's requests never reach them. */
    fun isMocked(entry: LoggedExchange): Boolean = entry.webView == null && entry.mockKey in mockedKeys

    val selected: LoggedExchange? get() = entries.firstOrNull { it.id == selectedId }

    val mockedKeys: Set<String> get() = mocks.filter { it.enabled }.map { it.key }.toSet()
}

/** What the search reads in a request: its line and status, and "webview" for a WebView's. */
private fun searchText(entry: LoggedExchange): String =
    "${entry.method} ${entry.url} ${entry.code}${if (entry.webView != null) " webview" else ""}".lowercase()

sealed interface RequestsIntent {
    data class Search(val query: String) : RequestsIntent
    data class Select(val id: Long) : RequestsIntent
    data object CloseDetail : RequestsIntent
    data class ShareCurl(val id: Long) : RequestsIntent
    data class EditResponse(val id: Long) : RequestsIntent
    data class EditMock(val key: String) : RequestsIntent
    data class SetMode(val mode: EditorMode) : RequestsIntent
    data class EditRaw(val text: String) : RequestsIntent
    data class EditString(val path: List<PathStep>, val text: String) : RequestsIntent
    data class EditNumber(val path: List<PathStep>, val label: String, val text: String) : RequestsIntent
    data class EditBoolean(val path: List<PathStep>, val value: Boolean) : RequestsIntent
    data class EditCode(val text: String) : RequestsIntent
    data object SaveMock : RequestsIntent
    data object CloseEditor : RequestsIntent
    data class SetMockEnabled(val key: String, val enabled: Boolean) : RequestsIntent
    data class RemoveMock(val key: String) : RequestsIntent
    data object ClearLog : RequestsIntent
    data class SetShowCached(val show: Boolean) : RequestsIntent
    data class SetWebViewOnly(val only: Boolean) : RequestsIntent

    /** Copies [text]; [what] names it in the confirmation. */
    data class Copy(@StringRes val what: Int, val text: String) : RequestsIntent
}

sealed interface RequestsEvent {
    data class ShowMessage(@StringRes val message: Int, val arg: String? = null) : RequestsEvent
    data class ShareText(val text: String) : RequestsEvent
    data class CopyText(@StringRes val what: Int, val text: String) : RequestsEvent
}

/** The request log, sharing a request as cURL, and writing the responses the tools answer with. */
class RequestsViewModel(
    private val log: RequestLog,
    private val mocks: ResponseMockStore,
) : ViewModel() {

    private val _state = MutableStateFlow(
        RequestsState(
            entries = log.entries.value,
            mocks = mocks.mocks.value,
            endpoints = log.endpoints.value.values.sortedByDescending { it.calls },
        ),
    )
    val state: StateFlow<RequestsState> = _state.asStateFlow()

    private val _events = Channel<RequestsEvent>(Channel.BUFFERED)
    val events: Flow<RequestsEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(log.entries, mocks.mocks, log.endpoints) { entries, saved, endpoints ->
                Triple(entries, saved, endpoints.values.sortedByDescending { it.calls })
            }.collect { (entries, saved, endpoints) ->
                _state.update { it.copy(entries = entries, mocks = saved, endpoints = endpoints) }
            }
        }
    }

    fun doIntent(intent: RequestsIntent) {
        when (intent) {
            is RequestsIntent.Search -> _state.update { it.copy(query = intent.query) }
            is RequestsIntent.Select -> _state.update { it.copy(selectedId = intent.id) }
            RequestsIntent.CloseDetail -> _state.update { it.copy(selectedId = null) }
            is RequestsIntent.ShareCurl -> log.find(intent.id)?.let { send(RequestsEvent.ShareText(Curl.of(it))) }
            is RequestsIntent.EditResponse -> log.find(intent.id)?.takeIf { it.webView == null }?.let(::openEditor)
            is RequestsIntent.EditMock -> mocks.mocks.value.firstOrNull { it.key == intent.key }?.let { mock ->
                _state.update { it.copy(editor = editorFor(mock.method, mock.path, mock.code, mock.contentType, mock.body)) }
            }
            is RequestsIntent.SetMode -> setMode(intent.mode)
            is RequestsIntent.EditRaw -> updateEditor { copy(raw = intent.text) }
            is RequestsIntent.EditString -> updateEditor { setValue(intent.path, JsonValue.Str(intent.text)) }
            is RequestsIntent.EditNumber -> updateEditor {
                val number = JsonTree.number(intent.text)
                val drafts = numberDrafts + (intent.label to intent.text)
                if (number == null) copy(numberDrafts = drafts) else setValue(intent.path, number).copy(numberDrafts = drafts)
            }
            is RequestsIntent.EditBoolean -> updateEditor { setValue(intent.path, JsonValue.Bool(intent.value)) }
            is RequestsIntent.EditCode -> updateEditor { copy(code = intent.text.filter(Char::isDigit).take(3)) }
            RequestsIntent.SaveMock -> saveMock()
            RequestsIntent.CloseEditor -> _state.update { it.copy(editor = null) }
            is RequestsIntent.SetMockEnabled -> mocks.setEnabled(intent.key, intent.enabled)
            is RequestsIntent.RemoveMock -> {
                mocks.remove(intent.key)
                send(RequestsEvent.ShowMessage(R.string.debug_tools_mock_removed))
            }
            RequestsIntent.ClearLog -> log.clear()
            is RequestsIntent.SetShowCached -> _state.update { it.copy(showCached = intent.show) }
            is RequestsIntent.SetWebViewOnly -> _state.update { it.copy(webViewOnly = intent.only) }
            is RequestsIntent.Copy -> send(RequestsEvent.CopyText(intent.what, intent.text))
        }
    }

    private fun openEditor(exchange: LoggedExchange) {
        // A request already answered by a mock opens that mock, not the response it produced.
        val existing = mocks.mocks.value.firstOrNull { it.key == exchange.mockKey }
        val editor = if (existing != null) {
            editorFor(existing.method, existing.path, existing.code, existing.contentType, existing.body)
        } else {
            editorFor(
                method = exchange.method,
                path = exchange.path,
                code = exchange.code ?: OK,
                contentType = exchange.responseContentType ?: ResponseMock.JSON,
                body = exchange.responseBody.orEmpty(),
            )
        }
        _state.update { it.copy(editor = editor) }
    }

    private fun editorFor(method: String, path: String, code: Int, contentType: String, body: String): MockEditor {
        val root = runCatching { JsonTree.parse(body) }.getOrNull()?.takeIf { it is JsonValue.Obj || it is JsonValue.Arr }
        return MockEditor(
            method = method,
            path = path,
            code = code.toString(),
            contentType = contentType,
            mode = if (root != null) EditorMode.FIELDS else EditorMode.RAW,
            raw = root?.let { JsonTree.write(it) } ?: body,
            root = root,
            isJson = root != null,
        )
    }

    private fun setMode(mode: EditorMode) {
        val editor = _state.value.editor ?: return
        when {
            mode == editor.mode -> Unit
            mode == EditorMode.RAW -> updateEditor { copy(mode = mode, raw = root?.let { JsonTree.write(it) } ?: raw) }
            else -> try {
                val root = JsonTree.parse(editor.raw)
                updateEditor { copy(mode = mode, root = root, numberDrafts = emptyMap(), isJson = true) }
            } catch (e: JsonParseException) {
                send(RequestsEvent.ShowMessage(R.string.debug_tools_mock_bad_json, e.message))
            }
        }
    }

    private fun saveMock() {
        val editor = _state.value.editor ?: return
        val code = editor.code.toIntOrNull()?.takeIf { it in CODES }
        if (code == null) {
            send(RequestsEvent.ShowMessage(R.string.debug_tools_mock_bad_code))
            return
        }
        val body = when (editor.mode) {
            EditorMode.FIELDS -> editor.root?.let { JsonTree.write(it) } ?: editor.raw
            EditorMode.RAW -> {
                if (editor.isJson) {
                    try {
                        JsonTree.parse(editor.raw)
                    } catch (e: JsonParseException) {
                        send(RequestsEvent.ShowMessage(R.string.debug_tools_mock_bad_json, e.message))
                        return
                    }
                }
                editor.raw
            }
        }
        mocks.put(ResponseMock(editor.method, editor.path, code, body, editor.contentType))
        _state.update { it.copy(editor = null) }
        send(RequestsEvent.ShowMessage(R.string.debug_tools_mock_saved))
    }

    private fun MockEditor.setValue(path: List<PathStep>, value: JsonValue) =
        copy(root = root?.let { JsonTree.set(it, path, value) })

    private fun updateEditor(change: MockEditor.() -> MockEditor) {
        _state.update { state -> state.copy(editor = state.editor?.change()) }
    }

    private fun send(event: RequestsEvent) {
        viewModelScope.launch { _events.send(event) }
    }

    private companion object {
        const val OK = 200
        val CODES = 100..599
    }
}
