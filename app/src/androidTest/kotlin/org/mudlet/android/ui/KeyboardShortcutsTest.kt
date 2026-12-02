package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.GAME_TITLE_TAG

/**
 * Android's list of keyboard shortcuts (Meta+/) against a fake engine: the game screen's keys under "In a game", the
 * front game's caret key among them, and a key the caret takes listed as the caret's alone.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardShortcutsTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session

    @Before
    fun openTheGameScreen() {
        // enableAccessibilityChecks() needs API 34: the API 36 emulator runs the checks, API 28 does not
        if (Build.VERSION.SDK_INT >= 34) compose.enableAccessibilityChecks()
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(GAME_TITLE_TAG).assertIsDisplayed()
    }

    // EngineClient lives as long as the process, and with it a game's settings
    @After
    fun forgetTheGamesSettings() = compose.runOnIdle { EngineClient.sessions.forEach { it.settings.clear() } }

    @Test
    fun theListNamesTheGameScreensKeys() {
        val alt = KeyEvent.META_ALT_ON
        val ctrl = KeyEvent.META_CTRL_ON
        val expected = listOf(
            Shortcut(string(R.string.shortcut_scripts), KeyEvent.KEYCODE_E, alt),
            Shortcut(string(R.string.shortcut_settings), KeyEvent.KEYCODE_P, alt),
            Shortcut(string(R.string.shortcut_map), KeyEvent.KEYCODE_M, alt),
            Shortcut(string(R.string.shortcut_profiles), KeyEvent.KEYCODE_C, alt),
            Shortcut(string(R.string.connection_disconnect), KeyEvent.KEYCODE_D, alt),
            Shortcut(string(R.string.connection_reconnect), KeyEvent.KEYCODE_R, alt),
            Shortcut(string(R.string.shortcut_close), KeyEvent.KEYCODE_W, alt),
            Shortcut(string(R.string.console_search), KeyEvent.KEYCODE_F, ctrl),
            Shortcut(string(R.string.shortcut_history), KeyEvent.KEYCODE_R, ctrl),
            Shortcut(string(R.string.shortcut_next_game), KeyEvent.KEYCODE_TAB, ctrl),
            Shortcut(string(R.string.shortcut_previous_game), KeyEvent.KEYCODE_TAB, ctrl or KeyEvent.META_SHIFT_ON),
            Shortcut(string(R.string.shortcut_complete), KeyEvent.KEYCODE_TAB, 0),
            Shortcut(string(R.string.shortcut_earlier_command), KeyEvent.KEYCODE_DPAD_UP, 0),
            Shortcut(string(R.string.shortcut_later_command), KeyEvent.KEYCODE_DPAD_DOWN, 0),
        )
        assertEquals(expected, listed())

        caretKey("f6")
        assertEquals(expected + Shortcut(string(R.string.shortcut_caret), KeyEvent.KEYCODE_F6, 0), listed())
    }

    @Test
    fun aKeyTheCaretTakesIsListedAsTheCaretsAlone() {
        caretKey("tab")
        val tab = listed().filter { it.keyCode == KeyEvent.KEYCODE_TAB && it.modifiers == 0 }
        assertEquals(listOf(Shortcut(string(R.string.shortcut_caret), KeyEvent.KEYCODE_TAB, 0)), tab)

        caretKey("ctrltab")
        val ctrlTab = listed().filter { it.keyCode == KeyEvent.KEYCODE_TAB && it.modifiers and KeyEvent.META_CTRL_ON != 0 }
        assertEquals(listOf(Shortcut(string(R.string.shortcut_caret), KeyEvent.KEYCODE_TAB, KeyEvent.META_CTRL_ON)), ctrlTab)
    }

    private data class Shortcut(val label: String, val keyCode: Int, val modifiers: Int)

    // What Android asks the Activity for when the player presses Meta+/
    private fun listed(): List<Shortcut> = compose.runOnIdle {
        val groups = mutableListOf<KeyboardShortcutGroup>()
        compose.activity.onProvideKeyboardShortcuts(groups, null, -1)
        val game = groups.single { it.label.toString() == string(R.string.shortcuts_game) }
        game.items.map { Shortcut(it.label.toString(), it.keycode, it.modifiers) }
    }

    // As the engine's getSettings answer leaves it
    private fun caretKey(mudletValue: String) {
        compose.runOnIdle { EngineClient.front.settings[Settings.caretKey.key] = mudletValue }
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.setting(Settings.caretKey).mudletValue } == mudletValue }
    }

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on the whole screen. */
    private fun activate(label: SemanticsMatcher) {
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNode(label and hasClickAction()).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)

        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
