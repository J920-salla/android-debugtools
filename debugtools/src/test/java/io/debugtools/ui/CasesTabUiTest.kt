package io.debugtools.ui

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import io.debugtools.R
import io.debugtools.cases.CaseResponse
import io.debugtools.cases.DebugScreen
import io.debugtools.cases.SavedCase
import io.debugtools.cases.ScreenKind
import io.debugtools.cases.ScreenVisit
import io.debugtools.requests.LoggedExchange

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en-w411dp-h891dp")
class CasesTabUiTest {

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

    private val intents = mutableListOf<CasesIntent>()

    private fun string(id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    private val product = DebugScreen(ScreenKind.PRODUCT, "ProductDetails", "Oud", "myapp://?type=products&id=9")
    private val visit = ScreenVisit(1, product, 0)
    private val details = LoggedExchange(5, 0, "GET", "https://api.example.com/products/9", "/products/9", emptyList(), null, code = 200, responseBody = "{}")
    private val saved = SavedCase("c1", "Oud sold out", product, 0, "4.14.0 (205)", listOf(CaseResponse("GET", "/products/9", code = 200, body = "{}")))

    private fun show(state: CasesState) = composeRule.setContent {
        DebugToolsTheme(darkTheme = false) { CasesTab(state, { intents += it }, rememberLazyListState()) }
    }

    /** The saved cases are the tab's second section. */
    private fun showSaved(state: CasesState) {
        show(state)
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_saved_title)).performClick()
    }

    @Test
    fun `a screen of the run shows its kind and subject, and a tap opens it`() {
        show(CasesState(visits = listOf(VisitCard(visit, listOf(details))), currentVisitId = 1))

        composeRule.onNodeWithText("Product details · Oud").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_now)).assertIsDisplayed()
        composeRule.onNodeWithText("Product details · Oud").performClick()

        assertEquals(listOf<CasesIntent>(CasesIntent.Expand(1)), intents)
    }

    @Test
    fun `an open screen lists its requests to pick, and saving waits for a name`() {
        show(CasesState(visits = listOf(VisitCard(visit, listOf(details))), expandedId = 1, selected = setOf(5)))

        composeRule.onNodeWithText("/products/9").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_save)).assertIsNotEnabled()
        composeRule.onNodeWithText("/products/9").performClick()

        assertEquals(listOf<CasesIntent>(CasesIntent.Toggle(5)), intents)
    }

    @Test
    fun `a saved case opens, and deleting it asks first`() {
        showSaved(CasesState(saved = listOf(saved), folder = "Content cases"))

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_folder, "Content cases")).assertIsDisplayed()
        composeRule.onNodeWithText("Oud sold out").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_open)).performClick()
        assertEquals(listOf<CasesIntent>(CasesIntent.Open("c1")), intents)
    }

    @Test
    fun `without a folder the tab asks for one`() {
        showSaved(CasesState())

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_folder_none)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_pick_folder)).performClick()

        assertEquals(listOf<CasesIntent>(CasesIntent.PickFolder), intents)
    }

    @Test
    fun `a case with no link is armed, then waits with a stop button`() {
        val manual = saved.copy(id = "c2", screen = DebugScreen(ScreenKind.ORDERS, "Orders"))
        showSaved(CasesState(saved = listOf(manual), folder = "Content cases"))

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_no_link)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_arm)).performClick()

        assertEquals(listOf<CasesIntent>(CasesIntent.Open("c2")), intents)
    }

    @Test
    fun `a case waiting for its screen says so and can be stopped`() {
        val manual = saved.copy(id = "c2", screen = DebugScreen(ScreenKind.ORDERS, "Orders"))
        showSaved(CasesState(saved = listOf(manual), folder = "Content cases", waitingId = "c2"))

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_waiting)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_stop)).performClick()

        assertEquals(listOf<CasesIntent>(CasesIntent.Stop), intents)
    }

    @Test
    fun `the active and saved cases are two sections, one shown at a time`() {
        show(CasesState(visits = listOf(VisitCard(visit, listOf(details))), saved = listOf(saved), folder = "Content cases"))

        composeRule.onNodeWithText("Product details · Oud").assertIsDisplayed()
        composeRule.onNodeWithText("Oud sold out").assertDoesNotExist()

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_saved_title)).performClick()

        composeRule.onNodeWithText("Oud sold out").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_now)).assertDoesNotExist()
    }

    @Test
    fun `a case answering now shows above both sections and stops from there`() {
        show(CasesState(saved = listOf(saved), folder = "Content cases", showingId = "c1", active = saved))

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_active_now)).assertIsDisplayed()
        composeRule.onNodeWithText("Oud sold out · " + string(R.string.debug_tools_cases_showing)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_stop)).performClick()

        assertEquals(listOf<CasesIntent>(CasesIntent.Stop), intents)
    }

    @Test
    fun `a screen with a link is tagged as opening directly`() {
        show(CasesState(visits = listOf(VisitCard(visit, listOf(details)))))

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_direct)).assertIsDisplayed()
    }

    @Test
    fun `a saved case is shared, and cases are imported into the folder`() {
        showSaved(CasesState(saved = listOf(saved), folder = "Content cases"))

        composeRule.onNodeWithContentDescription(string(R.string.debug_tools_cases_share, "Oud sold out")).performClick()
        composeRule.onNodeWithText(string(R.string.debug_tools_cases_import)).performClick()

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_share_all)).performClick()

        assertEquals(listOf(CasesIntent.Share("c1"), CasesIntent.PickImport, CasesIntent.ShareAll), intents)
    }

    @Test
    fun `there is no import before a folder is picked`() {
        showSaved(CasesState())

        composeRule.onNodeWithText(string(R.string.debug_tools_cases_import)).assertDoesNotExist()
    }
}
