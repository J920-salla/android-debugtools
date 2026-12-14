package io.debugtools

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import okhttp3.Interceptor
import io.debugtools.cases.CaseFileNames
import io.debugtools.cases.CaseFiles
import io.debugtools.cases.CaseReplay
import io.debugtools.cases.CaseStore
import io.debugtools.cases.DebugScreen
import io.debugtools.cases.ScreenLog
import io.debugtools.cases.TreeCaseFiles
import io.debugtools.events.EventLog
import io.debugtools.hosts.ApiTarget
import io.debugtools.hosts.BetaHost
import io.debugtools.hosts.CfAccessHosts
import io.debugtools.hosts.HostOverrideStore
import io.debugtools.hosts.RequestIdentity
import io.debugtools.hosts.ServerPreset
import io.debugtools.network.ActiveHosts
import io.debugtools.network.HostRewriteInterceptor
import io.debugtools.requests.RequestLog
import io.debugtools.requests.ResponseMockStore
import io.debugtools.requests.WebViewRecorder
import io.debugtools.ui.AppScreenReload
import io.debugtools.ui.DebugToolsStrip

/** What the app tells the tools when it installs them. */
data class DebugToolsConfig(
    /**
     * The app's APIs a tester can move, each with the build's base URL (from the app's `BuildConfig`), in the order
     * the screen lists them. The app makes its own [ApiTarget]s and passes the same ones to [DebugTools.interceptor].
     */
    val defaults: Map<ApiTarget, String>,
    /**
     * The build's Cloudflare Access values, from the app's own secrets; empty when the build has none, and the
     * tester pastes them. The published library never carries them: an AAR is shared with every app.
     */
    val cfAccessClientId: String = "",
    val cfAccessClientSecret: String = "",
    /** Signs the user out. Called before the restart that applies a host change. */
    val onSessionReset: () -> Unit = {},
    /** Empties the app's OkHttp disk cache. Called off the main thread. */
    val clearHttpCache: () -> Unit = {},
    /** Gives the tools' screen the app's language, as the app's own activities get it. */
    val localizeContext: (Context) -> Context = { it },
    /**
     * The app's own theme, so the tools look like the app; a plain Material theme when null. An interface, not a
     * composable lambda: an app built without the Compose compiler sees a composable lambda as another type, and
     * would not find this constructor at run time.
     */
    val theme: AppTheme? = null,
    /** The build's version name and build number, shown beside the fields that replace them. */
    val appVersion: String = "",
    val appBuild: String = "",
    /** The app's own preferences files, in the order the storage list shows them; null lists every file. */
    val storageFiles: List<String>? = null,
    /** The build's flavors' servers (production, development), offered as one-tap picks on the hosts tab. */
    val serverPresets: List<ServerPreset> = emptyList(),
    /**
     * Opens [DebugScreen] in the app for a use case: the app's main screen with the screen's deep link, from a
     * fresh task. The tools' own code never changes how the app reads the link.
     */
    val openScreen: ((Context, DebugScreen) -> Unit)? = null,
    /** The app's "show the onboarding summary on every sign-in" flag, switched from the Tool tab. */
    val forceOnboarding: PrefFlag? = null,
    /**
     * The app's header and endpoint names for the environment, platform, version and update check. A part left
     * out hides its option: the tools change only what the app's backend reads.
     */
    val identity: RequestIdentity = RequestIdentity(),
    /**
     * The domain suffixes of the hosts behind Cloudflare Access, which get [cfAccessClientId] and
     * [cfAccessClientSecret]; none by default. Name only domains the app's team owns.
     */
    val cfAccessHostSuffixes: List<String> = emptyList(),
    /**
     * The name of the tools' own prefs files (`<name>`, `<name>_mocks`, `<name>_settings`). Never change an app's:
     * the testers' saved hosts, mocks and settings are in these files.
     */
    val storageName: String = "debug_tools",
    /** How the app's use-case files are named (`<name>.<tag>-case.json`). Never change an app's either. */
    val caseFiles: CaseFileNames = CaseFileNames(),
)

/** The app's theme around the tools' screen (`DebugToolsConfig.theme`). */
interface AppTheme {

    /** Draws [content] inside the app's theme. */
    @Composable
    fun Content(content: @Composable () -> Unit)
}

/** One boolean in one of the app's preferences files. */
data class PrefFlag(val file: String, val key: String)

/**
 * The tools' entry point. The app's debug source set calls [install] once at startup and builds its
 * OkHttp interceptors with [interceptor]; nothing else in the app knows about this module.
 */
object DebugTools {

    /**
     * The tools' own version, shown in their header and Tool tab. It changes once per release of the tools to
     * the testers, not per change: the minor number for a release with a new tool or option (1.0 → 1.1), a third
     * number for fixes only (1.1 → 1.1.1), the major number when it drops or reworks what testers rely on.
     * Set it as VERSION_NAME in gradle.properties, which also names the published artifact, and add the release
     * to the version list in docs/DEBUG_TOOLS.md.
     */
    const val VERSION = BuildConfig.TOOLS_VERSION

    private class Installed(
        val config: DebugToolsConfig,
        val store: HostOverrideStore,
        val mocks: ResponseMockStore,
        val settings: ToolSettings,
        val cfAccessHosts: CfAccessHosts = CfAccessHosts(config.cfAccessHostSuffixes),
        val screens: ScreenLog = ScreenLog(),
        val replay: CaseReplay = CaseReplay(),
        val cases: CaseStore = CaseStore(),
        val log: RequestLog = RequestLog(visit = { screens.current?.id }),
        val events: EventLog = EventLog(),
        val webViews: WebViewRecorder = WebViewRecorder(log, events),
    )

    @Volatile
    private var installed: Installed? = null

    /** Idempotent: the first call wins, a second one (a test, a re-created component) changes nothing. */
    @Synchronized
    fun install(context: Context, config: DebugToolsConfig) {
        if (installed != null) return
        val app = context.applicationContext
        fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        val targets = config.defaults.keys.toList()
        val settings = ToolSettings(prefs("${config.storageName}_settings"), targets)
        installed = Installed(
            config = config,
            store = HostOverrideStore(prefs(config.storageName), targets),
            mocks = ResponseMockStore(prefs("${config.storageName}_mocks"), onChange = AppScreenReload::request),
            settings = settings,
            cases = CaseStore(caseFolder(app, settings.casesFolder), config.caseFiles),
        )
        (app as? Application)?.let(DebugToolsStrip::attach)
    }

    /** The interceptor of a client that serves [targets]. It passes every request through until [install] ran. */
    fun interceptor(vararg targets: ApiTarget): Interceptor =
        HostRewriteInterceptor(
            targets = targets.toSet(),
            mocks = { installed?.mocks },
            log = { installed?.log },
            defaults = { installed?.config?.defaults },
            replay = { installed?.replay },
        ) { activeHosts() }

    internal val isInstalled: Boolean get() = installed != null

    internal val config: DebugToolsConfig? get() = installed?.config

    internal val store: HostOverrideStore? get() = installed?.store

    internal val mocks: ResponseMockStore? get() = installed?.mocks

    internal val log: RequestLog? get() = installed?.log

    internal val events: EventLog? get() = installed?.events

    /**
     * Adds an analytics event the app sent to the tools' event log: its [name] and [properties] as JSON, with
     * personal details already hidden. Does nothing before [install].
     */
    fun logEvent(name: String, properties: String) {
        installed?.events?.add(name, properties)
    }

    /**
     * Where the app's WebViews report their requests and their pages' bridge events, for the request and event
     * logs. Null before [install].
     */
    val webViews: WebViewRecorder? get() = installed?.webViews

    /**
     * The app shows [screen] now (a navigator's destination changed). The use cases group the requests by it, and
     * a case being opened starts or ends on it. Does nothing before [install].
     */
    fun onScreen(screen: DebugScreen) {
        val current = installed ?: return
        current.screens.onScreen(screen)
        current.replay.onScreen(screen)
    }

    internal val screens: ScreenLog? get() = installed?.screens

    internal val replay: CaseReplay? get() = installed?.replay

    internal val cases: CaseStore? get() = installed?.cases

    internal val settings: ToolSettings? get() = installed?.settings


    internal fun activeHosts(): ActiveHosts? {
        val current = installed ?: return null
        val overrides = current.store.overrides.value
        if (!overrides.enabled) return null
        return ActiveHosts(
            defaults = current.config.defaults,
            overrides = overrides,
            cfAccessClientId = firstNotBlank(
                overrides.cfAccessClientId,
                current.config.cfAccessClientId,
            ),
            cfAccessClientSecret = firstNotBlank(
                overrides.cfAccessClientSecret,
                current.config.cfAccessClientSecret,
            ),
            identity = current.config.identity,
            cfAccessHosts = current.cfAccessHosts,
        )
    }

    /** The build's own values, for the screen to say where a value comes from. */
    internal fun buildCfAccess(): Pair<String, String> {
        val config = installed?.config
        return config?.cfAccessClientId.orEmpty() to config?.cfAccessClientSecret.orEmpty()
    }

    /** The picked cases folder, while the app still holds its grant (a reinstall loses it until picked again). */
    internal fun caseFolder(context: Context, tree: String?): CaseFiles? {
        val uri = tree?.let(Uri::parse) ?: return null
        val granted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        return if (granted) TreeCaseFiles(context, uri) else null
    }

    private fun firstNotBlank(vararg values: String): String = values.firstOrNull { it.isNotBlank() }.orEmpty()
}
