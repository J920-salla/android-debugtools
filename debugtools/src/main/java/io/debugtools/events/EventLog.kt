package io.debugtools.events

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import io.debugtools.requests.RequestKind
import java.util.concurrent.atomic.AtomicLong

/** Where an event came from: the app's analytics, or a page in one of the app's WebViews. */
enum class EventSource { APP, WEBVIEW }

/**
 * One event: its name, when, and its properties as JSON. An analytics event (personal details hidden) or a
 * WebView page's bridge event (as the page sent it), with the page it came from.
 */
data class LoggedEvent(
    val id: Long,
    val name: String,
    val timeMillis: Long,
    val properties: String,
    val source: EventSource = EventSource.APP,
    /** The WebView page that sent the event; null for the app's own events. */
    val page: String? = null,
) {
    /** What the event is about, read from its name (Product Viewed, Cart Updated), for its icon. */
    val kind: RequestKind get() = RequestKind.of(name)
}

/** The last [capacity] events of this process, newest first. Memory only: a restart starts a new log. */
class EventLog(private val capacity: Int = DEFAULT_CAPACITY, private val clock: () -> Long = System::currentTimeMillis) {

    private val ids = AtomicLong()
    private val _entries = MutableStateFlow<List<LoggedEvent>>(emptyList())
    val entries: StateFlow<List<LoggedEvent>> = _entries.asStateFlow()

    fun add(name: String, properties: String, source: EventSource = EventSource.APP, page: String? = null) {
        val event = LoggedEvent(ids.incrementAndGet(), name, clock(), properties, source, page)
        _entries.update { (listOf(event) + it).take(capacity) }
    }

    fun clear() {
        _entries.value = emptyList()
    }

    companion object {
        const val DEFAULT_CAPACITY = 300
    }
}
