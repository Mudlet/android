package org.mudlet.android.ui.tv

import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.data.Settings.ScriptEditorDesign
import org.mudlet.android.ui.AppLocaleRule
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.ScriptDesignHarness
import org.mudlet.android.ui.ScriptEditorDesignRule
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.television
import org.mudlet.android.ui.tv.RemoteWalk.Companion.BACK
import org.mudlet.android.ui.tv.RemoteWalk.Companion.CENTRE
import org.mudlet.android.ui.tv.RemoteWalk.Companion.DOWN
import org.mudlet.android.ui.tv.RemoteWalk.Companion.UP

/**
 * On CI's Android TV emulator, each design of the script editor by a remote alone, in the debug build's pseudo-locales:
 * the D-pad walks the library to an item and its centre opens it; the D-pad walks to its Lua with no on-screen keyboard
 * coming up on the fields it passes; the centre brings the keyboard up to type with, as TalkBack's click and a pointer's
 * tap do, and Back puts it away; the D-pad goes on to the design's Apply, or One page's Done, whose centre saves the
 * item; and Back goes back to the game. What shows on the way passes the accessibility checks, and its text fits.
 */
@RunWith(Parameterized::class)
class TvScriptEditorTest(private val design: ScriptEditorDesign, private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val remote = UinputRemote()
    private val t = ScriptDesignHarness(compose, fake)

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(ScriptDesignHarness.TIMEOUT_MS)).around(fake).around(ScriptEditorDesignRule(design))
        .around(RestartedKeyboard()).around(OnScreenKeyboard()).around(AppLocaleRule(locale)).around(remote).around(compose)

    private val walk = RemoteWalk(compose, remote)

    // Toward the item beside the library, which a TV's width shows
    private val across get() = walk.across

    @Before
    fun openTheLibrary() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        walk.countKeys()
        compose.enableAccessibilityChecksOfWhatShows()
        t.openGame()
        // Not openLibrary(), which waits for Greet to show: in en-XA the kinds' chips, one to a line in the library's
        // pane, put it below the screen until the remote goes down to it
        t.activate(hasContentDescription(t.string(R.string.scripts_open, t.game.name)))
        t.answerLists()
    }

    @Test
    fun theRemoteOpensAnItemEditsItsLuaSavesItAndGoesBack() = traced {
        walk.walkTo("Greet in the library", t.row("Greet"), DOWN)
        t.assertTextFits(locale, "$design, the library, by the remote")
        walk.pressToTheApp(CENTRE)
        assertEquals(3, t.answerOpen().getInt("item"))

        if (design == ScriptEditorDesign.RECIPES) {
            val then = hasText(t.string(R.string.recipes_then)) and hasClickAction() and hasAnyAncestor(t.page)
            t.waitFor(then)
            walk.walkTo("the Then card", then, across, DOWN, UP)
            t.assertTextFits(locale, "$design, the item's overview, by the remote")
            walk.press(CENTRE)
            t.waitFor(t.editor)
        }
        if (design == ScriptEditorDesign.ONE_PAGE) walk.walkTo("the Lua", t.editor, DOWN, UP) else walk.walkTo("the Lua", t.editor, across, DOWN, UP)
        // Long enough for a keyboard the focus brought up to show
        SystemClock.sleep(KEYBOARD_SHOWS_MS)
        assertTrue("the Lua's focus brought up the on-screen keyboard", !walk.keyboardShows())
        t.assertTextFits(locale, "$design, the item, its Lua focused by the remote")

        // A pointer's tap, as a TV's touchpad or mouse gives
        compose.onNode(t.editor and isFocused()).performTouchInput { click() }
        walk.awaitKeyboard("a pointer's tap on the Lua to bring it up", shows = true)
        walk.press(BACK)
        walk.awaitKeyboard("Back to put the pointer's keyboard away", shows = false)
        assertTrue("Back from the keyboard took the focus off the Lua, to ${walk.focus()}", walk.focusedNow(t.editor))

        walk.press(CENTRE)
        walk.awaitKeyboard("the remote's centre on the Lua to bring it up", shows = true)
        compose.onNode(t.editor and isFocused()).performTextInput(TYPED)
        t.waitFor(t.editor and hasText(TYPED, substring = true))
        walk.press(BACK)
        walk.awaitKeyboard("Back to put it away", shows = false)
        assertTrue("Back from the keyboard took the focus off the Lua, to ${walk.focus()}", walk.focusedNow(t.editor))
        // TalkBack's double tap is the field's click, not the centre
        compose.onNode(t.editor and isFocused()).performSemanticsAction(SemanticsActions.OnClick)
        walk.awaitKeyboard("TalkBack's click on the Lua to bring it up", shows = true)
        walk.press(BACK)
        walk.awaitKeyboard("Back to put it away again", shows = false)

        when (design) {
            // Down from the Lua comes to Done, however the item's buttons wrap, before it leaves the item
            ScriptEditorDesign.ONE_PAGE -> walk.walkTo("Done", hasText(t.string(R.string.onepage_done)) and hasClickAction(), DOWN)

            // Back goes to the overview: the Lua's keys stand where a step's Overview button is while the remote is on either
            ScriptEditorDesign.RECIPES -> {
                walk.press(BACK)
                t.waitFor(t.apply)
                walk.walkTo("Apply", t.apply, DOWN, across, UP)
            }

            // In the item's title bar
            ScriptEditorDesign.WORKBENCH -> walk.walkTo("Apply", t.apply, UP, across)

            ScriptEditorDesign.CURRENT -> walk.walkTo("Apply", t.apply, DOWN, across)
        }
        t.assertTextFits(locale, "$design, the item changed, by the remote")
        walk.pressToTheApp(CENTRE)
        val edit = t.received("editScriptItem")
        assertTrue("the remote saved the Lua without what was typed: $edit", edit.getJSONObject("fields").getString("script").contains(TYPED))
        t.saved("trigger", 3, 0, "Greet", edit)

        val game = hasTestTag(GAME_TITLE_TAG)
        repeat(BACKS_TO_GAME) { if (compose.onAllNodes(game).fetchSemanticsNodes().isEmpty()) walk.press(BACK) }
        t.waitFor(game)
    }

    /** Runs [test], and on a failure gives the remote's keys and where the focus went. */
    private fun traced(test: () -> Unit) {
        try {
            test()
        } catch (e: Throwable) {
            throw AssertionError("$design, $locale: ${e.message}\nThe remote's keys:\n${walk.path}", e)
        }
    }

    companion object {
        private const val TYPED = "--tv"
        private const val BACKS_TO_GAME = 4
        private const val KEYBOARD_SHOWS_MS = 2_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0},{1}")
        fun cases() = ScriptEditorDesign.entries.flatMap { design -> listOf("en-XA", "ar-XB").map { arrayOf<Any>(design, it) } }
    }
}
