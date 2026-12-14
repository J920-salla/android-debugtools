package io.debugtools.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.debugtools.R

/**
 * The tools' row in the app's account list (debug builds only): what the tools change right now, and a
 * tap opens them. It takes the app's theme from where the app draws it.
 */
@Composable
fun DebugToolsEntryCard(modifier: Modifier = Modifier) {
    val status by rememberToolsStatus()
    val context = LocalContext.current
    DebugToolsEntryCardContent(
        status = status ?: return,
        onClick = { DebugToolsActivity.open(context) },
        modifier = modifier,
    )
}

@Composable
internal fun DebugToolsEntryCardContent(status: ToolsStatus, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(Dt.CardShape)
            .background(Dt.Card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(Dt.Brand.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.debug_tools_ic_wrench), contentDescription = null, tint = Dt.Brand, modifier = Modifier.size(22.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.debug_tools_title), style = titleStyle())
            Text(
                text = statusLine(status),
                style = descriptionStyle().copy(color = if (status.changesAnything) Dt.Warning else Dt.Muted),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(painterResource(R.drawable.debug_tools_ic_chevron), contentDescription = null, tint = Dt.Muted, modifier = Modifier.size(18.dp))
    }
}

@Preview(name = "Arabic, custom hosts", locale = "ar", backgroundColor = 0xFFF4F4F4, showBackground = true)
@Composable
private fun DebugToolsEntryCardPreview() {
    DebugToolsTheme(darkTheme = false) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            DebugToolsEntryCardContent(ToolsStatus(true, listOf("api-664c.beta.example.com"), noCache = 1, mocks = 2), onClick = {})
        }
    }
}

@Preview(name = "English, build hosts", locale = "en", backgroundColor = 0xFFF4F4F4, showBackground = true)
@Composable
private fun DebugToolsEntryCardBuildPreview() {
    DebugToolsTheme(darkTheme = false) {
        DebugToolsEntryCardContent(ToolsStatus(true, emptyList(), noCache = 0, mocks = 0), onClick = {})
    }
}
