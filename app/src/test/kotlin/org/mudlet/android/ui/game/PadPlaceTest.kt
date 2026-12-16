package org.mudlet.android.ui.game

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mudlet.android.data.Settings.MovementPadSide

/**
 * Where the pad over the text is (docs/architecture.md, "The movement pad over the text"): in the bottom corner of its
 * side until moved, a drag's pixels as a share of the room the area leaves it, and inside the area whatever size the area
 * becomes after, as on a rotation, with the keyboard, a larger font or a smaller window.
 */
class PadPlaceTest {
    @Test
    fun untilMovedItIsInTheBottomCornerOfItsSide() {
        assertEquals(IntOffset(0, AREA.height - PAD.height), PadPlace.corner(MovementPadSide.LEFT).offset(AREA, PAD))
        assertEquals(IntOffset(AREA.width - PAD.width, AREA.height - PAD.height), PadPlace.corner(MovementPadSide.RIGHT).offset(AREA, PAD))
    }

    @Test
    fun aDragMovesItByTheDragsPixelsAndNoFurtherThanTheAreasEdges() {
        val start = PadPlace.corner(MovementPadSide.RIGHT)
        val dragged = start.dragged(-200f, -500f, AREA, PAD)
        assertEquals(IntOffset(AREA.width - PAD.width - 200, AREA.height - PAD.height - 500), dragged.offset(AREA, PAD))

        val past = dragged.dragged(-5_000f, -5_000f, AREA, PAD)
        assertEquals("a drag past the top left corner stops there", IntOffset(0, 0), past.offset(AREA, PAD))
        assertEquals(PadPlace(0f, 0f), past)
        assertEquals("and past the bottom right", PadPlace(1f, 1f), past.dragged(9_000f, 9_000f, AREA, PAD))
    }

    @Test
    fun afterAResizeItStaysInsideTheAreaAtTheSameShareOfTheRoom() {
        val place = PadPlace.corner(MovementPadSide.RIGHT).dragged(-400f, -1_000f, AREA, PAD)
        val before = place.offset(AREA, PAD)
        // Turned on its side, then the keyboard up, then a larger pad (a larger font), then a window smaller than the pad
        for ((area, pad) in listOf(IntSize(2_000, 900) to PAD, IntSize(1_080, 700) to PAD, AREA to IntSize(900, 600), IntSize(500, 300) to PAD)) {
            val at = place.offset(area, pad)
            assertTrue("in $area the pad $pad at $at is inside it", at.x >= 0 && at.y >= 0 && (at.x + pad.width <= area.width || at.x == 0) && (at.y + pad.height <= area.height || at.y == 0))
            if (area.width > pad.width) assertEquals("across $area", before.x.toFloat() / (AREA.width - PAD.width), at.x.toFloat() / (area.width - pad.width), 0.01f)
            if (area.height > pad.height) assertEquals("down $area", before.y.toFloat() / (AREA.height - PAD.height), at.y.toFloat() / (area.height - pad.height), 0.01f)
        }
        assertEquals("back as it was, back where it was", before, place.offset(AREA, PAD))
    }

    @Test
    fun theMovesStepAQuarterOfTheRoomAndTheCornersAreTheCorners() {
        val corner = PadPlace.corner(MovementPadSide.RIGHT)
        assertEquals(PadPlace(0.75f, 1f), corner.moved(PadMove.LEFT))
        assertEquals(PadPlace(1f, 0.75f), corner.moved(PadMove.UP))
        assertEquals("no further than the edge", corner, corner.moved(PadMove.RIGHT))
        assertEquals("no further than the edge", corner, corner.moved(PadMove.DOWN))
        assertEquals(PadPlace(0.5f, 1f), corner.moved(PadMove.LEFT).moved(PadMove.LEFT))
        assertEquals(IntOffset(0, 0), corner.moved(PadMove.TOP_LEFT).offset(AREA, PAD))
        assertEquals(IntOffset(AREA.width - PAD.width, 0), corner.moved(PadMove.TOP_RIGHT).offset(AREA, PAD))
        assertEquals(IntOffset(0, AREA.height - PAD.height), corner.moved(PadMove.BOTTOM_LEFT).offset(AREA, PAD))
        assertEquals(IntOffset(AREA.width - PAD.width, AREA.height - PAD.height), PadPlace(0.3f, 0.2f).moved(PadMove.BOTTOM_RIGHT).offset(AREA, PAD))
    }

    @Test
    fun itsSideIsTheHalfItIsIn_andAnotherSideMirrorsIt() {
        assertEquals(MovementPadSide.LEFT, PadPlace(0.2f, 0.4f).side)
        assertEquals(MovementPadSide.RIGHT, PadPlace(0.8f, 0.4f).side)
        assertNull("the very middle is neither", PadPlace(0.5f, 0.4f).side)
        assertEquals(PadPlace(0.2f, 0.4f), PadPlace(0.2f, 0.4f).on(MovementPadSide.LEFT))
        assertEquals(PadPlace(0.8f, 0.4f).x, PadPlace(0.2f, 0.4f).on(MovementPadSide.RIGHT).x, 1e-6f)
        assertEquals(PadPlace(0.5f, 0.4f), PadPlace(0.5f, 0.4f).on(MovementPadSide.RIGHT))
    }

    private companion object {
        // A phone's text area upright, in pixels, and the Classic pad's size in it
        val AREA = IntSize(1_080, 1_600)
        val PAD = IntSize(700, 450)
    }
}
