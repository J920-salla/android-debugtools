package io.debugtools.cases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import io.debugtools.requests.LoggedExchange

/** Robolectric for Android's own org.json, which writes the case files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CaseStoreTest {

    private class MemoryFiles(override val name: String = "Content cases") : CaseFiles {
        val files = linkedMapOf<String, String>()
        override fun list() = files.keys.toList()
        override fun read(file: String) = files[file]
        override fun write(file: String, text: String) {
            files[file] = text
        }
        override fun delete(file: String) {
            files.remove(file)
        }
    }

    private val screen = DebugScreen(ScreenKind.SEARCH, "SearchResults", "عطر", "myapp://?type=search&keyword=عطر")
    private fun case(id: String, savedAt: Long) = SavedCase(
        id = id,
        name = "Empty search $id",
        screen = screen,
        savedAt = savedAt,
        appVersion = "4.14.0 (205)",
        responses = listOf(
            CaseResponse("POST", "/1/indexes/*/queries", query = "x=1", requestBody = """{"q":"عطر"}""", code = 200, body = """{"hits":[]}"""),
        ),
    )

    @Test
    fun `a case is written as one file and read back the same, after a reinstall too`() {
        val files = MemoryFiles()
        val store = CaseStore(files)

        assertTrue(store.save(case("a", 1)))
        assertEquals(listOf("Empty search a${CaseFileNames().suffix}"), files.list())

        val again = CaseStore(files).apply { reload() }
        assertEquals(listOf(case("a", 1)), again.cases.value)
        assertEquals("Content cases", again.folder.value)
    }

    @Test
    fun `cases come newest first, and files that are not cases are skipped`() {
        val files = MemoryFiles()
        files.files["notes.txt"] = "hello"
        files.files["broken${CaseFileNames().suffix}"] = "{"
        CaseStore(files).apply {
            save(case("old", 1))
            save(case("new", 2))
        }

        val store = CaseStore(files).apply { reload() }

        assertEquals(listOf("new", "old"), store.cases.value.map { it.id })
    }

    @Test
    fun `a deleted case loses its file`() {
        val files = MemoryFiles()
        val store = CaseStore(files)
        store.save(case("a", 1))

        store.delete(store.cases.value.single())

        assertEquals(emptyList<String>(), files.list())
        assertEquals(emptyList<SavedCase>(), store.cases.value)
    }

    @Test
    fun `without a folder nothing is saved`() {
        val store = CaseStore()

        assertFalse(store.save(case("a", 1)))
        store.reload()
        assertNull(store.folder.value)
    }

    @Test
    fun `a logged exchange becomes a response with its query and body, and one without a body is left out`() {
        val exchange = LoggedExchange(
            id = 1,
            startedAt = 0,
            method = "GET",
            url = "https://api.example.com/store/v1/products/9?with=options",
            path = "/store/v1/products/9",
            requestHeaders = emptyList(),
            requestBody = null,
            code = 200,
            responseBody = "{}",
            responseContentType = "application/json",
        )

        assertEquals(
            CaseResponse("GET", "/store/v1/products/9", query = "with=options", code = 200, contentType = "application/json", body = "{}"),
            CaseResponse.of(exchange),
        )
        assertNull(CaseResponse.of(exchange.copy(responseBody = null)))
        assertNull(CaseResponse.of(exchange.copy(code = null)))
    }

    @Test
    fun `cases shared as files are imported into the folder, the same case once, and other files are skipped`() {
        val files = MemoryFiles()
        val store = CaseStore(files)
        val shared = SavedCase.toJson(case("a", 1))

        val result = store.import(listOf(shared, shared, "not a case", SavedCase.toJson(case("b", 2))))

        assertEquals("the same case twice counts once", ImportResult(saved = 2, skipped = 1), result)
        assertEquals(listOf("b", "a"), CaseStore(files).apply { reload() }.cases.value.map { it.id })
    }

    @Test
    fun `nothing is imported without a folder`() {
        assertNull(CaseStore().import(listOf(SavedCase.toJson(case("a", 1)))))
    }

    @Test
    fun `a case's file takes its name, numbered when another case has it, and keeps it when saved again`() {
        val files = MemoryFiles()
        val store = CaseStore(files)
        val first = case("a", 1).copy(name = "سلة: بكوبون/خصم")
        val second = case("b", 2).copy(name = "سلة: بكوبون/خصم")

        store.save(first)
        store.save(second)
        store.save(first.copy(savedAt = 3))

        assertEquals(setOf("سلة بكوبون خصم${CaseFileNames().suffix}", "سلة بكوبون خصم 2${CaseFileNames().suffix}"), files.list().toSet())
        assertEquals("سلة بكوبون خصم 2${CaseFileNames().suffix}", store.fileNameOf(second))
    }

    @Test
    fun `a file found in the folder keeps its name, and deleting its case removes it`() {
        val files = MemoryFiles()
        files.files["old-id${CaseFileNames().suffix}"] = SavedCase.toJson(case("a", 1))
        val store = CaseStore(files).apply { reload() }

        store.delete(store.cases.value.single())

        assertTrue(files.files.isEmpty())
    }

    @Test
    fun `all the cases go out in one file, which an import reads back whole`() {
        val files = MemoryFiles()
        val store = CaseStore(files)
        store.save(case("a", 1))
        store.save(case("b", 2))

        store.bundleUri()
        val bundle = files.files.getValue(CaseFileNames().bundle)
        val other = CaseStore(MemoryFiles())

        assertEquals(ImportResult(saved = 2, skipped = 0), other.import(listOf(bundle)))
        assertEquals(listOf("b", "a"), other.cases.value.map { it.id }.sortedDescending())
        assertEquals("the bundle is never listed as a case", 2, CaseStore(files).apply { reload() }.cases.value.size)
    }

    @Test
    fun `an app's tag names its files, and another app's cases in the folder are not listed`() {
        val files = MemoryFiles()
        files.files["other.debug-case.json"] = SavedCase.toJson(case("other", 1))
        val store = CaseStore(files, CaseFileNames("content"))

        store.save(case("a", 2))
        store.reload()

        assertEquals(listOf("a"), store.cases.value.map { it.id })
        assertTrue(files.list().any { it.endsWith(".content-case.json") })
        assertEquals("content-cases.json", store.names.bundle)
    }
}
