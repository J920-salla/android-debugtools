package io.debugtools.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.debugtools.DebugTools
import io.debugtools.EntryStyle
import io.debugtools.R

/**
 * A thin strip along the bottom of every screen of the app: what the tools change right now, and a tap opens
 * them. Added to each activity's content from here, so the app's screens carry no code for it; hidden from the
 * tools' own screen, and hideable from their Tool tab.
 *
 * It takes its own room as the system navigation bar does: the app's content gets a bottom inset that ends at
 * the strip's top, so the app's bottom bar and lists end above the strip instead of under it.
 */
internal object DebugToolsStrip : Application.ActivityLifecycleCallbacks {

    fun attach(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        if (activity !is ComponentActivity || activity is DebugToolsActivity) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.findViewWithTag<ComposeView>(TAG) != null) return
        val strip = ComposeView(activity).apply {
            tag = TAG
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { StripHost { shown -> lift(content, if (shown) heightPx(activity) else 0) } }
        }
        // Full size so the side handle can go anywhere; touches outside the strip or the handle pass through to the app.
        content.addView(strip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Hands the app's views the insets they get, with [extra] pixels more at the bottom; the strip gets them as they are. */
    private fun lift(content: ViewGroup, extra: Int) {
        if (content.getTag(LIFT_TAG) == extra) return
        content.setTag(LIFT_TAG, extra)
        ViewCompat.setOnApplyWindowInsetsListener(content) { parent, insets ->
            val group = parent as ViewGroup
            val lifted = if (extra == 0) insets else liftedInsets(insets, extra)
            for (index in 0 until group.childCount) {
                val child = group.getChildAt(index)
                ViewCompat.dispatchApplyWindowInsets(child, if (child.tag == TAG) insets else lifted)
            }
            WindowInsetsCompat.CONSUMED
        }
        content.requestApplyInsets()
    }

    /**
     * The strip covers the gesture area (it is not tappable by the system there) and sits above the buttons of
     * three-button navigation, so the app's content ends at the strip's top in both cases.
     */
    private fun liftedInsets(insets: WindowInsetsCompat, strip: Int): WindowInsetsCompat {
        val tappable = insets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom
        val types = listOf(WindowInsetsCompat.Type.navigationBars(), WindowInsetsCompat.Type.tappableElement(), WindowInsetsCompat.Type.mandatorySystemGestures())
        return WindowInsetsCompat.Builder(insets).apply {
            types.forEach { type ->
                val now = insets.getInsets(type)
                setInsets(type, Insets.of(now.left, now.top, now.right, maxOf(now.bottom, tappable + strip)))
            }
        }.build()
    }

    private fun heightPx(activity: Activity): Int = (STRIP_HEIGHT.value * activity.resources.displayMetrics.density).toInt()

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) {
        if (activity is ComponentActivity) AppScreenReload.applyTo(activity)
    }
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    private const val TAG = "debug_tools_strip"
    private val LIFT_TAG = R.id.debug_tools_strip_lift
}

/** The strip's own height, above the system's tappable navigation buttons (over the gesture area). */
internal val STRIP_HEIGHT = 32.dp

private val StripShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

@Composable
private fun StripHost(onShown: (Boolean) -> Unit) {
    val settings = DebugTools.settings ?: return
    val show by settings.showStrip.collectAsState()
    val style by settings.entryStyle.collectAsState()
    val handle by settings.handle.collectAsState()
    val status by rememberToolsStatus()
    val context = LocalContext.current
    val current = status
    val strip = show && current != null && style == EntryStyle.STRIP
    LaunchedEffect(strip) { onShown(strip) }
    if (current == null || !show) return
    val open = { DebugToolsActivity.open(context) }
    MaterialTheme {
        when (style) {
            EntryStyle.STRIP -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                DebugToolsStripContent(status = current, onClick = open)
            }
            EntryStyle.HANDLE -> DebugToolsHandle(status = current, position = handle, onMove = settings::setHandle, onClick = open)
        }
    }
}

/**
 * The app's glass controls without their blur (the strip is a view of its own, so it cannot sample the app's
 * haze layer): the peach glass tint across, a light rim and a soft shadow, rounded at the top. It shows the
 * tools' name at the start and how many changes they make at the far end, nothing in the middle, where the
 * system's gesture line sits.
 */
@Composable
internal fun DebugToolsStripContent(status: ToolsStatus, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val changed = status.changesAnything
    Row(
        modifier = modifier
            .fillMaxWidth()
            .glass(StripShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.debug_tools_title), onClick = onClick)
            .windowInsetsPadding(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom))
            .height(STRIP_HEIGHT)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(R.drawable.debug_tools_ic_wrench),
            contentDescription = null,
            tint = if (changed) Dt.Brand else Dt.Ink,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = stringResource(R.string.debug_tools_title),
            color = Dt.Ink,
            fontSize = 18.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        ChangeCount(status)
        Icon(painterResource(R.drawable.debug_tools_ic_chevron), contentDescription = null, tint = Dt.Ink, modifier = Modifier.size(16.dp))
    }
}

/**
 * The app's glass look, without the blur: peach tint across, a light rim, a soft shadow. [strength] scales the
 * fill, so a lower value lets more of the screen behind show through.
 */
internal fun Modifier.glass(shape: Shape, strength: Float = 1f): Modifier = this
    .shadow(12.dp * strength, shape, ambientColor = Color.Black.copy(alpha = 0.05f), spotColor = Color.Black.copy(alpha = 0.1f))
    .clip(shape)
    .background(Color.White.copy(alpha = 0.55f * strength))
    .background(
        Brush.horizontalGradient(
            listOf(GlassTint.copy(alpha = 0.6f * strength), GlassTint.copy(alpha = 0.75f * strength), GlassTint.copy(alpha = 0.6f * strength)),
        ),
    )
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.5f * strength), Color.Transparent)))
    .border(1.dp, Color.White.copy(alpha = 0.9f), shape)

/** How many things the tools change now (custom hosts, APIs without cache, mocks), in an orange disc; nothing when none. */
@Composable
internal fun ChangeCount(status: ToolsStatus, modifier: Modifier = Modifier, compact: Boolean = false) {
    val count = status.changeCount
    if (count == 0) return
    val label = pluralStringResource(R.plurals.debug_tools_changes, count, count.toString())
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = if (compact) 16.dp else 22.dp, minHeight = if (compact) 16.dp else 22.dp)
            .clip(CircleShape)
            .background(Dt.Brand)
            .padding(horizontal = if (compact) 4.dp else 6.dp)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            count.toString(),
            color = Color.White,
            fontSize = if (compact) 10.sp else 13.sp,
            lineHeight = if (compact) 12.sp else 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** The app's glass tint (its base colour). */
private val GlassTint = Color(0xFFFCF5F1)
