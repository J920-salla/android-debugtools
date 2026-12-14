package io.debugtools.cases

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The use case being shown. Opening a case arms it: its responses answer the requests that match them
 * while the app goes to the case's screen and while that screen stays on top. The first other screen ends it, so
 * the same screen opened the normal way gets the server's answers. A case whose screen never shows ends after
 * [timeoutMs].
 *
 * A case whose screen has no link is armed by hand ([open] with `manual`): it waits, answering nothing, while the
 * tester goes to the screen through the app, and starts when that screen shows. It waits until then or [stop].
 *
 * Only what the screen asked for is frozen: an action on it (add to cart, follow a store) goes to the server, so
 * what follows may not match the frozen screen.
 */
class CaseReplay(private val clock: () -> Long = System::currentTimeMillis, private val timeoutMs: Long = TIMEOUT_MS) {

    sealed interface State {
        data object Idle : State

        /**
         * Opened: the app is on its way to the case's screen. A [manual] case waits for the tester to open the
         * screen and answers nothing until it shows.
         */
        data class Opening(val case: SavedCase, val since: Long, val manual: Boolean = false) : State

        /** The case's screen is on top. */
        data class Showing(val case: SavedCase) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    @Synchronized
    fun open(case: SavedCase, manual: Boolean = false) {
        _state.value = State.Opening(case, clock(), manual)
    }

    @Synchronized
    fun stop() {
        _state.value = State.Idle
    }

    /** The app shows [screen]: the case's screen starts the case, any other ends it once it showed. */
    @Synchronized
    fun onScreen(screen: DebugScreen) {
        when (val state = expire(_state.value)) {
            is State.Opening -> if (screen.sameAs(state.case.screen)) _state.value = State.Showing(state.case)
            is State.Showing -> if (!screen.sameAs(state.case.screen)) _state.value = State.Idle
            State.Idle -> Unit
        }
    }

    /**
     * The case's response to a request, or null to let it go to the server. The closest match wins: the same
     * query and body, then the same query, then the same path when the case holds only one response for it.
     */
    @Synchronized
    fun answer(method: String, path: String, query: String?, body: () -> String?): CaseResponse? {
        val case = when (val state = expire(_state.value)) {
            is State.Opening -> if (state.manual) return null else state.case
            is State.Showing -> state.case
            State.Idle -> return null
        }
        val samePath = case.responses.filter { it.method.equals(method, ignoreCase = true) && it.path == path }
        if (samePath.isEmpty()) return null
        val sameQuery = samePath.filter { it.query == query }
        if (sameQuery.size > 1) {
            val sent = body()
            sameQuery.firstOrNull { it.requestBody == sent }?.let { return it }
        }
        return sameQuery.firstOrNull() ?: samePath.singleOrNull()
    }

    private fun expire(state: State): State {
        if (state is State.Opening && !state.manual && clock() - state.since > timeoutMs) {
            _state.value = State.Idle
            return State.Idle
        }
        return state
    }

    companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
