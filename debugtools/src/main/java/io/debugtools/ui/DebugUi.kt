package io.debugtools.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.debugtools.R
import io.debugtools.requests.RequestKind

/**
 * The app's sheet design (light page, white cards, black and grey pills, brand-filled pill tabs), drawn here
 * because this module cannot depend on `:app`. Type comes from the theme around the screen, which is the
 * app's own when the app installed the tools.
 */
internal object Dt {
    val Brand = Color(0xFFFF5028)
    val Ink = Color(0xFF333333)
    val Muted = Color(0xFF737373)
    val Page = Color(0xFFF4F4F4)
    val Card = Color(0xFFFFFFFF)
    val Line = Color(0xFFE6E6EA)
    val Success = Color(0xFF00AF6C)
    val Warning = Color(0xFFE08A00)
    val Danger = Color(0xFFE5484D)
    val Info = Color(0xFF199FFA)

    /** What the app's WebViews did, apart from its own requests. */
    val Web = Color(0xFF7B5CF0)

    /**
     * The share sheets' wash: white at the top turning to a light blush, both see-through. Over the blurred
     * screen behind it reads as frosted glass; where the window cannot blur, the sheet puts white under it.
     */
    val Glass = Brush.verticalGradient(
        0.00f to Color.White.copy(alpha = 0.72f),
        0.09f to Color.White.copy(alpha = 0.72f),
        0.30f to Color(0xFFFCF5F1).copy(alpha = 0.72f),
        1.00f to Color(0xFFFCF5F1).copy(alpha = 0.72f),
    )

    /** Controls drawn on the glass: white, a little see-through. */
    val OnGlass = Color.White.copy(alpha = 0.72f)

    val SheetCorner: Dp = 30.dp
    val PanelCorner: Dp = 24.dp
    val CardShape = RoundedCornerShape(20.dp)
    val FieldShape = RoundedCornerShape(14.dp)
    val PillShape = RoundedCornerShape(100.dp)
    val ButtonHeight: Dp = 48.dp
}

/** What an option does to the running app, shown beside it so nobody has to guess. */
internal enum class Effect { LIVE, RESTART }

@Composable
internal fun titleStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.W500,
    color = Dt.Ink,
)

@Composable
internal fun descriptionStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(
    fontSize = 12.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.W400,
    color = Dt.Muted,
)

@Composable
internal fun codeStyle(): TextStyle = MaterialTheme.typography.bodySmall.copy(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 17.sp,
    color = Dt.Ink,
)

/** A URL or key inside a sentence keeps its own left-to-right order in an Arabic line. */
internal fun ltrIsolate(text: String) = "\u2066$text\u2069"

/** URLs, keys and JSON read left to right whatever the app language is. */
@Composable
internal fun Ltr(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/** The sheet's header: title and a line on what the screen is, and the floating close disc. */
@Composable
internal fun SheetHeader(
    title: String,
    subtitle: String,
    closeLabel: String,
    onClose: () -> Unit,
    version: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = titleStyle().copy(fontSize = 18.sp, lineHeight = 28.sp))
                version?.let { Tag(ltrIsolate("v$it"), Dt.Muted) }
            }
            Text(subtitle, style = descriptionStyle())
        }
        trailing?.let {
            it()
            Spacer(Modifier.width(12.dp))
        }
        CloseDisc(closeLabel, onClose)
    }
}

@Composable
internal fun CloseDisc(label: String, onClick: () -> Unit, @DrawableRes icon: Int = R.drawable.debug_tools_ic_close) {
    Box(
        modifier = Modifier
            .shadow(4.dp, CircleShape)
            .size(40.dp)
            .clip(CircleShape)
            .background(Dt.Card, CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = Dt.Ink, modifier = Modifier.size(18.dp))
    }
}

/** A titled group: what it is and what it changes above, its controls in a white card below. */
@Composable
internal fun Section(
    title: String,
    description: String?,
    modifier: Modifier = Modifier,
    effect: Effect? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = titleStyle())
                    effect?.let { EffectBadge(it) }
                }
                description?.let { Text(it, style = descriptionStyle()) }
            }
            action?.invoke()
        }
        Column(
            modifier = Modifier.fillMaxWidth().clip(Dt.CardShape).background(Dt.Card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
internal fun EffectBadge(effect: Effect) {
    val (text, color) = when (effect) {
        Effect.LIVE -> stringResource(R.string.debug_tools_effect_live) to Dt.Success
        Effect.RESTART -> stringResource(R.string.debug_tools_effect_restart) to Dt.Warning
    }
    Tag(text, color)
}

/** A small tinted pill: a status, a count, a flag. */
@Composable
internal fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.W500),
        color = color,
        maxLines = 1,
        modifier = modifier
            .clip(Dt.PillShape)
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** A whole row that toggles, with what the option does under its name. */
@Composable
internal fun SwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = titleStyle().copy(color = if (enabled) Dt.Ink else Dt.Muted))
            description?.let { Text(it, style = descriptionStyle()) }
        }
        BrandSwitch(checked = checked, onChange = null, enabled = enabled)
    }
}

/** The platform switch in the brand colour; a null [onChange] leaves the taps to the row around it. */
@Composable
internal fun BrandSwitch(checked: Boolean, onChange: ((Boolean) -> Unit)?, enabled: Boolean = true, label: String? = null) {
    Switch(
        modifier = if (label != null) Modifier.semantics { contentDescription = label } else Modifier,
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Dt.Brand,
            checkedBorderColor = Dt.Brand,
            uncheckedTrackColor = Dt.Page,
            uncheckedBorderColor = Dt.Line,
            uncheckedThumbColor = Dt.Muted,
        ),
    )
}

/** The main action of a place: black pill, white label, and its icon before the label. */
@Composable
internal fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = Dt.PillShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Black,
            contentColor = Color.White,
            disabledContainerColor = Color.Black.copy(alpha = 0.4f),
            disabledContentColor = Color.White.copy(alpha = 0.7f),
        ),
        modifier = modifier.height(Dt.ButtonHeight),
    ) {
        ButtonLabel(text, icon)
    }
}

@Composable
private fun ButtonLabel(text: String, @DrawableRes icon: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        icon?.let { Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(18.dp)) }
        Text(text, style = titleStyle().copy(color = Color.Unspecified), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The quieter action beside a primary one: grey pill, dark label. */
@Composable
internal fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Dt.Ink,
    @DrawableRes icon: Int? = null,
    container: Color = Dt.Page,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = Dt.PillShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = color,
            disabledContainerColor = Dt.Page,
            disabledContentColor = Dt.Muted.copy(alpha = 0.6f),
        ),
        elevation = null,
        modifier = modifier.height(Dt.ButtonHeight),
    ) {
        ButtonLabel(text, icon)
    }
}

/** A small grey pill for a one-tap action in a row of shortcuts. */
@Composable
internal fun QuickAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Dt.Ink,
    @DrawableRes icon: Int? = null,
    container: Color = Dt.Page,
) {
    val tint = if (enabled) color else Dt.Muted.copy(alpha = 0.6f)
    Row(
        modifier = modifier
            .clip(Dt.PillShape)
            .background(container)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        icon?.let { Icon(painterResource(it), contentDescription = null, tint = tint, modifier = Modifier.size(16.dp)) }
        Text(text = text, style = titleStyle().copy(fontSize = 13.sp, color = tint), maxLines = 1)
    }
}

/** A round icon button for a field's or a row's own action; its label is read out and shown on long press. */
@Composable
internal fun IconAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Dt.Ink,
    container: Color = Dt.Page,
) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = if (enabled) tint else Dt.Muted.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** A choice to tap, such as a host used before: grey, or outlined in the brand colour when it is the value. */
@Composable
internal fun Chip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .clip(Dt.PillShape)
            .background(if (selected) Dt.Brand.copy(alpha = 0.1f) else Dt.Page)
            .border(1.dp, if (selected) Dt.Brand else Color.Transparent, Dt.PillShape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon?.let { Icon(painterResource(it), contentDescription = null, tint = Dt.Muted, modifier = Modifier.size(14.dp)) }
        Text(
            text,
            style = descriptionStyle().copy(color = if (selected) Dt.Brand else Dt.Ink),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp),
        )
    }
}

/** The app's search field: a grey pill with the search icon, and an X once something is typed. */
@Composable
internal fun SearchBar(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(Dt.PillShape)
            .background(Dt.Card)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.debug_tools_ic_search), contentDescription = null, tint = Dt.Muted, modifier = Modifier.size(18.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = descriptionStyle().copy(fontSize = 14.sp), maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Dt.Ink),
                cursorBrush = SolidColor(Dt.Brand),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (value.isNotEmpty()) ClearIcon(stringResource(R.string.debug_tools_clear, placeholder)) { onChange("") }
    }
}

@Composable
internal fun QuickActions(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** The app's pill tabs: the selected one filled with the brand colour. */
@Composable
internal fun <T> PillTabs(
    tabs: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    badge: (T) -> Int = { 0 },
    unselected: Color = Dt.Card,
    icon: (T) -> Int? = { null },
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tabs.forEach { tab ->
            val isSelected = tab == selected
            Row(
                modifier = Modifier
                    .defaultMinSize(minWidth = 72.dp)
                    .clip(Dt.PillShape)
                    .background(if (isSelected) Dt.Brand else unselected)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(tab) })
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                icon(tab)?.let {
                    Icon(
                        painterResource(it),
                        contentDescription = null,
                        tint = if (isSelected) Color.White else Dt.Ink,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(label(tab), style = titleStyle().copy(color = if (isSelected) Color.White else Dt.Ink), maxLines = 1)
                val count = badge(tab)
                if (count > 0) {
                    Text(
                        count.toString(),
                        style = descriptionStyle().copy(
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = if (isSelected) Dt.Brand else Color.White,
                        ),
                        modifier = Modifier
                            .clip(Dt.PillShape)
                            .background(if (isSelected) Color.White else Dt.Brand)
                            .padding(horizontal = 6.dp),
                    )
                }
            }
        }
    }
}

/** An X that empties a field: small, so the field keeps its width for the value. */
@Composable
internal fun ClearIcon(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.debug_tools_ic_close), contentDescription = description, tint = Dt.Muted)
    }
}

/** The app's text field: quiet border at rest, dark while typing, an X to empty it. */
@Suppress("LongParameterList")
@Composable
internal fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    secret: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
    isError: Boolean = false,
    supporting: String? = null,
    textStyle: TextStyle? = null,
    clearable: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        isError = isError,
        textStyle = textStyle ?: MaterialTheme.typography.bodyMedium.copy(color = Dt.Ink),
        supportingText = supporting?.let { { Text(it) } },
        shape = Dt.FieldShape,
        colors = fieldColors(),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
        trailingIcon = if (clearable && value.isNotEmpty() && enabled) {
            { ClearIcon(stringResource(R.string.debug_tools_clear, label)) { onChange("") } }
        } else {
            null
        },
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = Dt.Line,
    disabledBorderColor = Dt.Line.copy(alpha = 0.5f),
    focusedBorderColor = Dt.Ink,
    focusedLabelColor = Dt.Ink,
    unfocusedLabelColor = Dt.Muted,
    cursorColor = Dt.Brand,
    unfocusedContainerColor = Dt.Card,
    focusedContainerColor = Dt.Card,
    disabledContainerColor = Dt.Page,
)

/** A back arrow and a title, for a page opened inside a tab. */
@Composable
internal fun SubHeader(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CloseDisc(stringResource(R.string.debug_tools_back), onBack, icon = R.drawable.debug_tools_ic_back)
        leading?.invoke()
        Column(modifier = Modifier.weight(1f)) {
            Ltr { Text(title, style = titleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            subtitle?.let { Text(it, style = descriptionStyle()) }
        }
        trailing?.invoke()
    }
}

/**
 * A page's back header that stays at the top while its list scrolls under it, on a light frosted fade of the
 * page colour. Its background spans the list's side padding, so content never shows beside it.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun LazyListScope.pinnedHeader(key: String, content: @Composable () -> Unit) {
    stickyHeader(key = key) {
        Box(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val side = ScreenSide.roundToPx()
                    val wide = constraints.copy(minWidth = constraints.maxWidth + side * 2, maxWidth = constraints.maxWidth + side * 2)
                    val placeable = measurable.measure(wide)
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
                }
                .background(
                    Brush.verticalGradient(
                        0f to Dt.Page,
                        0.62f to Dt.Page.copy(alpha = 0.94f),
                        1f to Dt.Page.copy(alpha = 0f),
                    ),
                )
                .padding(start = ScreenSide, end = ScreenSide, top = 4.dp, bottom = 16.dp),
        ) { content() }
    }
}

private val ScreenSide = 16.dp

internal val ScreenPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)

/** The icon of what a request is about, the same in the log and in the cache list. */
@DrawableRes
internal fun RequestKind.icon(): Int = when (this) {
    RequestKind.SETTINGS -> R.drawable.debug_tools_ic_settings
    RequestKind.CART -> R.drawable.debug_tools_ic_cart
    RequestKind.ORDER -> R.drawable.debug_tools_ic_order
    RequestKind.WISHLIST -> R.drawable.debug_tools_ic_wishlist
    RequestKind.WALLET -> R.drawable.debug_tools_ic_wallet
    RequestKind.NOTIFICATION -> R.drawable.debug_tools_ic_notification
    RequestKind.COUPON -> R.drawable.debug_tools_ic_coupon
    RequestKind.OFFER -> R.drawable.debug_tools_ic_offer
    RequestKind.REVIEW -> R.drawable.debug_tools_ic_review
    RequestKind.SHIPPING -> R.drawable.debug_tools_ic_shipping
    RequestKind.GIFT -> R.drawable.debug_tools_ic_gift
    RequestKind.PRODUCT -> R.drawable.debug_tools_ic_product
    RequestKind.STORE -> R.drawable.debug_tools_ic_store
    RequestKind.CATEGORY -> R.drawable.debug_tools_ic_category
    RequestKind.SEARCH -> R.drawable.debug_tools_ic_search
    RequestKind.HOME -> R.drawable.debug_tools_ic_home
    RequestKind.LOCATION -> R.drawable.debug_tools_ic_location
    RequestKind.USER -> R.drawable.debug_tools_ic_user
    RequestKind.OTHER -> R.drawable.debug_tools_ic_link
}

/** A request's kind as a round icon, so a list reads at a glance. */
@Composable
internal fun KindIcon(kind: RequestKind, modifier: Modifier = Modifier, tint: Color = Dt.Ink) {
    RoundIcon(kind.icon(), modifier, tint)
}

/** An icon in a grey disc, beside a row's text. */
@Composable
internal fun RoundIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = Dt.Ink) {
    Box(
        modifier = modifier.size(36.dp).clip(CircleShape).background(Dt.Page),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

/**
 * Moves between two pages of one place: a page opened slides in from the reading end, going back slides it
 * out the way it came. [forward] says which way the change goes.
 */
@Composable
internal fun <S> SlidingPages(
    target: S,
    forward: (from: S, to: S) -> Boolean,
    modifier: Modifier = Modifier,
    label: String,
    content: @Composable (S) -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    AnimatedContent(
        targetState = target,
        transitionSpec = {
            val ahead = forward(initialState, targetState)
            // The new page enters from the end of the line: the right in English, the left in Arabic.
            val sign = if (ahead != rtl) 1 else -1
            (slideInHorizontally(tween(PAGE_MS)) { it * sign / 3 } + fadeIn(tween(PAGE_MS))) togetherWith
                (slideOutHorizontally(tween(PAGE_MS)) { -it * sign / 3 } + fadeOut(tween(PAGE_MS / 2)))
        },
        modifier = modifier,
        label = label,
    ) { content(it) }
}

private const val PAGE_MS = 260
