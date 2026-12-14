package io.debugtools.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.debugtools.R
import io.debugtools.UrlHistory
import io.debugtools.hosts.ApiEnvironment
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.AppPlatform
import io.debugtools.hosts.BaseUrls
import io.debugtools.hosts.BetaUrlParser
import io.debugtools.hosts.CfAccessHosts
import io.debugtools.hosts.HostOverrideStore
import io.debugtools.hosts.HostOverrides
import io.debugtools.hosts.RequestIdentity
import io.debugtools.hosts.ServerPreset
import io.debugtools.hosts.SetupText
import io.debugtools.network.ActiveHosts
import io.debugtools.network.HostHealthCheck
import io.debugtools.network.HostStatus

/** One host on the screen: what the tester typed, the build's default, and the last check. */
data class HostRow(
    val target: ApiTarget,
    val defaultUrl: String,
    val text: String,
    val status: HostStatus? = null,
    val isChecking: Boolean = false,
    /** Hosts saved for this API before, newest first, to pick again with one tap. */
    val recent: List<String> = emptyList(),
)

data class DebugToolsState(
    val rows: List<HostRow> = emptyList(),
    val cfAccessClientId: String = "",
    val cfAccessClientSecret: String = "",
    /** The master switch: off, the app runs on the build's hosts and cache; the values stay. */
    val enabled: Boolean = true,
    /** APIs whose requests skip the HTTP cache. */
    val noCache: Set<ApiTarget> = emptySet(),
    /** True while the HTTP cache is being cleared. */
    val isClearingCache: Boolean = false,
    /** True when the build carries CF values, so an empty field still reaches the beta hosts. */
    val buildHasCfAccess: Boolean = false,
    /** A bare hash the tester pasted, waiting to be told which server it is. */
    val pendingHash: String? = null,
    /** The environment header the app sends; null hides the environment choice. */
    val environmentHeader: String? = "",
    /** What the platform choice changes (headers and search filter); empty hides it. */
    val platformNames: List<String> = listOf(""),
    /** The version and build fields change the app's requests. */
    val showsVersion: Boolean = true,
    /** The app has an update check the tools can answer. */
    val showsForceUpdate: Boolean = true,
    /** The APIs a pasted bare hash can be, for the screen to ask which one it is. */
    val hashTargets: List<ApiTarget> = emptyList(),
    val hasUnsavedChanges: Boolean = false,
    /** True when saving changes a host, which signs the user out. */
    val saveSignsOut: Boolean = false,
    /** The master switch's new value, waiting for the tester to accept the sign-out it brings. */
    val pendingSwitch: Boolean? = null,
    /** Endpoints taken off the cache one by one ([io.debugtools.requests.Endpoint.key]). */
    val noCacheEndpoints: Set<String> = emptySet(),
    /** The version name and build number requests carry; blank means the build's own, shown beside them. */
    val appVersion: String = "",
    val appBuild: String = "",
    val buildAppVersion: String = "",
    val buildAppBuild: String = "",
    val forceUpdate: Boolean = false,
    val environment: ApiEnvironment = ApiEnvironment.BUILD,
    val platform: AppPlatform = AppPlatform.BUILD,
    /** A platform the tester picked, waiting for them to accept the sign-out it brings. */
    val pendingPlatform: AppPlatform? = null,
    /** The servers one tap away: the build's flavors, then the setups saved before. */
    val presets: List<ServerPreset> = emptyList(),
    /** The preset the app runs on now, if any. */
    val activePreset: ServerPreset? = null,
    /** A preset the tester picked, waiting for them to accept the sign-out it brings. */
    val pendingPreset: ServerPreset? = null,
) {
    val serverRows: List<HostRow> get() = rows.filter { it.target.isServer }
    val otherRows: List<HostRow> get() = rows.filterNot { it.target.isServer }
}

sealed interface DebugToolsIntent {
    data class Edit(val target: ApiTarget, val text: String) : DebugToolsIntent
    data class Paste(val text: String?) : DebugToolsIntent

    /** A clipboard text pasted into one field: a URL, a beta fragment or a bare hash for that API. */
    data class PasteInto(val target: ApiTarget, val text: String?) : DebugToolsIntent
    data class CheckHost(val target: ApiTarget) : DebugToolsIntent
    data class PickHashTarget(val target: ApiTarget) : DebugToolsIntent
    data object DismissHash : DebugToolsIntent
    data class EditCfAccessClientId(val text: String) : DebugToolsIntent
    data class EditCfAccessClientSecret(val text: String) : DebugToolsIntent
    data class SetEnabled(val enabled: Boolean) : DebugToolsIntent
    data object ConfirmSwitch : DebugToolsIntent
    data object DismissSwitch : DebugToolsIntent
    data object Discard : DebugToolsIntent
    data class SetNoCache(val target: ApiTarget, val noCache: Boolean) : DebugToolsIntent
    data class SetEndpointNoCache(val key: String, val noCache: Boolean) : DebugToolsIntent
    data class EditAppVersion(val text: String) : DebugToolsIntent
    data class EditAppBuild(val text: String) : DebugToolsIntent
    data class SetForceUpdate(val on: Boolean) : DebugToolsIntent
    data object ClearHttpCache : DebugToolsIntent
    data class SetEnvironment(val environment: ApiEnvironment) : DebugToolsIntent
    data class SetPlatform(val platform: AppPlatform) : DebugToolsIntent
    data object ConfirmPlatform : DebugToolsIntent
    data object DismissPlatform : DebugToolsIntent
    data class PickPreset(val preset: ServerPreset) : DebugToolsIntent
    data object ConfirmPreset : DebugToolsIntent
    data object DismissPreset : DebugToolsIntent
    data object CheckHosts : DebugToolsIntent
    data object Share : DebugToolsIntent
    data object Reset : DebugToolsIntent
    data object Save : DebugToolsIntent
}

sealed interface DebugToolsEvent {
    data class ShowMessage(@StringRes val message: Int) : DebugToolsEvent
    data class ShareText(val text: String) : DebugToolsEvent

    /** Saved with a host change: sign the user out and restart the app. */
    data class Restart(val signOut: Boolean) : DebugToolsEvent
}

/**
 * The screen edits a draft; nothing reaches the app until Save. The interceptor reads the saved values on
 * every request, so most changes apply at once. Only a change of the hosts the app really calls signs the user
 * out and restarts the app, so it never runs half on one backend and half on another (the session belongs to
 * the old one). The master switch and the cache toggles are not part of the draft: they apply the moment they
 * are toggled, the switch after asking when it changes the hosts.
 */
class DebugToolsViewModel(
    private val store: HostOverrideStore,
    /** The app's APIs and their build's base URLs, in the order the screen lists them. */
    private val defaults: Map<ApiTarget, String>,
    private val buildCfAccess: Pair<String, String>,
    /** The build's version name and build number. */
    private val buildVersion: Pair<String, String> = "" to "",
    private val history: UrlHistory = UrlHistory.None,
    /** The build's flavors' servers, offered as one-tap picks. */
    private val presets: List<ServerPreset> = emptyList(),
    private val healthCheck: HostHealthCheck = HostHealthCheck(),
    /** Empties the app's OkHttp disk cache. */
    private val clearHttpCache: () -> Unit = {},
    /**
     * Signs the user out. Runs before new hosts are saved: the interceptor reads them on the next request,
     * so the old session's token must be gone before any request can reach the new backend.
     */
    private val resetSession: () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** The app's header and endpoint names: which options the screen offers. */
    private val identity: RequestIdentity = RequestIdentity(),
    private val cfAccessHosts: CfAccessHosts = CfAccessHosts(),
) : ViewModel() {

    private val targets: List<ApiTarget> = defaults.keys.toList()
    private val betaUrls = BetaUrlParser(targets)

    private val _state = MutableStateFlow(stateFor(store.overrides.value))
    val state: StateFlow<DebugToolsState> = _state.asStateFlow()

    private val _events = Channel<DebugToolsEvent>(Channel.BUFFERED)
    val events: Flow<DebugToolsEvent> = _events.receiveAsFlow()

    fun doIntent(intent: DebugToolsIntent) {
        when (intent) {
            is DebugToolsIntent.Edit -> updateDraft { setText(intent.target, intent.text) }
            is DebugToolsIntent.Paste -> paste(intent.text.orEmpty())
            is DebugToolsIntent.PasteInto -> pasteInto(intent.target, intent.text.orEmpty())
            is DebugToolsIntent.CheckHost -> checkHosts(only = intent.target)
            is DebugToolsIntent.PickHashTarget -> pickHashTarget(intent.target)
            DebugToolsIntent.DismissHash -> _state.update { it.copy(pendingHash = null) }
            is DebugToolsIntent.EditCfAccessClientId -> updateDraft { copy(cfAccessClientId = intent.text.trim()) }
            is DebugToolsIntent.EditCfAccessClientSecret -> updateDraft { copy(cfAccessClientSecret = intent.text.trim()) }
            is DebugToolsIntent.SetEnabled -> setEnabled(intent.enabled)
            DebugToolsIntent.ConfirmSwitch -> confirmSwitch()
            DebugToolsIntent.DismissSwitch -> _state.update { it.copy(pendingSwitch = null) }
            DebugToolsIntent.Discard -> _state.update { stateFor(store.overrides.value) }
            is DebugToolsIntent.SetNoCache -> setNoCache(intent.target, intent.noCache)
            is DebugToolsIntent.SetEndpointNoCache -> saveNow {
                copy(noCacheEndpoints = if (intent.noCache) noCacheEndpoints + intent.key else noCacheEndpoints - intent.key)
            }
            is DebugToolsIntent.EditAppVersion -> updateDraft { copy(appVersion = intent.text.trim()) }
            is DebugToolsIntent.EditAppBuild -> updateDraft { copy(appBuild = intent.text.filter(Char::isDigit)) }
            is DebugToolsIntent.SetForceUpdate -> saveNow { copy(forceUpdate = intent.on) }
            DebugToolsIntent.ClearHttpCache -> clearCache()
            is DebugToolsIntent.SetEnvironment -> setEnvironment(intent.environment)
            is DebugToolsIntent.SetPlatform -> setPlatform(intent.platform)
            DebugToolsIntent.ConfirmPlatform -> confirmPlatform()
            DebugToolsIntent.DismissPlatform -> _state.update { it.copy(pendingPlatform = null) }
            is DebugToolsIntent.PickPreset -> pickPreset(intent.preset)
            DebugToolsIntent.ConfirmPreset -> confirmPreset()
            DebugToolsIntent.DismissPreset -> _state.update { it.copy(pendingPreset = null) }
            DebugToolsIntent.CheckHosts -> checkHosts()
            DebugToolsIntent.Share -> send(DebugToolsEvent.ShareText(SetupText.format(draft(), targets)))
            DebugToolsIntent.Reset -> updateDraft {
                // Hosts, CF values and the version go back to the build's; the live switches stay as they are.
                stateFor(
                    store.overrides.value.copy(
                        urls = emptyMap(),
                        cfAccessClientId = "",
                        cfAccessClientSecret = "",
                        appVersion = "",
                        appBuild = "",
                    ),
                )
            }
            DebugToolsIntent.Save -> save()
        }
    }

    private fun paste(text: String) {
        SetupText.parse(text, targets)?.let { hosts ->
            updateDraft { hosts.entries.fold(this) { state, (target, url) -> state.setText(target, url) } }
            return
        }
        val parsed = betaUrls.parse(text)
        when {
            parsed.isEmpty -> send(DebugToolsEvent.ShowMessage(R.string.debug_tools_paste_nothing))
            parsed.ambiguousHash != null -> _state.update { it.copy(pendingHash = parsed.ambiguousHash) }
            else -> updateDraft { parsed.urls.entries.fold(this) { state, (target, url) -> state.setText(target, url) } }
        }
    }

    private fun pasteInto(target: ApiTarget, text: String) {
        // A setup another tester shared fills every field it names, whichever field it was pasted into.
        if (SetupText.parse(text, targets) != null) {
            paste(text)
            return
        }
        val parsed = betaUrls.parse(text)
        val url = (parsed.urls[target] ?: parsed.ambiguousHash?.let { betaUrls.betaUrl(it, target) })
            ?: text.trim().takeIf { it.isNotEmpty() && ' ' !in it && '.' in it }?.let(BaseUrls::normalize)
        if (url == null) {
            send(DebugToolsEvent.ShowMessage(R.string.debug_tools_paste_nothing))
            return
        }
        updateDraft { setText(target, url) }
    }

    private fun pickHashTarget(target: ApiTarget) {
        val hash = _state.value.pendingHash ?: return
        val url = betaUrls.betaUrl(hash, target) ?: return
        updateDraft { setText(target, url).copy(pendingHash = null) }
    }

    private fun checkHosts(only: ApiTarget? = null) {
        val active = activeDraft()
        fun checked(row: HostRow) = only == null || row.target == only
        _state.update { state -> state.copy(rows = state.rows.map { if (checked(it)) it.copy(isChecking = true) else it }) }
        viewModelScope.launch {
            val checks = _state.value.rows.filter(::checked).map { row ->
                row.target to async { active.baseUrl(row.target)?.let { healthCheck.check(it, active) } }
            }
            checks.forEach { (target, check) ->
                val status = check.await()
                _state.update { state ->
                    state.copy(
                        rows = state.rows.map { if (it.target == target) it.copy(status = status, isChecking = false) else it },
                    )
                }
            }
        }
    }

    private fun clearCache() {
        if (_state.value.isClearingCache) return
        _state.update { it.copy(isClearingCache = true) }
        viewModelScope.launch {
            val message = try {
                withContext(ioDispatcher) { clearHttpCache() }
                R.string.debug_tools_cache_cleared
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                R.string.debug_tools_cache_clear_failed
            } finally {
                _state.update { it.copy(isClearingCache = false) }
            }
            send(DebugToolsEvent.ShowMessage(message))
        }
    }

    /** Applies at once, and empties the HTTP cache so no answer for the other environment is served. */
    private fun setEnvironment(environment: ApiEnvironment) {
        if (environment == store.overrides.value.environment ?: ApiEnvironment.BUILD) return
        saveNow { copy(environment = environment.takeIf { it != ApiEnvironment.BUILD }) }
        clearCache()
        AppScreenReload.request()
    }

    private fun setPlatform(platform: AppPlatform) {
        if (platform == store.overrides.value.platform ?: AppPlatform.BUILD) return
        _state.update { it.copy(pendingPlatform = platform) }
    }

    /** Another platform's session, carts and cache mean nothing here: sign out, empty the cache, restart. */
    private fun confirmPlatform() {
        val platform = _state.value.pendingPlatform ?: return
        saveOverrides(store.overrides.value.copy(platform = platform.takeIf { it != AppPlatform.BUILD }), signOut = true)
        _state.update { stateFor(store.overrides.value) }
        restartWithEmptyCache()
    }

    private fun pickPreset(preset: ServerPreset) {
        if (preset == _state.value.activePreset) return
        _state.update { it.copy(pendingPreset = preset) }
    }

    /** The preset's servers replace those it names; a URL that is the build's own is stored as the default. */
    private fun confirmPreset() {
        val preset = _state.value.pendingPreset ?: return
        val saved = store.overrides.value
        val next = preset.urls.entries.fold(saved) { overrides, (target, url) ->
            overrides.with(target, url.takeUnless { BaseUrls.normalize(it) == BaseUrls.normalize(defaults[target].orEmpty()) })
        }
        val signOut = next.sessionDiffersFrom(saved)
        saveOverrides(next, signOut)
        rememberServers(next)
        _state.update { stateFor(store.overrides.value) }
        send(if (signOut) DebugToolsEvent.Restart(signOut = true) else DebugToolsEvent.ShowMessage(R.string.debug_tools_applied))
    }

    private fun restartWithEmptyCache() {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { clearHttpCache() }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception) {
                // The restart still goes ahead; the cache's answers expire within minutes.
            }
            _events.send(DebugToolsEvent.Restart(signOut = true))
        }
    }

    /** Remembers the servers a save points at, as a setup to pick again; the build's own are not kept. */
    private fun rememberServers(overrides: HostOverrides) {
        val servers = targets.filter { it.isServer }.mapNotNull { target -> overrides.url(target)?.let { target to it } }.toMap()
        if (servers.isNotEmpty() && presets.none { it.urls.filterKeys(servers::containsKey) == servers }) history.rememberSetup(servers)
    }

    private fun save() {
        val draft = draft()
        if (!draft.urls.values.all(BaseUrls::isValid)) {
            send(DebugToolsEvent.ShowMessage(R.string.debug_tools_invalid_url))
            return
        }
        val signOut = draft.sessionDiffersFrom(store.overrides.value)
        saveOverrides(draft, signOut)
        draft.urls.forEach { (target, url) -> history.remember(target, url) }
        rememberServers(draft)
        _state.update { stateFor(store.overrides.value) }
        send(if (signOut) DebugToolsEvent.Restart(signOut = true) else DebugToolsEvent.ShowMessage(R.string.debug_tools_applied))
    }

    private fun setEnabled(enabled: Boolean) {
        val saved = store.overrides.value
        val next = saved.copy(enabled = enabled)
        if (next.sessionDiffersFrom(saved)) {
            _state.update { it.copy(pendingSwitch = enabled) }
            return
        }
        store.save(next)
        updateDraft { copy(enabled = enabled) }
        send(DebugToolsEvent.ShowMessage(R.string.debug_tools_applied))
        if (next.activeEnvironment != saved.activeEnvironment) {
            // The switch turned a saved environment on or off: answers cached for the other one must go.
            clearCache()
            AppScreenReload.request()
        }
    }

    private fun confirmSwitch() {
        val enabled = _state.value.pendingSwitch ?: return
        val saved = store.overrides.value
        val next = saved.copy(enabled = enabled)
        saveOverrides(next, signOut = true)
        _state.update { stateFor(store.overrides.value) }
        val sameAnswers = next.activeEnvironment == saved.activeEnvironment && next.activePlatform == saved.activePlatform
        if (sameAnswers) send(DebugToolsEvent.Restart(signOut = true)) else restartWithEmptyCache()
    }

    /** Saves [next]; when it changes the session, signs the user out first (see [resetSession]). */
    private fun saveOverrides(next: HostOverrides, signOut: Boolean) {
        if (signOut) resetSession()
        store.save(next)
    }

    private fun setNoCache(target: ApiTarget, noCache: Boolean) {
        saveNow { copy(noCache = if (noCache) this.noCache + target else this.noCache - target) }
    }

    /** Saves [change] at once, outside the draft, and shows it, keeping any unsaved host edit. */
    private fun saveNow(change: HostOverrides.() -> HostOverrides) {
        val next = store.overrides.value.change()
        store.save(next)
        updateDraft {
            copy(
                noCache = next.noCache,
                noCacheEndpoints = next.noCacheEndpoints,
                forceUpdate = next.forceUpdate,
                environment = next.environment ?: ApiEnvironment.BUILD,
            )
        }
    }

    private fun updateDraft(change: DebugToolsState.() -> DebugToolsState) {
        _state.update { state ->
            val next = state.change()
            val draft = next.toOverrides()
            val saved = store.overrides.value
            next.copy(hasUnsavedChanges = draft != saved, saveSignsOut = draft.sessionDiffersFrom(saved))
        }
    }

    private fun DebugToolsState.setText(target: ApiTarget, text: String) = copy(
        rows = rows.map { if (it.target == target) it.copy(text = text, status = null) else it },
    )

    private fun draft(): HostOverrides = _state.value.toOverrides()

    private fun DebugToolsState.toOverrides() = HostOverrides(
        urls = rows.mapNotNull { row -> BaseUrls.normalize(row.text)?.let { row.target to it } }.toMap(),
        cfAccessClientId = cfAccessClientId,
        cfAccessClientSecret = cfAccessClientSecret,
        enabled = enabled,
        noCache = noCache,
        noCacheEndpoints = noCacheEndpoints,
        appVersion = appVersion,
        appBuild = appBuild,
        forceUpdate = forceUpdate,
        environment = environment.takeIf { it != ApiEnvironment.BUILD },
        platform = platform.takeIf { it != AppPlatform.BUILD },
    )

    private fun activeDraft(): ActiveHosts {
        val draft = draft()
        return ActiveHosts(
            defaults = defaults,
            overrides = draft,
            cfAccessClientId = draft.cfAccessClientId.ifBlank { buildCfAccess.first },
            cfAccessClientSecret = draft.cfAccessClientSecret.ifBlank { buildCfAccess.second },
            identity = identity,
            cfAccessHosts = cfAccessHosts,
        )
    }

    private fun stateFor(overrides: HostOverrides) = DebugToolsState(
        hashTargets = betaUrls.hashTargets,
        environmentHeader = identity.environmentHeader,
        platformNames = identity.platform?.names.orEmpty(),
        showsVersion = identity.versionHeaders.isNotEmpty() || identity.buildHeaders.isNotEmpty() || identity.updateCheck?.versionKey != null,
        showsForceUpdate = identity.updateCheck != null,
        rows = targets.map { target ->
            HostRow(
                target = target,
                defaultUrl = defaults[target].orEmpty(),
                text = overrides.url(target).orEmpty(),
                recent = history.recent(target),
            )
        },
        cfAccessClientId = overrides.cfAccessClientId,
        cfAccessClientSecret = overrides.cfAccessClientSecret,
        enabled = overrides.enabled,
        noCache = overrides.noCache,
        noCacheEndpoints = overrides.noCacheEndpoints,
        appVersion = overrides.appVersion,
        appBuild = overrides.appBuild,
        buildAppVersion = buildVersion.first,
        buildAppBuild = buildVersion.second,
        forceUpdate = overrides.forceUpdate,
        buildHasCfAccess = buildCfAccess.first.isNotBlank() && buildCfAccess.second.isNotBlank(),
        environment = overrides.environment ?: ApiEnvironment.BUILD,
        platform = overrides.platform ?: AppPlatform.BUILD,
        presets = allPresets(),
        activePreset = allPresets().firstOrNull { it.isActive(overrides, defaults) },
    )

    private fun allPresets(): List<ServerPreset> =
        presets + history.recentSetups().map { ServerPreset(ServerPreset.Kind.RECENT, it) }

    private fun send(event: DebugToolsEvent) {
        viewModelScope.launch { _events.send(event) }
    }
}
