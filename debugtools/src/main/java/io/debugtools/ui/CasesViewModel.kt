package io.debugtools.ui

import android.net.Uri
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.debugtools.R
import io.debugtools.cases.CaseFiles
import io.debugtools.cases.CaseReplay
import io.debugtools.cases.CaseResponse
import io.debugtools.cases.CaseStore
import io.debugtools.cases.DebugScreen
import io.debugtools.cases.SavedCase
import io.debugtools.cases.ScreenLog
import io.debugtools.cases.ScreenVisit
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.RequestLog
import java.util.UUID

/** A screen visit and the app's own requests made during it, newest first. */
data class VisitCard(val visit: ScreenVisit, val requests: List<LoggedExchange>)

data class CasesState(
    /** The visits that made requests, newest first. */
    val visits: List<VisitCard> = emptyList(),
    /** The visit on top now. */
    val currentVisitId: Long? = null,
    val expandedId: Long? = null,
    /** The requests picked in the open visit. */
    val selected: Set<Long> = emptySet(),
    val name: String = "",
    val saved: List<SavedCase> = emptyList(),
    /** The picked folder's name; null while there is none. */
    val folder: String? = null,
    /** The case being shown now, or on its way to its screen. */
    val showingId: String? = null,
    /** The case armed by hand, waiting for the tester to open its screen. */
    val waitingId: String? = null,
    /** The case shown or waited for now, whatever the folder holds. */
    val active: SavedCase? = null,
) {
    val expanded: VisitCard? get() = visits.firstOrNull { it.visit.id == expandedId }

    val canSave: Boolean get() = name.isNotBlank() && selected.isNotEmpty() && expanded != null
}

sealed interface CasesIntent {
    data class Expand(val visitId: Long) : CasesIntent
    data class Toggle(val requestId: Long) : CasesIntent
    data class SelectAll(val all: Boolean) : CasesIntent
    data class Name(val text: String) : CasesIntent
    data object Save : CasesIntent
    data class Open(val caseId: String) : CasesIntent

    /** Ends the case being shown or waited for. */
    data object Stop : CasesIntent

    /** Sends the case's file to another app. */
    data class Share(val caseId: String) : CasesIntent

    /** Sends every saved case to another app, in one file. */
    data object ShareAll : CasesIntent

    /** Asks for case files to add to the folder. */
    data object PickImport : CasesIntent

    /** The texts of the files the tester picked to import. */
    data class Import(val texts: List<String>) : CasesIntent
    data class Delete(val caseId: String) : CasesIntent
    data object PickFolder : CasesIntent
    data class UseFolder(val files: CaseFiles) : CasesIntent
}

sealed interface CasesEvent {
    data class ShowMessage(@StringRes val message: Int) : CasesEvent

    /** A count in a message: how many cases an import added. */
    data class ShowCount(@PluralsRes val message: Int, val count: Int) : CasesEvent

    /** Share the case's file through the system's share sheet. */
    data class ShareFile(val uri: Uri, val name: String) : CasesEvent

    /** Ask the tester for case files with the system's picker. */
    data object PickFiles : CasesEvent

    /** Ask the tester for a folder with the system's picker. */
    data object PickFolder : CasesEvent

    /** Go to [screen] in the app: the case is armed already. */
    data class OpenScreen(val screen: DebugScreen) : CasesEvent

    /** A case with no link is armed: the tools close so the tester can open its screen. */
    data object OpenByHand : CasesEvent
}

/**
 * The use cases: the screens of this run with their requests, to save one as a case, and the saved
 * cases, to open one. Folder work runs on [io].
 */
class CasesViewModel(
    private val log: RequestLog,
    private val screens: ScreenLog,
    private val store: CaseStore,
    private val replay: CaseReplay,
    /** The build saving a case, written in it: "4.14.0 (205)". */
    private val appVersion: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val _state = MutableStateFlow(CasesState())
    val state: StateFlow<CasesState> = _state.asStateFlow()

    private val _events = Channel<CasesEvent>(Channel.BUFFERED)
    val events: Flow<CasesEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(log.entries, screens.visits) { entries, visits ->
                val own = entries.filter { it.webView == null }.groupBy { it.visitId }
                visits.mapNotNull { visit -> own[visit.id]?.let { VisitCard(visit, it) } } to visits.firstOrNull()?.id
            }.collect { (cards, current) -> _state.update { it.copy(visits = cards, currentVisitId = current) } }
        }
        viewModelScope.launch { store.cases.collect { cases -> _state.update { it.copy(saved = cases) } } }
        viewModelScope.launch { store.folder.collect { folder -> _state.update { it.copy(folder = folder) } } }
        viewModelScope.launch {
            replay.state.collect { replayState ->
                val showing = when (replayState) {
                    is CaseReplay.State.Opening -> replayState.case.id.takeUnless { replayState.manual }
                    is CaseReplay.State.Showing -> replayState.case.id
                    CaseReplay.State.Idle -> null
                }
                val waiting = (replayState as? CaseReplay.State.Opening)?.takeIf { it.manual }?.case?.id
                val active = when (replayState) {
                    is CaseReplay.State.Opening -> replayState.case
                    is CaseReplay.State.Showing -> replayState.case
                    CaseReplay.State.Idle -> null
                }
                _state.update { it.copy(showingId = showing, waitingId = waiting, active = active) }
            }
        }
        viewModelScope.launch { withContext(io) { store.reload() } }
    }

    fun doIntent(intent: CasesIntent) {
        when (intent) {
            is CasesIntent.Expand -> expand(intent.visitId)
            is CasesIntent.Toggle -> _state.update {
                it.copy(selected = if (intent.requestId in it.selected) it.selected - intent.requestId else it.selected + intent.requestId)
            }
            is CasesIntent.SelectAll -> _state.update { state ->
                state.copy(selected = if (intent.all) state.expanded?.requests.orEmpty().filter(::savable).map { it.id }.toSet() else emptySet())
            }
            is CasesIntent.Name -> _state.update { it.copy(name = intent.text) }
            CasesIntent.Save -> save()
            is CasesIntent.Open -> open(intent.caseId)
            CasesIntent.Stop -> replay.stop()
            is CasesIntent.Share -> share(intent.caseId)
            CasesIntent.ShareAll -> viewModelScope.launch {
                val uri = withContext(io) { store.bundleUri() }
                send(if (uri != null) CasesEvent.ShareFile(uri, store.names.bundle) else CasesEvent.ShowMessage(R.string.debug_tools_cases_share_failed))
            }
            CasesIntent.PickImport -> if (_state.value.folder == null) {
                send(CasesEvent.ShowMessage(R.string.debug_tools_cases_need_folder))
                send(CasesEvent.PickFolder)
            } else {
                send(CasesEvent.PickFiles)
            }
            is CasesIntent.Import -> import(intent.texts)
            is CasesIntent.Delete -> _state.value.saved.firstOrNull { it.id == intent.caseId }?.let { case ->
                viewModelScope.launch { withContext(io) { store.delete(case) } }
            }
            CasesIntent.PickFolder -> send(CasesEvent.PickFolder)
            is CasesIntent.UseFolder -> viewModelScope.launch { withContext(io) { store.useFolder(intent.files) } }
        }
    }

    private fun expand(visitId: Long) {
        _state.update { state ->
            if (state.expandedId == visitId) {
                state.copy(expandedId = null, selected = emptySet(), name = "")
            } else {
                val card = state.visits.firstOrNull { it.visit.id == visitId }
                state.copy(
                    expandedId = visitId,
                    // The screen's own answers are picked at first; failed calls and empty answers are left to the tester.
                    selected = card?.requests.orEmpty().filter { savable(it) && it.code in OK_CODES }.map { it.id }.toSet(),
                    name = card?.visit?.screen?.detail.orEmpty(),
                )
            }
        }
    }

    private fun save() {
        val state = _state.value
        val card = state.expanded ?: return
        if (!state.canSave) return
        if (state.folder == null) {
            send(CasesEvent.ShowMessage(R.string.debug_tools_cases_need_folder))
            send(CasesEvent.PickFolder)
            return
        }
        val responses = card.requests.filter { it.id in state.selected }.reversed().mapNotNull(CaseResponse::of)
        val case = SavedCase(newId(), state.name.trim(), card.visit.screen, clock(), appVersion, responses)
        viewModelScope.launch {
            val saved = withContext(io) { store.save(case) }
            if (saved) _state.update { it.copy(expandedId = null, selected = emptySet(), name = "") }
            send(CasesEvent.ShowMessage(if (saved) R.string.debug_tools_cases_saved_message else R.string.debug_tools_cases_save_failed))
        }
    }

    private fun open(caseId: String) {
        val case = _state.value.saved.firstOrNull { it.id == caseId } ?: return
        if (case.screen.canOpen) {
            replay.open(case)
            send(CasesEvent.OpenScreen(case.screen))
        } else {
            // No link reaches this screen: the case waits for the tester to open it through the app.
            replay.open(case, manual = true)
            send(CasesEvent.OpenByHand)
        }
    }

    private fun share(caseId: String) {
        val case = _state.value.saved.firstOrNull { it.id == caseId } ?: return
        viewModelScope.launch {
            val uri = withContext(io) { store.uriOf(case) }
            send(if (uri != null) CasesEvent.ShareFile(uri, case.name) else CasesEvent.ShowMessage(R.string.debug_tools_cases_share_failed))
        }
    }

    private fun import(texts: List<String>) {
        viewModelScope.launch {
            val result = withContext(io) { store.import(texts) }
            when {
                result == null -> send(CasesEvent.ShowMessage(R.string.debug_tools_cases_need_folder))
                result.saved == 0 -> send(CasesEvent.ShowMessage(R.string.debug_tools_cases_import_none))
                else -> send(CasesEvent.ShowCount(R.plurals.debug_tools_cases_imported, result.saved))
            }
        }
    }

    private fun send(event: CasesEvent) {
        viewModelScope.launch { _events.send(event) }
    }

    internal companion object {
        private val OK_CODES = 200..399

        /** A request whose answer a case can give again: one with a status and a text body. */
        fun savable(exchange: LoggedExchange): Boolean = exchange.code != null && exchange.responseBody != null
    }
}
