package io.debugtools.ui

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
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
import io.debugtools.HandlePosition
import io.debugtools.R

/** The two ways the tools show over the app: the bottom strip and the side handle. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp")
class DebugToolsOverlayUiTest {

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

    private val changed = ToolsStatus(enabled = true, customHosts = listOf("beta.example"), noCache = 1, mocks = 1)
    private val unchanged = ToolsStatus(enabled = true, customHosts = emptyList(), noCache = 0, mocks = 0)

    private fun string(id: Int): String = ApplicationProvider.getApplicationContext<Context>().getString(id)

    private fun changes(count: Int): String =
        ApplicationProvider.getApplicationContext<Context>().resources.getQuantityString(R.plurals.debug_tools_changes, count, count.toString())

    @Test
    fun `the change count adds hosts, uncached APIs and mocks, and is zero while the tools are off`() {
        assertEquals(3, changed.changeCount)
        assertEquals(0, changed.copy(enabled = false).changeCount)
        assertEquals(0, unchanged.changeCount)
    }

    @Test
    fun `the strip shows the tools' name and the number of changes, and opens the tools`() {
        var opens = 0
        composeRule.setContent { DebugToolsStripContent(status = changed, onClick = { opens++ }) }

        composeRule.onNodeWithText(string(R.string.debug_tools_title)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(changes(3)).assertIsDisplayed()
        composeRule.onNodeWithText("beta.example", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.debug_tools_title)).performClick()
        assertEquals(1, opens)
    }

    @Test
    fun `the strip shows no count when nothing is changed`() {
        composeRule.setContent { DebugToolsStripContent(status = unchanged, onClick = {}) }

        composeRule.onNodeWithText("0").assertDoesNotExist()
    }

    @Test
    fun `the handle opens the tools on a tap and shows the count`() {
        var opens = 0
        composeRule.setContent {
            DebugToolsHandle(status = changed, position = HandlePosition(onLeft = false, fromTop = 0.5f), onMove = {}, onClick = { opens++ })
        }

        composeRule.onNodeWithContentDescription(changes(3)).assertIsDisplayed()
        composeRule.onNodeWithTag(HANDLE_TAG).performClick()
        assertEquals(1, opens)
    }

    @Test
    fun `dragging the handle across the screen settles it on the other side at its new height`() {
        val moves = mutableListOf<HandlePosition>()
        composeRule.setContent {
            DebugToolsHandle(status = changed, position = HandlePosition(onLeft = false, fromTop = 0.5f), onMove = { moves += it }, onClick = {})
        }

        composeRule.onNodeWithTag(HANDLE_TAG).performTouchInput {
            swipe(start = center, end = Offset(center.x - 900f, center.y - 600f), durationMillis = 400)
        }
        composeRule.waitForIdle()

        val moved = moves.single()
        assertTrue(moved.onLeft)
        assertTrue("fromTop ${moved.fromTop}", moved.fromTop < 0.5f)
    }
}
