package io.debugtools.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.combine
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import io.debugtools.DebugTools
import io.debugtools.R
import io.debugtools.cases.CaseReplay
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.HostOverrides
import io.debugtools.requests.ResponseMock

/** What the tools change in the running app, as the entry card and the strip say it. */
data class ToolsStatus(
    val enabled: Boolean,
    /** The hosts in use that are not the build's, by name. Empty: the build's hosts. */
    val customHosts: List<String>,
    val noCache: Int,
    val mocks: Int,
    /** A use case is shown or waits for its screen: it answers with or without the master switch. */
    val caseActive: Boolean = false,
) {
    val changesAnything: Boolean get() = changeCount > 0

    /** Custom hosts, APIs without cache and mocks (0 while the tools are off), and an active use case, together. */
    val changeCount: Int get() = (if (enabled) customHosts.size + noCache + mocks else 0) + if (caseActive) 1 else 0
}

internal fun statusOf(overrides: HostOverrides, mocks: List<ResponseMock>, caseActive: Boolean = false): ToolsStatus {
    val hosts = overrides.urls.keys.mapNotNull { target ->
        overrides.activeUrl(target)?.let { it.toHttpUrlOrNull()?.host ?: it }
    }.distinct()
    return ToolsStatus(
        enabled = overrides.enabled,
        customHosts = hosts,
        noCache = if (overrides.enabled) overrides.noCache.size else 0,
        mocks = if (overrides.enabled) mocks.count { it.enabled } else 0,
        caseActive = caseActive,
    )
}

/** The tools' status, live from their stores; null when the tools are not installed. */
@Composable
internal fun rememberToolsStatus(): State<ToolsStatus?> {
    val store = DebugTools.store
    val mocks = DebugTools.mocks
    val replay = DebugTools.replay
    if (store == null || mocks == null || replay == null) return produceState<ToolsStatus?>(null) {}
    val flow = remember(store, mocks, replay) {
        combine(store.overrides, mocks.mocks, replay.state) { overrides, saved, case -> statusOf(overrides, saved, case != CaseReplay.State.Idle) }
    }
    return flow.collectAsState(initial = statusOf(store.overrides.value, mocks.mocks.value, replay.state.value != CaseReplay.State.Idle))
}

/** One short line: the hosts, then what else is changed. */
@Composable
internal fun statusLine(status: ToolsStatus): String {
    val case = if (status.caseActive) stringResource(R.string.debug_tools_entry_case) else null
    if (!status.enabled) return listOfNotNull(stringResource(R.string.debug_tools_entry_off), case).joinToString(" · ")
    val parts = buildList {
        add(
            if (status.customHosts.isEmpty()) {
                stringResource(R.string.debug_tools_entry_build)
            } else {
                stringResource(R.string.debug_tools_entry_custom, status.customHosts.joinToString("، ", transform = ::ltrIsolate))
            },
        )
        if (status.noCache > 0) add(pluralStringResource(R.plurals.debug_tools_entry_no_cache, status.noCache, status.noCache.toString()))
        if (status.mocks > 0) add(pluralStringResource(R.plurals.debug_tools_entry_mocks, status.mocks, status.mocks.toString()))
        case?.let(::add)
    }
    return parts.joinToString(" · ")
}
