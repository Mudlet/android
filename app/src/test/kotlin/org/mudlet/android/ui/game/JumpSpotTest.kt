package org.mudlet.android.ui.game

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Where the jump to the newest line goes in the console, clear of the movement pad over the text wherever the player put
 * the pad (docs/architecture.md, "The movement pad over the text").
 */
class JumpSpotTest {
    @Test
    fun withNothingInItsWayItIsInTheBottomEndCorner() {
        assertEquals(IntOffset(AREA.width - M - JUMP.width, AREA.height - M - JUMP.height), jumpSpot(AREA, JUMP, M, ltr = true, clearOf = null))
        assertEquals("on the left in a language written from the right", IntOffset(M, AREA.height - M - JUMP.height), jumpSpot(AREA, JUMP, M, ltr = false, clearOf = null))
        val farAway = Rect(0f, 0f, 300f, 300f)
        assertEquals(IntOffset(AREA.width - M - JUMP.width, AREA.height - M - JUMP.height), jumpSpot(AREA, JUMP, M, ltr = true, clearOf = farAway))
    }

    @Test
    fun overThePadInTheBottomEndCornerItRisesAboveIt() {
        val pad = Rect(500f, 1_200f, 1_060f, 1_580f)
        val spot = jumpSpot(AREA, JUMP, M, ltr = true, clearOf = pad)
        assertEquals(IntOffset(AREA.width - M - JUMP.width, 1_200 - M - JUMP.height), spot)
        assertClear(spot, pad)
    }

    @Test
    fun overAPadAcrossBothBottomCornersItGoesToTheBottomStartCornerIfThatIsClear_elseAboveIt() {
        val endPad = Rect(560f, 100f, 1_060f, 1_580f)
        assertEquals("no room above a pad as tall as that: the other corner", IntOffset(M, AREA.height - M - JUMP.height), jumpSpot(AREA, JUMP, M, ltr = true, clearOf = endPad))
        val across = Rect(20f, 900f, 1_060f, 1_580f)
        val spot = jumpSpot(AREA, JUMP, M, ltr = true, clearOf = across)
        assertEquals(IntOffset(AREA.width - M - JUMP.width, 900 - M - JUMP.height), spot)
        assertClear(spot, across)
    }

    @Test
    fun whereNoPlaceIsClearOfThePadItIsAsHighAsItGoesAboveIt() {
        // A console as short as a script's bars can make it, the pad nearly its height and across both bottom corners:
        // no place of the jump's size is clear of it, and the pad, drawn over the console, keeps its own taps
        val area = IntSize(1_080, 520)
        val pad = Rect(0f, 40f, 1_080f, 510f)
        assertEquals(IntOffset(area.width - M - JUMP.width, 0), jumpSpot(area, JUMP, M, ltr = true, clearOf = pad))
    }

    private fun assertClear(spot: IntOffset, pad: Rect) = assertFalse("the jump at $spot is under the pad $pad", overlaps(spot, pad))

    private fun overlaps(spot: IntOffset, pad: Rect) = Rect(spot.x.toFloat(), spot.y.toFloat(), (spot.x + JUMP.width).toFloat(), (spot.y + JUMP.height).toFloat()).overlaps(pad)

    private companion object {
        val AREA = IntSize(1_080, 1_600)
        val JUMP = IntSize(400, 140)
        const val M = 30
    }
}
