package org.mudlet.android.ui.tv

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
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
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator: nothing the app draws comes within Android's TV margins of the screen's edges, 48dp at
 * the sides and 27dp above and below, which a TV that crops its picture (overscan) would cut off.
 */
@RunWith(AndroidJUnit4::class)
class TvOverscanTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(compose)

    private lateinit var session: FakeEngine.Session

    @Before
    fun showTheProfiles() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        compose.enableAccessibilityChecksOfWhatShows()
        session = fake.engine.nextSession()
        // EngineClient lives as long as the process, so an earlier test's lines would still be there
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
    }

    @Test
    fun theProfilesAndTheGameScreenKeepClearOfTheEdges() {
        assertInsideTheMargins("the profile list")
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNode(hasContentDescription(compose.activity.getString(R.string.profile_connect_to, GAME.name)) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        session.profiles(listOf(GAME), session.receive("openProfile"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        for (n in 1..30L) session.line(n, "Line $n of the game's text, long enough to reach the console's right edge if nothing stopped it.")
        session.tail("HP:100> ")
        compose.waitForIdle()
        assertInsideTheMargins("the game screen")
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    private fun assertInsideTheMargins(screen: String) {
        val window = compose.activity.window.decorView
        val dp = compose.density.density
        val (side, edge) = 48f * dp to 27f * dp
        val safe = Rect(side, edge, window.width - side, window.height - edge)
        // Half a pixel either way for rounding; the root, the window's whole size, is the one node left out
        val outside = compose.onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.parent != null && !it.boundsInWindow.isEmpty }
            .filter { node -> node.boundsInWindow.let { it.left < safe.left - 0.5f || it.top < safe.top - 0.5f || it.right > safe.right + 0.5f || it.bottom > safe.bottom + 0.5f } }
            .map { "${it.config} at ${it.boundsInWindow}" }
        assertEquals("$screen: what is drawn within the TV margins, outside $safe", emptyList<String>(), outside)
    }

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
