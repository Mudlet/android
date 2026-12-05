package org.mudlet.android.ui.tv

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngine
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.JUMP_LAST
import org.mudlet.android.ui.JUMP_OPAQUE
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.colourDistance
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.jumpOver
import org.mudlet.android.ui.scrollBackForJump
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator, the button back to the newest line, scrolled back: with the remote's focus it is opaque,
 * the console's background no longer showing through it, and the remote's centre takes the console to the newest line.
 */
@RunWith(AndroidJUnit4::class)
class TvJumpToNewestTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(compose)

    private lateinit var session: FakeEngine.Session

    private val console = hasScrollToIndexAction() and hasAnyDescendant(hasText("line ", substring = true))

    @Before
    fun openTheGame() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        compose.enableAccessibilityChecksOfWhatShows()
        // A new engine instance: EngineClient lives as long as the process, and would keep an earlier test's lines
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        compose.onNode(hasContentDescription(compose.activity.getString(R.string.profile_connect_to, GAME.name)) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
    }

    @Test
    fun theRemotesFocusMakesItOpaque() {
        val jump = compose.scrollBackForJump(session, console)
        compose.onNode(jump).requestFocus()
        waitFor(jump and isFocused())
        compose.onRoot().tryPerformAccessibilityChecks()
        val black = compose.jumpOver(session, console, jump, "#000000").spot
        val white = compose.jumpOver(session, console, jump, "#ffffff").spot
        assertTrue("with the remote's focus the console's background shows through the button: $black over black, $white over white", colourDistance(black, white) <= JUMP_OPAQUE)

        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("line $JUMP_LAST"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(jump).fetchSemanticsNodes().isEmpty() }
    }

    // As the system injects a remote's key, from the D-pad source
    private fun remote(code: Int) {
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { compose.activity.hasWindowFocus() } }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val now = SystemClock.uptimeMillis()
        for ((action, time) in listOf(KeyEvent.ACTION_DOWN to now, KeyEvent.ACTION_UP to now + 50)) {
            instrumentation.sendKeySync(KeyEvent(now, time, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD))
        }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private companion object {
        val GAME = Profile("Jump", "127.0.0.1", 4000, false, "", false)
        const val WAIT_MS = 10_000L
        const val INSTANCE = "fake-tv-jump"

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
