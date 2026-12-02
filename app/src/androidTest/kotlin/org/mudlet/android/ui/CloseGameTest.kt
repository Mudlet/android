package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile

/**
 * Closing an open game from where the player is, not only from the game sheet: the profile editor's "Close game",
 * after which Delete, Export and Copy come on, and the close button of each of the profile list's open games. As the
 * sheet's, each asks first while the game is connected and closes a game that is not at once.
 */
@RunWith(AndroidJUnit4::class)
class CloseGameTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var engine: FakeEngine.Session
    private lateinit var game: FakeEngine.Session

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        engine = fake.engine.nextSession()
    }

    @Test
    fun theEditorClosesAGameNotConnectedAtOnceAndDeleteComesOn() {
        openedByTheEngine(GAME)
        manage()
        compose.onNode(delete).performScrollTo().assertIsNotEnabled()
        activate(hasText(string(R.string.profile_close_game)))
        compose.onNode(isDialog()).assertDoesNotExist()
        closeInTheEngine()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(delete and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(string(R.string.profile_open_close_first, GAME.name))).assertDoesNotExist()
        compose.onNode(hasText(string(R.string.profile_close_game))).assertDoesNotExist()
        compose.onNode(hasText(string(R.string.profile_export)) and hasClickAction()).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText(string(R.string.profile_export)) and hasClickAction() and isEnabled()).assertExists()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun theEditorAsksBeforeClosingAConnectedGame() {
        openedByTheEngine(GAME, connected = true)
        manage()
        activate(hasText(string(R.string.profile_close_game)))
        waitFor(hasText(string(R.string.game_close_title, GAME.name)))
        activate(hasText(string(R.string.game_close_cancel)))
        engine.assertNoRequest("closeProfile", QUIET_MS)
        compose.onNode(delete).performScrollTo().assertIsNotEnabled()

        activate(hasText(string(R.string.profile_close_game)))
        activate(hasText(string(R.string.game_close_confirm)) and hasAnyAncestor(isDialog()))
        closeInTheEngine()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(delete and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theEditorSaysWhyTheEngineDidNotClose() {
        openedByTheEngine(GAME)
        manage()
        activate(hasText(string(R.string.profile_close_game)))
        engine.refuse(engine.receive("closeProfile"), "busy")
        waitFor(hasText(string(R.string.game_close_refused, "closeProfile: busy")))
        compose.onNode(hasText(string(R.string.profile_close_game)) and isEnabled()).assertExists()
        compose.onNode(delete).performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun anOpenGamesCloseButtonOnTheListClosesOneNotConnectedAtOnce() {
        openedByTheEngine(GAME)
        waitFor(listClose)
        compose.onRoot().tryPerformAccessibilityChecks()
        activate(listClose)
        compose.onNode(isDialog()).assertDoesNotExist()
        closeInTheEngine()
        waitUntilGone(hasText(string(R.string.games_title)))
        compose.onNode(listClose).assertDoesNotExist()
        compose.onNode(hasContentDescription(string(R.string.profile_connect_to, GAME.name))).assertIsDisplayed()
    }

    @Test
    fun anOpenGamesCloseButtonOnTheListAsksFirstWhileItIsConnected() {
        openedByTheEngine(GAME, connected = true)
        waitFor(listClose)
        activate(listClose)
        waitFor(hasText(string(R.string.game_close_title, GAME.name)))
        compose.onNode(hasText(string(R.string.game_close_text))).assertIsDisplayed()
        activate(hasText(string(R.string.game_close_cancel)))
        engine.assertNoRequest("closeProfile", QUIET_MS)
        compose.onNode(listClose).assertIsDisplayed()

        activate(listClose)
        activate(hasText(string(R.string.game_close_confirm)) and hasAnyAncestor(isDialog()))
        closeInTheEngine()
        waitUntilGone(hasText(string(R.string.games_title)))
    }

    private val delete get() = hasText(string(R.string.profile_delete)) and hasClickAction()

    private val listClose get() = hasContentDescription(string(R.string.game_close, GAME.name)) and hasClickAction()

    // The engine lists [profile] and has it open, its settings to hand, connected or not
    private fun openedByTheEngine(profile: Profile, connected: Boolean = false) {
        engine.profiles(listOf(profile), engine.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(profile) }
        fake.engine.openAlongside(profile.name)
        fake.engine.passwordGiven(profile.name, false)
        engine.openProfiles()
        compose.waitUntil(WAIT_MS) { EngineClient.sessions.size == 1 }
        game = engine.forProfile(profile.name)
        game.status("profile", "${profile.name} loaded")
        if (connected) game.status("connection", "connected")
        compose.waitUntil(WAIT_MS) {
            compose.runOnIdle {
                val session = EngineClient.session(profile.name)
                session?.settingsAvailable == true && (!connected || session.status["connection"] == "connected")
            }
        }
    }

    // The open game's editor, its proxy answered, with "Manage profile" unfolded
    private fun manage() {
        activate(hasContentDescription(string(R.string.profile_edit, GAME.name)))
        compose.waitForIdle()
        game.proxy(false, "", 0, "", game.receive("getProxy").get("id"))
        activate(hasText(string(R.string.profile_manage_section)))
        waitFor(hasText(string(R.string.profile_open_close_first, GAME.name)))
    }

    // The engine closes the game the UI asked it to, and answers
    private fun closeInTheEngine() {
        val close = engine.receive("closeProfile")
        assertEquals(GAME.name, close.getString("name"))
        fake.engine.closeProfile(GAME.name)
        engine.send(fake.engine.openProfilesMessage(close.opt("id")))
        compose.waitUntil(WAIT_MS) { EngineClient.sessions.isEmpty() }
    }

    private fun activate(label: SemanticsMatcher) {
        val control = label and hasClickAction()
        if (compose.onAllNodes(control and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(control).performScrollTo()
        }
        compose.onNode(control).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    // The engine's answers come over the socket, which the test rule's idling does not wait for
    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntilGone(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private companion object {
        val GAME = Profile("Alpha", "a.example", 23, false, "", false)

        const val WAIT_MS = 10_000L

        // Long enough for a request the UI should not send to have arrived
        const val QUIET_MS = 1000

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
