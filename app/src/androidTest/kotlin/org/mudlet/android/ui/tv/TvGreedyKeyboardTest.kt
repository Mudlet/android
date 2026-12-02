package org.mudlet.android.ui.tv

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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.input.ImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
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
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator, with a keyboard bound that takes the D-pad's keys before the window sees them, as Gboard
 * does now and then: a remote's up from the input line still puts the caret on the last line.
 */
@RunWith(AndroidJUnit4::class)
class TvGreedyKeyboardTest {
    private val fake = FakeEngineRule()
    private val keyboard = GreedyKeyboardRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(keyboard).around(compose)

    // Not the map's search field, which a TV's wide screen shows beside the text
    private val input = hasSetTextAction() and !SemanticsMatcher.keyIsDefined(SemanticsProperties.Password) and
        SemanticsMatcher.expectValue(SemanticsProperties.ImeAction, ImeAction.Send)

    @Test
    fun aRemotesUpReachesTheLinesPastAKeyboardThatTakesTheDpad() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        compose.enableAccessibilityChecksOfWhatShows()
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        val session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        compose.onNode(hasContentDescription(compose.activity.getString(R.string.profile_connect_to, GAME.name)) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        session.line(1, LINE)
        waitFor(hasText(LINE))

        compose.onNode(input).requestFocus()
        waitFor(input and isFocused())
        // A key injected before the window has the input focus goes nowhere
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { compose.activity.hasWindowFocus() } }
        // Otherwise the test would pass with no keyboard in the way
        compose.waitUntil(WAIT_MS) { keyboard.bound() }

        remote(KeyEvent.KEYCODE_DPAD_UP)
        try {
            waitFor(hasText(LINE) and isFocused())
        } catch (e: Throwable) {
            throw AssertionError("the remote's up did not put the caret on the line past ${keyboard.id}", e)
        }
        compose.onRoot().tryPerformAccessibilityChecks()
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

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)
        const val INSTANCE = "fake-tv-greedy-keyboard"
        const val LINE = "A line of the game's text."
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
