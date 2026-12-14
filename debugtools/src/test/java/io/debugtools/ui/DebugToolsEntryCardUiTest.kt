package io.debugtools.ui

import io.debugtools.TestTargets
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.HostOverrides
import io.debugtools.requests.ResponseMock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DebugToolsEntryCardUiTest {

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

    private fun string(id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    @Test
    fun `an active use case counts as a change, with the tools on or off`() {
        assertEquals(1, statusOf(HostOverrides(), emptyList(), caseActive = true).changeCount)
        assertEquals(1, statusOf(HostOverrides(enabled = false), emptyList(), caseActive = true).changeCount)
        assertEquals(0, statusOf(HostOverrides(), emptyList()).changeCount)
    }

    @Test
    fun `the status names the hosts in use and counts what else is changed, only while on`() {
        val beta = HostOverrides(noCache = setOf(TestTargets.STORE))
            .with(TestTargets.STORE, "https://web-81ba.beta.example.com/api/v1/")
            .with(TestTargets.CONTENT, "https://gist-81ba.beta.example.com/")
        val mocks = listOf(ResponseMock("GET", "/a", 200, "{}"), ResponseMock("GET", "/b", 200, "{}", enabled = false))

        assertEquals(ToolsStatus(true, emptyList(), 0, 0), statusOf(HostOverrides(), emptyList()))
        assertEquals(
            ToolsStatus(true, listOf("web-81ba.beta.example.com", "gist-81ba.beta.example.com"), noCache = 1, mocks = 1),
            statusOf(beta, mocks),
        )
        assertEquals(ToolsStatus(false, emptyList(), 0, 0), statusOf(beta.copy(enabled = false), mocks))
    }

    @Test
    fun `the card says what the app runs on and opens the tools`() {
        var opens = 0
        composeRule.setContent {
            DebugToolsTheme(darkTheme = false) {
                DebugToolsEntryCardContent(ToolsStatus(true, listOf("m.example"), noCache = 0, mocks = 0), onClick = { opens++ })
            }
        }

        composeRule.onNodeWithText(string(R.string.debug_tools_entry_custom, ltrIsolate("m.example"))).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.debug_tools_title)).performClick()

        assertEquals(1, opens)
    }
}
