package io.debugtools.requests

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric for Android's own org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class JsonTreeTest {

    private val text = """{"data":{"title":"Hi","items":[{"price":10.5,"in_stock":true}],"tags":[]},"next":null}"""

    @Test
    fun `fields are listed by path in the document's order, empty containers included`() {
        val leaves = JsonTree.leaves(JsonTree.parse(text))

        assertEquals(
            listOf("data.title", "data.items[0].price", "data.items[0].in_stock", "data.tags", "next"),
            leaves.map { it.label },
        )
        assertEquals(JsonValue.Bool(true), leaves[2].value)
        assertEquals(JsonValue.Null, leaves[4].value)
    }

    @Test
    fun `a field changed by path is written back, the rest kept`() {
        val root = JsonTree.parse(text)
        val price = JsonTree.leaves(root).first { it.label == "data.items[0].price" }

        val changed = JsonTree.set(root, price.path, JsonValue.Num("0"))

        assertEquals(
            """{"data":{"title":"Hi","items":[{"price":0,"in_stock":true}],"tags":[]},"next":null}""",
            JsonTree.write(changed, indent = 0),
        )
    }

    @Test
    fun `writing pretty and parsing again gives the same document`() {
        val root = JsonTree.parse("""{"quote":"say \"hi\"\n","list":[1,2]}""")

        val pretty = JsonTree.write(root)

        assertEquals("{\n  \"quote\": \"say \\\"hi\\\"\\n\",\n  \"list\": [\n    1,\n    2\n  ]\n}", pretty)
        assertEquals(root, JsonTree.parse(pretty))
    }

    @Test
    fun `broken JSON is refused with a reason`() {
        assertThrows(JsonParseException::class.java) { JsonTree.parse("""{"a": }""") }
    }

    @Test
    fun `only numbers pass as numbers`() {
        assertEquals(JsonValue.Num("-12.50"), JsonTree.number(" -12.50 "))
        assertNull(JsonTree.number("12a"))
        assertNull(JsonTree.number(""))
    }
}
