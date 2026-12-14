package io.debugtools.hosts

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The saved overrides, in the tools' own prefs file (never one of the app's). Read once when the store is
 * built and then served from memory, so a request never waits on the disk.
 */
class HostOverrideStore(
    private val prefs: SharedPreferences,
    /** The app's APIs: only their values are read and written. */
    private val targets: List<ApiTarget>,
) {

    private val _overrides = MutableStateFlow(read())
    val overrides: StateFlow<HostOverrides> = _overrides.asStateFlow()

    /**
     * Written with `commit`, not `apply`: saving is followed by a process restart, which would drop a
     * write still queued.
     */
    fun save(overrides: HostOverrides) {
        prefs.edit(commit = true) {
            clear()
            targets.forEach { target -> overrides.url(target)?.let { putString(urlKey(target), it) } }
            overrides.cfAccessClientId.takeIf { it.isNotBlank() }?.let { putString(CF_ID, it) }
            overrides.cfAccessClientSecret.takeIf { it.isNotBlank() }?.let { putString(CF_SECRET, it) }
            if (!overrides.enabled) putBoolean(ENABLED, false)
            overrides.noCache.forEach { target -> putBoolean(noCacheKey(target), true) }
            if (overrides.noCacheEndpoints.isNotEmpty()) putStringSet(NO_CACHE_ENDPOINTS, overrides.noCacheEndpoints)
            overrides.appVersion.trim().takeIf { it.isNotEmpty() }?.let { putString(APP_VERSION, it) }
            overrides.appBuild.trim().takeIf { it.isNotEmpty() }?.let { putString(APP_BUILD, it) }
            if (overrides.forceUpdate) putBoolean(FORCE_UPDATE, true)
            overrides.environment?.takeIf { it != ApiEnvironment.BUILD }?.let { putString(ENVIRONMENT, it.key) }
            overrides.platform?.takeIf { it != AppPlatform.BUILD }?.let { putString(PLATFORM, it.key) }
        }
        _overrides.value = read()
    }

    private fun read(): HostOverrides = HostOverrides(
        urls = targets.mapNotNull { target ->
            prefs.getString(urlKey(target), null)?.takeIf { it.isNotBlank() }?.let { target to it }
        }.toMap(),
        cfAccessClientId = prefs.getString(CF_ID, null).orEmpty(),
        cfAccessClientSecret = prefs.getString(CF_SECRET, null).orEmpty(),
        enabled = prefs.getBoolean(ENABLED, true),
        noCache = targets.filter { prefs.getBoolean(noCacheKey(it), false) }.toSet(),
        noCacheEndpoints = prefs.getStringSet(NO_CACHE_ENDPOINTS, null).orEmpty().toSet(),
        appVersion = prefs.getString(APP_VERSION, null).orEmpty(),
        appBuild = prefs.getString(APP_BUILD, null).orEmpty(),
        forceUpdate = prefs.getBoolean(FORCE_UPDATE, false),
        environment = ApiEnvironment.of(prefs.getString(ENVIRONMENT, null)),
        platform = AppPlatform.of(prefs.getString(PLATFORM, null)),
    )

    companion object {
        private const val CF_ID = "cf_access_client_id"
        private const val CF_SECRET = "cf_access_client_secret"
        private const val ENABLED = "enabled"
        private const val NO_CACHE_ENDPOINTS = "no_cache_endpoints"
        private const val APP_VERSION = "app_version"
        private const val APP_BUILD = "app_build"
        private const val FORCE_UPDATE = "force_update"
        private const val ENVIRONMENT = "environment"
        private const val PLATFORM = "platform"

        private fun urlKey(target: ApiTarget) = "url_${target.key}"

        private fun noCacheKey(target: ApiTarget) = "no_cache_${target.key}"
    }
}
