package org.mudlet.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The font of the game's text: the device's own at first, so an update changes no one's, and kept in the app alone. */
class ConsoleFontSettingTest {
    @Test
    fun itStartsAsTheDevicesOwnUnderTheNamesItIsStoredBy() {
        assertEquals("consoleFont", Settings.consoleFont.key)
        assertEquals("device", Settings.consoleFont.default)
        assertEquals("fonts", FontStore.FOLDER)
    }

    @Test
    fun itIsNotTheProfilesFontWhichGoesBackToTheDesktop() = assertFalse(Settings.consoleFont.mudlet)
}
