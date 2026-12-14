package io.debugtools.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.debugtools.R
import io.debugtools.requests.JsonTree
import io.debugtools.requests.JsonValue
import io.debugtools.requests.PathStep
import io.debugtools.storage.PrefEntry
import io.debugtools.storage.PrefType
import io.debugtools.storage.PrefsFiles

/** A preferences file the tester can open, with how many keys it holds. */
data class PrefFile(val name: String, val keys: Int)

/** A string value that holds JSON, opened as its fields. */
data class PrefJsonEdit(
    val key: String,
    val root: JsonValue,
    /** Number fields as typed, until they read as a number. */
    val numberDrafts: Map<String, String> = emptyMap(),
) {
    val fields get() = JsonTree.leaves(root)
}

data class StorageState(
    val files: List<PrefFile> = emptyList(),
    /** The file whose keys are shown; null shows the list of files. */
    val openFile: String? = null,
    val entries: List<PrefEntry> = emptyList(),
    val query: String = "",
    /** Values typed but not written yet, by key. */
    val drafts: Map<String, String> = emptyMap(),
    val json: PrefJsonEdit? = null,
    val confirmClear: Boolean = false,
) {
    val shownEntries: List<PrefEntry>
        get() = if (query.isBlank()) entries else entries.filter { it.key.contains(query.trim(), ignoreCase = true) }
}

sealed interface StorageIntent {
    data object Load : StorageIntent
    data class OpenFile(val name: String) : StorageIntent
    data object CloseFile : StorageIntent
    data class Search(val query: String) : StorageIntent
    data class EditText(val key: String, val text: String) : StorageIntent
    data class SaveKey(val key: String) : StorageIntent
    data class SetBoolean(val key: String, val value: Boolean) : StorageIntent
    data class Delete(val key: String) : StorageIntent
    data class OpenJson(val key: String) : StorageIntent
    data class EditJsonString(val path: List<PathStep>, val text: String) : StorageIntent
    data class EditJsonNumber(val path: List<PathStep>, val label: String, val text: String) : StorageIntent
    data class EditJsonBoolean(val path: List<PathStep>, val value: Boolean) : StorageIntent
    data object SaveJson : StorageIntent
    data object CloseJson : StorageIntent
    data object AskClearFile : StorageIntent
    data object ConfirmClearFile : StorageIntent
    data object DismissClearFile : StorageIntent
}

sealed interface StorageEvent {
    data class ShowMessage(val message: Int, val arg: String? = null) : StorageEvent
}

/**
 * Browses and edits the app's own SharedPreferences files: [allowed] names them (libraries keep files of their
 * own that a tester has no use for), and a file without a key is not listed. A switch is written the moment it
 * moves; a typed value is written when the tester saves it, so the app never reads half a value.
 */
class StorageViewModel(
    private val files: PrefsFiles,
    private val allowed: List<String>? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(StorageState())
    val state: StateFlow<StorageState> = _state.asStateFlow()

    private val _events = Channel<StorageEvent>(Channel.BUFFERED)
    val events: Flow<StorageEvent> = _events.receiveAsFlow()

    fun doIntent(intent: StorageIntent) {
        when (intent) {
            StorageIntent.Load -> _state.update { it.copy(files = listFiles()) }
            is StorageIntent.OpenFile -> _state.update {
                it.copy(openFile = intent.name, entries = files.entries(intent.name), query = "", drafts = emptyMap())
            }
            StorageIntent.CloseFile -> _state.update {
                it.copy(openFile = null, entries = emptyList(), query = "", drafts = emptyMap(), json = null, files = listFiles())
            }
            is StorageIntent.Search -> _state.update { it.copy(query = intent.query) }
            is StorageIntent.EditText -> _state.update { it.copy(drafts = it.drafts + (intent.key to intent.text)) }
            is StorageIntent.SaveKey -> saveKey(intent.key)
            is StorageIntent.SetBoolean -> withOpenFile { name -> files.put(name, intent.key, intent.value) }
            is StorageIntent.Delete -> withOpenFile { name -> files.remove(name, intent.key) }
            is StorageIntent.OpenJson -> openJson(intent.key)
            is StorageIntent.EditJsonString -> updateJson { setValue(intent.path, JsonValue.Str(intent.text)) }
            is StorageIntent.EditJsonNumber -> updateJson {
                val drafts = numberDrafts + (intent.label to intent.text)
                val number = JsonTree.number(intent.text)
                if (number == null) copy(numberDrafts = drafts) else setValue(intent.path, number).copy(numberDrafts = drafts)
            }
            is StorageIntent.EditJsonBoolean -> updateJson { setValue(intent.path, JsonValue.Bool(intent.value)) }
            StorageIntent.SaveJson -> saveJson()
            StorageIntent.CloseJson -> _state.update { it.copy(json = null) }
            StorageIntent.AskClearFile -> _state.update { it.copy(confirmClear = it.openFile != null) }
            StorageIntent.ConfirmClearFile -> {
                withOpenFile { name -> files.clear(name) }
                _state.update { it.copy(confirmClear = false) }
            }
            StorageIntent.DismissClearFile -> _state.update { it.copy(confirmClear = false) }
        }
    }

    private fun listFiles(): List<PrefFile> {
        val onDisk = files.names()
        val names = allowed?.filter { it in onDisk } ?: onDisk
        return names.map { PrefFile(it, files.entries(it).size) }.filter { it.keys > 0 }
    }

    private fun saveKey(key: String) {
        val state = _state.value
        val entry = state.entries.firstOrNull { it.key == key } ?: return
        val text = state.drafts[key] ?: return
        val value = entry.type.parse(text)
        if (value == null) {
            send(StorageEvent.ShowMessage(R.string.debug_tools_storage_bad_value, entry.type.label))
            return
        }
        withOpenFile { name -> files.put(name, key, value) }
        _state.update { it.copy(drafts = it.drafts - key) }
        send(StorageEvent.ShowMessage(R.string.debug_tools_storage_saved))
    }

    private fun openJson(key: String) {
        val entry = _state.value.entries.firstOrNull { it.key == key && it.type == PrefType.STRING } ?: return
        val root = jsonOf(entry.text) ?: return
        _state.update { it.copy(json = PrefJsonEdit(key, root)) }
    }

    private fun saveJson() {
        val json = _state.value.json ?: return
        withOpenFile { name -> files.put(name, json.key, JsonTree.write(json.root, indent = 0)) }
        _state.update { it.copy(json = null) }
        send(StorageEvent.ShowMessage(R.string.debug_tools_storage_saved))
    }

    private fun PrefJsonEdit.setValue(path: List<PathStep>, value: JsonValue) = copy(root = JsonTree.set(root, path, value))

    private fun updateJson(change: PrefJsonEdit.() -> PrefJsonEdit) {
        _state.update { state -> state.copy(json = state.json?.change()) }
    }

    /** Runs [change] on the open file, then shows the file as it is now. */
    private fun withOpenFile(change: (String) -> Unit) {
        val name = _state.value.openFile ?: return
        change(name)
        _state.update { it.copy(entries = files.entries(name)) }
    }

    private fun send(event: StorageEvent) {
        viewModelScope.launch { _events.send(event) }
    }

    companion object {
        /** A string value that is a JSON object or array, opened as fields rather than as one long text. */
        fun jsonOf(text: String): JsonValue? {
            val trimmed = text.trimStart()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
            return runCatching { JsonTree.parse(text) }.getOrNull()?.takeIf { it is JsonValue.Obj || it is JsonValue.Arr }
        }
    }
}
