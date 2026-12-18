package org.mudlet.android.ui.tv

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.input.ImeAction
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator: the input line's focus does not bring up the on-screen keyboard, which would take the
 * remote's D-pad; the remote's centre does, and Back puts it away with the line still focused.
 */
@RunWith(AndroidJUnit4::class)
class TvKeyboardTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install. Not RestartedKeyboard: Android starts a
    // stopped Gboard again in its own time, a minute later at worst seen, past this test's waits, and with no keyboard
    // to show, the focus's check would pass whatever the app did
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(compose)

    // Not the map's search field, which a TV's wide screen shows beside the text
    private val input = hasSetTextAction() and !SemanticsMatcher.keyIsDefined(SemanticsProperties.Password) and
        SemanticsMatcher.expectValue(SemanticsProperties.ImeAction, ImeAction.Send)
    private var showWithHardKeyboard: String? = null

    // The emulator has a hardware keyboard, with which Android shows no on-screen one unless told to
    @Before
    fun showTheKeyboardBesideAHardOne() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        showWithHardKeyboard = shell("settings get secure $SHOW_WITH_HARD_KEYBOARD").trim()
        shell("settings put secure $SHOW_WITH_HARD_KEYBOARD 1")
    }

    @After
    fun restoreTheSetting() {
        val was = showWithHardKeyboard?.takeUnless { it == "null" || it.isEmpty() }
        shell(if (was == null) "settings delete secure $SHOW_WITH_HARD_KEYBOARD" else "settings put secure $SHOW_WITH_HARD_KEYBOARD $was")
    }

    @Test
    fun theKeyboardComesUpOnTheRemotesCentreOnly() {
        val session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        compose.onNode(hasContentDescription(compose.activity.getString(R.string.profile_connect_to, GAME.name)) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        session.profiles(listOf(GAME), session.receive("openProfile"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }

        compose.onNode(input).requestFocus()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(input and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        // Long enough for a keyboard the focus brought up to show
        SystemClock.sleep(KEYBOARD_SHOWS_MS)
        assertFalse("the input line's focus brought up the on-screen keyboard", keyboardShows())

        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        try {
            compose.waitUntil(WAIT_MS) { keyboardShows() }
        } catch (e: Throwable) {
            throw AssertionError("the remote's centre on the input line did not bring up the on-screen keyboard", e)
        }

        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(WAIT_MS) { !keyboardShows() }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(input and isFocused()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun keyboardShows(): Boolean = compose.runOnIdle {
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }

    // As the system injects a remote's key: from the D-pad source
    private fun remote(code: Int) {
        val now = SystemClock.uptimeMillis()
        for ((action, time) in listOf(KeyEvent.ACTION_DOWN to now, KeyEvent.ACTION_UP to now + 50)) {
            InstrumentationRegistry.getInstrumentation()
                .sendKeySync(KeyEvent(now, time, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD))
        }
        compose.waitForIdle()
    }

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() } }

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)
        const val SHOW_WITH_HARD_KEYBOARD = "show_ime_with_hard_keyboard"
        const val WAIT_MS = 10_000L
        const val KEYBOARD_SHOWS_MS = 2_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
