package org.mudlet.android.ui.game

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/** The fold across a foldable held half open, as a laptop is, from its [top] to its [bottom] in the window's pixels. */
internal class TabletopFold(val top: Int, val bottom: Int) {
    /**
     * How tall the game's text and the input line under it are to be, in pixels, for the text to end at the fold and the
     * input line to start below it, in a column from [columnTop] to [columnBottom] of the window whose input line is
     * [input] tall and whose rows under the input line, the movement pad's among them, are [under] tall. Null when the
     * column does not reach across the fold, or what goes below it does not fit there, as when the keyboard is up.
     */
    fun textAndInputHeight(columnTop: Int, columnBottom: Int, input: Int, under: Int): Int? = (bottom - columnTop + input).takeIf { columnTop < top && bottom + input + under <= columnBottom }
}

/** The fold of a foldable half open as a laptop is, or null when the screen is flat, folded the other way or not a foldable's. */
@Composable
internal fun tabletopFold(): TabletopFold? {
    val activity = LocalActivity.current ?: return null
    val layout by remember(activity) { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity) }.collectAsState(null)
    val fold = layout?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull {
        it.state == FoldingFeature.State.HALF_OPENED && it.orientation == FoldingFeature.Orientation.HORIZONTAL
    } ?: return null
    return TabletopFold(fold.bounds.top, fold.bounds.bottom)
}
