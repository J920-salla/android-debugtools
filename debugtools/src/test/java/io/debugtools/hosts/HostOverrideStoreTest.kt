package io.debugtools.hosts

import io.debugtools.TestTargets
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HostOverrideStoreTest {

    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("debug_tools", Context.MODE_PRIVATE)

    private val saved = HostOverrides(cfAccessClientId = "id", cfAccessClientSecret = "secret")
        .with(TestTargets.STORE, "https://s.example/store/v1/")
        .with(TestTargets.CONTENT, "https://m.example/")

    @Test
    fun `a save is served at once and survives a new store, as after a restart`() {
        val store = HostOverrideStore(prefs, TestTargets.ALL)

        store.save(saved)

        assertEquals(saved, store.overrides.value)
        assertEquals(saved, HostOverrideStore(prefs, TestTargets.ALL).overrides.value)
    }

    @Test
    fun `saving empty overrides is the reset`() {
        val store = HostOverrideStore(prefs, TestTargets.ALL)
        store.save(saved)

        store.save(HostOverrides())

        assertTrue(store.overrides.value.isEmpty)
        assertTrue(HostOverrideStore(prefs, TestTargets.ALL).overrides.value.isEmpty)
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun `a cleared host is removed, the others stay`() {
        val store = HostOverrideStore(prefs, TestTargets.ALL)
        store.save(saved)

        store.save(saved.with(TestTargets.STORE, null))

        assertEquals(mapOf(TestTargets.CONTENT to "https://m.example/"), HostOverrideStore(prefs, TestTargets.ALL).overrides.value.urls)
    }

    @Test
    fun `the switch and the cache choices survive a restart with the hosts`() {
        val store = HostOverrideStore(prefs, TestTargets.ALL)
        val off = saved.copy(enabled = false, noCache = setOf(TestTargets.CONTENT, TestTargets.AI_FEED))

        store.save(off)

        assertEquals(off, HostOverrideStore(prefs, TestTargets.ALL).overrides.value)
    }

    @Test
    fun `the environment and the platform survive a restart`() {
        val withBoth = saved.copy(environment = ApiEnvironment.PRODUCTION, platform = AppPlatform.IOS)

        HostOverrideStore(prefs, TestTargets.ALL).save(withBoth)

        assertEquals(withBoth, HostOverrideStore(prefs, TestTargets.ALL).overrides.value)
    }
}
