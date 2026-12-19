package org.mudlet.android.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The most lines a console keeps, from the device's memory, and the most of them the screen keeps, from its heap. */
class ScrollbackBudgetTest {
    private val gib = 1L shl 30

    @Test
    fun aSixteenthOfTheDeviceHoldsFourGamesInWholeThousands() {
        // What Android reports for phones sold as 4, 8 and 12 GB: the kernel keeps some
        assertEquals(36_000, ScrollbackBudget.maxLines(3_700_000_000L, lowRamDevice = false))
        assertEquals(73_000, ScrollbackBudget.maxLines(7_500_000_000L, lowRamDevice = false))
        assertEquals(109_000, ScrollbackBudget.maxLines(11_200_000_000L, lowRamDevice = false))
        // Four games at their most hold a sixteenth of the device
        val lines = ScrollbackBudget.maxLines(8 * gib, lowRamDevice = false)
        assertTrue(lines * ScrollbackBudget.BYTES_PER_LINE * ScrollbackBudget.GAMES <= 8 * gib / 16)
    }

    @Test
    fun aLowRamDeviceGivesHalf() {
        assertEquals(10_000, ScrollbackBudget.maxLines(2 * gib, lowRamDevice = true))
        assertEquals(20_000, ScrollbackBudget.maxLines(2 * gib, lowRamDevice = false))
    }

    @Test
    fun neverBelowWhatTheScreenKeeps() {
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.maxLines(512L shl 20, lowRamDevice = true))
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.maxLines(0, lowRamDevice = false))
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.maxLines(-1, lowRamDevice = false))
    }

    @Test
    fun aHugeDeviceStaysAWholeNumber() {
        assertEquals(2_147_483_000, ScrollbackBudget.maxLines(Long.MAX_VALUE, lowRamDevice = false))
    }

    @Test
    fun theScreenKeepsTheDefaultScrollbackOnMostPhones() {
        // getMemoryClass() of phones from 3 GB up, and of large tablets
        assertEquals(10_000, ScrollbackBudget.screenLines(128, lowRamDevice = false))
        assertEquals(15_000, ScrollbackBudget.screenLines(192, lowRamDevice = false))
        assertEquals(20_000, ScrollbackBudget.screenLines(256, lowRamDevice = false))
        assertEquals(41_000, ScrollbackBudget.screenLines(512, lowRamDevice = false))
        // Four games at their most hold an eighth of the heap
        val lines = ScrollbackBudget.screenLines(256, lowRamDevice = false)
        assertTrue(lines * ScrollbackBudget.SCREEN_BYTES_PER_LINE * ScrollbackBudget.GAMES <= (256L shl 20) / 8)
    }

    @Test
    fun aLowRamDeviceKeepsWhatTheScreenAlwaysKept() {
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.screenLines(128, lowRamDevice = true))
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.screenLines(96, lowRamDevice = true))
    }

    @Test
    fun theScreenNeverKeepsFewerThanItAlwaysKept() {
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.screenLines(24, lowRamDevice = false))
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.screenLines(0, lowRamDevice = false))
        assertEquals(ScrollbackBudget.LEAST, ScrollbackBudget.screenLines(-1, lowRamDevice = true))
        assertEquals(2_147_483_000, ScrollbackBudget.screenLines(Int.MAX_VALUE, lowRamDevice = false))
    }
}
