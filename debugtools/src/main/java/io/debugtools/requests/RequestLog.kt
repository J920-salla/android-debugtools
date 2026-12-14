package io.debugtools.requests

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** How often an endpoint was called in this run, and how often the HTTP cache answered it. */
data class EndpointStats(val endpoint: Endpoint, val calls: Int, val fromCache: Int, val lastCode: Int?)

/**
 * The last [capacity] requests of this process, newest first, and every endpoint called since the process
 * started (the log forgets old requests, the endpoints stay). Memory only: a restart starts a new log.
 */
class RequestLog(
    private val capacity: Int = DEFAULT_CAPACITY,
    /** The screen visit on top now, stamped on each request as it is added. */
    private val visit: () -> Long? = { null },
) {

    private val ids = AtomicLong()
    private val _entries = MutableStateFlow<List<LoggedExchange>>(emptyList())
    val entries: StateFlow<List<LoggedExchange>> = _entries.asStateFlow()

    private val _endpoints = MutableStateFlow<Map<String, EndpointStats>>(emptyMap())
    val endpoints: StateFlow<Map<String, EndpointStats>> = _endpoints.asStateFlow()

    fun nextId(): Long = ids.incrementAndGet()

    fun add(logged: LoggedExchange) {
        val exchange = if (logged.visitId == null) logged.copy(visitId = visit()) else logged
        _entries.update { (listOf(exchange) + it).take(capacity) }
        val endpoint = exchange.endpoint ?: return
        _endpoints.update { all ->
            val old = all[endpoint.key]
            all + (
                endpoint.key to EndpointStats(
                    endpoint = endpoint,
                    calls = (old?.calls ?: 0) + 1,
                    fromCache = (old?.fromCache ?: 0) + if (exchange.fromCache) 1 else 0,
                    lastCode = exchange.code,
                )
                )
        }
    }

    /** Replaces the entry [id] with what [transform] makes of it, if the log still holds it. */
    fun update(id: Long, transform: (LoggedExchange) -> LoggedExchange) {
        _entries.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    fun find(id: Long): LoggedExchange? = _entries.value.firstOrNull { it.id == id }

    fun clear() {
        _entries.value = emptyList()
    }

    companion object {
        const val DEFAULT_CAPACITY = 150
    }
}
