package org.mudlet.android.protocol

/**
 * How many lines of a game's text this device keeps.
 *
 * [maxLines] is the most a console keeps: what "use maximum lines possible" gives a game's main console, and what a
 * bigger scrollback length is clipped to (the engine's `MUDLET_SCROLLBACK_MAX_LINES`). Desktop Mudlet figures it from
 * four fifths of the machine's memory, for each profile, which on a phone is millions of lines: Android stops the
 * engine long before those are kept. Here a sixteenth of the device's memory, a thirty-second on a low-RAM one, holds
 * the scrollback of all the games the engine can have open at once, at Mudlet's own estimate of a line. From the
 * device's total, not `ActivityManager.getMemoryClass()`, which bounds the Java heap: the engine keeps its lines in
 * native memory.
 *
 * [screenLines] is the most of them the screen keeps for scrolling back and searching, and the engine for a UI that
 * attaches (`MUDLET_SCROLLBACK_SCREEN_LINES`): those are on the UI process's Java heap, which
 * `ActivityManager.getMemoryClass()` bounds.
 */
object ScrollbackBudget {
    /** Mudlet's estimate of a line in `TBuffer::getMaxBufferSize()`: a 16-byte `TChar` for each of 100 columns. */
    const val BYTES_PER_LINE = 1600L

    /** The games the engine opens at once, `ControlBridge::maxOpenProfiles`. */
    const val GAMES = 4

    /** The least either gives, on any device: what the screen kept before it followed the scrollback length. */
    const val LEAST = 2000

    /**
     * What a line takes on the screen's Java heap, with room to spare: a line of the smoke test's flood (60 characters
     * in three colours) took 160 to 190 bytes on Android 9's ART (its `scrollback.json`), and a game's lines can be longer.
     */
    const val SCREEN_BYTES_PER_LINE = 400L

    /** For a device with [totalMemBytes] (`ActivityManager.MemoryInfo.totalMem`), in whole thousands. */
    fun maxLines(totalMemBytes: Long, lowRamDevice: Boolean): Int {
        val share = if (lowRamDevice) 32 else 16
        val lines = totalMemBytes / share / GAMES / BYTES_PER_LINE / 1000 * 1000
        return lines.coerceIn(LEAST.toLong(), Int.MAX_VALUE / 1000 * 1000L).toInt()
    }

    /**
     * For a UI whose Java heap may grow to [memoryClassMb] (`ActivityManager.getMemoryClass()`), in whole thousands: an
     * eighth of it holds the screen's lines of all the games open at once, a thirty-second on a low-RAM device, whose
     * heap is smaller and whose memory is shorter.
     */
    fun screenLines(memoryClassMb: Int, lowRamDevice: Boolean): Int {
        val share = if (lowRamDevice) 32 else 8
        val lines = memoryClassMb.toLong() * (1L shl 20) / share / GAMES / SCREEN_BYTES_PER_LINE / 1000 * 1000
        return lines.coerceIn(LEAST.toLong(), Int.MAX_VALUE / 1000 * 1000L).toInt()
    }
}
