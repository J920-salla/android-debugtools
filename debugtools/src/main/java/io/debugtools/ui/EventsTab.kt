package io.debugtools.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import io.debugtools.R
import io.debugtools.events.EventSource
import io.debugtools.events.LoggedEvent
import io.debugtools.requests.JsonLeaf
import io.debugtools.requests.JsonTree
import io.debugtools.requests.JsonValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The analytics events the app sent in this run, live while it is open, searchable by name and value; an event
 * opens its properties as values and as JSON, each copyable.
 */
@Composable
internal fun EventsTab(state: EventsState, onIntent: (EventsIntent) -> Unit, onCopy: (Int, String) -> Unit, list: LazyListState) {
    val selected = state.selected
    SlidingPages(target = selected != null, forward = { _, to -> to }, label = "events-page") { detail ->
        if (detail && selected != null) {
            BackHandler { onIntent(EventsIntent.CloseDetail) }
            EventDetailPage(selected, onIntent, onCopy)
        } else {
            EventList(state, onIntent, list)
        }
    }
}

@Composable
private fun EventList(state: EventsState, onIntent: (EventsIntent) -> Unit, list: LazyListState) {
    val shown = state.shownEntries
    val topId = shown.firstOrNull()?.id ?: 0L
    val atTop by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    var seenTopId by rememberSaveable { mutableLongStateOf(topId) }
    // As the request log: at the top the list follows new events; scrolled down, it stays put and counts them.
    LaunchedEffect(topId, atTop) {
        if (atTop) {
            seenTopId = topId
            list.scrollToItem(0)
        }
    }
    val newCount = if (atTop) 0 else shown.count { it.id > seenTopId }
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBar(
                value = state.query,
                onChange = { onIntent(EventsIntent.Search(it)) },
                placeholder = stringResource(R.string.debug_tools_events_search),
            )
            if (state.entries.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Chip(
                        text = stringResource(R.string.debug_tools_requests_clear),
                        selected = false,
                        onClick = { onIntent(EventsIntent.ClearLog) },
                        icon = R.drawable.debug_tools_ic_delete,
                    )
                }
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = ScreenPadding,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (shown.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(if (state.entries.isEmpty()) R.string.debug_tools_events_empty else R.string.debug_tools_events_no_match),
                            style = descriptionStyle(),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                        )
                    }
                }
                items(shown, key = { it.id }) { event ->
                    EventRow(event, modifier = Modifier.animateItem()) { onIntent(EventsIntent.Select(event.id)) }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = newCount > 0,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            ) {
                QuickAction(
                    text = pluralStringResource(R.plurals.debug_tools_events_new, newCount, newCount.toString()),
                    onClick = { scope.launch { list.animateScrollToItem(0) } },
                    icon = R.drawable.debug_tools_ic_arrow_up,
                    color = Color.White,
                    container = Dt.Ink,
                    modifier = Modifier.shadow(6.dp, Dt.PillShape),
                )
            }
        }
    }
}

@Composable
private fun EventRow(event: LoggedEvent, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val count = remember(event.id) { fieldsOf(event).size }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Dt.Card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val web = event.source == EventSource.WEBVIEW
        KindIcon(event.kind, tint = if (web) Dt.Web else Dt.Ink)
        Ltr {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(event.name, style = titleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tag(timeOf(event), Dt.Muted)
                    if (web) Tag(stringResource(R.string.debug_tools_webview_tag), Dt.Web)
                    Text(
                        pluralStringResource(R.plurals.debug_tools_events_values, count, count.toString()),
                        style = descriptionStyle(),
                    )
                }
            }
        }
    }
}

@Composable
private fun EventDetailPage(event: LoggedEvent, onIntent: (EventsIntent) -> Unit, onCopy: (Int, String) -> Unit) {
    val fields = remember(event.id) { fieldsOf(event) }
    val json = remember(event.id) { pretty(event.properties) }
    val tree = remember(event.id) { foldableJson(event.properties) }
    val web = event.source == EventSource.WEBVIEW
    var mode by rememberSaveable(event.id) { mutableStateOf(EventView.VALUES) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        pinnedHeader(key = "header") {
            SubHeader(
                title = event.name,
                subtitle = timeOf(event),
                onBack = { onIntent(EventsIntent.CloseDetail) },
                leading = { KindIcon(event.kind, tint = if (web) Dt.Web else Dt.Ink) },
                trailing = {
                    IconAction(
                        R.drawable.debug_tools_ic_copy,
                        stringResource(R.string.debug_tools_copy_what, stringResource(R.string.debug_tools_copy_event)),
                        { onCopy(R.string.debug_tools_copy_event, "${event.name}\n$json") },
                    )
                },
            )
        }
        if (web) item(key = "webview") {
            Section(
                title = stringResource(R.string.debug_tools_webview_section),
                description = stringResource(R.string.debug_tools_event_webview_hint),
            ) {
                event.page?.let { page ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.debug_tools_event_page), style = titleStyle())
                        Ltr { SelectionContainer { Text(page, style = codeStyle().copy(color = Dt.Muted)) } }
                    }
                }
            }
        }
        item(key = "mode") {
            PillTabs(
                tabs = EventView.entries,
                selected = mode,
                label = {
                    stringResource(if (it == EventView.VALUES) R.string.debug_tools_events_values_title else R.string.debug_tools_events_json_title)
                },
                onSelect = { mode = it },
            )
        }
        if (mode == EventView.VALUES) item(key = "values") {
            Section(
                title = stringResource(R.string.debug_tools_events_values_title),
                description = stringResource(R.string.debug_tools_events_values_hint),
            ) {
                if (fields.isEmpty()) Text(stringResource(R.string.debug_tools_events_no_values), style = descriptionStyle())
                fields.forEachIndexed { index, leaf ->
                    if (index > 0) HorizontalDivider(color = Dt.Line)
                    ValueRow(leaf) { onCopy(R.string.debug_tools_copy_value, valueText(leaf.value)) }
                }
            }
        }
        if (mode == EventView.JSON) item(key = "json") {
            Section(
                title = stringResource(R.string.debug_tools_events_json_title),
                description = null,
                action = {
                    IconAction(
                        R.drawable.debug_tools_ic_copy,
                        stringResource(R.string.debug_tools_copy_what, stringResource(R.string.debug_tools_events_json_title)),
                        { onCopy(R.string.debug_tools_events_json_title, json) },
                    )
                },
            ) { tree?.let { JsonViewer(it) } ?: CodeBlock(json) }
        }
    }
}

/** An event's page shows its values one by one, or its JSON whole. */
private enum class EventView { VALUES, JSON }

/** One value of the event: its path, the value, and a copy icon. */
@Composable
private fun ValueRow(leaf: JsonLeaf, onCopy: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Ltr {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(leaf.label, style = codeStyle().copy(color = Dt.Muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
                SelectionContainer { Text(valueText(leaf.value), style = codeStyle()) }
            }
        }
        IconAction(R.drawable.debug_tools_ic_copy, stringResource(R.string.debug_tools_copy_what, leaf.label), onCopy)
    }
}

internal fun fieldsOf(event: LoggedEvent): List<JsonLeaf> =
    runCatching { JsonTree.leaves(JsonTree.parse(event.properties)) }.getOrDefault(emptyList())

internal fun valueText(value: JsonValue): String = when (value) {
    is JsonValue.Str -> value.value
    is JsonValue.Num -> value.raw
    is JsonValue.Bool -> value.value.toString()
    JsonValue.Null -> "null"
    is JsonValue.Obj -> "{}"
    is JsonValue.Arr -> "[]"
}

private fun timeOf(event: LoggedEvent): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(event.timeMillis))
