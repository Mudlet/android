package org.mudlet.android.ui.game

import android.content.Context
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.content.edit
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.data.Settings.MovementPadSide
import org.mudlet.android.ui.MainActivity.Companion.PREFS_UI
import kotlin.math.roundToInt

/**
 * Where the movement pad over the text is: [x] across and [y] down the room its area leaves it, each from 0, the left or
 * the top edge, to 1, the right or the bottom, left to right whatever the language's direction. A share of that room
 * rather than pixels, so the pad stays inside the area whatever size it becomes, at the same place in the room left: a
 * rotation, the keyboard, a larger font or a smaller window cannot put it outside.
 */
internal class PadPlace(x: Float, y: Float) {
    val x = x.coerceIn(0f, 1f)
    val y = y.coerceIn(0f, 1f)

    /** The pad's top left corner, for a pad of [pad] in an area of [area]; at the area's start where it does not fit. */
    fun offset(area: IntSize, pad: IntSize) = IntOffset((room(area.width, pad.width) * x).roundToInt(), (room(area.height, pad.height) * y).roundToInt())

    /** Moved [dx] and [dy] pixels in an area of [area], for a pad of [pad], and no further than its edges. */
    fun dragged(dx: Float, dy: Float, area: IntSize, pad: IntSize) = PadPlace(x + share(dx, room(area.width, pad.width)), y + share(dy, room(area.height, pad.height)))

    /** Moved a [STEP] of the room, or to a corner. */
    fun moved(move: PadMove) = when (move) {
        PadMove.LEFT -> PadPlace(x - STEP, y)
        PadMove.RIGHT -> PadPlace(x + STEP, y)
        PadMove.UP -> PadPlace(x, y - STEP)
        PadMove.DOWN -> PadPlace(x, y + STEP)
        PadMove.TOP_LEFT -> PadPlace(0f, 0f)
        PadMove.TOP_RIGHT -> PadPlace(1f, 0f)
        PadMove.BOTTOM_LEFT -> PadPlace(0f, 1f)
        PadMove.BOTTOM_RIGHT -> PadPlace(1f, 1f)
    }

    /** The half of the area it is in, whose edge its keys keep to; none in the very middle. */
    val side: MovementPadSide?
        get() = when {
            x < HALF -> MovementPadSide.LEFT
            x > HALF -> MovementPadSide.RIGHT
            else -> null
        }

    /** Mirrored across the middle when it is in the half other than [side], as once "Movement pad side" changed. */
    fun on(side: MovementPadSide): PadPlace = if (this.side == null || this.side == side) this else PadPlace(1f - x, y)

    override fun equals(other: Any?) = other is PadPlace && other.x == x && other.y == y

    override fun hashCode() = 31 * x.hashCode() + y.hashCode()

    override fun toString() = "PadPlace($x, $y)"

    companion object {
        /** A move's share of the room: four steps cross it. */
        const val STEP = 0.25f

        private const val HALF = 0.5f

        /** The bottom corner of [side], where the pad is until the player moves it. */
        fun corner(side: MovementPadSide) = PadPlace(if (side == MovementPadSide.LEFT) 0f else 1f, 1f)

        private fun room(area: Int, pad: Int) = (area - pad).coerceAtLeast(0)

        private fun share(px: Float, room: Int) = if (room > 0) px / room else 0f
    }
}

/** The moves of the pad's move button's list and TalkBack actions, with their [label]s. */
internal enum class PadMove(@StringRes val label: Int) {
    LEFT(R.string.movement_pad_move_left),
    RIGHT(R.string.movement_pad_move_right),
    UP(R.string.movement_pad_move_up),
    DOWN(R.string.movement_pad_move_down),
    TOP_LEFT(R.string.movement_pad_move_top_left),
    TOP_RIGHT(R.string.movement_pad_move_top_right),
    BOTTOM_LEFT(R.string.movement_pad_move_bottom_left),
    BOTTOM_RIGHT(R.string.movement_pad_move_bottom_right),
}

/**
 * Where the player put the pad over the text, kept in the `ui` preferences as `movementPadOverTextX` and
 * `movementPadOverTextY`, [PadPlace]'s shares, which are the player's data; until a move, the bottom corner of
 * "Movement pad side". Compose state, so the pad follows a move at once. Main thread only.
 */
internal object PadPlaces {
    private const val KEY_X = "movementPadOverTextX"
    private const val KEY_Y = "movementPadOverTextY"

    // What this session stored, as snapshot state; until then the preferences hold it
    private var changed by mutableStateOf<PadPlace?>(null)

    /** Where the pad is, in the half of "Movement pad side". */
    fun place(context: Context): PadPlace {
        val side = Settings.movementPadSide.value
        val stored = changed ?: prefs(context).let { p ->
            if (p.contains(KEY_X) && p.contains(KEY_Y)) PadPlace(p.getFloat(KEY_X, 1f), p.getFloat(KEY_Y, 1f)) else null
        }
        return stored?.on(side) ?: PadPlace.corner(side)
    }

    /** Stores [place], and the side of the half it is in as "Movement pad side", which the pad's keys keep to. */
    fun set(context: Context, place: PadPlace) {
        changed = place
        prefs(context).edit {
            putFloat(KEY_X, place.x)
            putFloat(KEY_Y, place.y)
        }
        place.side?.let(Settings.movementPadSide::set)
    }

    /** No place stored, nor kept by this session: the tests' start. */
    @VisibleForTesting
    fun forget(context: Context) {
        prefs(context).edit(commit = true) {
            remove(KEY_X)
            remove(KEY_Y)
        }
        newSession()
    }

    /** What this session holds dropped, as a new process starts, so what follows is read from the preferences. */
    @VisibleForTesting
    fun newSession() {
        changed = null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
}

/**
 * The pad over the text as the game screen lays it out and its move button moves it: the [area] it is in and its own
 * size [pad], each as last laid out, and its [place], which a drag holds until it ends and then stores.
 */
@Stable
internal class PadMover(private val context: Context) {
    var area by mutableStateOf(IntSize.Zero)
    var pad by mutableStateOf(IntSize.Zero)
    private var dragging by mutableStateOf<PadPlace?>(null)

    val place: PadPlace get() = dragging ?: PadPlaces.place(context)

    fun drag(dx: Float, dy: Float) {
        dragging = place.dragged(dx, dy, area, pad)
    }

    // Stored once, at the drag's end, rather than at each step of it
    fun drop() {
        val dropped = dragging ?: return
        PadPlaces.set(context, dropped)
        dragging = null
    }

    fun move(move: PadMove): PadPlace = place.moved(move).also { PadPlaces.set(context, it) }
}

/**
 * The area the pad over the text can be in, [modifier] making it the size of that area, with [pad] laid out in it where
 * [mover] has it.
 */
@Composable
internal fun PadOverTextArea(mover: PadMover, modifier: Modifier, pad: @Composable () -> Unit) {
    Layout(pad, modifier.onSizeChanged { mover.area = it }) { measurables, constraints ->
        val placeable = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Absolute: the place is left to right in every language, as the side is
            placeable.place(mover.place.offset(IntSize(constraints.maxWidth, constraints.maxHeight), IntSize(placeable.width, placeable.height)))
        }
    }
}
