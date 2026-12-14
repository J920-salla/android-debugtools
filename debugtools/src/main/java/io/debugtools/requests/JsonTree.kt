package io.debugtools.requests

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigDecimal

/** A JSON document the editor can walk and change field by field, keeping the fields' order. */
sealed interface JsonValue {
    data class Obj(val fields: List<Pair<String, JsonValue>>) : JsonValue
    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Num(val raw: String) : JsonValue
    data class Bool(val value: Boolean) : JsonValue
    data object Null : JsonValue
}

/** One step of a path: an object's key or an array's index. */
sealed interface PathStep {
    data class Key(val name: String) : PathStep
    data class Index(val index: Int) : PathStep
}

/** A value with no children (or an empty object or array), and where it sits. */
data class JsonLeaf(val path: List<PathStep>, val value: JsonValue) {
    /** `data.items[0].price`: how the editor names the field. */
    val label: String
        get() = buildString {
            path.forEach { step ->
                when (step) {
                    is PathStep.Key -> {
                        if (isNotEmpty()) append('.')
                        append(step.name)
                    }
                    is PathStep.Index -> append('[').append(step.index).append(']')
                }
            }
        }.ifEmpty { "(root)" }
}

class JsonParseException(message: String) : Exception(message)

object JsonTree {

    fun parse(text: String): JsonValue = try {
        val value = JSONTokener(text.trim()).nextValue()
        convert(value)
    } catch (e: JSONException) {
        throw JsonParseException(e.message ?: "Invalid JSON")
    }

    fun write(value: JsonValue, indent: Int = 2): String = StringBuilder().also { write(value, it, indent, 0) }.toString()

    fun leaves(value: JsonValue, path: List<PathStep> = emptyList()): List<JsonLeaf> = when (value) {
        is JsonValue.Obj ->
            if (value.fields.isEmpty()) listOf(JsonLeaf(path, value))
            else value.fields.flatMap { (key, child) -> leaves(child, path + PathStep.Key(key)) }
        is JsonValue.Arr ->
            if (value.items.isEmpty()) listOf(JsonLeaf(path, value))
            else value.items.flatMapIndexed { index, child -> leaves(child, path + PathStep.Index(index)) }
        else -> listOf(JsonLeaf(path, value))
    }

    /** [root] with the value at [path] replaced by [newValue]. */
    fun set(root: JsonValue, path: List<PathStep>, newValue: JsonValue): JsonValue {
        if (path.isEmpty()) return newValue
        val step = path.first()
        val rest = path.drop(1)
        return when {
            root is JsonValue.Obj && step is PathStep.Key ->
                root.copy(fields = root.fields.map { (key, child) -> key to if (key == step.name) set(child, rest, newValue) else child })
            root is JsonValue.Arr && step is PathStep.Index ->
                root.copy(items = root.items.mapIndexed { index, child -> if (index == step.index) set(child, rest, newValue) else child })
            else -> root
        }
    }

    /** A number as typed, or null when it is not one. */
    fun number(text: String): JsonValue.Num? = text.trim().takeIf { it.isNotEmpty() }
        ?.let { runCatching { BigDecimal(it) }.getOrNull() }
        ?.let { JsonValue.Num(text.trim()) }

    private fun convert(value: Any?): JsonValue = when (value) {
        null, JSONObject.NULL -> JsonValue.Null
        is JSONObject -> JsonValue.Obj(value.keys().asSequence().map { it to convert(value.opt(it)) }.toList())
        is JSONArray -> JsonValue.Arr((0 until value.length()).map { convert(value.opt(it)) })
        is String -> JsonValue.Str(value)
        is Boolean -> JsonValue.Bool(value)
        is Number -> JsonValue.Num(value.toString())
        else -> throw JsonParseException("Unexpected ${value.javaClass.simpleName}")
    }

    private fun write(value: JsonValue, out: StringBuilder, indent: Int, depth: Int) {
        fun newLine(level: Int) {
            if (indent > 0) out.append('\n').append(" ".repeat(indent * level))
        }
        when (value) {
            is JsonValue.Obj -> {
                if (value.fields.isEmpty()) {
                    out.append("{}")
                    return
                }
                out.append('{')
                value.fields.forEachIndexed { index, (key, child) ->
                    if (index > 0) out.append(',')
                    newLine(depth + 1)
                    out.append(JSONObject.quote(key)).append(if (indent > 0) ": " else ":")
                    write(child, out, indent, depth + 1)
                }
                newLine(depth)
                out.append('}')
            }
            is JsonValue.Arr -> {
                if (value.items.isEmpty()) {
                    out.append("[]")
                    return
                }
                out.append('[')
                value.items.forEachIndexed { index, child ->
                    if (index > 0) out.append(',')
                    newLine(depth + 1)
                    write(child, out, indent, depth + 1)
                }
                newLine(depth)
                out.append(']')
            }
            is JsonValue.Str -> out.append(JSONObject.quote(value.value))
            is JsonValue.Num -> out.append(value.raw)
            is JsonValue.Bool -> out.append(value.value)
            JsonValue.Null -> out.append("null")
        }
    }
}
