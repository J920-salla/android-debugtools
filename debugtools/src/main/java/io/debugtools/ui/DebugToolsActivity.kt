package io.debugtools.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.content.getSystemService
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.debugtools.DebugTools
import io.debugtools.R
import io.debugtools.UrlHistory
import io.debugtools.cases.TreeCaseFiles
import io.debugtools.hosts.CfAccessHosts
import io.debugtools.storage.PrefsFiles
import java.util.function.Consumer
import kotlin.system.exitProcess

/**
 * The debug tools, as a sheet that slides up over the screen the tester was on. Only a host change restarts
 * the app process (so every singleton starts again on the new backend); everything else applies at once.
 */
class DebugToolsActivity : ComponentActivity() {

    private val viewModel: DebugToolsViewModel? by lazy {
        val store = DebugTools.store ?: return@lazy null
        val config = DebugTools.config ?: return@lazy null
        val factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DebugToolsViewModel(
                    store = store,
                    defaults = config.defaults,
                    buildCfAccess = DebugTools.buildCfAccess(),
                    buildVersion = config.appVersion to config.appBuild,
                    history = DebugTools.settings ?: UrlHistory.None,
                    presets = config.serverPresets,
                    clearHttpCache = config.clearHttpCache,
                    resetSession = config.onSessionReset,
                    identity = config.identity,
                    cfAccessHosts = CfAccessHosts(config.cfAccessHostSuffixes),
                )
            }
        }
        viewModels<DebugToolsViewModel> { factory }.value
    }

    private val requestsViewModel: RequestsViewModel? by lazy {
        val log = DebugTools.log ?: return@lazy null
        val mocks = DebugTools.mocks ?: return@lazy null
        viewModels<RequestsViewModel> { viewModelFactory { initializer { RequestsViewModel(log, mocks) } } }.value
    }

    private val eventsViewModel: EventsViewModel? by lazy {
        val events = DebugTools.events ?: return@lazy null
        viewModels<EventsViewModel> { viewModelFactory { initializer { EventsViewModel(events) } } }.value
    }

    private val casesViewModel: CasesViewModel? by lazy {
        val log = DebugTools.log ?: return@lazy null
        val screens = DebugTools.screens ?: return@lazy null
        val store = DebugTools.cases ?: return@lazy null
        val replay = DebugTools.replay ?: return@lazy null
        val config = DebugTools.config ?: return@lazy null
        val version = "${config.appVersion} (${config.appBuild})"
        viewModels<CasesViewModel> { viewModelFactory { initializer { CasesViewModel(log, screens, store, replay, version) } } }.value
    }

    /**
     * The system's folder picker for the use cases. The grant is kept across restarts; Android drops it on
     * uninstall, so after a reinstall the tester picks the same folder and the cases come back.
     */
    private val pickCasesFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null) return@registerForActivityResult
        contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        DebugTools.settings?.casesFolder = tree.toString()
        casesViewModel?.doIntent(CasesIntent.UseFolder(TreeCaseFiles(applicationContext, tree)))
    }

    /** Case files another tester shared, added to the folder. */
    private val pickCaseFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isEmpty()) return@registerForActivityResult
        lifecycleScope.launch {
            val texts = withContext(Dispatchers.IO) {
                files.mapNotNull { uri -> runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull() }
            }
            casesViewModel?.doIntent(CasesIntent.Import(texts))
        }
    }

    private val storageViewModel: StorageViewModel by viewModels {
        viewModelFactory { initializer { StorageViewModel(PrefsFiles(applicationContext), DebugTools.config?.storageFiles) } }
    }

    /** Whether the window blurs the screen behind it (Android 12 and up, when the device allows it now). */
    private var blurBehind by mutableStateOf(false)

    private val blurListener = Consumer<Boolean> { enabled -> blurBehind = enabled }

    /** Drives the slide: false after a close, and the activity finishes once the sheet is down. */
    private val sheet = MutableTransitionState(false).apply { targetState = true }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DebugTools.config?.localizeContext?.invoke(newBase) ?: newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        noWindowAnimation(opening = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = BLUR_RADIUS }
        }
        setContent {
            val theme = DebugTools.config?.theme
            if (theme != null) theme.Content { Sheet() } else DebugToolsTheme { Sheet() }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) windowManager.addCrossWindowBlurEnabledListener(blurListener)
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) windowManager.removeCrossWindowBlurEnabledListener(blurListener)
        super.onDetachedFromWindow()
    }

    private fun close() {
        sheet.targetState = false
    }

    @Composable
    private fun Sheet() {
        LaunchedEffect(sheet.currentState, sheet.isIdle) {
            if (sheet.isIdle && !sheet.currentState) {
                finish()
                noWindowAnimation(opening = false)
            }
        }
        BackHandler { close() }
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(visibleState = sheet, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = ::close),
                )
            }
            AnimatedVisibility(
                visibleState = sheet,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Box(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(top = 24.dp)
                        .clip(RoundedCornerShape(topStart = Dt.SheetCorner, topEnd = Dt.SheetCorner))
                        .background(if (blurBehind) Color.Transparent else Color.White),
                ) {
                    Column {
                        Box(modifier = Modifier.weight(1f, fill = false).consumeWindowInsets(WindowInsets.navigationBars).imePadding()) { Content() }
                        // The tabs' panel colour continues under the system navigation bar.
                        Spacer(Modifier.fillMaxWidth().background(Dt.Page).windowInsetsBottomHeight(WindowInsets.navigationBars))
                    }
                }
            }
        }
    }

    @Composable
    private fun Content() {
        val viewModel = viewModel
        val requestsViewModel = requestsViewModel
        val settings = DebugTools.settings
        val eventsViewModel = eventsViewModel
        if (viewModel == null || requestsViewModel == null || eventsViewModel == null || settings == null) {
            NotInstalled()
            return
        }
        val state by viewModel.state.collectAsState()
        val storage by storageViewModel.state.collectAsState()
        val requests by requestsViewModel.state.collectAsState()
        val events by eventsViewModel.state.collectAsState()
        val casesViewModel = casesViewModel
        val cases by (casesViewModel?.state ?: remember { MutableStateFlow(CasesState()) }).collectAsState()
        val showStrip by settings.showStrip.collectAsState()
        val entryStyle by settings.entryStyle.collectAsState()
        val onboardingFlag = DebugTools.config?.forceOnboarding
        val onboardingPrefs = remember(onboardingFlag) { onboardingFlag?.let { getSharedPreferences(it.file, MODE_PRIVATE) } }
        var forceOnboarding by remember { mutableStateOf(onboardingFlag?.let { onboardingPrefs?.getBoolean(it.key, false) }) }
        LaunchedEffect(viewModel) { viewModel.events.collect(::onEvent) }
        LaunchedEffect(requestsViewModel) { requestsViewModel.events.collect(::onRequestsEvent) }
        LaunchedEffect(casesViewModel) { casesViewModel?.events?.collect(::onCasesEvent) }
        LaunchedEffect(storageViewModel) {
            storageViewModel.doIntent(StorageIntent.Load)
            storageViewModel.events.collect(::onStorageEvent)
        }
        DebugToolsScreen(
            state = state,
            onIntent = viewModel::doIntent,
            onPaste = { target -> viewModel.doIntent(DebugToolsIntent.PasteInto(target, clipboardText())) },
            storage = storage,
            onStorageIntent = storageViewModel::doIntent,
            requests = requests,
            onRequestsIntent = requestsViewModel::doIntent,
            events = events,
            onEventsIntent = eventsViewModel::doIntent,
            cases = cases,
            onCasesIntent = { casesViewModel?.doIntent(it) },
            onCopy = { what, text -> copy(getString(what), text) },
            showStrip = showStrip,
            onShowStrip = settings::setShowStrip,
            entryStyle = entryStyle,
            onEntryStyle = settings::setEntryStyle,
            forceOnboarding = forceOnboarding,
            onForceOnboarding = { on ->
                onboardingFlag?.let { onboardingPrefs?.edit(commit = true) { putBoolean(it.key, on) } }
                forceOnboarding = on
            },
            onClose = ::close,
            onRestart = { restartApp(signOut = false) },
            // The tools open where the tester left them, not on Hosts each time.
            initialTab = remember { DebugToolsTab.entries.firstOrNull { it.name == settings.lastTab } ?: DebugToolsTab.HOSTS },
            onTabChange = { settings.lastTab = it.name },
        )
    }

    private fun onCasesEvent(event: CasesEvent) {
        when (event) {
            is CasesEvent.ShowMessage -> toast(event.message, null)
            CasesEvent.PickFolder -> pickCasesFolder.launch(null)
            is CasesEvent.ShowCount -> Toast.makeText(this, resources.getQuantityString(event.message, event.count, event.count.toString()), Toast.LENGTH_SHORT).show()
            CasesEvent.PickFiles -> pickCaseFiles.launch(arrayOf("*/*"))
            is CasesEvent.ShareFile -> {
                // The file in the picked folder, readable by the app the tester picks.
                val send = Intent(Intent.ACTION_SEND)
                    .setType("application/json")
                    .putExtra(Intent.EXTRA_STREAM, event.uri)
                    .putExtra(Intent.EXTRA_SUBJECT, event.name)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri(event.name, event.uri)
                startActivity(Intent.createChooser(send, event.name))
            }
            CasesEvent.OpenByHand -> {
                toast(R.string.debug_tools_cases_open_by_hand, null)
                close()
            }
            is CasesEvent.OpenScreen -> {
                // The case is armed: the app starts again on its screen, and the tools leave at once.
                DebugTools.config?.openScreen?.invoke(applicationContext, event.screen)
                finish()
                noWindowAnimation(opening = false)
            }
        }
    }

    private fun onStorageEvent(event: StorageEvent) {
        when (event) {
            is StorageEvent.ShowMessage -> toast(event.message, event.arg)
        }
    }

    private fun onRequestsEvent(event: RequestsEvent) {
        when (event) {
            is RequestsEvent.ShowMessage -> toast(event.message, event.arg)
            is RequestsEvent.ShareText -> share(event.text)
            is RequestsEvent.CopyText -> copy(getString(event.what), event.text)
        }
    }

    private fun onEvent(event: DebugToolsEvent) {
        when (event) {
            is DebugToolsEvent.ShowMessage -> toast(event.message, null)
            is DebugToolsEvent.ShareText -> share(event.text)
            is DebugToolsEvent.Restart -> restartApp(signOut = event.signOut)
        }
    }

    private fun toast(message: Int, arg: String?) {
        Toast.makeText(this, if (arg == null) getString(message) else getString(message, arg), Toast.LENGTH_SHORT).show()
    }

    private fun share(text: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    private fun copy(label: String, text: String) {
        getSystemService<ClipboardManager>()?.setPrimaryClip(ClipData.newPlainText(label, text))
        toast(R.string.debug_tools_copied, label)
    }

    private fun clipboardText(): String? =
        getSystemService<ClipboardManager>()?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()

    /** The sheet slides itself; the window must not animate on top of that. */
    @Suppress("DEPRECATION")
    private fun noWindowAnimation(opening: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(if (opening) OVERRIDE_TRANSITION_OPEN else OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    private fun restartApp(signOut: Boolean) {
        if (signOut) DebugTools.config?.onSessionReset?.invoke()
        val appLauncher = appLauncherComponent()
        if (appLauncher != null) startActivity(Intent.makeRestartActivityTask(appLauncher))
        finishAffinity()
        exitProcess(0)
    }

    /** The app's own launcher activity: the package has two, and this one is not the app. */
    private fun appLauncherComponent(): ComponentName? {
        val launchers = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)
        return packageManager.queryIntentActivities(launchers, 0)
            .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
            .firstOrNull { it.className != DebugToolsActivity::class.java.name }
    }

    companion object {
        private const val BLUR_RADIUS = 48

        fun open(context: Context) {
            context.startActivity(Intent(context, DebugToolsActivity::class.java))
        }
    }
}

@Composable
internal fun DebugToolsTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()) {
        Surface(content = content)
    }
}

@Composable
private fun NotInstalled() {
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Text(stringResource(R.string.debug_tools_not_installed))
    }
}
