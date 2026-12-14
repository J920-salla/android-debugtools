package io.debugtools.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.debugtools.R
import io.debugtools.hosts.ApiEnvironment
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.AppPlatform
import io.debugtools.hosts.BaseUrls
import io.debugtools.hosts.ServerPreset
import io.debugtools.network.HostStatus

/**
 * Where the app's requests go. Sharing the setup sits on top, apart from the fields; each field carries its
 * own paste and check, and under it the build's default and the hosts used before, one tap each.
 */
@Composable
internal fun HostsTab(
    state: DebugToolsState,
    onIntent: (DebugToolsIntent) -> Unit,
    onPaste: (ApiTarget) -> Unit,
    list: LazyListState,
) {
    var showOthers by rememberSaveable { mutableStateOf(state.otherRows.any { it.text.isNotBlank() }) }
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "top-actions") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAction(
                    stringResource(R.string.debug_tools_share),
                    { onIntent(DebugToolsIntent.Share) },
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.debug_tools_ic_share,
                    container = Dt.Card,
                )
                QuickAction(
                    stringResource(R.string.debug_tools_check_hosts),
                    { onIntent(DebugToolsIntent.CheckHosts) },
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.debug_tools_ic_check_host,
                    container = Dt.Card,
                )
                QuickAction(
                    stringResource(R.string.debug_tools_reset),
                    { onIntent(DebugToolsIntent.Reset) },
                    modifier = Modifier.weight(1f),
                    enabled = state.enabled,
                    color = Dt.Danger,
                    icon = R.drawable.debug_tools_ic_delete,
                    container = Dt.Card,
                )
            }
        }
        item(key = "quick-servers") {
            Section(
                title = stringResource(R.string.debug_tools_section_quick_servers),
                description = stringResource(R.string.debug_tools_quick_servers_hint),
                effect = Effect.RESTART,
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.presets.forEach { preset ->
                        Chip(
                            text = presetLabel(preset),
                            selected = preset == state.activePreset,
                            onClick = { onIntent(DebugToolsIntent.PickPreset(preset)) },
                            enabled = state.enabled,
                            icon = if (preset.kind == ServerPreset.Kind.RECENT) R.drawable.debug_tools_ic_refresh else null,
                        )
                    }
                }
            }
        }
        state.environmentHeader?.let { header ->
          item(key = "environment") {
            Section(
                title = stringResource(R.string.debug_tools_section_environment),
                description = stringResource(R.string.debug_tools_environment_hint, header),
                effect = Effect.LIVE,
            ) {
                Segmented(ApiEnvironment.entries, state.environment, state.enabled, { onIntent(DebugToolsIntent.SetEnvironment(it)) }) {
                    stringResource(if (it == ApiEnvironment.PRODUCTION) R.string.debug_tools_environment_production else R.string.debug_tools_environment_development)
                }
            }
          }
        }
        if (state.platformNames.isNotEmpty()) {
          item(key = "platform") {
            Section(
                title = stringResource(R.string.debug_tools_section_platform),
                description = stringResource(R.string.debug_tools_platform_hint, state.platformNames.joinToString(", ")),
                effect = Effect.RESTART,
            ) {
                Segmented(AppPlatform.entries, state.platform, state.enabled, { onIntent(DebugToolsIntent.SetPlatform(it)) }) { it.label }
            }
          }
        }
        item(key = "servers") {
            Section(
                title = stringResource(R.string.debug_tools_section_servers),
                description = stringResource(R.string.debug_tools_servers_hint),
                effect = Effect.RESTART,
            ) {
                HostRows(state.serverRows, state.enabled, onIntent, onPaste)
            }
        }
        item(key = "other-hosts") {
            val customOthers = state.otherRows.count { it.text.isNotBlank() }
            Section(
                title = stringResource(R.string.debug_tools_section_other_hosts),
                description = stringResource(R.string.debug_tools_other_hosts_hint, state.otherRows.size.toString()),
                effect = Effect.RESTART,
                action = {
                    QuickAction(
                        stringResource(if (showOthers) R.string.debug_tools_hide else R.string.debug_tools_show),
                        { showOthers = !showOthers },
                    )
                },
            ) {
                if (showOthers) {
                    HostRows(state.otherRows, state.enabled, onIntent, onPaste)
                } else {
                    Text(
                        if (customOthers == 0) {
                            stringResource(R.string.debug_tools_other_hosts_all_default)
                        } else {
                            stringResource(R.string.debug_tools_other_hosts_custom, customOthers.toString())
                        },
                        style = descriptionStyle(),
                    )
                }
            }
        }
        item(key = "cf-access") {
            Section(
                title = stringResource(R.string.debug_tools_section_cf_access),
                description = stringResource(
                    if (state.buildHasCfAccess) R.string.debug_tools_cf_from_build else R.string.debug_tools_cf_build_missing,
                ),
                effect = Effect.LIVE,
            ) {
                Ltr {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field(
                            value = state.cfAccessClientId,
                            onChange = { onIntent(DebugToolsIntent.EditCfAccessClientId(it)) },
                            label = stringResource(R.string.debug_tools_cf_id),
                            enabled = state.enabled,
                        )
                        Field(
                            value = state.cfAccessClientSecret,
                            onChange = { onIntent(DebugToolsIntent.EditCfAccessClientSecret(it)) },
                            label = stringResource(R.string.debug_tools_cf_secret),
                            enabled = state.enabled,
                            secret = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HostRows(rows: List<HostRow>, enabled: Boolean, onIntent: (DebugToolsIntent) -> Unit, onPaste: (ApiTarget) -> Unit) {
    rows.forEachIndexed { index, row ->
        if (index > 0) HorizontalDivider(color = Dt.Line)
        HostField(row, enabled, onIntent, onPaste)
    }
}

@Composable
private fun HostField(row: HostRow, enabled: Boolean, onIntent: (DebugToolsIntent) -> Unit, onPaste: (ApiTarget) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Ltr {
            Field(
                value = row.text,
                onChange = { onIntent(DebugToolsIntent.Edit(row.target, it)) },
                label = row.target.label,
                placeholder = row.defaultUrl,
                enabled = enabled,
                keyboardType = KeyboardType.Uri,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconAction(
                R.drawable.debug_tools_ic_copy,
                stringResource(R.string.debug_tools_paste_into, row.target.label),
                { onPaste(row.target) },
                enabled = enabled,
            )
            IconAction(
                R.drawable.debug_tools_ic_check_host,
                stringResource(R.string.debug_tools_check_host, row.target.label),
                { onIntent(DebugToolsIntent.CheckHost(row.target)) },
            )
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) { StatusTag(row) }
        }
        StatusDetail(row)
        HostChoices(row, enabled, onIntent)
    }
}

/** The build's default first, then the hosts saved before; the one in the field is marked. */
@Composable
private fun HostChoices(row: HostRow, enabled: Boolean, onIntent: (DebugToolsIntent) -> Unit) {
    val current = BaseUrls.normalize(row.text)
    Ltr {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Chip(
                text = stringResource(R.string.debug_tools_default_chip, shortHost(row.defaultUrl)),
                selected = current == null,
                onClick = { onIntent(DebugToolsIntent.Edit(row.target, "")) },
                enabled = enabled,
            )
            row.recent.filterNot { it == row.defaultUrl }.forEach { url ->
                Chip(
                    text = shortHost(url),
                    selected = current == url,
                    onClick = { onIntent(DebugToolsIntent.Edit(row.target, url)) },
                    icon = R.drawable.debug_tools_ic_history,
                    enabled = enabled,
                )
            }
        }
    }
}

/** A beta host is long: its first label and path say enough to tell two apart. */
internal fun shortHost(url: String): String {
    val rest = url.substringAfter("://")
    val host = rest.substringBefore('/')
    val path = rest.substringAfter('/', "").trimEnd('/')
    val first = host.substringBefore('.').let { if (it.length > SHORT_LABEL) it.take(SHORT_LABEL) + "…" else it }
    val shownHost = if (host.count { it == '.' } > 1) "$first.${host.substringAfter('.')}" else host
    return if (path.isEmpty()) shownHost else "$shownHost/$path"
}

private const val SHORT_LABEL = 18

@Composable
private fun StatusTag(row: HostRow) {
    when {
        row.isChecking -> Tag(stringResource(R.string.debug_tools_status_checking), Dt.Muted)
        else -> when (val status = row.status) {
            null -> Unit
            is HostStatus.Answers -> Tag(stringResource(R.string.debug_tools_status_answers, status.code.toString()), Dt.Success)
            HostStatus.Asleep -> Tag(stringResource(R.string.debug_tools_status_asleep_short), Dt.Warning)
            HostStatus.Blocked -> Tag(stringResource(R.string.debug_tools_status_blocked_short), Dt.Danger)
            is HostStatus.Unreachable -> Tag(stringResource(R.string.debug_tools_status_unreachable_short), Dt.Danger)
        }
    }
}

/** What a bad status means and what to do about it, under the field. */
@Composable
private fun StatusDetail(row: HostRow) {
    if (row.isChecking) return
    val text = when (val status = row.status) {
        HostStatus.Asleep -> stringResource(R.string.debug_tools_status_asleep)
        HostStatus.Blocked -> stringResource(R.string.debug_tools_status_blocked)
        is HostStatus.Unreachable -> stringResource(R.string.debug_tools_status_unreachable, status.reason)
        else -> return
    }
    Text(text, style = descriptionStyle().copy(color = if (row.status == HostStatus.Asleep) Dt.Warning else Dt.Danger))
}

/** One choice out of a few, each an equal share of the row. */
@Composable
private fun <T> Segmented(options: List<T>, selected: T, enabled: Boolean, onPick: (T) -> Unit, label: @Composable (T) -> String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            Chip(
                text = label(option),
                selected = option == selected,
                onClick = { onPick(option) },
                modifier = Modifier.weight(1f),
                enabled = enabled,
            )
        }
    }
}

@Composable
internal fun presetLabel(preset: ServerPreset): String = when (preset.kind) {
    ServerPreset.Kind.PRODUCTION -> stringResource(R.string.debug_tools_preset_production)
    ServerPreset.Kind.DEVELOPMENT -> stringResource(R.string.debug_tools_preset_development)
    ServerPreset.Kind.RECENT -> ltrIsolate(
        shortHost(preset.urls.values.last()).substringBefore('.'),
    )
}
