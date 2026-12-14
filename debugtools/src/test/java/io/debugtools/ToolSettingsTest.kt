package io.debugtools

import android.content.Context
import io.debugtools.hosts.ApiTarget
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ToolSettingsTest {

    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("tool_settings_test", Context.MODE_PRIVATE)

    @Test
    fun `the side handle is the default way in`() {
        assertEquals(EntryStyle.HANDLE, ToolSettings(prefs, TestTargets.ALL).entryStyle.value)
    }

    @Test
    fun `the chosen style and the handle's place survive a restart`() {
        ToolSettings(prefs, TestTargets.ALL).apply {
            setEntryStyle(EntryStyle.HANDLE)
            setHandle(HandlePosition(onLeft = true, fromTop = 0.2f))
        }

        val again = ToolSettings(prefs, TestTargets.ALL)
        assertEquals(EntryStyle.HANDLE, again.entryStyle.value)
        assertEquals(HandlePosition(onLeft = true, fromTop = 0.2f), again.handle.value)
    }

    @Test
    fun `the last tab is kept for the next time the tools open`() {
        assertEquals(null, ToolSettings(prefs, TestTargets.ALL).lastTab)

        ToolSettings(prefs, TestTargets.ALL).lastTab = "REQUESTS"

        assertEquals("REQUESTS", ToolSettings(prefs, TestTargets.ALL).lastTab)
    }

    @Test
    fun `the handle stays on the screen`() {
        val settings = ToolSettings(prefs, TestTargets.ALL)
        settings.setHandle(HandlePosition(onLeft = false, fromTop = 1.4f))

        assertEquals(1f, settings.handle.value.fromTop)
    }

    @Test
    fun `saved setups come back newest first, three at most`() {
        val settings = ToolSettings(prefs, TestTargets.ALL)
        (1..4).forEach { settings.rememberSetup(mapOf(TestTargets.CONTENT to "https://m$it.example/")) }

        assertEquals(
            listOf(4, 3, 2).map { mapOf(TestTargets.CONTENT to "https://m$it.example/") },
            ToolSettings(prefs, TestTargets.ALL).recentSetups(),
        )
    }
}
