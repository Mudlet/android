package org.mudlet.android.ui.settings

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mudlet.android.data.LogNameFormat
import org.mudlet.android.data.Settings

/** Which rows a settings page shows, in what order, by the values of the others ("New games", the app's values) */
class SettingsCatalogueTest {
    @After
    fun putBack() {
        Settings.undoWrap.reset()
        Settings.undoWrapWidth.reset()
        Settings.logNameFormat.reset()
    }

    private fun shown(category: SettingsCategory) = SettingsPage(category, null).entries.map { it.key }

    @Test
    fun undoingTheGamesWrappingIsLastOnTheDisplayPage_markedExperimental_withTheWidthStraightAfter() {
        Settings.undoWrap.set(true)
        assertEquals(listOf(Settings.undoWrap.key, Settings.undoWrapWidth.key), shown(SettingsCategory.DISPLAY).takeLast(2))
        val switch = settingsCatalogue.single { it.key == Settings.undoWrap.key }
        assertTrue("it says it is experimental", (switch as SettingEntry.Switch).experimental)
    }

    @Test
    fun aGamesDisplayPageHasTheFourBordersAsDesktopListsThem_typedInDesktopsRange_thenTheirClearing_andNewGamesNone() {
        val game = settingsCatalogue.filter { it.category == SettingsCategory.DISPLAY && it.shownFor("Game") }.map { it.key }
        val borders = listOf("borderTop", "borderBottom", "borderLeft", "borderRight")
        assertEquals(borders + CLEAR_BORDERS_KEY, game.drop(game.indexOf(Settings.alertOnNewData.key) + 1).take(5))
        assertEquals(borders, Settings.borders.map { it.key })
        Settings.borders.forEach { border ->
            val entry = settingsCatalogue.single { it.key == border.key }
            assertTrue("${border.key} is typed in, as a slider cannot span its range", entry is SettingEntry.TypedNumber)
            assertEquals(-1_000_000..1_000_000, border.range)
            assertEquals(0, border.mudletDefault)
            assertTrue("each game keeps its own, in Mudlet", border.mudlet)
        }
        assertTrue("\"New games\" has no borders a script set", shown(SettingsCategory.DISPLAY).none { it in borders + CLEAR_BORDERS_KEY })
    }

    @Test
    fun theWidthShowsOnlyWhileTheGamesWrappingIsUndone_andIsKeptWhileHidden() {
        Settings.undoWrapWidth.set(100)
        assertFalse("no width while off", Settings.undoWrapWidth.key in shown(SettingsCategory.DISPLAY))
        Settings.undoWrap.set(true)
        assertTrue("the width while on", Settings.undoWrapWidth.key in shown(SettingsCategory.DISPLAY))
        Settings.undoWrap.set(false)
        Settings.undoWrap.set(true)
        assertEquals(100, AppSettings.value(Settings.undoWrapWidth))
    }

    @Test
    fun theScriptEditorsDesignIsAnExperimentalChoiceOfFour_eachWithALineThatSaysWhatItIs_theCurrentOneFirst() {
        val design = settingsCatalogue.single { it.key == Settings.scriptEditorDesign.key } as SettingEntry.Choice<*>
        assertEquals(SettingsCategory.EXPERIMENTAL, design.category)
        assertEquals(4, design.choiceLabels().distinct().size)
        assertEquals(4, design.choiceHints()?.distinct()?.size)
        assertEquals(Settings.ScriptEditorDesign.CURRENT, Settings.scriptEditorDesign.default)
        assertEquals(design.key, shown(SettingsCategory.EXPERIMENTAL).first())
    }

    @Test
    fun theMovementPadsDesignIsAnExperimentalChoiceOfFour_SwipeByDefault_withTheSideStraightAfter() {
        val design = settingsCatalogue.single { it.key == Settings.movementPadDesign.key } as SettingEntry.Choice<*>
        assertEquals(SettingsCategory.EXPERIMENTAL, design.category)
        assertEquals(4, design.choiceLabels().distinct().size)
        assertEquals(4, design.choiceHints()?.distinct()?.size)
        assertEquals(Settings.MovementPadDesign.SWIPE, Settings.movementPadDesign.default)
        assertEquals(Settings.MovementPadSide.RIGHT, Settings.movementPadSide.default)
        assertEquals(
            listOf(Settings.scriptEditorDesign.key, design.key, Settings.movementPadSide.key),
            shown(SettingsCategory.EXPERIMENTAL),
        )
    }

    @Test
    fun theMovementPadOverTheTextIsAnAppearanceSwitchRightAfterTheMovementPad_onByDefault() {
        val switch = settingsCatalogue.single { it.key == Settings.movementPadOverText.key }
        assertTrue(switch is SettingEntry.Switch)
        assertEquals(SettingsCategory.APPEARANCE, switch.category)
        val appearance = shown(SettingsCategory.APPEARANCE)
        assertEquals("right after the switch for the pad itself", appearance.indexOf(Settings.movementPad.key) + 1, appearance.indexOf(Settings.movementPadOverText.key))
        assertTrue("the pad is over the text unless the player chose otherwise", Settings.movementPadOverText.default)
    }

    @Test
    fun theLogsNameShowsOnlyForANamedLog() {
        assertFalse(Settings.logFileName.key in shown(SettingsCategory.LOGGING))
        Settings.logNameFormat.set(LogNameFormat.NAMED)
        assertTrue(Settings.logFileName.key in shown(SettingsCategory.LOGGING))
    }
}
