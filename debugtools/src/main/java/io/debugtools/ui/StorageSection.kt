package io.debugtools.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.debugtools.R
import io.debugtools.hosts.ApiTarget
import io.debugtools.requests.Endpoint
import io.debugtools.requests.EndpointStats
import io.debugtools.requests.JsonTree
import io.debugtools.storage.PrefEntry
import io.debugtools.storage.PrefType

/**
 * The HTTP cache, API by API and then endpoint by endpoint: every endpoint the app called in this run, with
 * how often the cache answered it, and a switch that sends it to the server every time.
 */
@Composable
internal fun CacheTab(
    state: DebugToolsState,
    onIntent: (DebugToolsIntent) -> Unit,
    endpoints: List<EndpointStats>,
    list: LazyListState,
) {
    val byTarget = remember(endpoints, state.noCacheEndpoints) { endpointsByTarget(endpoints, state.noCacheEndpoints, state.rows.map { it.target }) }
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "clear") {
            Section(
                title = stringResource(R.string.debug_tools_section_http_cache),
                description = stringResource(R.string.debug_tools_http_cache_hint),
                effect = Effect.LIVE,
            ) {
                SecondaryButton(
                    stringResource(R.string.debug_tools_clear_http_cache),
                    { onIntent(DebugToolsIntent.ClearHttpCache) },
                    Modifier.fillMaxWidth(),
                    enabled = !state.isClearingCache,
                    icon = R.drawable.debug_tools_ic_delete,
                )
            }
        }
        state.rows.map { it.target }.forEach { target ->
            item(key = "api-${target.key}") {
                ApiCacheSection(target, byTarget[target].orEmpty(), state, onIntent)
            }
        }
    }
}

/** Seen endpoints first (most called first), then saved ones not called yet in this run. */
private fun endpointsByTarget(
    seen: List<EndpointStats>,
    saved: Set<String>,
    targets: List<ApiTarget>,
): Map<ApiTarget, List<EndpointStats>> {
    val seenKeys = seen.map { it.endpoint.key }.toSet()
    val notSeen = saved.filterNot { it in seenKeys }.mapNotNull { Endpoint.fromKey(it, targets) }.map { EndpointStats(it, 0, 0, null) }
    return (seen + notSeen).groupBy { it.endpoint.target }
}

@Composable
private fun ApiCacheSection(
    target: ApiTarget,
    endpoints: List<EndpointStats>,
    state: DebugToolsState,
    onIntent: (DebugToolsIntent) -> Unit,
) {
    val wholeApi = target in state.noCache
    Section(title = target.label, description = null, effect = Effect.LIVE) {
        SwitchRow(
            title = stringResource(R.string.debug_tools_no_cache_api),
            description = stringResource(if (wholeApi) R.string.debug_tools_no_cache_on else R.string.debug_tools_no_cache_off),
            checked = wholeApi,
            enabled = state.enabled,
            onChange = { onIntent(DebugToolsIntent.SetNoCache(target, it)) },
        )
        if (endpoints.isEmpty()) {
            Text(stringResource(R.string.debug_tools_cache_no_endpoints), style = descriptionStyle())
        }
        endpoints.forEach { stats ->
            HorizontalDivider(color = Dt.Line)
            EndpointRow(stats, skipped = wholeApi || stats.endpoint.key in state.noCacheEndpoints, wholeApi, state.enabled, onIntent)
        }
    }
}

@Composable
private fun EndpointRow(
    stats: EndpointStats,
    skipped: Boolean,
    wholeApi: Boolean,
    enabled: Boolean,
    onIntent: (DebugToolsIntent) -> Unit,
) {
    val endpoint = stats.endpoint
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KindIcon(endpoint.kind, tint = if (skipped) Dt.Brand else Dt.Ink)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Ltr { Text(endpoint.template, style = codeStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Text(
                if (stats.calls == 0) {
                    stringResource(R.string.debug_tools_cache_not_called)
                } else {
                    stringResource(R.string.debug_tools_cache_calls, stats.calls.toString(), stats.fromCache.toString())
                },
                style = descriptionStyle(),
            )
        }
        BrandSwitch(
            checked = skipped,
            onChange = { onIntent(DebugToolsIntent.SetEndpointNoCache(endpoint.key, it)) },
            enabled = enabled && !wholeApi,
            label = stringResource(R.string.debug_tools_no_cache_endpoint, endpoint.template),
        )
    }
}

private enum class StoragePage { FILES, FILE, JSON }

/** The app's version as its requests tell it, then the app's own storage files, a file's keys, or a JSON value. */
@Suppress("LongParameterList")
@Composable
internal fun StorageTab(
    state: DebugToolsState,
    onIntent: (DebugToolsIntent) -> Unit,
    storage: StorageState,
    onStorageIntent: (StorageIntent) -> Unit,
    onRestart: () -> Unit,
    list: LazyListState,
) {
    val page = when {
        storage.json != null -> StoragePage.JSON
        storage.openFile != null -> StoragePage.FILE
        else -> StoragePage.FILES
    }
    SlidingPages(target = page, forward = { from, to -> to.ordinal > from.ordinal }, label = "storage-page") { shown ->
        when (shown) {
            StoragePage.FILES -> FilesPage(state, onIntent, storage, onStorageIntent, onRestart, list)
            StoragePage.FILE -> storage.openFile?.let { name ->
                BackHandler { onStorageIntent(StorageIntent.CloseFile) }
                FilePage(name, storage, onStorageIntent)
            }
            StoragePage.JSON -> storage.json?.let { json ->
                BackHandler { onStorageIntent(StorageIntent.CloseJson) }
                JsonValuePage(json, onStorageIntent)
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun FilesPage(
    state: DebugToolsState,
    onIntent: (DebugToolsIntent) -> Unit,
    storage: StorageState,
    onStorageIntent: (StorageIntent) -> Unit,
    onRestart: () -> Unit,
    list: LazyListState,
) {
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (state.showsVersion || state.showsForceUpdate) item(key = "version") { AppVersionSection(state, onIntent, onRestart) }
        item(key = "files") {
            Section(
                title = stringResource(R.string.debug_tools_section_storage),
                description = stringResource(R.string.debug_tools_storage_hint),
                effect = Effect.LIVE,
            ) {
                storage.files.forEachIndexed { index, file ->
                    if (index > 0) HorizontalDivider(color = Dt.Line)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onStorageIntent(StorageIntent.OpenFile(file.name)) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RoundIcon(R.drawable.debug_tools_ic_file)
                        Column(modifier = Modifier.weight(1f)) {
                            Ltr { Text(file.name, style = codeStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            Text(stringResource(R.string.debug_tools_storage_keys, file.keys.toString()), style = descriptionStyle())
                        }
                        Icon(
                            painterResource(R.drawable.debug_tools_ic_chevron),
                            contentDescription = null,
                            tint = Dt.Muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The version and build the app's requests carry, and the force-update check. */
@Composable
private fun AppVersionSection(state: DebugToolsState, onIntent: (DebugToolsIntent) -> Unit, onRestart: () -> Unit) {
    Section(
        title = stringResource(R.string.debug_tools_version_title),
        description = stringResource(R.string.debug_tools_version_hint),
        effect = Effect.RESTART,
    ) {
        if (state.showsVersion) AppVersionFields(state, onIntent)
        if (state.showsVersion && state.showsForceUpdate) HorizontalDivider(color = Dt.Line)
        if (state.showsForceUpdate) {
            SwitchRow(
                title = stringResource(R.string.debug_tools_force_update),
                description = stringResource(if (state.forceUpdate) R.string.debug_tools_force_update_on else R.string.debug_tools_force_update_off),
                checked = state.forceUpdate,
                enabled = state.enabled,
                onChange = { onIntent(DebugToolsIntent.SetForceUpdate(it)) },
            )
        }
        SecondaryButton(
            stringResource(R.string.debug_tools_restart_to_check),
            onRestart,
            Modifier.fillMaxWidth(),
            icon = R.drawable.debug_tools_ic_refresh,
        )
    }
}

@Composable
private fun AppVersionFields(state: DebugToolsState, onIntent: (DebugToolsIntent) -> Unit) {
        Ltr {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(
                    value = state.appVersion,
                    onChange = { onIntent(DebugToolsIntent.EditAppVersion(it)) },
                    label = stringResource(R.string.debug_tools_version_name),
                    placeholder = state.buildAppVersion,
                    enabled = state.enabled,
                    modifier = Modifier.weight(1.4f),
                )
                Field(
                    value = state.appBuild,
                    onChange = { onIntent(DebugToolsIntent.EditAppBuild(it)) },
                    label = stringResource(R.string.debug_tools_version_build),
                    placeholder = state.buildAppBuild,
                    enabled = state.enabled,
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            stringResource(R.string.debug_tools_version_build_default, ltrIsolate("${state.buildAppVersion} (${state.buildAppBuild})")),
            style = descriptionStyle(),
        )
}

@Composable
private fun FilePage(name: String, storage: StorageState, onIntent: (StorageIntent) -> Unit) {
    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        pinnedHeader(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SubHeader(
                    title = name,
                    subtitle = stringResource(R.string.debug_tools_storage_keys, storage.entries.size.toString()),
                    onBack = { onIntent(StorageIntent.CloseFile) },
                    trailing = {
                        IconAction(
                            R.drawable.debug_tools_ic_delete,
                            stringResource(R.string.debug_tools_storage_clear_file),
                            { onIntent(StorageIntent.AskClearFile) },
                            enabled = storage.entries.isNotEmpty(),
                            tint = Dt.Danger,
                            container = Dt.Card,
                        )
                    },
                )
                SearchBar(
                    value = storage.query,
                    onChange = { onIntent(StorageIntent.Search(it)) },
                    placeholder = stringResource(R.string.debug_tools_storage_search),
                )
            }
        }
        item(key = "hint") { Text(stringResource(R.string.debug_tools_storage_values_hint), style = descriptionStyle()) }
        if (storage.shownEntries.isEmpty()) {
            item(key = "empty") { Text(stringResource(R.string.debug_tools_storage_empty), style = descriptionStyle()) }
        }
        items(storage.shownEntries, key = { it.key }) { entry -> EntryEditor(entry, storage.drafts[entry.key], onIntent) }
    }
}

/** One key, open: the control its type needs, written at once for a switch and on save for typed text. */
@Composable
private fun EntryEditor(entry: PrefEntry, draft: String?, onIntent: (StorageIntent) -> Unit) {
    val json = remember(entry.text) { if (entry.type == PrefType.STRING) StorageViewModel.jsonOf(entry.text) else null }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dt.Card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ltr {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(entry.key, style = codeStyle(), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Tag(if (json != null) "JSON" else entry.type.label, Dt.Muted)
                IconAction(
                    R.drawable.debug_tools_ic_delete,
                    stringResource(R.string.debug_tools_storage_delete_key, entry.key),
                    { onIntent(StorageIntent.Delete(entry.key)) },
                    tint = Dt.Danger,
                )
            }
        }
        when {
            entry.type == PrefType.BOOLEAN -> Ltr {
                SwitchRow(
                    title = (entry.value == true).toString(),
                    description = null,
                    checked = entry.value == true,
                    onChange = { onIntent(StorageIntent.SetBoolean(entry.key, it)) },
                )
            }
            json != null -> QuickAction(
                stringResource(R.string.debug_tools_storage_open_json, JsonTree.leaves(json).size.toString()),
                { onIntent(StorageIntent.OpenJson(entry.key)) },
                icon = R.drawable.debug_tools_ic_edit,
            )
            else -> TypedField(entry, draft, onIntent)
        }
    }
}

@Composable
private fun TypedField(entry: PrefEntry, draft: String?, onIntent: (StorageIntent) -> Unit) {
    val text = draft ?: entry.text
    val numeric = entry.type == PrefType.INT || entry.type == PrefType.LONG || entry.type == PrefType.FLOAT
    val valid = entry.type.parse(text) != null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Ltr {
            Field(
                value = text,
                onChange = { onIntent(StorageIntent.EditText(entry.key, it)) },
                label = stringResource(R.string.debug_tools_editor_value),
                singleLine = entry.type != PrefType.STRING_SET && entry.text.length < LONG_TEXT,
                keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
                secret = isSecret(entry.key) && draft == null,
                isError = !valid,
                supporting = if (!valid) stringResource(R.string.debug_tools_storage_bad_value, entry.type.label) else null,
                clearable = !numeric,
                modifier = Modifier.weight(1f),
            )
        }
        if (draft != null && draft != entry.text) {
            IconAction(
                R.drawable.debug_tools_ic_check,
                stringResource(R.string.debug_tools_save_value),
                { onIntent(StorageIntent.SaveKey(entry.key)) },
                enabled = valid,
                tint = Color.White,
                container = Dt.Ink,
            )
        }
    }
}

private fun isSecret(key: String) = key.lowercase().let { lower -> listOf("token", "secret", "password").any { it in lower } }

private const val LONG_TEXT = 60

/** A string value that holds JSON, as its fields, saved back as one string. */
@Composable
private fun JsonValuePage(json: PrefJsonEdit, onIntent: (StorageIntent) -> Unit) {
    val fields = remember(json.root) { json.fields }
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = ScreenPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            pinnedHeader(key = "header") {
                SubHeader(
                    title = json.key,
                    subtitle = stringResource(R.string.debug_tools_editor_fields_hint, fields.size.toString()),
                    onBack = { onIntent(StorageIntent.CloseJson) },
                )
            }
            items(fields, key = { "field-${it.label}" }) { leaf ->
                JsonLeafEditor(
                    leaf = leaf,
                    numberDraft = json.numberDrafts[leaf.label],
                    onString = { path, text -> onIntent(StorageIntent.EditJsonString(path, text)) },
                    onNumber = { path, label, text -> onIntent(StorageIntent.EditJsonNumber(path, label, text)) },
                    onBoolean = { path, value -> onIntent(StorageIntent.EditJsonBoolean(path, value)) },
                )
            }
        }
        ActionBar {
            SecondaryButton(stringResource(R.string.debug_tools_cancel), { onIntent(StorageIntent.CloseJson) }, Modifier.weight(1f))
            PrimaryButton(
                stringResource(R.string.debug_tools_save_value),
                { onIntent(StorageIntent.SaveJson) },
                Modifier.weight(2f),
                icon = R.drawable.debug_tools_ic_check,
            )
        }
    }
}

@Composable
internal fun ClearFileDialog(name: String, onIntent: (StorageIntent) -> Unit) {
    ConfirmDialog(
        text = stringResource(R.string.debug_tools_storage_clear_confirm, name),
        confirm = stringResource(R.string.debug_tools_confirm),
        onConfirm = { onIntent(StorageIntent.ConfirmClearFile) },
        onDismiss = { onIntent(StorageIntent.DismissClearFile) },
    )
}

@Composable
internal fun ConfirmDialog(text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, title: String? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dt.Card,
        title = title?.let { { Text(it, style = titleStyle()) } },
        text = { Text(text, style = descriptionStyle().copy(color = Dt.Ink)) },
        confirmButton = { PrimaryButton(confirm, onConfirm) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.debug_tools_cancel), color = Dt.Ink) } },
    )
}
