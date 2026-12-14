package io.debugtools.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.debugtools.R
import io.debugtools.requests.JsonLine
import io.debugtools.requests.JsonOutline
import io.debugtools.requests.JsonTree
import io.debugtools.requests.JsonValue
import io.debugtools.requests.PathStep

/** [text] as a JSON object or array the viewer can fold, or null when it is not one. */
internal fun foldableJson(text: String?): JsonValue? = text
    ?.let { runCatching { JsonTree.parse(it) }.getOrNull() }
    ?.takeIf { it is JsonValue.Obj || it is JsonValue.Arr }

/**
 * A JSON document whose objects and arrays fold and open with a tap. Large parts start folded
 * ([JsonOutline.foldedByDefault]), so a long response opens on its outline; "open all" and "fold all" sit on top.
 * Selectable, left to right, and cut at [MAX_LINES] lines so a huge document cannot stall the screen.
 */
@Composable
internal fun JsonViewer(root: JsonValue, modifier: Modifier = Modifier) {
    var folded by remember(root) { mutableStateOf(JsonOutline.foldedByDefault(root)) }
    val lines = remember(root, folded) { JsonOutline.lines(root, folded) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QuickAction(stringResource(R.string.debug_tools_json_open_all), { folded = emptySet() })
            QuickAction(stringResource(R.string.debug_tools_json_fold_all), { folded = JsonOutline.containers(root) - setOf(emptyList()) })
        }
        Ltr {
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Dt.Page)
                        .padding(vertical = 8.dp),
                ) {
                    lines.take(MAX_LINES).forEach { line ->
                        JsonLineRow(line) { path -> folded = if (path in folded) folded - setOf(path) else folded + setOf(path) }
                    }
                    if (lines.size > MAX_LINES) {
                        Text(
                            stringResource(R.string.debug_tools_json_more, (lines.size - MAX_LINES).toString()),
                            style = descriptionStyle(),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JsonLineRow(line: JsonLine, onToggle: (List<PathStep>) -> Unit) {
    val toggles = line.kind == JsonLine.Kind.OPEN || line.kind == JsonLine.Kind.FOLDED
    val name = line.key ?: (line.path.lastOrNull() as? PathStep.Index)?.let { "[${it.index}]" } ?: "JSON"
    val toggleLabel = stringResource(if (line.kind == JsonLine.Kind.FOLDED) R.string.debug_tools_json_open else R.string.debug_tools_json_fold, name)
    val size = when (line.value) {
        is JsonValue.Obj -> pluralStringResource(R.plurals.debug_tools_json_keys, line.size, line.size.toString())
        else -> pluralStringResource(R.plurals.debug_tools_json_items, line.size, line.size.toString())
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (toggles) Modifier.clickable(role = Role.Button, onClickLabel = toggleLabel) { onToggle(line.path) } else Modifier)
            .padding(start = 4.dp + INDENT * line.depth.coerceAtMost(MAX_INDENT), end = 12.dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(modifier = Modifier.width(16.dp), contentAlignment = Alignment.Center) {
            if (toggles) Text(if (line.kind == JsonLine.Kind.FOLDED) "▸" else "▾", style = codeStyle().copy(color = Dt.Muted))
        }
        Text(lineText(line, size), style = codeStyle())
    }
}

private fun lineText(line: JsonLine, size: String): AnnotatedString = buildAnnotatedString {
    val comma = if (line.last) "" else ","
    val open = if (line.value is JsonValue.Arr) "[" else "{"
    val close = if (line.value is JsonValue.Arr) "]" else "}"
    if (line.kind != JsonLine.Kind.CLOSE) {
        line.key?.let { key ->
            withStyle(SpanStyle(color = Dt.Ink)) { append(quoted(key)) }
            append(": ")
        }
    }
    when (line.kind) {
        JsonLine.Kind.VALUE -> {
            val value = line.value
            withStyle(SpanStyle(color = colorOf(value))) { append(if (value is JsonValue.Str) quoted(value.value) else JsonTree.write(value, indent = 0)) }
            append(comma)
        }
        JsonLine.Kind.OPEN -> append(open)
        JsonLine.Kind.CLOSE -> append(close + comma)
        JsonLine.Kind.FOLDED -> {
            append("$open … $close$comma")
            withStyle(SpanStyle(color = Dt.Muted)) { append("  $size") }
        }
    }
}

/**
 * [text] in quotes as JSON writes it, but with `/` left alone: Android's writer turns every URL into `https:\/\/`,
 * which is valid JSON and hard to read. The copy actions keep the writer's own text.
 */
internal fun quoted(text: String): String = buildString {
    append('"')
    text.forEach { c ->
        when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u").append(c.code.toString(HEX).padStart(UNICODE_DIGITS, '0'))
            else -> append(c)
        }
    }
    append('"')
}

private const val HEX = 16
private const val UNICODE_DIGITS = 4

private fun colorOf(value: JsonValue) = when (value) {
    is JsonValue.Str -> Dt.Success
    is JsonValue.Num -> Dt.Info
    is JsonValue.Bool, JsonValue.Null -> Dt.Warning
    else -> Dt.Muted
}

private val INDENT = 14.dp
private const val MAX_INDENT = 8
private const val MAX_LINES = 400
