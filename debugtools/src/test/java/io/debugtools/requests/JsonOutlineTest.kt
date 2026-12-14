package io.debugtools.requests

import org.junit.Assert.assertEquals
import org.junit.Test
import io.debugtools.requests.JsonLine.Kind.CLOSE
import io.debugtools.requests.JsonLine.Kind.FOLDED
import io.debugtools.requests.JsonLine.Kind.OPEN
import io.debugtools.requests.JsonLine.Kind.VALUE

class JsonOutlineTest {

    private fun obj(vararg fields: Pair<String, JsonValue>) = JsonValue.Obj(fields.toList())
    private fun arr(vararg items: JsonValue) = JsonValue.Arr(items.toList())
    private fun num(n: Int) = JsonValue.Num(n.toString())

    /** `{"data":{"title":"Hi","items":[1,2]},"next":null,"tags":[]}` */
    private val doc = obj(
        "data" to obj("title" to JsonValue.Str("Hi"), "items" to arr(num(1), num(2))),
        "next" to JsonValue.Null,
        "tags" to arr(),
    )

    private fun JsonLine.short() = "${"  ".repeat(depth)}$kind ${key ?: "-"}${if (last) "" else ","}"

    @Test
    fun `an open document shows every value, and each object or array opens and closes on its own line`() {
        val lines = JsonOutline.lines(doc, folded = emptySet()).map { it.short() }

        assertEquals(
            listOf(
                "OPEN -",
                "  OPEN data",
                "    VALUE title,",
                "    OPEN items",
                "      VALUE -,",
                "      VALUE -",
                "    CLOSE -",
                "  CLOSE -,",
                "  VALUE next,",
                "  VALUE tags",
                "CLOSE -",
            ),
            lines,
        )
    }

    @Test
    fun `a folded object takes one line, with its size and the comma after it`() {
        val data = listOf(PathStep.Key("data"))

        val lines = JsonOutline.lines(doc, folded = setOf(data))

        val folded = lines.single { it.kind == FOLDED }
        assertEquals(data, folded.path)
        assertEquals("data", folded.key)
        assertEquals(2, folded.size)
        assertEquals(false, folded.last)
        assertEquals(listOf(OPEN, FOLDED, VALUE, VALUE, CLOSE), lines.map { it.kind })
    }

    @Test
    fun `an empty object or array is a value, never folded`() {
        val tags = listOf(PathStep.Key("tags"))

        val line = JsonOutline.lines(doc, folded = setOf(tags)).single { it.path == tags }

        assertEquals(VALUE, line.kind)
    }

    @Test
    fun `a small document starts open`() {
        assertEquals(emptySet<List<PathStep>>(), JsonOutline.foldedByDefault(doc))
    }

    @Test
    fun `only the large parts of a large document start folded, never the root`() {
        val products = arr(*Array(40) { obj("id" to num(it), "price" to num(it)) })
        val big = obj("meta" to obj("page" to num(1)), "products" to products)

        val folded = JsonOutline.foldedByDefault(big)

        assertEquals(setOf(listOf(PathStep.Key("products"))), folded)
        val shown = JsonOutline.lines(big, folded)
        assertEquals(listOf(OPEN, OPEN, VALUE, CLOSE, FOLDED, CLOSE), shown.map { it.kind })
    }

    @Test
    fun `a large part inside a large part stays folded when the outer one is opened`() {
        val inner = arr(*Array(JsonOutline.LARGE + 1) { num(it) })
        val big = obj("data" to obj("items" to inner, "count" to num(1)))

        val folded = JsonOutline.foldedByDefault(big)

        val data = listOf(PathStep.Key("data"))
        val items = data + PathStep.Key("items")
        assertEquals(setOf(data, items), folded)
        val opened = JsonOutline.lines(big, folded - setOf(data))
        assertEquals(FOLDED, opened.single { it.path == items }.kind)
    }

    @Test
    fun `fold all folds every object and array that holds something, the root included`() {
        assertEquals(
            setOf(emptyList(), listOf(PathStep.Key("data")), listOf(PathStep.Key("data"), PathStep.Key("items"))),
            JsonOutline.containers(doc),
        )
        assertEquals(listOf(FOLDED), JsonOutline.lines(doc, JsonOutline.containers(doc)).map { it.kind })
    }
}
