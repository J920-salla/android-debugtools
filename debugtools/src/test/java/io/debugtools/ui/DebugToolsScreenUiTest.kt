package io.debugtools.ui

import io.debugtools.TestTargets
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import io.debugtools.DebugTools
import io.debugtools.EntryStyle
import io.debugtools.R
import io.debugtools.events.LoggedEvent
import io.debugtools.hosts.ApiTarget
import io.debugtools.network.HostStatus
import io.debugtools.requests.Endpoint
import io.debugtools.requests.EndpointStats
import io.debugtools.requests.JsonTree
import io.debugtools.requests.LoggedExchange
import io.debugtools.requests.PathStep
import io.debugtools.requests.ResponseMock
import io.debugtools.storage.PrefEntry

@RunWith(RobolectricTestRunner::class)
// A tall screen: the default (320x470 dp) leaves the tab content a sliver under the header, and the hosts tab's
// shortcuts push the server fields below a phone's fold, where a click in Robolectric is lost.
@Config(sdk = [33], qualifiers = "w411dp-h1400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DebugToolsScreenUiTest {

    /** The Compose rule's host activity, registered here so the module needs no ui-test-manifest. */
    @get:Rule(order = 0)
    val hostActivity: TestRule = object : ExternalResource() {
        override fun before() {
            val application = RuntimeEnvironment.getApplication()
            shadowOf(application.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    name = ComponentActivity::class.java.name
                    packageName = application.packageName
                    theme = android.R.style.Theme_Material_Light_NoActionBar
                },
            )
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val intents = mutableListOf<DebugToolsIntent>()
    private val storageIntents = mutableListOf<StorageIntent>()
    private val requestIntents = mutableListOf<RequestsIntent>()
    private val eventIntents = mutableListOf<EventsIntent>()
    private val copies = mutableListOf<String>()
    private val stripChanges = mutableListOf<Boolean>()
    private val styleChanges = mutableListOf<EntryStyle>()
    private val pastes = mutableListOf<ApiTarget>()
    private var closes = 0

    private fun string(id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    private fun row(
        target: ApiTarget,
        text: String = "",
        status: HostStatus? = null,
        checking: Boolean = false,
        recent: List<String> = emptyList(),
    ) = HostRow(target, "https://default.example/${target.key}/", text, status, checking, recent = recent)

    /**
     * The lazy list composes only what is on screen: scroll it to the node's item first, then the node into
     * view, since one item (a section) can be taller than the screen.
     */
    private fun scrollTo(text: String) = composeRule.onNode(hasScrollToNodeAction())
        .performScrollToNode(hasText(text))
        .let { composeRule.onNodeWithText(text).performScrollTo() }

    private val tabChanges = mutableListOf<DebugToolsTab>()

    private fun show(
        state: DebugToolsState = DebugToolsState(rows = TestTargets.ALL.map { row(it) }),
        direction: LayoutDirection = LayoutDirection.Ltr,
        storage: StorageState = StorageState(),
        tab: DebugToolsTab = DebugToolsTab.HOSTS,
        requests: RequestsState = RequestsState(),
        events: EventsState = EventsState(),
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                DebugToolsTheme(darkTheme = false) {
                    DebugToolsScreen(
                        state = state,
                        onIntent = { intents += it },
                        onPaste = { pastes += it },
                        storage = storage,
                        onStorageIntent = { storageIntents += it },
                        requests = requests,
                        onRequestsIntent = { requestIntents += it },
                        events = events,
                        onEventsIntent = { eventIntents += it },
                        onCopy = { _, text -> copies += text },
                        showStrip = true,
                        onShowStrip = { stripChanges += it },
                        onEntryStyle = { styleChanges += it },
                        onClose = { closes++ },
                        initialTab = tab,
                        onTabChange = { tabChanges += it },
                    )
                }
            }
        }
    }

    @Test
    fun `every host offers its default as a chip, the rarely changed ones once shown`() {
        show()
        scrollTo(string(R.string.debug_tools_other_hosts_all_default)).assertIsDisplayed()
        scrollTo(string(R.string.debug_tools_show)).performClick()

        TestTargets.ALL.forEach { target ->
            // The other hosts are one list item taller than the screen, so the chips exist rather than show.
            composeRule.onNodeWithText(string(R.string.debug_tools_default_chip, shortHost("https://default.example/${target.key}/"))).assertExists()
        }
    }

    @Test
    fun `a field's paste and check icons act on that host only`() {
        show()

        scrollTo(TestTargets.CONTENT.label)
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_paste_into, TestTargets.CONTENT.label)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_check_host, TestTargets.CONTENT.label)).performClick()

        assertEquals(listOf(TestTargets.CONTENT), pastes)
        assertEquals(DebugToolsIntent.CheckHost(TestTargets.CONTENT), intents.last())
    }

    @Test
    fun `a recent host's chip puts it back in the field, the default chip clears it`() {
        val recent = "https://beta-one.example/api/"
        show(DebugToolsState(rows = listOf(row(TestTargets.CONTENT, text = "m.example", recent = listOf(recent)))))

        scrollTo(shortHost(recent)).performClick()
        scrollTo(string(R.string.debug_tools_default_chip, shortHost("https://default.example/content/"))).performClick()

        assertEquals(
            listOf(DebugToolsIntent.Edit(TestTargets.CONTENT, recent), DebugToolsIntent.Edit(TestTargets.CONTENT, "")),
            intents,
        )
    }

    @Test
    fun `typing a host is an edit of that host`() {
        show()

        scrollTo(TestTargets.CONTENT.label).performTextInput("m.example")

        assertEquals(DebugToolsIntent.Edit(TestTargets.CONTENT, "m.example"), intents.last())
    }

    @Test
    fun `a typed host can be cleared`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it, text = if (it == TestTargets.STORE) "s.example" else "") }))

        scrollTo(TestTargets.STORE.label)
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_clear, TestTargets.STORE.label)).performClick()

        assertEquals(DebugToolsIntent.Edit(TestTargets.STORE, ""), intents.last())
    }

    @Test
    fun `each status reads as what it means`() {
        show(
            DebugToolsState(
                rows = listOf(
                    row(TestTargets.STORE, status = HostStatus.Asleep),
                    row(TestTargets.CONTENT, status = HostStatus.Answers(200)),
                    row(TestTargets.ALGOLIA_PROXY, status = HostStatus.Blocked),
                    row(TestTargets.AI_FEED, status = HostStatus.Unreachable("timeout")),
                    row(TestTargets.RECOMMENDS, checking = true),
                ),
            ),
        )
        scrollTo(string(R.string.debug_tools_show)).performClick()

        listOf(
            string(R.string.debug_tools_status_asleep),
            string(R.string.debug_tools_status_answers, 200),
            string(R.string.debug_tools_status_blocked),
            string(R.string.debug_tools_status_unreachable, "timeout"),
            string(R.string.debug_tools_status_checking),
        ).forEach { scrollTo(it).assertIsDisplayed() }
    }

    @Test
    fun `the save bar shows only while something is unsaved`() {
        show()

        composeRule.onNodeWithText(string(R.string.debug_tools_save)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.debug_tools_save_apply)).assertDoesNotExist()
    }

    @Test
    fun `a change that needs no restart says so, and can be undone`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it) }, hasUnsavedChanges = true, saveSignsOut = false))

        composeRule.onNodeWithText(string(R.string.debug_tools_save_live)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_save)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.debug_tools_discard)).performClick()
        composeRule.onNodeWithText(string(R.string.debug_tools_save_apply)).performClick()

        assertEquals(listOf(DebugToolsIntent.Discard, DebugToolsIntent.Save), intents)
    }

    @Test
    fun `a switch change that moves hosts asks before it signs out`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it) }, pendingSwitch = false))

        composeRule.onNodeWithText(string(R.string.debug_tools_switch_signs_out)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_switch_confirm)).performClick()

        assertEquals(DebugToolsIntent.ConfirmSwitch, intents.last())
    }

    @Test
    fun `a host change warns of the sign out before saving`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it) }, hasUnsavedChanges = true, saveSignsOut = true))

        composeRule.onNodeWithText(string(R.string.debug_tools_save_signs_out)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_save)).assertIsEnabled().performClick()

        assertEquals(DebugToolsIntent.Save, intents.last())
    }

    @Test
    fun `the action buttons send their intents`() {
        show()

        scrollTo(string(R.string.debug_tools_check_hosts)).performClick()
        scrollTo(string(R.string.debug_tools_share)).performClick()
        scrollTo(string(R.string.debug_tools_reset)).performClick()

        assertEquals(listOf(DebugToolsIntent.CheckHosts, DebugToolsIntent.Share, DebugToolsIntent.Reset), intents)
    }

    @Test
    fun `a bare hash asks which server it is`() {
        // No rows, so the dialog's buttons are the only nodes with the server names.
        show(DebugToolsState(pendingHash = "81babdbf0c1a4e6f", hashTargets = listOf(TestTargets.STORE, TestTargets.CONTENT)), LayoutDirection.Rtl)

        composeRule.onNodeWithText(string(R.string.debug_tools_hash_question)).assertIsDisplayed()
        composeRule.onNodeWithText("81babdbf0c1a4e6f").assertIsDisplayed()
        composeRule.onNodeWithText(TestTargets.CONTENT.label).performClick()
        composeRule.onNodeWithText(string(R.string.debug_tools_cancel)).performClick()

        assertEquals(
            listOf(DebugToolsIntent.PickHashTarget(TestTargets.CONTENT), DebugToolsIntent.DismissHash),
            intents,
        )
    }

    @Test
    fun `the Cloudflare hint says whether the build carries values`() {
        show(DebugToolsState(rows = emptyList(), buildHasCfAccess = false))

        scrollTo(string(R.string.debug_tools_cf_build_missing)).assertIsDisplayed()
        scrollTo(string(R.string.debug_tools_cf_secret)).performTextInput("s3cret")

        assertTrue(intents.last() == DebugToolsIntent.EditCfAccessClientSecret("s3cret"))
    }

    @Test
    fun `the master switch sends its new value and says what off means`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it) }, enabled = false))

        composeRule.onNodeWithText(string(R.string.debug_tools_enabled_off)).assertIsDisplayed()
        composeRule.onNode(hasSwitchFor(string(R.string.debug_tools_enabled_title))).assertIsOff().performClick()

        assertEquals(DebugToolsIntent.SetEnabled(true), intents.last())
    }

    @Test
    fun `with the switch off the hosts cannot be edited but keep their text`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it, text = if (it == TestTargets.STORE) "s.example" else "") }, enabled = false))

        scrollTo("s.example").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_clear, TestTargets.STORE.label)).assertDoesNotExist()
    }

    @Test
    fun `the close button closes the sheet`() {
        show()

        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_close)).performClick()

        assertEquals(1, closes)
    }

    @Test
    fun `the tools show their version`() {
        show(tab = DebugToolsTab.TOOL)

        composeRule.onNodeWithText(ltrIsolate("v${DebugTools.VERSION}")).assertIsDisplayed()
        scrollTo(string(R.string.debug_tools_version, ltrIsolate(DebugTools.VERSION))).assertIsDisplayed()
    }

    @Test
    fun `the tool tab switches the side handle for the strip`() {
        show(tab = DebugToolsTab.TOOL)

        scrollTo(string(R.string.debug_tools_entry_style_handle_hint)).assertIsDisplayed()
        scrollTo(string(R.string.debug_tools_entry_style_strip)).performClick()

        assertEquals(listOf(EntryStyle.STRIP), styleChanges)
    }

    @Test
    fun `the tool tab hides the bottom strip`() {
        show(tab = DebugToolsTab.TOOL)

        composeRule.onNode(hasSwitchFor(string(R.string.debug_tools_strip_title))).assertIsOn().performClick()

        assertEquals(listOf(false), stripChanges)
    }

    @Test
    fun `a logged request opens its details`() {
        show(tab = DebugToolsTab.REQUESTS, requests = RequestsState(entries = listOf(exchange)))

        scrollTo("/home").performClick()

        assertEquals(RequestsIntent.Select(7), requestIntents.last())
    }

    @Test
    fun `a request's details share it as cURL or change its response`() {
        show(tab = DebugToolsTab.REQUESTS, requests = RequestsState(entries = listOf(exchange), selectedId = 7))

        composeRule.onNodeWithText(string(R.string.debug_tools_share_curl)).performClick()
        composeRule.onNodeWithText(string(R.string.debug_tools_edit_response)).performClick()

        assertEquals(listOf(RequestsIntent.ShareCurl(7), RequestsIntent.EditResponse(7)), requestIntents.takeLast(2))
    }

    @Test
    fun `tokens are cut short on screen until revealed`() {
        val withToken = exchange.copy(requestHeaders = listOf("Authorization" to "Bearer abcdefghijkl", "Accept" to "application/json"))
        show(tab = DebugToolsTab.REQUESTS, requests = RequestsState(entries = listOf(withToken), selectedId = 7))

        scrollTo("Authorization: Bearer…\nAccept: application/json").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_reveal_secrets)).performClick()

        scrollTo("Authorization: Bearer abcdefghijkl\nAccept: application/json").assertIsDisplayed()
    }

    @Test
    fun `a saved mock can be switched off from the list`() {
        show(tab = DebugToolsTab.REQUESTS, requests = RequestsState(mocks = listOf(ResponseMock("GET", "/home", 500, "{}"))))

        scrollTo("/home")
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_mock_toggle, "GET /home")).assertIsOn().performClick()

        assertEquals(RequestsIntent.SetMockEnabled("GET /home", false), requestIntents.last())
    }

    @Test
    fun `the response editor gives each field the control of its type`() {
        val root = JsonTree.parse("""{"title":"Hi","open":true}""")
        val editor = MockEditor("GET", "/home", "200", ResponseMock.JSON, EditorMode.FIELDS, "", root, isJson = true)
        show(tab = DebugToolsTab.REQUESTS, requests = RequestsState(editor = editor))

        scrollTo("Hi").performTextInput("!")
        composeRule.onNode(isToggleable() and hasText("true")).performClick()
        composeRule.onNodeWithText(string(R.string.debug_tools_editor_save)).performClick()

        assertEquals(
            listOf(
                RequestsIntent.EditString(listOf(PathStep.Key("title")), "!Hi"),
                RequestsIntent.EditBoolean(listOf(PathStep.Key("open")), false),
                RequestsIntent.SaveMock,
            ),
            requestIntents,
        )
    }

    @Test
    fun `the cache tab turns the cache off per API and clears it`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it) }, noCache = setOf(TestTargets.CONTENT)))

        composeRule.onNodeWithText(string(R.string.debug_tools_tab_cache)).performScrollTo().performClick()
        val apiSwitches = composeRule.onAllNodes(hasSwitchFor(string(R.string.debug_tools_no_cache_api)))
        apiSwitches[1].assertIsOn()
        apiSwitches[0].assertIsOff().performClick()
        scrollTo(string(R.string.debug_tools_clear_http_cache)).performClick()

        assertEquals(
            listOf(DebugToolsIntent.SetNoCache(TestTargets.STORE, true), DebugToolsIntent.ClearHttpCache),
            intents,
        )
    }

    @Test
    fun `the cache tab lists each endpoint under its API, with its own switch`() {
        val endpoint = Endpoint(TestTargets.CONTENT, "v1/products/{id}")
        show(
            DebugToolsState(rows = TestTargets.ALL.map { row(it) }),
            tab = DebugToolsTab.CACHE,
            requests = RequestsState(endpoints = listOf(EndpointStats(endpoint, calls = 3, fromCache = 2, lastCode = 200))),
        )

        scrollTo("v1/products/{id}").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cache_calls, "3", "2")).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_no_cache_endpoint, "v1/products/{id}")).performClick()

        assertEquals(DebugToolsIntent.SetEndpointNoCache(endpoint.key, true), intents.last())
    }

    @Test
    fun `the storage tab edits the app version and forces the update`() {
        show(DebugToolsState(rows = emptyList(), buildAppVersion = "4.14.0", buildAppBuild = "208"), tab = DebugToolsTab.STORAGE)

        scrollTo(string(R.string.debug_tools_version_name)).performTextInput("4.0.0")
        composeRule.onNode(hasSwitchFor(string(R.string.debug_tools_force_update))).assertIsOff().performClick()

        assertEquals(
            listOf(DebugToolsIntent.EditAppVersion("4.0.0"), DebugToolsIntent.SetForceUpdate(true)),
            intents,
        )
    }

    @Test
    fun `a storage file opens from the list`() {
        show(storage = StorageState(files = listOf(PrefFile("carts", 2), PrefFile("prefs", 5))), tab = DebugToolsTab.STORAGE)

        scrollTo("carts").performClick()

        assertEquals(StorageIntent.OpenFile("carts"), storageIntents.last())
    }

    @Test
    fun `an open file edits each key with the control of its type`() {
        show(
            storage = StorageState(
                files = listOf(PrefFile("prefs", 3)),
                openFile = "prefs",
                entries = listOf(
                    PrefEntry("city", "Riyadh"),
                    PrefEntry("is_logged_in", true),
                    PrefEntry("visited_items", "[{\"id\":1}]"),
                ),
            ),
            tab = DebugToolsTab.STORAGE,
        )

        scrollTo("Riyadh").performTextInput("x")
        composeRule.onNode(isToggleable() and hasText("true")).performClick()
        scrollTo(string(R.string.debug_tools_storage_open_json, "1")).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_storage_delete_key, "is_logged_in")).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_storage_clear_file)).performClick()

        assertEquals(
            listOf(
                StorageIntent.EditText("city", "xRiyadh"),
                StorageIntent.SetBoolean("is_logged_in", false),
                StorageIntent.OpenJson("visited_items"),
                StorageIntent.Delete("is_logged_in"),
                StorageIntent.AskClearFile,
            ),
            storageIntents,
        )
    }

    @Test
    fun `a typed value is saved from its own save icon`() {
        show(
            storage = StorageState(openFile = "prefs", entries = listOf(PrefEntry("city", "Riyadh")), drafts = mapOf("city" to "Jeddah")),
            tab = DebugToolsTab.STORAGE,
        )

        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_save_value)).performClick()

        assertEquals(StorageIntent.SaveKey("city"), storageIntents.last())
    }

    @Test
    fun `clearing a file asks before it deletes`() {
        show(
            storage = StorageState(openFile = "prefs", entries = listOf(PrefEntry("a", "1")), confirmClear = true),
            tab = DebugToolsTab.STORAGE,
        )

        composeRule.onNodeWithText(string(R.string.debug_tools_storage_clear_confirm, "prefs")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_confirm)).performClick()

        assertEquals(StorageIntent.ConfirmClearFile, storageIntents.last())
    }

    private val exchange = LoggedExchange(7, 0, "GET", "https://api.example/home", "/home", emptyList(), null, 200, responseBody = "{}")

    /** A whole row is the switch, so its toggle carries the row's text. */
    private fun hasSwitchFor(label: String) = isToggleable() and hasText(label)

    private val productViewed = LoggedEvent(2, "Product Viewed", 0, """{"product_id":"981","price":12.5,"store":{"id":"7"}}""")
    private val cartViewed = LoggedEvent(1, "Cart Viewed", 0, "{}")

    @Test
    fun `the events tab lists each event with its values and opens one on tap`() {
        show(tab = DebugToolsTab.EVENTS, events = EventsState(entries = listOf(productViewed, cartViewed)))

        composeRule.onNodeWithText("Cart Viewed").assertIsDisplayed()
        composeRule.onNodeWithText("Product Viewed").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("981")

        assertEquals(listOf(EventsIntent.Select(2), EventsIntent.Search("981")), eventIntents)
    }

    @Test
    fun `an event's page shows every value by its path and copies one, or switches to the whole JSON`() {
        show(tab = DebugToolsTab.EVENTS, events = EventsState(entries = listOf(productViewed), selectedId = 2))

        composeRule.onNodeWithText("store.id").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_copy_what, "price")).performClick()
        composeRule.onNodeWithText(string(R.string.debug_tools_events_json_title)).performClick()
        composeRule.onNodeWithText("store.id").assertDoesNotExist()
        composeRule.onNodeWithContentDescription(
            string(R.string.debug_tools_copy_what, string(R.string.debug_tools_events_json_title)),
        ).performScrollTo().performClick()

        assertEquals("12.5", copies.first())
        assertTrue(copies.last().contains("\"product_id\": \"981\""))
    }

    @Test
    fun `scrolling the content up folds the master card away and puts its switch beside the title`() {
        show(tab = DebugToolsTab.EVENTS, events = EventsState(entries = (1L..40L).map { LoggedEvent(it, "Event $it", 0, "{}") }))
        val cardTitle = string(R.string.debug_tools_enabled_title)
        composeRule.onNodeWithText(cardTitle).assertIsDisplayed()

        composeRule.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }

        composeRule.onNodeWithText(cardTitle).assertIsNotDisplayed()
        composeRule.onNodeWithContentDescription(cardTitle).performClick()
        assertEquals(DebugToolsIntent.SetEnabled(false), intents.last())
    }

    @Test
    fun `the tools open on the tab they were given, and a picked tab is reported to be kept`() {
        show(tab = DebugToolsTab.EVENTS)

        composeRule.onNodeWithText(string(R.string.debug_tools_events_empty)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_tab_requests)).performClick()

        assertEquals(listOf(DebugToolsTab.REQUESTS), tabChanges)
    }

    @Test
    fun `an app that sends no environment or platform header is not offered either`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it) }, environmentHeader = null, platformNames = emptyList()))

        composeRule.onNodeWithText(string(R.string.debug_tools_section_environment)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.debug_tools_section_platform)).assertDoesNotExist()
    }

    @Test
    fun `the environment hint names the app's own header`() {
        show(DebugToolsState(rows = TestTargets.ALL.map { row(it) }, environmentHeader = "X-Env"))

        scrollTo(string(R.string.debug_tools_environment_hint, "X-Env"))
    }
}
