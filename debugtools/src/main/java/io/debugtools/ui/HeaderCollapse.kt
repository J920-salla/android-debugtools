package io.debugtools.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * A part of the sheet's top that folds away as the content scrolls up, to give the content the room. Scrolling up,
 * the part folds first and the list scrolls only once it is gone; scrolling down, the list goes back to its top
 * first and the part unfolds after. Hand [connection] to the content's `nestedScroll` and put [collapsible] on the
 * part.
 */
@Stable
internal class HeaderCollapse {

    /** The part's full height, measured. */
    var fullPx by mutableIntStateOf(0)
        private set

    /** How much of it is folded away, 0 to [fullPx]. */
    var foldedPx by mutableFloatStateOf(0f)
        private set

    /** 0 open, 1 folded away. */
    val fraction: Float get() = if (fullPx == 0) 0f else (foldedPx / fullPx).coerceIn(0f, 1f)

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y >= 0f) return Offset.Zero
            val take = maxOf(available.y, -(fullPx - foldedPx))
            foldedPx -= take
            return Offset(0f, take)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y <= 0f) return Offset.Zero
            val give = minOf(available.y, foldedPx)
            foldedPx -= give
            return Offset(0f, give)
        }
    }

    /** Measures the part at its full height and shows only what is not folded, fading as it goes. */
    fun Modifier.collapsible(): Modifier = this
        .clipToBounds()
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            if (fullPx != placeable.height) {
                fullPx = placeable.height
                foldedPx = foldedPx.coerceAtMost(placeable.height.toFloat())
            }
            val height = (placeable.height - foldedPx).roundToInt().coerceAtLeast(0)
            layout(placeable.width, height) { placeable.placeRelative(0, height - placeable.height) }
        }
        .graphicsLayer { alpha = 1f - fraction }
}
