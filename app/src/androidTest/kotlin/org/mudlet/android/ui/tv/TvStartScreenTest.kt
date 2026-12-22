package org.mudlet.android.ui.tv

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngine
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.StartScreenHarness
import org.mudlet.android.ui.StartScreenHarness.Companion.ALPHA
import org.mudlet.android.ui.StartScreenHarness.Companion.BETA
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.television

/**
 * The start screen on CI's Android TV emulator: a remote's D-pad alone gets to the player's games and, for a
 * newcomer, to one of Mudlet's, and nothing is drawn within the margins a TV may crop.
 */
@RunWith(AndroidJUnit4::class)
class TvStartScreenTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val t = StartScreenHarness(compose)

    // Not injected keys: a text field on the way, Mudlet's games' search, lets only a real remote's by
    private val remote = UinputRemote()
    private val walk = RemoteWalk(compose, remote)

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(StartScreenHarness.TIMEOUT_MS)).around(fake).around(RestartedKeyboard()).around(remote).around(compose)

    private lateinit var engine: FakeEngine.Session

    @Before
    fun attach() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        compose.enableAccessibilityChecksOfWhatShows()
        walk.countKeys()
        engine = fake.engine.nextSession()
    }

    @Test
    fun theRemoteWalksToEachOfThePlayersGames_andOpensOne() {
        t.listed(engine, ALPHA, BETA)
        t.waitFor(t.play(ALPHA.name))
        t.checkAccessibility()
        assertInsideTheMargins()
        walk.find("BETA", t.play(BETA.name))
        walk.find("ALPHA", t.play(ALPHA.name))
        walk.pressToTheApp(RemoteWalk.CENTRE)
        val open = engine.receive("openProfile")
        assertEquals(ALPHA.name, open.getString("name"))
        engine.profiles(listOf(ALPHA, BETA), open)
        t.waitFor(hasTestTag(GAME_TITLE_TAG))
    }

    @Test
    fun theRemoteWalksANewcomerToOneOfMudletsGames() {
        t.listed(engine)
        val first = t.game("3Kingdoms")
        t.bringIn(t.offered(first))
        assertInsideTheMargins()
        walk.find("the first of Mudlet's games", t.offered(first))
        walk.pressToTheApp(RemoteWalk.CENTRE)
        assertEquals(first.name, engine.receive("saveProfile").getString("name"))
        Settings.setAwaitsDefaults(first.name, false)
    }

    @Test
    fun theRemoteGoesToMudletsGames() {
        t.listed(engine, ALPHA)
        t.waitFor(t.play(ALPHA.name))
        walk.find("Find a game", hasText(t.string(R.string.start_find)))
        walk.pressToTheApp(RemoteWalk.CENTRE)
        val first = t.offered(t.game("3Kingdoms"))
        t.waitFor(first)
        walk.find("the first of Mudlet's games", first)
        assertInsideTheMargins()
        assertTrue(EngineClient.sessions.isEmpty())
    }

    @Test
    fun theRemoteReachesAllThatIsDoneWithAGame() {
        t.listed(engine, ALPHA, BETA)
        t.waitFor(t.play(ALPHA.name))
        walk.find("Edit", hasContentDescription(t.string(R.string.profile_edit, ALPHA.name)))
        walk.press(RemoteWalk.CENTRE)
        // Its host's field, which on a TV is only read until the remote's centre is pressed on it
        t.waitFor(hasText(ALPHA.host))
    }

    // TvOverscanTest's check
    private fun assertInsideTheMargins() {
        compose.waitForIdle()
        val window = compose.activity.window.decorView
        val dp = compose.density.density
        val safe = Rect(48f * dp, 27f * dp, window.width - 48f * dp, window.height - 27f * dp)
        val outside = compose.onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.parent != null && !it.boundsInWindow.isEmpty }
            .filter { node -> node.boundsInWindow.let { it.left < safe.left - 0.5f || it.top < safe.top - 0.5f || it.right > safe.right + 0.5f || it.bottom > safe.bottom + 0.5f } }
            .map { "${it.config} at ${it.boundsInWindow}" }
        assertEquals("what is drawn within the TV margins, outside $safe", emptyList<String>(), outside)
    }
}
