package io.debugtools.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import io.debugtools.HandlePosition
import io.debugtools.R
import kotlin.math.roundToInt

/**
 * The strip's alternative: a small glass tab sticking out of a side of the screen. A tap opens the tools; a drag
 * moves it anywhere, and on release it settles on the nearer side at the height it was left. It takes no room
 * from the app, and the system's back gesture is kept off it so it can be dragged from the edge.
 */
@Composable
internal fun DebugToolsHandle(
    status: ToolsStatus,
    position: HandlePosition,
    onMove: (HandlePosition) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        val density = LocalDensity.current
        val width = with(density) { HandleWidth.toPx() }
        val height = with(density) { HandleHeight.toPx() }
        val maxX = (constraints.maxWidth - width).coerceAtLeast(0f)
        val maxY = (constraints.maxHeight - height).coerceAtLeast(0f)
        val restX = if (position.onLeft) 0f else maxX
        val restY = position.fromTop * maxY
        val x = remember { Animatable(restX) }
        val y = remember { Animatable(restY) }
        var dragging by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val move by rememberUpdatedState(onMove)
        LaunchedEffect(restX, restY, dragging) {
            if (!dragging) {
                launch { x.animateTo(restX) }
                y.animateTo(restY)
            }
        }
        val onLeft = x.value < maxX / 2
        val shape = if (onLeft) RightRounded else LeftRounded
        val label = stringResource(R.string.debug_tools_title)
        Box(
            modifier = Modifier
                .absoluteOffset { IntOffset(x.value.roundToInt(), y.value.roundToInt()) }
                .size(HandleWidth, HandleHeight)
                .systemGestureExclusion()
                .testTag(HANDLE_TAG)
                .pointerInput(maxX, maxY) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            move(HandlePosition(onLeft = x.value < maxX / 2, fromTop = if (maxY > 0f) y.value / maxY else 0f))
                            dragging = false
                        },
                        onDragCancel = { dragging = false },
                    ) { change, amount ->
                        change.consume()
                        scope.launch {
                            x.snapTo((x.value + amount.x).coerceIn(0f, maxX))
                            y.snapTo((y.value + amount.y).coerceIn(0f, maxY))
                        }
                    }
                },
        ) {
            // The count sits outside the clipped glass, over its corner, so it is never cut.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .glass(shape, strength = HANDLE_GLASS)
                    .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
            )
            Icon(
                painterResource(R.drawable.debug_tools_ic_wrench),
                contentDescription = label,
                tint = if (status.changesAnything) Dt.Brand else Dt.Ink,
                modifier = Modifier.align(if (onLeft) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                    .padding(horizontal = 9.dp)
                    .size(24.dp),
            )
            ChangeCount(
                status,
                Modifier
                    .align(if (onLeft) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft)
                    .absoluteOffset(x = if (onLeft) 4.dp else (-4).dp, y = (-4).dp),
                compact = true,
            )
        }
    }
}

internal const val HANDLE_TAG = "debug_tools_handle"

/** Lighter than the strip's glass: the handle floats over the app's content, which should show through. */
private const val HANDLE_GLASS = 0.5f

private val HandleWidth = 52.dp
private val HandleHeight = 56.dp

/** Flat against the left edge, rounded on the side that faces the screen. */
private val RightRounded = AbsoluteRoundedCornerShape(topRight = 28.dp, bottomRight = 28.dp)
private val LeftRounded = AbsoluteRoundedCornerShape(topLeft = 28.dp, bottomLeft = 28.dp)
