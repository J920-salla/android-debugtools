package io.debugtools.ui

import io.debugtools.TestTargets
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
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import io.debugtools.UrlHistory
import io.debugtools.hosts.BetaUrlParser
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.ServerPreset
import io.debugtools.hosts.AppPlatform
import io.debugtools.hosts.ApiEnvironment
import io.debugtools.hosts.HostOverrideStore
import io.debugtools.hosts.HostOverrides
import io.debugtools.network.HostHealthCheck
import io.debugtools.network.HostStatus

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DebugToolsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val hash = "81babdbf0c1a4e6f9d2c3b4a5e6f7a8b"
    private val defaults = mapOf(
        TestTargets.STORE to "https://api.example.com/store/v1/",
        TestTargets.CONTENT to "https://api.example.com/content/",
        TestTargets.ALGOLIA_PROXY to "https://search.example.net/",
    )
    private val store = HostOverrideStore(
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("debug_tools", Context.MODE_PRIVATE),
        TestTargets.ALL,
    )

    /** Answers each host with the code its URL names, in place of the network. */
    private val codes = mutableMapOf<String, Int>()
    private val client = OkHttpClient.Builder().addInterceptor(
        Interceptor { chain ->
            val code = codes[chain.request().url.host] ?: 200
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body((if (code == 404) "" else "{}").toResponseBody()).build()
        },
    ).build()

    private var cacheClears = 0
    private var cacheClearFails = false

    /** What was saved at each session reset: the reset must come before the new hosts. */
    private val savedAtReset = mutableListOf<HostOverrides>()

    /** Remembers saved hosts in memory, as the tools' settings file does. */
    private val history = object : UrlHistory {
        val urls = mutableMapOf<ApiTarget, List<String>>()
        override fun recent(target: ApiTarget) = urls[target].orEmpty()
        override fun remember(target: ApiTarget, url: String) {
            urls[target] = listOf(url) + urls[target].orEmpty().filterNot { it == url }
        }
        val setups = mutableListOf<Map<ApiTarget, String>>()
        override fun recentSetups() = setups.toList()
        override fun rememberSetup(urls: Map<ApiTarget, String>) {
            setups.add(0, urls)
        }
    }

    private val production = ServerPreset(
        ServerPreset.Kind.PRODUCTION,
        mapOf(TestTargets.STORE to "https://api.example.org/store/v1/", TestTargets.CONTENT to "https://api.example.org/content/"),
    )
    private val development = ServerPreset(
        ServerPreset.Kind.DEVELOPMENT,
        mapOf(TestTargets.STORE to "https://api.example.com/store/v1/", TestTargets.CONTENT to "https://api.example.com/content/"),
    )

    private fun viewModel(buildCf: Pair<String, String> = "" to "") =
        DebugToolsViewModel(
            store = store,
            defaults = defaults,
            buildCfAccess = buildCf,
            buildVersion = "4.14.0" to "208",
            history = history,
            presets = listOf(production, development),
            healthCheck = HostHealthCheck(client, dispatcher),
            clearHttpCache = {
                if (cacheClearFails) error("disk")
                cacheClears++
            },
            resetSession = { savedAtReset += store.overrides.value },
            ioDispatcher = dispatcher,
        )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun DebugToolsState.text(target: ApiTarget) = rows.first { it.target == target }.text

    @Test
    fun `it opens on what was saved`() {
        store.save(HostOverrides().with(TestTargets.CONTENT, "https://m.example/"))

        val state = viewModel().state.value

        assertEquals("https://m.example/", state.text(TestTargets.CONTENT))
        assertEquals("", state.text(TestTargets.STORE))
        assertEquals("https://api.example.com/store/v1/", state.rows.first { it.target == TestTargets.STORE }.defaultUrl)
        assertFalse(state.hasUnsavedChanges)
    }

    @Test
    fun `pasting both beta urls fills both servers without saving`() {
        val vm = viewModel()

        vm.doIntent(
            DebugToolsIntent.Paste(
                "https://web-$hash.beta.example.com/api/v1/ https://gist-$hash.beta.example.com/",
            ),
        )

        val state = vm.state.value
        assertEquals("https://web-$hash.beta.example.com/api/v1/", state.text(TestTargets.STORE))
        assertEquals("https://gist-$hash.beta.example.com/", state.text(TestTargets.CONTENT))
        assertTrue(state.hasUnsavedChanges)
        assertTrue(state.saveSignsOut)
        assertTrue(store.overrides.value.isEmpty)
    }

    @Test
    fun `a bare hash waits for the tester to pick its server`() {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.Paste(hash))
        assertEquals(hash, vm.state.value.pendingHash)

        vm.doIntent(DebugToolsIntent.PickHashTarget(TestTargets.CONTENT))

        assertNull(vm.state.value.pendingHash)
        assertEquals("https://gist-$hash.beta.example.com/", vm.state.value.text(TestTargets.CONTENT))
    }

    @Test
    fun `a shared setup fills every host it names`() {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.Paste("store: https://s.example/store/v1/\nalgolia_proxy: https://a.example/"))

        assertEquals("https://s.example/store/v1/", vm.state.value.text(TestTargets.STORE))
        assertEquals("https://a.example/", vm.state.value.text(TestTargets.ALGOLIA_PROXY))
    }

    @Test
    fun `a paste with nothing in it says so`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.Paste(null))

        assertEquals(DebugToolsEvent.ShowMessage(R.string.debug_tools_paste_nothing), vm.events.first())
    }

    @Test
    fun `saving a host change stores it and restarts signed out`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.STORE, "web-$hash.beta.example.com/api/v1"))

        vm.doIntent(DebugToolsIntent.Save)

        assertEquals("https://web-$hash.beta.example.com/api/v1/", store.overrides.value.url(TestTargets.STORE))
        assertEquals(DebugToolsEvent.Restart(signOut = true), vm.events.first())
        assertFalse(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `the session is reset before the new hosts are saved`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.STORE, "web-$hash.beta.example.com/api/v1"))

        vm.doIntent(DebugToolsIntent.Save)

        assertEquals(listOf(HostOverrides()), savedAtReset)
        assertEquals("https://web-$hash.beta.example.com/api/v1/", store.overrides.value.url(TestTargets.STORE))
    }

    @Test
    fun `a link that is not a url is refused and nothing is saved`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.STORE, "web-$hash .beta.example.com/api/v1"))

        vm.doIntent(DebugToolsIntent.Save)

        assertEquals(DebugToolsEvent.ShowMessage(R.string.debug_tools_invalid_url), vm.events.first())
        assertEquals(HostOverrides(), store.overrides.value)
        assertTrue(savedAtReset.isEmpty())
        assertTrue(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `saving only Cloudflare values applies them without a restart`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.EditCfAccessClientId(" the-id "))
        vm.doIntent(DebugToolsIntent.EditCfAccessClientSecret("the-secret"))

        assertFalse(vm.state.value.saveSignsOut)
        vm.doIntent(DebugToolsIntent.Save)

        assertEquals("the-id", store.overrides.value.cfAccessClientId)
        assertEquals(DebugToolsEvent.ShowMessage(R.string.debug_tools_applied), vm.events.first())
    }

    @Test
    fun `reset clears the draft, and saving it goes back to the defaults`() = runTest(dispatcher) {
        store.save(HostOverrides(cfAccessClientId = "id").with(TestTargets.STORE, "https://s.example/store/v1/"))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.Reset)
        assertTrue(vm.state.value.hasUnsavedChanges)
        vm.doIntent(DebugToolsIntent.Save)

        assertTrue(store.overrides.value.isEmpty)
        assertEquals(DebugToolsEvent.Restart(signOut = true), vm.events.first())
    }

    @Test
    fun `typing back the saved value leaves nothing to save`() {
        store.save(HostOverrides().with(TestTargets.STORE, "https://s.example/store/v1/"))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.Edit(TestTargets.STORE, "https://other.example/"))
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.STORE, "s.example/store/v1"))

        assertFalse(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `checking hosts checks what would be saved, or the default`() = runTest(dispatcher) {
        codes["gist-$hash.beta.example.com"] = 404
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.CONTENT, "https://gist-$hash.beta.example.com/"))

        vm.doIntent(DebugToolsIntent.CheckHosts)
        assertTrue(vm.state.value.rows.all { it.isChecking })
        advanceUntilIdle()

        val rows = vm.state.value.rows.associateBy { it.target }
        assertEquals(HostStatus.Asleep, rows.getValue(TestTargets.CONTENT).status)
        assertEquals(HostStatus.Answers(200), rows.getValue(TestTargets.STORE).status)
        assertFalse("only the app's APIs are listed", TestTargets.AI_FEED in rows)
        assertTrue(vm.state.value.rows.none { it.isChecking })
    }

    @Test
    fun `sharing sends the draft hosts as text`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.CONTENT, "https://m.example/"))
        vm.doIntent(DebugToolsIntent.EditCfAccessClientSecret("the-secret"))

        vm.doIntent(DebugToolsIntent.Share)

        assertEquals(DebugToolsEvent.ShareText("content: https://m.example/"), vm.events.first())
    }

    @Test
    fun `the screen knows when the build carries Cloudflare values`() {
        assertTrue(viewModel(buildCf = "id" to "secret").state.value.buildHasCfAccess)
        assertFalse(viewModel(buildCf = "id" to "").state.value.buildHasCfAccess)
    }

    @Test
    fun `turning the switch off over custom hosts asks first, then keeps the hosts and signs out`() = runTest(dispatcher) {
        store.save(HostOverrides().with(TestTargets.STORE, "https://s.example/store/v1/"))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetEnabled(false))
        assertEquals(false, vm.state.value.pendingSwitch)
        assertTrue(store.overrides.value.enabled)
        vm.doIntent(DebugToolsIntent.ConfirmSwitch)

        assertFalse(store.overrides.value.enabled)
        assertEquals("https://s.example/store/v1/", store.overrides.value.url(TestTargets.STORE))
        assertEquals("https://s.example/store/v1/", vm.state.value.text(TestTargets.STORE))
        assertEquals(DebugToolsEvent.Restart(signOut = true), vm.events.first())
    }

    @Test
    fun `the switch applies at once when it does not change the hosts`() = runTest(dispatcher) {
        store.save(HostOverrides(noCache = setOf(TestTargets.STORE)))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetEnabled(false))

        assertNull(vm.state.value.pendingSwitch)
        assertFalse(store.overrides.value.enabled)
        assertFalse(vm.state.value.enabled)
        assertEquals(DebugToolsEvent.ShowMessage(R.string.debug_tools_applied), vm.events.first())
    }

    @Test
    fun `a dismissed switch change leaves everything as it was`() {
        store.save(HostOverrides().with(TestTargets.STORE, "https://s.example/store/v1/"))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetEnabled(false))
        vm.doIntent(DebugToolsIntent.DismissSwitch)

        assertNull(vm.state.value.pendingSwitch)
        assertTrue(vm.state.value.enabled)
        assertTrue(store.overrides.value.enabled)
    }

    @Test
    fun `discard drops the draft and shows what is saved`() {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.STORE, "https://s.example/store/v1/"))

        vm.doIntent(DebugToolsIntent.Discard)

        assertEquals("", vm.state.value.text(TestTargets.STORE))
        assertFalse(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `with the switch off the hosts are checked on their defaults`() = runTest(dispatcher) {
        codes["s.example"] = 404
        store.save(HostOverrides(enabled = false).with(TestTargets.STORE, "https://s.example/store/v1/"))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.CheckHosts)
        advanceUntilIdle()

        assertEquals(HostStatus.Answers(200), vm.state.value.rows.first { it.target == TestTargets.STORE }.status)
    }

    @Test
    fun `taking an API off the cache applies at once, with nothing left to save`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetNoCache(TestTargets.CONTENT, true))
        vm.doIntent(DebugToolsIntent.SetNoCache(TestTargets.STORE, true))
        vm.doIntent(DebugToolsIntent.SetNoCache(TestTargets.STORE, false))

        assertEquals(setOf(TestTargets.CONTENT), store.overrides.value.noCache)
        assertEquals(setOf(TestTargets.CONTENT), vm.state.value.noCache)
        assertFalse(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `a cache change keeps a host draft unsaved`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.STORE, "https://s.example/store/v1/"))

        vm.doIntent(DebugToolsIntent.SetNoCache(TestTargets.STORE, true))

        assertTrue(vm.state.value.hasUnsavedChanges)
        assertTrue(vm.state.value.saveSignsOut)
        assertEquals(null, store.overrides.value.url(TestTargets.STORE))
    }

    @Test
    fun `clearing the request cache says when it is done`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.ClearHttpCache)
        assertTrue(vm.state.value.isClearingCache)
        advanceUntilIdle()

        assertEquals(1, cacheClears)
        assertFalse(vm.state.value.isClearingCache)
        assertEquals(DebugToolsEvent.ShowMessage(R.string.debug_tools_cache_cleared), vm.events.first())
    }

    @Test
    fun `a failed cache clear says so`() = runTest(dispatcher) {
        cacheClearFails = true
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.ClearHttpCache)
        advanceUntilIdle()

        assertFalse(vm.state.value.isClearingCache)
        assertEquals(DebugToolsEvent.ShowMessage(R.string.debug_tools_cache_clear_failed), vm.events.first())
    }

    @Test
    fun `a beta link pasted into a field fills only that field`() {
        val vm = viewModel()

        val content = BetaUrlParser(TestTargets.ALL).betaUrl(hash, TestTargets.CONTENT)

        vm.doIntent(DebugToolsIntent.PasteInto(TestTargets.CONTENT, "Content: $content"))

        assertEquals(content, vm.state.value.text(TestTargets.CONTENT))
        assertEquals("", vm.state.value.text(TestTargets.STORE))
        assertTrue(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `a plain link pasted into a field goes in as it is`() {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.PasteInto(TestTargets.ALGOLIA_PROXY, "proxy.example"))

        assertEquals("https://proxy.example/", vm.state.value.text(TestTargets.ALGOLIA_PROXY))
    }

    @Test
    fun `checking one host checks only that one`() = runTest(dispatcher) {
        codes["search.example.net"] = 503
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.CheckHost(TestTargets.ALGOLIA_PROXY))
        advanceUntilIdle()

        val rows = vm.state.value.rows.associateBy { it.target }
        assertNull(rows.getValue(TestTargets.STORE).status)
        assertTrue(rows.getValue(TestTargets.ALGOLIA_PROXY).status != null)
    }

    @Test
    fun `saved hosts come back as recent choices`() = runTest(dispatcher) {
        viewModel().apply {
            doIntent(DebugToolsIntent.Edit(TestTargets.CONTENT, "m.example"))
            doIntent(DebugToolsIntent.Save)
        }

        val row = viewModel().state.value.rows.first { it.target == TestTargets.CONTENT }
        assertEquals(listOf("https://m.example/"), row.recent)
    }

    @Test
    fun `skipping the cache for one endpoint applies at once`() {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetEndpointNoCache("content v1/products/{id}", true))

        assertEquals(setOf("content v1/products/{id}"), store.overrides.value.noCacheEndpoints)
        assertTrue(store.overrides.value.skipsCache(TestTargets.CONTENT, "content v1/products/{id}"))
        assertFalse(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `a replaced app version is a draft until saved, and the build keeps digits only`() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals("4.14.0", vm.state.value.buildAppVersion)

        vm.doIntent(DebugToolsIntent.EditAppVersion(" 4.0.0 "))
        vm.doIntent(DebugToolsIntent.EditAppBuild("1a2"))
        assertTrue(vm.state.value.hasUnsavedChanges)
        assertEquals("", store.overrides.value.appVersion)
        vm.doIntent(DebugToolsIntent.Save)

        assertEquals("4.0.0", store.overrides.value.appVersion)
        assertEquals("12", store.overrides.value.appBuild)
    }

    @Test
    fun `forcing the update applies at once`() {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetForceUpdate(true))

        assertTrue(store.overrides.value.forceUpdate)
        assertTrue(vm.state.value.forceUpdate)
        assertFalse(vm.state.value.hasUnsavedChanges)
    }

    @Test
    fun `reset drops hosts and the version but keeps the live switches`() {
        store.save(
            HostOverrides(noCache = setOf(TestTargets.STORE), forceUpdate = true, appVersion = "1.0.0")
                .with(TestTargets.CONTENT, "https://m.example/"),
        )
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.Reset)

        assertEquals("", vm.state.value.text(TestTargets.CONTENT))
        assertEquals("", vm.state.value.appVersion)
        assertEquals(setOf(TestTargets.STORE), vm.state.value.noCache)
        assertTrue(vm.state.value.forceUpdate)
    }

    @Test
    fun `the environment applies at once and empties the cache, without a restart`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetEnvironment(ApiEnvironment.PRODUCTION))

        assertEquals(ApiEnvironment.PRODUCTION, store.overrides.value.activeEnvironment)
        assertEquals(ApiEnvironment.PRODUCTION, vm.state.value.environment)
        assertEquals(DebugToolsEvent.ShowMessage(R.string.debug_tools_cache_cleared), vm.events.first())
        assertEquals(1, cacheClears)
    }

    @Test
    fun `the switch empties the cache when it turns a saved environment off and back on`() = runTest(dispatcher) {
        store.save(HostOverrides(environment = ApiEnvironment.PRODUCTION))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetEnabled(false))
        advanceUntilIdle()
        assertNull(store.overrides.value.activeEnvironment)
        assertEquals(1, cacheClears)

        vm.doIntent(DebugToolsIntent.SetEnabled(true))
        advanceUntilIdle()
        assertEquals(ApiEnvironment.PRODUCTION, store.overrides.value.activeEnvironment)
        assertEquals(2, cacheClears)
    }

    @Test
    fun `another platform asks first, then signs out and restarts on an empty cache`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.SetPlatform(AppPlatform.IOS))
        assertEquals(AppPlatform.IOS, vm.state.value.pendingPlatform)
        assertEquals(null, store.overrides.value.platform)

        vm.doIntent(DebugToolsIntent.ConfirmPlatform)

        assertEquals(AppPlatform.IOS, store.overrides.value.activePlatform)
        assertEquals(DebugToolsEvent.Restart(signOut = true), vm.events.first())
        assertEquals(1, cacheClears)
    }

    @Test
    fun `the servers the app runs on show as the active quick pick`() {
        val state = viewModel().state.value

        assertEquals(listOf(production, development), state.presets)
        assertEquals(development, state.activePreset)
    }

    @Test
    fun `a quick pick asks first, then moves the servers and restarts signed out`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.PickPreset(production))
        assertEquals(production, vm.state.value.pendingPreset)
        vm.doIntent(DebugToolsIntent.ConfirmPreset)

        assertEquals("https://api.example.org/store/v1/", store.overrides.value.url(TestTargets.STORE))
        assertEquals(production, vm.state.value.activePreset)
        assertEquals(DebugToolsEvent.Restart(signOut = true), vm.events.first())
    }

    @Test
    fun `a pick of the build's own servers stores them as the defaults`() {
        store.save(HostOverrides().with(TestTargets.STORE, "https://s.example/store/v1/"))
        val vm = viewModel()

        vm.doIntent(DebugToolsIntent.PickPreset(development))
        vm.doIntent(DebugToolsIntent.ConfirmPreset)

        assertEquals(null, store.overrides.value.url(TestTargets.STORE))
    }

    @Test
    fun `a saved beta setup comes back as a quick pick`() {
        val vm = viewModel()
        vm.doIntent(DebugToolsIntent.Edit(TestTargets.CONTENT, "https://gist-$hash.beta.example.com/"))
        vm.doIntent(DebugToolsIntent.Save)

        val recent = viewModel().state.value.presets.last()
        assertEquals(ServerPreset.Kind.RECENT, recent.kind)
        assertEquals(mapOf(TestTargets.CONTENT to "https://gist-$hash.beta.example.com/"), recent.urls)
    }
}
