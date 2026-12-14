package io.debugtools.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import io.debugtools.R
import io.debugtools.requests.Curl
import io.debugtools.requests.JsonLeaf
import io.debugtools.requests.JsonTree
import io.debugtools.requests.JsonValue
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.PathStep
import io.debugtools.requests.RequestKind
import io.debugtools.requests.ResponseMock
import io.debugtools.requests.WebViewInfo

private enum class RequestsPage { LIST, DETAIL, EDITOR }

/**
 * The request log of this run, live while it is open; a request opens its details, and its response opens in
 * the editor. The list keeps its place when the tester opens a request and comes back.
 */
@Composable
internal fun RequestsTab(state: RequestsState, onIntent: (RequestsIntent) -> Unit, list: LazyListState) {
    val page = when {
        state.editor != null -> RequestsPage.EDITOR
        state.selected != null -> RequestsPage.DETAIL
        else -> RequestsPage.LIST
    }
    SlidingPages(target = page, forward = { from, to -> to.ordinal > from.ordinal }, label = "requests-page") { shown ->
        when (shown) {
            RequestsPage.EDITOR -> state.editor?.let { editor ->
                BackHandler { onIntent(RequestsIntent.CloseEditor) }
                MockEditorPage(editor, onIntent)
            }
            RequestsPage.DETAIL -> state.selected?.let { selected ->
                BackHandler { onIntent(RequestsIntent.CloseDetail) }
                RequestDetailPage(selected, mocked = state.isMocked(selected), onIntent)
            }
            RequestsPage.LIST -> RequestList(state, onIntent, list)
        }
    }
}

@Composable
private fun RequestList(state: RequestsState, onIntent: (RequestsIntent) -> Unit, list: LazyListState) {
    val shown = state.shownEntries
    val topId = shown.firstOrNull()?.id ?: 0L
    val atTop by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    var seenTopId by rememberSaveable { mutableLongStateOf(topId) }
    // At the top the list follows new requests as they come; scrolled down, it stays put and counts them.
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
                onChange = { onIntent(RequestsIntent.Search(it)) },
                placeholder = stringResource(R.string.debug_tools_requests_search),
            )
            // The cache filter at the start, clearing the log at the far end, out of the filter's way.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip(
                        text = stringResource(R.string.debug_tools_requests_show_cached, state.cachedCount.toString()),
                        selected = state.showCached,
                        onClick = { onIntent(RequestsIntent.SetShowCached(!state.showCached)) },
                        icon = R.drawable.debug_tools_ic_flash,
                    )
                    if (state.webViewCount > 0 || state.webViewOnly) {
                        Chip(
                            text = stringResource(R.string.debug_tools_requests_webview_only, state.webViewCount.toString()),
                            selected = state.webViewOnly,
                            onClick = { onIntent(RequestsIntent.SetWebViewOnly(!state.webViewOnly)) },
                            icon = R.drawable.debug_tools_ic_web,
                        )
                    }
                }
                if (state.entries.isNotEmpty()) {
                    Chip(
                        text = stringResource(R.string.debug_tools_requests_clear),
                        selected = false,
                        onClick = { onIntent(RequestsIntent.ClearLog) },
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
                if (state.mocks.isNotEmpty()) {
                    item(key = "mocks") { MocksSection(state.mocks, onIntent) }
                }
                if (shown.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(if (state.entries.isEmpty()) R.string.debug_tools_requests_empty else R.string.debug_tools_requests_no_match),
                            style = descriptionStyle(),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                        )
                    }
                }
                items(shown, key = { it.id }) { exchange ->
                    RequestRow(
                        exchange,
                        mocked = state.isMocked(exchange),
                        modifier = Modifier.animateItem(),
                    ) { onIntent(RequestsIntent.Select(exchange.id)) }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = newCount > 0,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            ) {
                QuickAction(
                    text = pluralStringResource(R.plurals.debug_tools_requests_new, newCount, newCount.toString()),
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
private fun MocksSection(mocks: List<ResponseMock>, onIntent: (RequestsIntent) -> Unit) {
    Section(
        title = stringResource(R.string.debug_tools_mocks_title),
        description = stringResource(R.string.debug_tools_mocks_hint),
        effect = Effect.LIVE,
    ) {
        mocks.forEachIndexed { index, mock ->
            if (index > 0) HorizontalDivider(color = Dt.Line)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindIcon(RequestKind.of(mock.path), tint = Dt.Brand)
                Column(
                    modifier = Modifier.weight(1f).clickable(role = Role.Button) { onIntent(RequestsIntent.EditMock(mock.key)) },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Ltr {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MethodTag(mock.method)
                            CodeTag(mock.code)
                        }
                    }
                    Ltr { Text(mock.path, style = codeStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                BrandSwitch(
                    checked = mock.enabled,
                    onChange = { onIntent(RequestsIntent.SetMockEnabled(mock.key, it)) },
                    label = stringResource(R.string.debug_tools_mock_toggle, "${mock.method} ${mock.path}"),
                )
                ClearIcon(stringResource(R.string.debug_tools_mock_remove, mock.path)) { onIntent(RequestsIntent.RemoveMock(mock.key)) }
            }
        }
    }
}

@Composable
private fun RequestRow(exchange: LoggedExchange, mocked: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
        val web = exchange.webView
        KindIcon(
            exchange.kind,
            tint = when {
                web != null -> Dt.Web
                exchange.mocked || mocked -> Dt.Brand
                else -> Dt.Ink
            },
        )
        Ltr {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MethodTag(exchange.method)
                    // A WebView reports a status only when a request fails: no status there is no failure.
                    when {
                        exchange.code != null -> CodeTag(exchange.code)
                        web == null || exchange.error != null -> Tag(stringResource(R.string.debug_tools_request_failed), Dt.Danger)
                    }
                    if (web != null) Tag(stringResource(R.string.debug_tools_webview_tag), Dt.Web)
                    if (web?.mainFrame == true) Tag(stringResource(R.string.debug_tools_webview_page_tag), Dt.Muted)
                    if (exchange.mocked) Tag(stringResource(R.string.debug_tools_request_mocked), Dt.Brand)
                    if (exchange.fromCache) Tag(stringResource(R.string.debug_tools_request_cached), Dt.Info)
                    if (mocked && !exchange.mocked) Tag(stringResource(R.string.debug_tools_request_mock_next), Dt.Brand)
                    if (web == null || exchange.tookMs > 0) {
                        Text(
                            stringResource(R.string.debug_tools_request_took, exchange.tookMs.toString()),
                            style = descriptionStyle(),
                        )
                    }
                }
                Text(exchange.endpoint?.template ?: exchange.path, style = codeStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(host(exchange.url), style = descriptionStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RequestDetailPage(exchange: LoggedExchange, mocked: Boolean, onIntent: (RequestsIntent) -> Unit) {
    val prettyResponse = remember(exchange.id) { exchange.responseBody?.let(::pretty) }
    val prettyRequest = remember(exchange.id) { exchange.requestBody?.let(::pretty) }
    val responseJson = remember(exchange.id) { foldableJson(exchange.responseBody) }
    val requestJson = remember(exchange.id) { foldableJson(exchange.requestBody) }
    val web = exchange.webView
    var reveal by rememberSaveable(exchange.id) { mutableStateOf(false) }
    fun copy(what: Int, text: String) = onIntent(RequestsIntent.Copy(what, text))
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = ScreenPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        pinnedHeader(key = "header") {
            SubHeader(
                title = "${exchange.method} ${exchange.path}",
                subtitle = host(exchange.url),
                onBack = { onIntent(RequestsIntent.CloseDetail) },
                leading = { KindIcon(exchange.kind, tint = if (web != null) Dt.Web else Dt.Ink) },
            )
        }
        item(key = "actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        stringResource(R.string.debug_tools_share_curl),
                        { onIntent(RequestsIntent.ShareCurl(exchange.id)) },
                        modifier = Modifier.weight(1f),
                        icon = R.drawable.debug_tools_ic_share,
                    )
                    // A mock answers the app's own clients; a WebView's request never reaches them.
                    if (web == null) {
                        SecondaryButton(
                            stringResource(if (mocked) R.string.debug_tools_edit_mock else R.string.debug_tools_edit_response),
                            { onIntent(RequestsIntent.EditResponse(exchange.id)) },
                            modifier = Modifier.weight(1f),
                            icon = R.drawable.debug_tools_ic_edit,
                            container = Dt.Card,
                        )
                    }
                }
                Text(stringResource(R.string.debug_tools_share_curl_hint), style = descriptionStyle())
            }
        }
        if (web != null) item(key = "webview") { WebViewSection(web, exchange.tookMs, ::copy) }
        item(key = "copy") {
            Section(title = stringResource(R.string.debug_tools_copy_title), description = stringResource(R.string.debug_tools_copy_hint)) {
                CopyRow(R.string.debug_tools_copy_base_url, baseUrlOf(exchange)) { copy(R.string.debug_tools_copy_base_url, it) }
                HorizontalDivider(color = Dt.Line)
                CopyRow(R.string.debug_tools_copy_url, exchange.url) { copy(R.string.debug_tools_copy_url, it) }
                HorizontalDivider(color = Dt.Line)
                CopyRow(R.string.debug_tools_copy_curl, stringResource(R.string.debug_tools_copy_curl_hint), code = false) {
                    copy(R.string.debug_tools_copy_curl, Curl.of(exchange))
                }
            }
        }
        item(key = "request") {
            Section(
                title = stringResource(R.string.debug_tools_request_section),
                description = null,
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuickAction(
                            stringResource(if (reveal) R.string.debug_tools_hide_secrets else R.string.debug_tools_reveal_secrets),
                            { reveal = !reveal },
                        )
                        IconAction(
                            R.drawable.debug_tools_ic_copy,
                            stringResource(R.string.debug_tools_copy_request),
                            { copy(R.string.debug_tools_copy_request, requestText(exchange)) },
                        )
                    }
                },
            ) {
                CodeBlock(exchange.url)
                HeadersBlock(exchange.requestHeaders, reveal)
                requestJson?.let { JsonViewer(it) } ?: prettyRequest?.let { CodeBlock(it) }
            }
        }
        item(key = "response") {
            Section(
                title = stringResource(R.string.debug_tools_response_section),
                description = exchange.error ?: when {
                    web != null && exchange.code == null -> stringResource(R.string.debug_tools_webview_no_response)
                    else -> stringResource(R.string.debug_tools_request_took, exchange.tookMs.toString())
                },
                action = {
                    IconAction(
                        R.drawable.debug_tools_ic_copy,
                        stringResource(R.string.debug_tools_copy_response),
                        { copy(R.string.debug_tools_copy_response, prettyResponse ?: exchange.responseBody.orEmpty()) },
                        enabled = exchange.responseBody != null,
                    )
                },
            ) {
                exchange.code?.let { Ltr { CodeTag(it) } }
                HeadersBlock(exchange.responseHeaders, reveal)
                when {
                    responseJson != null -> JsonViewer(responseJson)
                    prettyResponse != null -> CodeBlock(prettyResponse)
                    web == null -> CodeBlock(stringResource(R.string.debug_tools_response_no_body))
                }
            }
        }
    }
}

/** What the WebView said about a request: the pages around it, what kind it is and how it went. */
@Composable
private fun WebViewSection(web: WebViewInfo, tookMs: Long, copy: (Int, String) -> Unit) {
    fun yesNo(value: Boolean) = if (value) R.string.debug_tools_webview_yes else R.string.debug_tools_webview_no
    Section(
        title = stringResource(R.string.debug_tools_webview_section),
        description = stringResource(R.string.debug_tools_webview_section_hint),
    ) {
        web.openedUrl?.let { url ->
            CopyRow(R.string.debug_tools_webview_opened, url) { copy(R.string.debug_tools_webview_opened, it) }
            HorizontalDivider(color = Dt.Line)
        }
        web.pageUrl?.takeIf { it != web.openedUrl }?.let { url ->
            CopyRow(R.string.debug_tools_webview_page, url) { copy(R.string.debug_tools_webview_page, it) }
            HorizontalDivider(color = Dt.Line)
        }
        InfoRow(
            R.string.debug_tools_webview_kind,
            stringResource(if (web.mainFrame) R.string.debug_tools_webview_kind_page else R.string.debug_tools_webview_kind_call),
        )
        if (web.mainFrame) {
            InfoRow(
                R.string.debug_tools_webview_loaded,
                if (web.loaded) {
                    stringResource(R.string.debug_tools_request_took, tookMs.toString())
                } else {
                    stringResource(R.string.debug_tools_webview_no)
                },
            )
        }
        InfoRow(R.string.debug_tools_webview_redirect, stringResource(yesNo(web.redirect)))
        InfoRow(R.string.debug_tools_webview_gesture, stringResource(yesNo(web.userGesture)))
        web.userAgent?.let { agent ->
            HorizontalDivider(color = Dt.Line)
            CopyRow(R.string.debug_tools_webview_user_agent, agent) { copy(R.string.debug_tools_webview_user_agent, it) }
        }
    }
}

/** A fact about a request: what it is, and its value. */
@Composable
private fun InfoRow(what: Int, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(what), style = titleStyle(), modifier = Modifier.weight(1f))
        Text(value, style = descriptionStyle())
    }
}

/** A value to copy: what it is, the value (or a word on it), and the copy icon. */
@Composable
private fun CopyRow(what: Int, shown: String, code: Boolean = true, onCopy: (String) -> Unit) {
    val label = stringResource(what)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = titleStyle())
            if (code) {
                Ltr { Text(shown, style = codeStyle().copy(color = Dt.Muted), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            } else {
                Text(shown, style = descriptionStyle())
            }
        }
        IconAction(R.drawable.debug_tools_ic_copy, stringResource(R.string.debug_tools_copy_what, label), { onCopy(shown) })
    }
}

/** The URL up to where the endpoint starts: the API's base URL on the host the request really went to. */
internal fun baseUrlOf(exchange: LoggedExchange): String {
    val url = exchange.url.substringBefore('?')
    val template = exchange.endpoint?.template ?: return url.substringBefore("://") + "://" + host(url) + "/"
    val depth = if (template == "/") 0 else template.split('/').size
    val segments = url.substringAfter("://").split('/')
    return url.substringBefore("://") + "://" + segments.dropLast(depth).joinToString("/").trimEnd('/') + "/"
}

/** The request as text: the line, every header as sent, and the body. */
private fun requestText(exchange: LoggedExchange): String = buildString {
    appendLine("${exchange.method} ${exchange.url}")
    exchange.requestHeaders.forEach { (name, value) -> appendLine("$name: $value") }
    exchange.requestBody?.let { appendLine().append(it) }
}.trimEnd()

/** Tokens and access keys are cut short on screen until the tester reveals them: screenshots travel. */
@Composable
private fun HeadersBlock(headers: List<Pair<String, String>>, reveal: Boolean) {
    if (headers.isEmpty()) return
    CodeBlock(headers.joinToString("\n") { (name, value) -> "$name: ${if (reveal) value else masked(name, value)}" })
}

internal fun masked(name: String, value: String): String {
    val sensitive = name.lowercase().let { lower -> SENSITIVE.any { it in lower } }
    return if (sensitive && value.length > SHOWN_CHARS) value.take(SHOWN_CHARS) + "…" else value
}

private val SENSITIVE = listOf("authorization", "cookie", "token", "secret", "cf-access-client", "api-key", "apikey")
private const val SHOWN_CHARS = 6

/** Selectable, left to right, and cut short so a huge body cannot stall the screen. */
@Composable
internal fun CodeBlock(text: String) {
    val shown = if (text.length > MAX_SHOWN) text.take(MAX_SHOWN) + "\n…" else text
    Ltr {
        SelectionContainer {
            Text(
                shown,
                style = codeStyle(),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Dt.Page)
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun MockEditorPage(editor: MockEditor, onIntent: (RequestsIntent) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = ScreenPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            pinnedHeader(key = "header") {
                SubHeader(
                    title = "${editor.method} ${editor.path}",
                    subtitle = stringResource(R.string.debug_tools_editor_hint),
                    onBack = { onIntent(RequestsIntent.CloseEditor) },
                )
            }
            item(key = "code") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(
                        value = editor.code,
                        onChange = { onIntent(RequestsIntent.EditCode(it)) },
                        label = stringResource(R.string.debug_tools_editor_code),
                        keyboardType = KeyboardType.Number,
                        clearable = false,
                        modifier = Modifier.weight(1f),
                    )
                    if (editor.isJson) {
                        PillTabs(
                            tabs = EditorMode.entries,
                            selected = editor.mode,
                            label = {
                                stringResource(if (it == EditorMode.FIELDS) R.string.debug_tools_editor_fields else R.string.debug_tools_editor_raw)
                            },
                            onSelect = { onIntent(RequestsIntent.SetMode(it)) },
                            modifier = Modifier.weight(1.4f),
                        )
                    }
                }
            }
            when (editor.mode) {
                EditorMode.FIELDS -> {
                    val fields = editor.fields
                    item(key = "fields-hint") {
                        Text(stringResource(R.string.debug_tools_editor_fields_hint, fields.size.toString()), style = descriptionStyle())
                    }
                    items(fields, key = { "field-${it.label}" }) { leaf ->
                        JsonLeafEditor(
                            leaf = leaf,
                            numberDraft = editor.numberDrafts[leaf.label],
                            onString = { path, text -> onIntent(RequestsIntent.EditString(path, text)) },
                            onNumber = { path, label, text -> onIntent(RequestsIntent.EditNumber(path, label, text)) },
                            onBoolean = { path, value -> onIntent(RequestsIntent.EditBoolean(path, value)) },
                        )
                    }
                }
                EditorMode.RAW -> item(key = "raw") {
                    Ltr {
                        Field(
                            value = editor.raw,
                            onChange = { onIntent(RequestsIntent.EditRaw(it)) },
                            label = stringResource(R.string.debug_tools_editor_body),
                            singleLine = false,
                            minLines = 12,
                            textStyle = codeStyle(),
                            clearable = false,
                        )
                    }
                }
            }
        }
        ActionBar {
            SecondaryButton(stringResource(R.string.debug_tools_cancel), { onIntent(RequestsIntent.CloseEditor) }, Modifier.weight(1f))
            PrimaryButton(
                stringResource(R.string.debug_tools_editor_save),
                { onIntent(RequestsIntent.SaveMock) },
                Modifier.weight(2f),
                icon = R.drawable.debug_tools_ic_flash,
            )
        }
    }
}

/** One field of a JSON document, with the control its type needs: text, number, or a true/false switch. */
@Composable
internal fun JsonLeafEditor(
    leaf: JsonLeaf,
    numberDraft: String?,
    onString: (List<PathStep>, String) -> Unit,
    onNumber: (List<PathStep>, String, String) -> Unit,
    onBoolean: (List<PathStep>, Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dt.Card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Ltr {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(leaf.label, style = codeStyle(), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Tag(typeName(leaf.value), Dt.Muted)
            }
        }
        when (val value = leaf.value) {
            is JsonValue.Str -> Ltr {
                Field(
                    value = value.value,
                    onChange = { onString(leaf.path, it) },
                    label = stringResource(R.string.debug_tools_editor_value),
                    singleLine = false,
                )
            }
            is JsonValue.Num -> {
                val text = numberDraft ?: value.raw
                Ltr {
                    Field(
                        value = text,
                        onChange = { onNumber(leaf.path, leaf.label, it) },
                        label = stringResource(R.string.debug_tools_editor_value),
                        keyboardType = KeyboardType.Decimal,
                        isError = JsonTree.number(text) == null,
                        supporting = if (JsonTree.number(text) == null) stringResource(R.string.debug_tools_editor_not_number) else null,
                        clearable = false,
                    )
                }
            }
            is JsonValue.Bool -> SwitchRow(
                title = value.value.toString(),
                description = null,
                checked = value.value,
                onChange = { onBoolean(leaf.path, it) },
            )
            JsonValue.Null -> Text(stringResource(R.string.debug_tools_editor_null), style = descriptionStyle())
            is JsonValue.Obj, is JsonValue.Arr -> Text(stringResource(R.string.debug_tools_editor_empty), style = descriptionStyle())
        }
    }
}

@Composable
private fun typeName(value: JsonValue): String = when (value) {
    is JsonValue.Str -> "text"
    is JsonValue.Num -> "number"
    is JsonValue.Bool -> "true/false"
    JsonValue.Null -> "null"
    is JsonValue.Obj -> "{ }"
    is JsonValue.Arr -> "[ ]"
}

@Composable
internal fun MethodTag(method: String) {
    val color = when (method) {
        "GET" -> Dt.Info
        "POST" -> Dt.Success
        "DELETE" -> Dt.Danger
        else -> Dt.Warning
    }
    Tag(method, color)
}

@Composable
internal fun CodeTag(code: Int) {
    val color = when (code) {
        in 200..299 -> Dt.Success
        in 300..399 -> Dt.Info
        in 400..499 -> Dt.Warning
        else -> Dt.Danger
    }
    Tag(code.toString(), color)
}

/** A white bar pinned at the bottom of a page for its actions. */
@Composable
internal fun ActionBar(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Dt.Card)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

private fun host(url: String) = url.substringAfter("://").substringBefore('/')

internal fun pretty(body: String): String = runCatching { JsonTree.write(JsonTree.parse(body)) }.getOrDefault(body)

private const val MAX_SHOWN = 20_000
