package io.debugtools.ui

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import io.debugtools.R
import io.debugtools.cases.CaseFiles
import io.debugtools.cases.CaseReplay
import io.debugtools.cases.CaseFileNames
import io.debugtools.cases.CaseStore
import io.debugtools.cases.DebugScreen
import io.debugtools.cases.SavedCase
import io.debugtools.cases.ScreenKind
import io.debugtools.cases.ScreenLog
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.RequestLog
import io.debugtools.requests.WebViewInfo

/** Robolectric for Android's own org.json, which writes the case files. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CasesViewModelTest {

    private class MemoryFiles : CaseFiles {
        val files = linkedMapOf<String, String>()
        override val name = "Content cases"
        override fun list() = files.keys.toList()
        override fun read(file: String) = files[file]
        override fun write(file: String, text: String) {
            files[file] = text
        }
        override fun delete(file: String) {
            files.remove(file)
        }
        override fun uri(file: String): Uri? = if (file in files) Uri.parse("content://cases/$file") else null
    }

    private val dispatcher = UnconfinedTestDispatcher()
    private val screens = ScreenLog(clock = { 0 })
    private val log = RequestLog(visit = { screens.current?.id })
    private val store = CaseStore()
    private val replay = CaseReplay(clock = { 0 })
    private val vm by lazy { CasesViewModel(log, screens, store, replay, "4.14.0 (205)", io = dispatcher, clock = { 7 }, newId = { "case-1" }) }

    private val product = DebugScreen(ScreenKind.PRODUCT, "ProductDetails", "Oud", "myapp://?type=products&id=9&store=4")
    private val reviews = DebugScreen(ScreenKind.OTHER, "MyReviews")

    private fun exchange(id: Long, path: String, code: Int? = 200, body: String? = "{}") =
        LoggedExchange(id, 0, "GET", "https://api.example.com$path", path, emptyList(), null, code = code, responseBody = body)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        screens.onScreen(product)
        log.add(exchange(1, "/products/9"))
        log.add(exchange(2, "/products/9/reviews", code = 500))
        log.add(exchange(3, "/cart/count", body = null))
        log.add(exchange(4, "/checkout", body = "<html>").copy(webView = WebViewInfo(null, null, null, true, false, false)))
        screens.onScreen(reviews)
        log.add(exchange(5, "/reviews/mine"))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `each screen of the run lists its own app requests, newest screen first`() {
        val visits = vm.state.value.visits

        assertEquals(listOf(reviews, product), visits.map { it.visit.screen })
        assertEquals(listOf(3L, 2L, 1L), visits[1].requests.map { it.id })
        assertEquals(visits[0].visit.id, vm.state.value.currentVisitId)
    }

    @Test
    fun `opening a screen picks its good answers and names the case after it`() {
        val visit = vm.state.value.visits[1].visit.id

        vm.doIntent(CasesIntent.Expand(visit))

        assertEquals(setOf(1L), vm.state.value.selected)
        assertEquals("Oud", vm.state.value.name)
        vm.doIntent(CasesIntent.SelectAll(true))
        assertEquals("a request with no body cannot be picked", setOf(1L, 2L), vm.state.value.selected)
    }

    @Test
    fun `a screen with no link is saved too, and its case is armed for the tester to open the screen`() = runTest(dispatcher) {
        vm.doIntent(CasesIntent.UseFolder(MemoryFiles()))
        vm.doIntent(CasesIntent.Expand(vm.state.value.visits[0].visit.id))
        vm.doIntent(CasesIntent.Name("My reviews, empty"))
        assertTrue(vm.state.value.canSave)
        vm.doIntent(CasesIntent.Save)
        vm.events.first()

        vm.doIntent(CasesIntent.Open("case-1"))

        assertEquals(CasesEvent.OpenByHand, vm.events.first())
        assertEquals("case-1", vm.state.value.waitingId)
        assertNull(vm.state.value.showingId)

        screens.onScreen(reviews.copy(detail = "again"))
        replay.onScreen(reviews)
        assertEquals("case-1", vm.state.value.showingId)
        assertNull(vm.state.value.waitingId)

        vm.doIntent(CasesIntent.Stop)
        assertNull(vm.state.value.showingId)
    }

    @Test
    fun `nothing can be saved without a name`() {
        vm.doIntent(CasesIntent.Expand(vm.state.value.visits[0].visit.id))
        vm.doIntent(CasesIntent.Name(" "))

        assertFalse(vm.state.value.canSave)
    }

    @Test
    fun `saving without a folder asks for one`() = runTest(dispatcher) {
        vm.doIntent(CasesIntent.Expand(vm.state.value.visits[1].visit.id))
        vm.doIntent(CasesIntent.Save)

        assertEquals(CasesEvent.ShowMessage(R.string.debug_tools_cases_need_folder), vm.events.first())
        assertEquals(CasesEvent.PickFolder, vm.events.first())
    }

    @Test
    fun `a saved case keeps the picked answers in order and opens its screen with them armed`() = runTest(dispatcher) {
        val files = MemoryFiles()
        vm.doIntent(CasesIntent.UseFolder(files))
        vm.doIntent(CasesIntent.Expand(vm.state.value.visits[1].visit.id))
        vm.doIntent(CasesIntent.Toggle(2))
        vm.doIntent(CasesIntent.Name("Oud, reviews down"))

        vm.doIntent(CasesIntent.Save)

        assertEquals(CasesEvent.ShowMessage(R.string.debug_tools_cases_saved_message), vm.events.first())
        val case = vm.state.value.saved.single()
        assertEquals("Oud, reviews down", case.name)
        assertEquals(listOf("/products/9", "/products/9/reviews"), case.responses.map { it.path })
        assertEquals("4.14.0 (205)", case.appVersion)
        assertEquals(listOf("Oud, reviews down.debug-case.json"), files.files.keys.toList())
        assertNull(vm.state.value.expandedId)

        vm.doIntent(CasesIntent.Open(case.id))

        assertEquals(CasesEvent.OpenScreen(product), vm.events.first())
        assertEquals("case-1", vm.state.value.showingId)
    }

    @Test
    fun `a deleted case leaves the folder`() = runTest(dispatcher) {
        val files = MemoryFiles()
        vm.doIntent(CasesIntent.UseFolder(files))
        vm.doIntent(CasesIntent.Expand(vm.state.value.visits[1].visit.id))
        vm.doIntent(CasesIntent.Save)
        vm.events.first()

        vm.doIntent(CasesIntent.Delete("case-1"))

        assertTrue(files.files.isEmpty())
        assertTrue(vm.state.value.saved.isEmpty())
    }

    @Test
    fun `a saved case is shared as its file`() = runTest(dispatcher) {
        vm.doIntent(CasesIntent.UseFolder(MemoryFiles()))
        vm.doIntent(CasesIntent.Expand(vm.state.value.visits[1].visit.id))
        vm.doIntent(CasesIntent.Save)
        vm.events.first()

        vm.doIntent(CasesIntent.Share("case-1"))

        val event = vm.events.first() as CasesEvent.ShareFile
        assertTrue(event.uri.toString().endsWith("Oud.debug-case.json"))
        assertEquals("Oud", event.name)
    }

    @Test
    fun `importing needs a folder, then counts the cases it added`() = runTest(dispatcher) {
        vm.doIntent(CasesIntent.PickImport)
        assertEquals(CasesEvent.ShowMessage(R.string.debug_tools_cases_need_folder), vm.events.first())
        assertEquals(CasesEvent.PickFolder, vm.events.first())

        vm.doIntent(CasesIntent.UseFolder(MemoryFiles()))
        vm.doIntent(CasesIntent.PickImport)
        assertEquals(CasesEvent.PickFiles, vm.events.first())

        val shared = SavedCase("x", "Shared", product, 1, "4.14.0", emptyList())
        vm.doIntent(CasesIntent.Import(listOf(SavedCase.toJson(shared), "junk")))
        assertEquals(CasesEvent.ShowCount(R.plurals.debug_tools_cases_imported, 1), vm.events.first())
        assertEquals(listOf("x"), vm.state.value.saved.map { it.id })

        vm.doIntent(CasesIntent.Import(listOf("junk")))
        assertEquals(CasesEvent.ShowMessage(R.string.debug_tools_cases_import_none), vm.events.first())
    }

    @Test
    fun `share all sends every case in one file`() = runTest(dispatcher) {
        vm.doIntent(CasesIntent.UseFolder(MemoryFiles()))
        vm.doIntent(CasesIntent.Expand(vm.state.value.visits[1].visit.id))
        vm.doIntent(CasesIntent.Save)
        vm.events.first()

        vm.doIntent(CasesIntent.ShareAll)

        val event = vm.events.first() as CasesEvent.ShareFile
        assertTrue(event.uri.toString().endsWith(CaseFileNames().bundle))
    }
}
