package io.debugtools.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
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
import io.debugtools.requests.PathStep
import io.debugtools.storage.PrefsFiles

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StorageViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val vm by lazy { StorageViewModel(PrefsFiles(context) { listOf("app", "carts") }) }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        prefs.edit().putString("token", "t").putBoolean("is_logged_in", true).putInt("open_app_counter", 2).commit()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun open() {
        vm.doIntent(StorageIntent.Load)
        vm.doIntent(StorageIntent.OpenFile("app"))
    }

    @Test
    fun `it lists the files, then a file's keys`() {
        vm.doIntent(StorageIntent.Load)
        assertEquals(listOf("app"), vm.state.value.files.map { it.name })

        vm.doIntent(StorageIntent.OpenFile("app"))

        assertEquals("app", vm.state.value.openFile)
        assertEquals(listOf("is_logged_in", "open_app_counter", "token"), vm.state.value.entries.map { it.key })
    }

    @Test
    fun `search filters the keys without case`() {
        open()

        vm.doIntent(StorageIntent.Search("TOK"))

        assertEquals(listOf("token"), vm.state.value.shownEntries.map { it.key })
    }

    @Test
    fun `a typed value is written with the key's type when saved`() = runTest(dispatcher) {
        open()

        vm.doIntent(StorageIntent.EditText("open_app_counter", "9"))
        assertEquals(2, prefs.getInt("open_app_counter", 0))
        vm.doIntent(StorageIntent.SaveKey("open_app_counter"))

        assertEquals(9, prefs.getInt("open_app_counter", 0))
        assertTrue(vm.state.value.drafts.isEmpty())
        assertEquals(9, vm.state.value.entries.first { it.key == "open_app_counter" }.value)
        assertEquals(StorageEvent.ShowMessage(R.string.debug_tools_storage_saved), vm.events.first())
    }

    @Test
    fun `a value of the wrong type is refused and the draft stays`() = runTest(dispatcher) {
        open()

        vm.doIntent(StorageIntent.EditText("open_app_counter", "many"))
        vm.doIntent(StorageIntent.SaveKey("open_app_counter"))

        assertEquals(2, prefs.getInt("open_app_counter", 0))
        assertEquals("many", vm.state.value.drafts["open_app_counter"])
        assertEquals(StorageEvent.ShowMessage(R.string.debug_tools_storage_bad_value, "Int"), vm.events.first())
    }

    @Test
    fun `a switch is written the moment it moves`() {
        open()

        vm.doIntent(StorageIntent.SetBoolean("is_logged_in", false))

        assertFalse(prefs.getBoolean("is_logged_in", true))
        assertEquals(false, vm.state.value.entries.first { it.key == "is_logged_in" }.value)
    }

    @Test
    fun `a JSON value opens as fields and is saved back as one string`() = runTest(dispatcher) {
        prefs.edit().putString("app_settings", "{\"theme\":\"light\",\"count\":1,\"on\":true}").commit()
        open()

        vm.doIntent(StorageIntent.OpenJson("app_settings"))
        assertEquals(listOf("theme", "count", "on"), vm.state.value.json?.fields?.map { it.label })
        vm.doIntent(StorageIntent.EditJsonString(listOf(PathStep.Key("theme")), "dark"))
        vm.doIntent(StorageIntent.EditJsonNumber(listOf(PathStep.Key("count")), "count", "4"))
        vm.doIntent(StorageIntent.EditJsonBoolean(listOf(PathStep.Key("on")), false))
        vm.doIntent(StorageIntent.SaveJson)

        assertEquals("{\"theme\":\"dark\",\"count\":4,\"on\":false}", prefs.getString("app_settings", null))
        assertNull(vm.state.value.json)
    }

    @Test
    fun `a plain string does not open as JSON`() {
        open()

        vm.doIntent(StorageIntent.OpenJson("token"))

        assertNull(vm.state.value.json)
    }

    @Test
    fun `only the allowed files with keys are listed`() {
        context.getSharedPreferences("carts", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("library", Context.MODE_PRIVATE).edit().putString("k", "v").commit()
        val curated = StorageViewModel(PrefsFiles(context) { listOf("app", "carts", "library") }, allowed = listOf("app", "carts"))

        curated.doIntent(StorageIntent.Load)

        assertEquals(listOf(PrefFile("app", 3)), curated.state.value.files)
    }

    @Test
    fun `deleting a key removes it from the file and the list`() {
        open()

        vm.doIntent(StorageIntent.Delete("token"))

        assertFalse(prefs.contains("token"))
        assertFalse(vm.state.value.entries.any { it.key == "token" })
    }

    @Test
    fun `clearing a file asks first`() {
        open()

        vm.doIntent(StorageIntent.AskClearFile)
        assertTrue(vm.state.value.confirmClear)
        assertTrue(prefs.all.isNotEmpty())
        vm.doIntent(StorageIntent.ConfirmClearFile)

        assertTrue(prefs.all.isEmpty())
        assertTrue(vm.state.value.entries.isEmpty())
        assertFalse(vm.state.value.confirmClear)
    }

    @Test
    fun `closing a file goes back to the list`() {
        open()

        vm.doIntent(StorageIntent.CloseFile)

        assertNull(vm.state.value.openFile)
        assertTrue(vm.state.value.entries.isEmpty())
    }
}
