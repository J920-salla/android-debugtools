package io.debugtools.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.debugtools.events.EventLog
import io.debugtools.events.EventSource
import io.debugtools.events.LoggedEvent

data class EventsState(
    val entries: List<LoggedEvent> = emptyList(),
    val query: String = "",
    val selectedId: Long? = null,
) {
    /** The events whose name, properties or page hold the search text, case ignored; "webview" finds the pages' events. */
    val shownEntries: List<LoggedEvent>
        get() {
            val text = query.trim().lowercase()
            if (text.isEmpty()) return entries
            return entries.filter { event ->
                text in event.name.lowercase() ||
                    text in event.properties.lowercase() ||
                    text in event.page.orEmpty().lowercase() ||
                    (event.source == EventSource.WEBVIEW && text in WEBVIEW_WORD)
            }
        }

    val selected: LoggedEvent? get() = entries.firstOrNull { it.id == selectedId }
}

private const val WEBVIEW_WORD = "webview"

sealed interface EventsIntent {
    data class Search(val query: String) : EventsIntent
    data class Select(val id: Long) : EventsIntent
    data object CloseDetail : EventsIntent
    data object ClearLog : EventsIntent
}

/** The analytics events the app sent in this run, live, with a search over names and values. */
class EventsViewModel(private val log: EventLog) : ViewModel() {

    private val _state = MutableStateFlow(EventsState(entries = log.entries.value))
    val state: StateFlow<EventsState> = _state.asStateFlow()

    init {
        viewModelScope.launch { log.entries.collect { entries -> _state.update { it.copy(entries = entries) } } }
    }

    fun doIntent(intent: EventsIntent) {
        when (intent) {
            is EventsIntent.Search -> _state.update { it.copy(query = intent.query) }
            is EventsIntent.Select -> _state.update { it.copy(selectedId = intent.id) }
            EventsIntent.CloseDetail -> _state.update { it.copy(selectedId = null) }
            EventsIntent.ClearLog -> {
                log.clear()
                _state.update { it.copy(selectedId = null) }
            }
        }
    }
}
