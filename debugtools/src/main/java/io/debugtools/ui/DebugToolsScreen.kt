package io.debugtools.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.debugtools.DebugTools
import io.debugtools.EntryStyle
import io.debugtools.R
import io.debugtools.hosts.ApiTarget
import io.debugtools.network.HostStatus
import io.debugtools.requests.ResponseMock

private const val HALF = 0.5f

/** The tabs of the screen, in order. */
enum class DebugToolsTab { HOSTS, REQUESTS, CASES, EVENTS, CACHE, STORAGE, TOOL }

/**
 * The whole debug tools sheet, stateless: it draws the states it is given and reports taps. It has two parts,
 * as the app's share sheets do: the glass on top holds what is always there (the master switch and the tabs),
 * and the solid panel below holds the tab's content, so the eye goes to the content. Each tab keeps its
 * scroll position while the tester moves between tabs and pages.
 */
@Suppress("LongParameterList", "LongMethod")
@Composable
fun DebugToolsScreen(
    state: DebugToolsState,
    onIntent: (DebugToolsIntent) -> Unit,
    onPaste: (ApiTarget) -> Unit,
    modifier: Modifier = Modifier,
    storage: StorageState = StorageState(),
    onStorageIntent: (StorageIntent) -> Unit = {},
    requests: RequestsState = RequestsState(),
    onRequestsIntent: (RequestsIntent) -> Unit = {},
    events: EventsState = EventsState(),
    onEventsIntent: (EventsIntent) -> Unit = {},
    cases: CasesState = CasesState(),
    onCasesIntent: (CasesIntent) -> Unit = {},
    /** Copies a text; the string names what was copied in the confirmation. */
    onCopy: (Int, String) -> Unit = { _, _ -> },
    showStrip: Boolean = true,
    onShowStrip: (Boolean) -> Unit = {},
    entryStyle: EntryStyle = EntryStyle.HANDLE,
    onEntryStyle: (EntryStyle) -> Unit = {},
    /** The app's "onboarding summary on every sign-in" flag; null when the app does not hand it over. */
    forceOnboarding: Boolean? = null,
    onForceOnboarding: (Boolean) -> Unit = {},
    onClose: () -> Unit = {},
    onRestart: () -> Unit = {},
    initialTab: DebugToolsTab = DebugToolsTab.HOSTS,
    /** The tester picked another tab: the tools open on it next time. */
    onTabChange: (DebugToolsTab) -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val lists = DebugToolsTab.entries.associateWith { rememberLazyListState() }
    val collapse = remember { HeaderCollapse() }
    Column(modifier = modifier.fillMaxSize().background(Dt.Glass)) {
        Box(
            modifier = Modifier
                .padding(top = 8.dp, bottom = 4.dp)
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Dt.Line),
        )
        SheetHeader(
            title = stringResource(R.string.debug_tools_title),
            subtitle = stringResource(R.string.debug_tools_subtitle),
            closeLabel = stringResource(R.string.debug_tools_close),
            onClose = onClose,
            version = DebugTools.VERSION,
            // Once the master card has folded away, its switch sits beside the title.
            trailing = if (collapse.fraction > 0f) {
                {
                    Box(modifier = Modifier.graphicsLayer { alpha = collapse.fraction }) {
                        BrandSwitch(
                            checked = state.enabled,
                            onChange = { on: Boolean -> onIntent(DebugToolsIntent.SetEnabled(on)) }.takeIf { collapse.fraction > HALF },
                            label = stringResource(R.string.debug_tools_enabled_title),
                        )
                    }
                }
            } else {
                null
            },
        )
        with(collapse) {
            MasterSwitch(state.enabled, Modifier.collapsible()) { onIntent(DebugToolsIntent.SetEnabled(it)) }
        }
        PillTabs(
            tabs = DebugToolsTab.entries,
            selected = tab,
            label = { stringResource(it.title) },
            onSelect = {
                tab = it
                onTabChange(it)
            },
            badge = { entry ->
                when (entry) {
                    DebugToolsTab.HOSTS -> state.rows.count { it.text.isNotBlank() }
                    DebugToolsTab.REQUESTS -> requests.mockedKeys.size
                    DebugToolsTab.CASES -> cases.saved.size
                    DebugToolsTab.EVENTS -> 0
                    DebugToolsTab.CACHE -> state.noCache.size + state.noCacheEndpoints.size
                    DebugToolsTab.STORAGE -> listOf(state.appVersion.isNotBlank(), state.appBuild.isNotBlank(), state.forceUpdate).count { it }
                    DebugToolsTab.TOOL -> 0
                }
            },
            unselected = Dt.OnGlass,
            icon = { it.icon },
            modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
        )
        SlidingPages(
            target = tab,
            forward = { from, to -> to.ordinal > from.ordinal },
            label = "debug-tools-tab",
            modifier = Modifier
                .weight(1f)
                .nestedScroll(collapse.connection)
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(topStart = Dt.PanelCorner, topEnd = Dt.PanelCorner))
                .background(Dt.Page),
        ) { shown ->
            val list = lists.getValue(shown)
            when (shown) {
                DebugToolsTab.HOSTS -> HostsTab(state, onIntent, onPaste, list)
                DebugToolsTab.REQUESTS -> RequestsTab(requests, onRequestsIntent, list)
                DebugToolsTab.CASES -> CasesTab(cases, onCasesIntent, list)
                DebugToolsTab.EVENTS -> EventsTab(events, onEventsIntent, onCopy, list)
                DebugToolsTab.CACHE -> CacheTab(state, onIntent, requests.endpoints, list)
                DebugToolsTab.STORAGE -> StorageTab(state, onIntent, storage, onStorageIntent, onRestart, list)
                DebugToolsTab.TOOL -> ToolTab(showStrip, onShowStrip, entryStyle, onEntryStyle, forceOnboarding, onForceOnboarding, onRestart, list)
            }
        }
        AnimatedVisibility(visible = state.hasUnsavedChanges, enter = expandVertically(), exit = shrinkVertically()) {
            SaveBar(state, onIntent)
        }
    }

    state.pendingHash?.let { hash -> HashTargetDialog(hash, state.hashTargets, onIntent) }
    state.pendingSwitch?.let { enabled ->
        ConfirmDialog(
            title = stringResource(if (enabled) R.string.debug_tools_switch_on_title else R.string.debug_tools_switch_off_title),
            text = stringResource(R.string.debug_tools_switch_signs_out),
            confirm = stringResource(R.string.debug_tools_switch_confirm),
            onConfirm = { onIntent(DebugToolsIntent.ConfirmSwitch) },
            onDismiss = { onIntent(DebugToolsIntent.DismissSwitch) },
        )
    }
    state.pendingPlatform?.let { platform ->
        ConfirmDialog(
            title = stringResource(R.string.debug_tools_platform_confirm_title, platform.label),
            text = stringResource(R.string.debug_tools_platform_confirm),
            confirm = stringResource(R.string.debug_tools_switch_confirm),
            onConfirm = { onIntent(DebugToolsIntent.ConfirmPlatform) },
            onDismiss = { onIntent(DebugToolsIntent.DismissPlatform) },
        )
    }
    state.pendingPreset?.let { preset ->
        ConfirmDialog(
            title = stringResource(R.string.debug_tools_preset_confirm_title, presetLabel(preset)),
            text = stringResource(R.string.debug_tools_switch_signs_out),
            confirm = stringResource(R.string.debug_tools_switch_confirm),
            onConfirm = { onIntent(DebugToolsIntent.ConfirmPreset) },
            onDismiss = { onIntent(DebugToolsIntent.DismissPreset) },
        )
    }
    storage.openFile?.takeIf { storage.confirmClear }?.let { name -> ClearFileDialog(name, onStorageIntent) }
}

private val DebugToolsTab.icon: Int
    get() = when (this) {
        DebugToolsTab.HOSTS -> R.drawable.debug_tools_ic_server
        DebugToolsTab.REQUESTS -> R.drawable.debug_tools_ic_requests
        DebugToolsTab.CASES -> R.drawable.debug_tools_ic_case
        DebugToolsTab.EVENTS -> R.drawable.debug_tools_ic_events
        DebugToolsTab.CACHE -> R.drawable.debug_tools_ic_flash
        DebugToolsTab.STORAGE -> R.drawable.debug_tools_ic_storage
        DebugToolsTab.TOOL -> R.drawable.debug_tools_ic_wrench
    }

private val DebugToolsTab.title: Int
    get() = when (this) {
        DebugToolsTab.HOSTS -> R.string.debug_tools_tab_hosts
        DebugToolsTab.REQUESTS -> R.string.debug_tools_tab_requests
        DebugToolsTab.CASES -> R.string.debug_tools_tab_cases
        DebugToolsTab.EVENTS -> R.string.debug_tools_tab_events
        DebugToolsTab.CACHE -> R.string.debug_tools_tab_cache
        DebugToolsTab.STORAGE -> R.string.debug_tools_tab_storage
        DebugToolsTab.TOOL -> R.string.debug_tools_tab_tool
    }

@Composable
private fun MasterSwitch(enabled: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Box(
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .clip(Dt.CardShape)
            .background(Dt.OnGlass)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SwitchRow(
            title = stringResource(R.string.debug_tools_enabled_title),
            description = stringResource(if (enabled) R.string.debug_tools_enabled_on else R.string.debug_tools_enabled_off),
            checked = enabled,
            onChange = onChange,
        )
    }
}

/** How the tools show up in the app; changes here apply at once. */
@Composable
private fun ToolTab(
    showStrip: Boolean,
    onShowStrip: (Boolean) -> Unit,
    entryStyle: EntryStyle,
    onEntryStyle: (EntryStyle) -> Unit,
    forceOnboarding: Boolean?,
    onForceOnboarding: (Boolean) -> Unit,
    onRestart: () -> Unit,
    list: LazyListState,
) {
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "access") {
            Section(
                title = stringResource(R.string.debug_tools_access_title),
                description = stringResource(R.string.debug_tools_access_hint),
                effect = Effect.LIVE,
            ) {
                SwitchRow(
                    title = stringResource(R.string.debug_tools_strip_title),
                    description = stringResource(if (showStrip) R.string.debug_tools_strip_on else R.string.debug_tools_strip_off),
                    checked = showStrip,
                    onChange = onShowStrip,
                )
                if (showStrip) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EntryStyle.entries.forEach { style ->
                            Chip(
                                text = stringResource(style.label),
                                selected = style == entryStyle,
                                onClick = { onEntryStyle(style) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Text(stringResource(entryStyle.hint), style = descriptionStyle())
                }
            }
        }
        if (forceOnboarding != null) {
            item(key = "onboarding") {
                Section(
                    title = stringResource(R.string.debug_tools_section_onboarding),
                    description = stringResource(R.string.debug_tools_onboarding_hint),
                    effect = Effect.LIVE,
                ) {
                    SwitchRow(
                        title = stringResource(R.string.debug_tools_onboarding_title),
                        description = null,
                        checked = forceOnboarding,
                        onChange = onForceOnboarding,
                    )
                }
            }
        }
        item(key = "app") {
            Section(
                title = stringResource(R.string.debug_tools_app_title),
                description = stringResource(R.string.debug_tools_app_hint),
            ) {
                SecondaryButton(
                    stringResource(R.string.debug_tools_restart),
                    onRestart,
                    Modifier.fillMaxWidth(),
                    icon = R.drawable.debug_tools_ic_refresh,
                )
            }
        }
        item(key = "about") {
            Section(title = stringResource(R.string.debug_tools_about_title), description = null) {
                Text(stringResource(R.string.debug_tools_about), style = descriptionStyle().copy(color = Dt.Ink))
                Text(stringResource(R.string.debug_tools_version, ltrIsolate(DebugTools.VERSION)), style = descriptionStyle())
            }
        }
    }
}

/** Shown only while something is unsaved; says whether saving restarts the app before it does. */
@Composable
private fun SaveBar(state: DebugToolsState, onIntent: (DebugToolsIntent) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Dt.Card)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EffectBadge(if (state.saveSignsOut) Effect.RESTART else Effect.LIVE)
            Text(
                stringResource(if (state.saveSignsOut) R.string.debug_tools_save_signs_out else R.string.debug_tools_save_live),
                style = descriptionStyle(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(stringResource(R.string.debug_tools_discard), { onIntent(DebugToolsIntent.Discard) }, Modifier.weight(1f))
            PrimaryButton(
                stringResource(if (state.saveSignsOut) R.string.debug_tools_save else R.string.debug_tools_save_apply),
                { onIntent(DebugToolsIntent.Save) },
                Modifier.weight(2f),
            )
        }
    }
}

@Composable
private fun HashTargetDialog(hash: String, targets: List<ApiTarget>, onIntent: (DebugToolsIntent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onIntent(DebugToolsIntent.DismissHash) },
        containerColor = Dt.Card,
        title = { Text(stringResource(R.string.debug_tools_hash_question), style = titleStyle()) },
        text = { Ltr { Text(hash, style = codeStyle()) } },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                targets.forEach { target ->
                    SecondaryButton(target.label, { onIntent(DebugToolsIntent.PickHashTarget(target)) })
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(DebugToolsIntent.DismissHash) }) {
                Text(stringResource(R.string.debug_tools_cancel), color = Dt.Ink)
            }
        },
    )
}

private val previewTargets = listOf(
    ApiTarget("store", "Store API", isServer = true),
    ApiTarget("app", "App API", isServer = true),
    ApiTarget("search", "Search"),
)

private fun previewState(status: HostStatus? = null, enabled: Boolean = true) = DebugToolsState(
    rows = previewTargets.map { target ->
        HostRow(
            target = target,
            defaultUrl = "https://api.example.com/${target.key}/",
            text = if (target == previewTargets.first()) "https://web-0123456789abcdef.beta.example.com/api/v1/" else "",
            status = status,
        )
    },
    enabled = enabled,
    noCache = setOf(previewTargets[1]),
    hasUnsavedChanges = true,
    saveSignsOut = true,
)

@Preview(name = "Arabic", locale = "ar", heightDp = 900)
@Composable
private fun DebugToolsScreenPreview() {
    DebugToolsTheme(darkTheme = false) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            DebugToolsScreen(state = previewState(HostStatus.Asleep), onIntent = {}, onPaste = {})
        }
    }
}

@Preview(name = "English, switched off", locale = "en", heightDp = 900)
@Composable
private fun DebugToolsScreenOffPreview() {
    DebugToolsTheme(darkTheme = false) {
        DebugToolsScreen(state = previewState(HostStatus.Answers(200), enabled = false), onIntent = {}, onPaste = {})
    }
}

@Preview(name = "Requests", locale = "en", heightDp = 900)
@Composable
private fun DebugToolsRequestsPreview() {
    DebugToolsTheme(darkTheme = false) {
        DebugToolsScreen(
            state = previewState().copy(hasUnsavedChanges = false),
            onIntent = {},
            onPaste = {},
            requests = RequestsState(mocks = listOf(ResponseMock("GET", "/api/v1/home", 500, "{}"))),
            initialTab = DebugToolsTab.REQUESTS,
        )
    }
}

@Preview(name = "Cache and storage", locale = "en", heightDp = 900)
@Composable
private fun DebugToolsStoragePreview() {
    DebugToolsTheme(darkTheme = false) {
        DebugToolsScreen(
            state = previewState().copy(hasUnsavedChanges = false),
            onIntent = {},
            onPaste = {},
            storage = StorageState(files = listOf(PrefFile("com.example.app_preferences", 24), PrefFile("carts", 2))),
            initialTab = DebugToolsTab.STORAGE,
        )
    }
}

private val EntryStyle.label: Int
    get() = when (this) {
        EntryStyle.STRIP -> R.string.debug_tools_entry_style_strip
        EntryStyle.HANDLE -> R.string.debug_tools_entry_style_handle
    }

private val EntryStyle.hint: Int
    get() = when (this) {
        EntryStyle.STRIP -> R.string.debug_tools_entry_style_strip_hint
        EntryStyle.HANDLE -> R.string.debug_tools_entry_style_handle_hint
    }
