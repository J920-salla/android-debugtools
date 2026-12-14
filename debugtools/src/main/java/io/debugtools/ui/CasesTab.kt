package io.debugtools.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.debugtools.R
import io.debugtools.cases.DebugScreen
import io.debugtools.cases.SavedCase
import io.debugtools.cases.ScreenKind
import io.debugtools.requests.LoggedExchange
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Use cases: the screens of this run, each opening on its requests to save as a case, then the saved
 * cases, each opening its screen again with the saved responses.
 */
@Composable
internal fun CasesTab(state: CasesState, onIntent: (CasesIntent) -> Unit, list: LazyListState) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    // One section at a time, each with the whole page, as an event's values and JSON.
    var section by rememberSaveable { mutableStateOf(CasesSection.ACTIVE) }
    Column(modifier = Modifier.fillMaxSize()) {
        state.active?.let { case ->
            ActiveCaseBanner(case, waiting = case.id == state.waitingId) { onIntent(CasesIntent.Stop) }
        }
        PillTabs(
            tabs = CasesSection.entries,
            selected = section,
            label = {
                stringResource(if (it == CasesSection.ACTIVE) R.string.debug_tools_cases_active_title else R.string.debug_tools_cases_saved_title)
            },
            onSelect = { section = it },
            badge = { if (it == CasesSection.ACTIVE) state.visits.size else state.saved.size },
            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
        )
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f),
            contentPadding = ScreenPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (section == CasesSection.ACTIVE) activeSection(state, onIntent) else savedSection(state, onIntent) { deleting = it }
        }
    }
    state.saved.firstOrNull { it.id == deleting }?.let { case ->
        ConfirmDialog(
            title = stringResource(R.string.debug_tools_cases_delete_title),
            text = stringResource(R.string.debug_tools_cases_delete_message, case.name),
            confirm = stringResource(R.string.debug_tools_cases_delete_yes),
            onConfirm = {
                onIntent(CasesIntent.Delete(case.id))
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

/** The two sections of the tab, one shown at a time. */
private enum class CasesSection { ACTIVE, SAVED }

private fun LazyListScope.activeSection(state: CasesState, onIntent: (CasesIntent) -> Unit) {
    item(key = "active-hint") {
        Hints(stringResource(R.string.debug_tools_cases_active_hint), stringResource(R.string.debug_tools_cases_freeze_hint))
    }
    if (state.visits.isEmpty()) {
        item(key = "active-empty") { Text(stringResource(R.string.debug_tools_cases_active_empty), style = descriptionStyle()) }
    }
    items(state.visits, key = { "visit-${it.visit.id}" }) { card ->
        VisitCardView(card, now = card.visit.id == state.currentVisitId, state = state, onIntent = onIntent)
    }
}

private fun LazyListScope.savedSection(state: CasesState, onIntent: (CasesIntent) -> Unit, onDelete: (String) -> Unit) {
    item(key = "saved-hint") { Hints(stringResource(R.string.debug_tools_cases_saved_hint)) }
    item(key = "folder") { FolderRow(state.folder, hasCases = state.saved.isNotEmpty(), onIntent = onIntent) }
    if (state.folder != null && state.saved.isEmpty()) {
        item(key = "saved-empty") { Text(stringResource(R.string.debug_tools_cases_saved_empty), style = descriptionStyle()) }
    }
    items(state.saved, key = { "case-${it.id}" }) { case ->
        SavedCaseRow(
            case = case,
            showing = case.id == state.showingId,
            waiting = case.id == state.waitingId,
            onIntent = onIntent,
            onDelete = { onDelete(case.id) },
        )
    }
}

@Composable
private fun Hints(vararg lines: String) {
    Column(modifier = Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEach { Text(it, style = descriptionStyle()) }
    }
}

@Composable
private fun VisitCardView(card: VisitCard, now: Boolean, state: CasesState, onIntent: (CasesIntent) -> Unit) {
    val screen = card.visit.screen
    val expanded = state.expandedId == card.visit.id
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dt.Card),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onIntent(CasesIntent.Expand(card.visit.id)) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundIcon(screen.kind.icon())
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ScreenTitle(screen)
                TagLine {
                    Tag(timeOf(card.visit.startedAt), Dt.Muted)
                    if (now) Tag(stringResource(R.string.debug_tools_cases_now), Dt.Success)
                    OpenTag(screen)
                    Tag(pluralStringResource(R.plurals.debug_tools_cases_requests, card.requests.size, card.requests.size.toString()), Dt.Muted)
                }
            }
        }
        if (expanded) VisitRequests(card, state, onIntent)
    }
}

@Composable
private fun VisitRequests(card: VisitCard, state: CasesState, onIntent: (CasesIntent) -> Unit) {
    Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = Dt.Line)
        if (!card.visit.screen.canOpen) Text(stringResource(R.string.debug_tools_cases_no_link_hint), style = descriptionStyle())
        // The name and Save first, so a long list of requests never hides them.
        Field(
            value = state.name,
            onChange = { onIntent(CasesIntent.Name(it)) },
            label = stringResource(R.string.debug_tools_cases_name),
        )
        PrimaryButton(
            stringResource(R.string.debug_tools_cases_save),
            { onIntent(CasesIntent.Save) },
            modifier = Modifier.fillMaxWidth(),
            enabled = state.canSave,
            icon = R.drawable.debug_tools_ic_case,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickAction(stringResource(R.string.debug_tools_cases_select_all), { onIntent(CasesIntent.SelectAll(true)) })
            QuickAction(stringResource(R.string.debug_tools_cases_select_none), { onIntent(CasesIntent.SelectAll(false)) })
        }
        card.requests.forEach { exchange ->
            RequestPick(exchange, picked = exchange.id in state.selected) { onIntent(CasesIntent.Toggle(exchange.id)) }
        }
    }
}

/** One request of the screen, picked or not for the case; one without a text answer cannot be. */
@Composable
private fun RequestPick(exchange: LoggedExchange, picked: Boolean, onToggle: () -> Unit) {
    val savable = CasesViewModel.savable(exchange)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = savable, role = Role.Checkbox, onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = picked,
            onCheckedChange = null,
            enabled = savable,
            colors = CheckboxDefaults.colors(checkedColor = Dt.Brand, uncheckedColor = Dt.Muted),
        )
        Ltr {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MethodTag(exchange.method)
                    exchange.code?.let { CodeTag(it) }
                    if (!savable) Tag(stringResource(R.string.debug_tools_cases_no_body), Dt.Muted)
                }
                Text(exchange.endpoint?.template ?: exchange.path, style = codeStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The cases' folder with its change button, then, once there is one, importing cases into it and sharing them all
 * in one file.
 */
@Composable
private fun FolderRow(folder: String?, hasCases: Boolean, onIntent: (CasesIntent) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dt.Card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoundIcon(R.drawable.debug_tools_ic_file)
            Text(
                if (folder != null) stringResource(R.string.debug_tools_cases_folder, folder) else stringResource(R.string.debug_tools_cases_folder_none),
                style = if (folder != null) titleStyle() else descriptionStyle(),
                modifier = Modifier.weight(1f),
            )
            if (folder != null) QuickAction(stringResource(R.string.debug_tools_cases_change_folder), { onIntent(CasesIntent.PickFolder) })
        }
        if (folder == null) {
            SecondaryButton(
                stringResource(R.string.debug_tools_cases_pick_folder),
                { onIntent(CasesIntent.PickFolder) },
                modifier = Modifier.fillMaxWidth(),
                icon = R.drawable.debug_tools_ic_file,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    stringResource(R.string.debug_tools_cases_import),
                    { onIntent(CasesIntent.PickImport) },
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.debug_tools_ic_import,
                )
                SecondaryButton(
                    stringResource(R.string.debug_tools_cases_share_all),
                    { onIntent(CasesIntent.ShareAll) },
                    modifier = Modifier.weight(1f),
                    enabled = hasCases,
                    icon = R.drawable.debug_tools_ic_share,
                )
            }
            Text(stringResource(R.string.debug_tools_cases_import_hint), style = descriptionStyle())
        }
    }
}

/**
 * A saved case: its icon, name and screen with the delete icon on the first line, its tags on their own line
 * (they wrap rather than squeeze the text), and its action across the card.
 */
@Composable
private fun SavedCaseRow(case: SavedCase, showing: Boolean, waiting: Boolean, onIntent: (CasesIntent) -> Unit, onDelete: () -> Unit) {
    val active = showing || waiting
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) Dt.Brand.copy(alpha = ACTIVE_TINT) else Dt.Card)
            // The case answering now stands out from the others.
            .then(if (active) Modifier.border(1.5.dp, Dt.Brand, RoundedCornerShape(16.dp)) else Modifier)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoundIcon(case.screen.kind.icon(), tint = Dt.Brand)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(case.name, style = titleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                ScreenTitle(case.screen, muted = true)
            }
            IconAction(
                R.drawable.debug_tools_ic_share,
                stringResource(R.string.debug_tools_cases_share, case.name),
                { onIntent(CasesIntent.Share(case.id)) },
            )
            ClearIcon(stringResource(R.string.debug_tools_cases_delete, case.name), onDelete)
        }
        TagLine {
            if (showing) Tag(stringResource(R.string.debug_tools_cases_showing), Dt.Success)
            if (waiting) Tag(stringResource(R.string.debug_tools_cases_waiting), Dt.Info)
            OpenTag(case.screen)
            Tag(stringResource(R.string.debug_tools_cases_build, case.appVersion), Dt.Muted)
            Tag(pluralStringResource(R.plurals.debug_tools_cases_responses, case.responses.size, case.responses.size.toString()), Dt.Muted)
        }
        if (showing || waiting) {
            SecondaryButton(
                stringResource(R.string.debug_tools_cases_stop),
                { onIntent(CasesIntent.Stop) },
                modifier = Modifier.fillMaxWidth(),
                icon = R.drawable.debug_tools_ic_stop,
                container = Dt.Card,
            )
        } else {
            // A screen with no link is armed, then opened by the tester; one with a link opens at once.
            SecondaryButton(
                stringResource(if (case.screen.canOpen) R.string.debug_tools_cases_open else R.string.debug_tools_cases_arm),
                { onIntent(CasesIntent.Open(case.id)) },
                modifier = Modifier.fillMaxWidth(),
                color = Dt.Brand,
                icon = R.drawable.debug_tools_ic_play,
            )
        }
    }
}

/** How a case reaches its screen: by its link at once, or armed until the tester opens it. */
@Composable
private fun OpenTag(screen: DebugScreen) {
    if (screen.canOpen) {
        Tag(stringResource(R.string.debug_tools_cases_direct), Dt.Success)
    } else {
        Tag(stringResource(R.string.debug_tools_cases_no_link), Dt.Warning)
    }
}

/** The case answering now (or waiting for its screen), above both sections, with its stop button. */
@Composable
private fun ActiveCaseBanner(case: SavedCase, waiting: Boolean, onStop: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Dt.Brand.copy(alpha = ACTIVE_TINT))
            .border(1.5.dp, Dt.Brand, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RoundIcon(R.drawable.debug_tools_ic_play, tint = Dt.Brand)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.debug_tools_cases_active_now), style = titleStyle().copy(color = Dt.Brand))
            Text(
                listOf(
                    case.name,
                    stringResource(if (waiting) R.string.debug_tools_cases_waiting else R.string.debug_tools_cases_showing),
                ).joinToString(" · "),
                style = descriptionStyle(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        QuickAction(stringResource(R.string.debug_tools_cases_stop), onStop, icon = R.drawable.debug_tools_ic_stop, container = Dt.Card)
    }
}

private const val ACTIVE_TINT = 0.08f

/** Tags that wrap to a second line instead of squeezing what is beside them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagLine(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** The screen's kind and what it is about: "Product details · Oud". */
@Composable
private fun ScreenTitle(screen: DebugScreen, muted: Boolean = false) {
    val kind = screen.kind.title()?.let { stringResource(it) } ?: screen.name
    val text = listOfNotNull(kind, screen.detail?.takeIf { it.isNotBlank() }).joinToString(" · ")
    Text(
        text,
        style = if (muted) descriptionStyle() else titleStyle(),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun ScreenKind.title(): Int? = when (this) {
    ScreenKind.HOME -> R.string.debug_tools_screen_home
    ScreenKind.PRODUCT -> R.string.debug_tools_screen_product
    ScreenKind.STORE -> R.string.debug_tools_screen_store
    ScreenKind.SEARCH -> R.string.debug_tools_screen_search
    ScreenKind.OFFERS -> R.string.debug_tools_screen_offers
    ScreenKind.COUPONS -> R.string.debug_tools_screen_coupons
    ScreenKind.CATEGORIES -> R.string.debug_tools_screen_categories
    ScreenKind.CATEGORY -> R.string.debug_tools_screen_category
    ScreenKind.CARTS -> R.string.debug_tools_screen_carts
    ScreenKind.ORDERS -> R.string.debug_tools_screen_orders
    ScreenKind.WALLET -> R.string.debug_tools_screen_wallet
    ScreenKind.OTHER -> null
}

@DrawableRes
private fun ScreenKind.icon(): Int = when (this) {
    ScreenKind.HOME -> R.drawable.debug_tools_ic_home
    ScreenKind.PRODUCT -> R.drawable.debug_tools_ic_product
    ScreenKind.STORE -> R.drawable.debug_tools_ic_store
    ScreenKind.SEARCH -> R.drawable.debug_tools_ic_search
    ScreenKind.OFFERS -> R.drawable.debug_tools_ic_offer
    ScreenKind.COUPONS -> R.drawable.debug_tools_ic_coupon
    ScreenKind.CATEGORIES, ScreenKind.CATEGORY -> R.drawable.debug_tools_ic_category
    ScreenKind.CARTS -> R.drawable.debug_tools_ic_cart
    ScreenKind.ORDERS -> R.drawable.debug_tools_ic_order
    ScreenKind.WALLET -> R.drawable.debug_tools_ic_wallet
    ScreenKind.OTHER -> R.drawable.debug_tools_ic_link
}

private fun timeOf(millis: Long): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(millis))
