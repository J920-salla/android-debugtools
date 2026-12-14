package io.debugtools.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
import io.debugtools.requests.JsonValue
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.RequestLog
import io.debugtools.requests.ResponseMock
import io.debugtools.requests.ResponseMockStore
import io.debugtools.requests.WebViewInfo

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RequestsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val log = RequestLog()
    private val mocks = ResponseMockStore(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("mocks", Context.MODE_PRIVATE),
    )
    private val vm by lazy { RequestsViewModel(log, mocks) }

    private val home = LoggedExchange(
        id = 1,
        startedAt = 0,
        method = "GET",
        url = "https://api.example/home?page=1",
        path = "/home",
        requestHeaders = listOf("Accept" to "application/json"),
        requestBody = null,
        code = 200,
        responseBody = """{"title":"Hi","count":2,"open":true,"items":[]}""",
        responseContentType = "application/json",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        log.add(home)
        log.add(home.copy(id = 2, method = "POST", url = "https://api.example/cart", path = "/cart", code = 422))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the log is searched by method, address and status`() {
        vm.doIntent(RequestsIntent.Search("422"))
        assertEquals(listOf(2L), vm.state.value.shownEntries.map { it.id })

        vm.doIntent(RequestsIntent.Search("get"))
        assertEquals(listOf(1L), vm.state.value.shownEntries.map { it.id })
    }

    @Test
    fun `a request is shared as cURL`() = runTest(dispatcher) {
        vm.doIntent(RequestsIntent.ShareCurl(1))

        val event = vm.events.first() as RequestsEvent.ShareText
        assertTrue(event.text.startsWith("curl 'https://api.example/home?page=1'"))
    }

    @Test
    fun `a JSON response opens as typed fields, and an edited field is saved as the mock`() = runTest(dispatcher) {
        vm.doIntent(RequestsIntent.EditResponse(1))
        val editor = vm.state.value.editor!!
        assertEquals(EditorMode.FIELDS, editor.mode)
        assertEquals(listOf("title", "count", "open", "items"), editor.fields.map { it.label })

        val fields = editor.fields.associateBy { it.label }
        vm.doIntent(RequestsIntent.EditString(fields.getValue("title").path, "Bye"))
        vm.doIntent(RequestsIntent.EditNumber(fields.getValue("count").path, "count", "9"))
        vm.doIntent(RequestsIntent.EditBoolean(fields.getValue("open").path, false))
        vm.doIntent(RequestsIntent.SaveMock)

        val saved = mocks.find("GET", "/home")!!
        assertEquals(200, saved.code)
        assertEquals("{\n  \"title\": \"Bye\",\n  \"count\": 9,\n  \"open\": false,\n  \"items\": []\n}", saved.body)
        assertNull(vm.state.value.editor)
        assertEquals(RequestsEvent.ShowMessage(R.string.debug_tools_mock_saved), vm.events.first())
    }

    @Test
    fun `a number that does not read as one stays a draft and leaves the value alone`() {
        vm.doIntent(RequestsIntent.EditResponse(1))
        val count = vm.state.value.editor!!.fields.first { it.label == "count" }

        vm.doIntent(RequestsIntent.EditNumber(count.path, "count", "9x"))

        val editor = vm.state.value.editor!!
        assertEquals("9x", editor.numberDrafts["count"])
        assertEquals(JsonValue.Num("2"), editor.fields.first { it.label == "count" }.value)
    }

    @Test
    fun `raw JSON that does not parse is not saved`() = runTest(dispatcher) {
        vm.doIntent(RequestsIntent.EditResponse(1))
        vm.doIntent(RequestsIntent.SetMode(EditorMode.RAW))
        vm.doIntent(RequestsIntent.EditRaw("""{"title": """))
        vm.doIntent(RequestsIntent.SaveMock)

        assertNull(mocks.find("GET", "/home"))
        val event = vm.events.first() as RequestsEvent.ShowMessage
        assertEquals(R.string.debug_tools_mock_bad_json, event.message)
    }

    @Test
    fun `raw edits show up as fields when switching back`() {
        vm.doIntent(RequestsIntent.EditResponse(1))
        vm.doIntent(RequestsIntent.SetMode(EditorMode.RAW))
        vm.doIntent(RequestsIntent.EditRaw("""{"only":"field"}"""))
        vm.doIntent(RequestsIntent.SetMode(EditorMode.FIELDS))

        assertEquals(listOf("only"), vm.state.value.editor!!.fields.map { it.label })
    }

    @Test
    fun `a status code out of range is refused`() = runTest(dispatcher) {
        vm.doIntent(RequestsIntent.EditResponse(2))
        vm.doIntent(RequestsIntent.EditCode("7"))
        vm.doIntent(RequestsIntent.SaveMock)

        assertNull(mocks.find("POST", "/cart"))
        assertEquals(RequestsEvent.ShowMessage(R.string.debug_tools_mock_bad_code), vm.events.first())
    }

    @Test
    fun `a request with a mock opens that mock, which can be switched off and removed`() = runTest(dispatcher) {
        mocks.put(ResponseMock("GET", "/home", 500, """{"error":"down"}"""))
        advanceUntilIdle()

        vm.doIntent(RequestsIntent.EditResponse(1))
        assertEquals("500", vm.state.value.editor!!.code)
        assertEquals(setOf("GET /home"), vm.state.value.mockedKeys)

        vm.doIntent(RequestsIntent.SetMockEnabled("GET /home", false))
        advanceUntilIdle()
        assertEquals(emptySet<String>(), vm.state.value.mockedKeys)

        vm.doIntent(RequestsIntent.RemoveMock("GET /home"))
        advanceUntilIdle()
        assertTrue(vm.state.value.mocks.isEmpty())
    }

    @Test
    fun `requests answered from the cache are hidden until asked for`() = runTest(dispatcher) {
        log.add(home.copy(id = 3, fromCache = true))
        vm.state.value
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L), vm.state.value.shownEntries.map { it.id }.sorted())
        assertEquals(1, vm.state.value.cachedCount)
        vm.doIntent(RequestsIntent.SetShowCached(true))

        assertEquals(listOf(1L, 2L, 3L), vm.state.value.shownEntries.map { it.id }.sorted())
    }

    @Test
    fun `copying a part of a request hands it to the screen`() = runTest(dispatcher) {
        vm.doIntent(RequestsIntent.Copy(R.string.debug_tools_copy_url, "https://api.example/home"))

        assertEquals(RequestsEvent.CopyText(R.string.debug_tools_copy_url, "https://api.example/home"), vm.events.first())
    }

    private val checkout = home.copy(
        id = 4,
        url = "https://checkout.example.com/home",
        code = null,
        responseBody = null,
        webView = WebViewInfo(
            openedUrl = "https://checkout.example.com/home",
            pageUrl = "https://checkout.example.com/home",
            userAgent = "myapp",
            mainFrame = true,
            redirect = false,
            userGesture = false,
        ),
    )

    @Test
    fun `the WebView filter shows only the WebViews' requests, and the search finds them by the word`() = runTest(dispatcher) {
        log.add(checkout)
        vm.state.value
        advanceUntilIdle()

        assertEquals(1, vm.state.value.webViewCount)
        vm.doIntent(RequestsIntent.SetWebViewOnly(true))
        assertEquals(listOf(4L), vm.state.value.shownEntries.map { it.id })

        vm.doIntent(RequestsIntent.SetWebViewOnly(false))
        vm.doIntent(RequestsIntent.Search("WebView"))
        assertEquals(listOf(4L), vm.state.value.shownEntries.map { it.id })
    }

    @Test
    fun `a mock never claims a WebView's request, and its response cannot be edited`() = runTest(dispatcher) {
        mocks.put(ResponseMock("GET", "/home", 500, """{"error":"down"}"""))
        log.add(checkout)
        vm.state.value
        advanceUntilIdle()

        assertTrue(vm.state.value.isMocked(home))
        assertFalse(vm.state.value.isMocked(checkout))
        vm.doIntent(RequestsIntent.EditResponse(4))
        assertNull(vm.state.value.editor)
    }
}
