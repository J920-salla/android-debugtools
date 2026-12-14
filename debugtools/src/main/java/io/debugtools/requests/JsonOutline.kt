package io.debugtools.requests

/** One line of a JSON document as the viewer shows it. */
data class JsonLine(
    val path: List<PathStep>,
    val depth: Int,
    /** The field's key in its object; null for an array's item and for the root. */
    val key: String?,
    val kind: Kind,
    /** The value of a [Kind.VALUE] line, or the object or array a line opens, folds or closes. */
    val value: JsonValue,
    /** False when a comma follows: another field or item comes after this one. */
    val last: Boolean,
) {
    enum class Kind {
        /** A value with nothing inside: text, a number, true or false, null, `{}` or `[]`. */
        VALUE,

        /** The first line of an open object or array: `"key": {`. */
        OPEN,

        /** A folded object or array, on one line: `"key": { … }`. */
        FOLDED,

        /** The last line of an open object or array: `}`. */
        CLOSE,
    }

    /** How many fields or items the object or array of this line holds. */
    val size: Int
        get() = when (value) {
            is JsonValue.Obj -> value.fields.size
            is JsonValue.Arr -> value.items.size
            else -> 0
        }
}

/**
 * A JSON document as lines that fold and open. Every object or array below the root that holds
 * more than [LARGE] values starts folded, so a long response opens on its outline; the tester opens what they
 * need.
 */
object JsonOutline {

    /** An object or array holding more values than this, all levels counted, starts folded. */
    const val LARGE = 60

    /** The objects and arrays that start folded: every one below the root holding more than [LARGE] values. */
    fun foldedByDefault(root: JsonValue): Set<List<PathStep>> {
        val folded = mutableSetOf<List<PathStep>>()
        fun weigh(value: JsonValue, path: List<PathStep>): Int {
            val inside = children(value).sumOf { (step, child) -> weigh(child, path + step) }
            if (path.isNotEmpty() && inside > LARGE) folded += path
            return inside + 1
        }
        weigh(root, emptyList())
        return folded
    }

    /** Every object and array that holds something, the root included: what "fold all" folds. */
    fun containers(root: JsonValue): Set<List<PathStep>> {
        val all = mutableSetOf<List<PathStep>>()
        fun walk(value: JsonValue, path: List<PathStep>) {
            val children = children(value)
            if (children.isEmpty()) return
            all += path
            children.forEach { (step, child) -> walk(child, path + step) }
        }
        walk(root, emptyList())
        return all
    }

    /** The lines [root] shows with the objects and arrays at [folded] folded. */
    fun lines(root: JsonValue, folded: Set<List<PathStep>>): List<JsonLine> {
        val lines = mutableListOf<JsonLine>()
        fun emit(value: JsonValue, path: List<PathStep>, depth: Int, key: String?, last: Boolean) {
            val children = children(value)
            when {
                children.isEmpty() -> lines += JsonLine(path, depth, key, JsonLine.Kind.VALUE, value, last)
                path in folded -> lines += JsonLine(path, depth, key, JsonLine.Kind.FOLDED, value, last)
                else -> {
                    lines += JsonLine(path, depth, key, JsonLine.Kind.OPEN, value, last = true)
                    children.forEachIndexed { index, (step, child) ->
                        emit(child, path + step, depth + 1, (step as? PathStep.Key)?.name, last = index == children.lastIndex)
                    }
                    lines += JsonLine(path, depth, null, JsonLine.Kind.CLOSE, value, last)
                }
            }
        }
        emit(root, emptyList(), 0, null, last = true)
        return lines
    }

    private fun children(value: JsonValue): List<Pair<PathStep, JsonValue>> = when (value) {
        is JsonValue.Obj -> value.fields.map { (key, child) -> PathStep.Key(key) to child }
        is JsonValue.Arr -> value.items.mapIndexed { index, child -> PathStep.Index(index) to child }
        else -> emptyList()
    }
}
