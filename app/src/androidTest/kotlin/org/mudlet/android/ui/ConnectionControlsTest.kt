package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.protocol.RefusedCertificate
import org.mudlet.android.suggest.PinnedCommands
import org.mudlet.android.suggest.SuggestFile
import org.mudlet.android.ui.game.CONNECTION_BANNER_TAG
import org.mudlet.android.ui.game.CommandSuggestions
import org.mudlet.android.ui.game.GAME_TITLE_TAG

/**
 * The game screen's connection controls against a fake engine (docs/multi-profile.md, "The switcher"): the title bar
 * menu's Reconnect and Disconnect, and the title bar's Connect once the player has disconnected, with no banner; the
 * banner a drop brings, read after the title bar and before the console, and above the map's room search with the map
 * in front; the banner a connect that never connected brings, with Try again, or, once Mudlet is seen trying again as
 * "Reconnect automatically" has it do, through its retries with Stop and Reconnect now until no attempt comes, but not
 * for a refused certificate, and a drop's banner for a game that closes the connection at once; and the row below the
 * input line, which takes no room with nothing in it.
 */
@RunWith(AndroidJUnit4::class)
class ConnectionControlsTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session
    private val game = Profile("controls ${System.nanoTime()}", "127.0.0.1", 4000, false, "", false)
    private val banner = hasTestTag(CONNECTION_BANNER_TAG)
    private val connect get() = hasContentDescription(string(R.string.connection_connect_to, game.name)) and hasClickAction()
    private val pinnedProfile = "${game.name} pinned"
    private val pins get() = SuggestFile.pinsForProfile(CommandSuggestions.dir(compose.activity), pinnedProfile).file
    private val input get() = hasSetTextAction() and hasText(string(R.string.input_label))

    @Before
    fun openTheGameConnected() {
        if (Build.VERSION.SDK_INT >= 34) compose.enableAccessibilityChecks()
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        session = fake.engine.nextSession()
        session.clear()
        session.line(1, CONSOLE_LINE)
        session.synced(1)
        session.profiles(listOf(game), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(game) }
        activate(hasContentDescription(string(R.string.profile_connect_to, game.name)))
        session.profiles(listOf(game), session.receive("openProfile"))
        waitFor(hasText(CONSOLE_LINE))
        session.status("profile", "${game.name} loaded")
        session.status("connection", "connected")
        compose.waitUntil(WAIT_MS) { EngineClient.front.status["connection"] == "connected" }
    }

    @After
    fun forgetThePins() {
        pins.delete()
    }

    @Test
    fun theMenuDisconnectsAndReconnects_andAfterTheGamesOwnDisconnectTheBarOffersConnectAndNoBanner() {
        endFromMenu(R.string.connection_disconnect_from)
        compose.onNode(banner).assertDoesNotExist()

        compose.pickFromGameMenu(string(R.string.connection_reconnect_to, game.name))
        assertEquals(game.host, session.receive("connect").getString("host"))
        session.status("connection", "connected")
        waitUntilGone(connect)
    }

    @Test
    fun aConnectThatEndsBeforeItConnectsSaysWhatMayBeWrongAndOffersTryAgain_butNotAfterThePlayersStop() {
        connectInVain()
        val message = hasText(string(R.string.connection_banner_unreachable, game.name))
        val tryAgain = bannerButton(R.string.connection_try_again_to)
        waitFor(message)
        waitFor(tryAgain)
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()

        activate(tryAgain)
        assertEquals(game.host, session.receive("connect").getString("host"))
        waitUntilGone(message)
        session.status("connection", "connecting")
        endFromMenu(R.string.connection_stop_to)
        compose.onNode(banner).assertDoesNotExist()
    }

    @Test
    fun withReconnectAutomatically_onceMudletTriesAgainTheBannerSaysSoThroughItsRetries_withStopAndReconnectNow() {
        reconnectAutomatically(true)
        connectInVain()
        // Not before Mudlet is seen trying again, which it does not after every failure
        val couldNot = hasText(string(R.string.connection_banner_unreachable, game.name))
        val trying = hasText(string(R.string.connection_banner_retrying, game.name))
        waitFor(couldNot)
        retryInVain()
        waitFor(trying)
        waitFor(bannerButton(R.string.connection_stop_to))
        waitFor(bannerButton(R.string.connection_reconnect_now_to))
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()

        // Through Mudlet's next attempt
        session.status("connection", "connecting")
        compose.waitUntil(WAIT_MS) { EngineClient.front.status["connection"] == "connecting" }
        compose.onNode(trying).assertIsDisplayed()
        session.status("connection", "disconnected")
        // Before the player acts, so that the end of Mudlet's attempt is not taken for the end of the player's
        compose.waitUntil(WAIT_MS) { EngineClient.front.status["connection"] == "disconnected" }

        activate(bannerButton(R.string.connection_reconnect_now_to))
        assertEquals(game.host, session.receive("connect").getString("host"))
        retryInVain()
        waitFor(couldNot)
        retryInVain()
        waitFor(trying)
        activate(bannerButton(R.string.connection_stop_to))
        session.receive("disconnect")
        waitUntilGone(trying)
        waitFor(connect)
    }

    @Test
    fun withNoAttemptWithinMudletsLongestWaitTheBannerNoLongerSaysItIsTryingAgain() {
        compose.runOnIdle { EngineClient.front.retryWaitMs = SHORT_WAIT_MS }
        reconnectAutomatically(true)
        connectInVain()
        val couldNot = hasText(string(R.string.connection_banner_unreachable, game.name))
        waitFor(couldNot)
        retryInVain()
        waitFor(hasText(string(R.string.connection_banner_retrying, game.name)))
        // As after a secure handshake that fails, or a script's disconnect(): Mudlet makes no further attempt. The
        // engine sends its statuses again on each attach, which is no attempt
        session.status("connection", "disconnected")
        waitFor(couldNot)
        waitFor(bannerButton(R.string.connection_try_again_to))
    }

    @Test
    fun reconnectAutomaticallyTurnedOnAfterAFailureClaimsNoRetryMudletHasNotMade() {
        connectInVain()
        val couldNot = hasText(string(R.string.connection_banner_unreachable, game.name))
        waitFor(couldNot)
        reconnectAutomatically(true)
        compose.waitForIdle()
        compose.onNode(couldNot).assertIsDisplayed()
        compose.onNode(hasText(string(R.string.connection_banner_retrying, game.name))).assertDoesNotExist()
    }

    @Test
    fun aRefusedCertificateBringsItsQuestionAndNotTheBannersGuesses() {
        // As the engine tells it: the certificate, then the end of the attempt
        connectInVain(certificate = CERTIFICATE)
        waitFor(hasText(string(R.string.certificate_refused_title)))
        compose.waitUntil(WAIT_MS) { EngineClient.front.status["connection"] == "disconnected" && EngineClient.front.unreachable }
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.connection_banner_unreachable, game.name))).assertDoesNotExist()
    }

    private fun bannerButton(@StringRes label: Int) = hasContentDescription(string(label, game.name)) and hasClickAction() and hasAnyAncestor(banner)

    private fun reconnectAutomatically(on: Boolean) {
        session.profiles(listOf(game.copy(autoReconnect = on)))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles?.singleOrNull()?.autoReconnect == on }
    }

    // An attempt the app did not send, Mudlet's own, ending as fast as the first
    private fun retryInVain() {
        session.status("connection", "connecting")
        session.status("connection", "disconnected")
    }

    private fun endFromMenu(@StringRes item: Int) {
        compose.pickFromGameMenu(string(item, game.name))
        session.receive("disconnect")
        session.status("connection", "disconnected")
        waitFor(connect)
    }

    @Test
    fun aGameThatClosesTheConnectionAtOnceDroppedIt_whateverAFrameHolds() {
        // Back to back, as a game that is full opens the connection and closes it within a frame
        connectInVain(made = true)
        waitFor(hasText(string(R.string.connection_banner_lost, game.name)))
        compose.onNode(hasText(string(R.string.connection_banner_unreachable, game.name))).assertDoesNotExist()
    }

    // The player's Disconnect first, which brings no banner; then connecting (with made, connected) and disconnected
    // back to back, as an unknown host, an offline device or a game that closes the connection at once ends the attempt
    // within a frame of its start
    private fun connectInVain(certificate: RefusedCertificate? = null, made: Boolean = false) {
        endFromMenu(R.string.connection_disconnect_from)
        compose.pickFromGameMenu(string(R.string.connection_reconnect_to, game.name))
        session.receive("connect")
        session.status("connection", "connecting")
        certificate?.let(session::certificateRefused)
        if (made) session.status("connection", "connected")
        session.status("connection", "disconnected")
    }

    @Test
    fun aDropsBannerIsReadAfterTheTitleBarAndBeforeTheConsole_andAboveTheMapsRoomSearch() {
        session.status("connection", "disconnected")
        val message = hasText(string(R.string.connection_banner_lost, game.name))
        val reconnect = bannerButton(R.string.connection_reconnect_to)
        waitFor(message)
        waitFor(reconnect)
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()

        val reading = TalkBackReading(compose)
        reading.assertInOrder(
            listOf(
                "the game title" to hasTestTag(GAME_TITLE_TAG),
                "the title bar's menu" to (hasContentDescription(string(R.string.game_menu)) and hasClickAction()),
                "the banner's message" to message,
                "its Reconnect button" to reconnect,
                "the console" to hasText(CONSOLE_LINE),
                "the input line" to input,
            ),
        )
        reading.assertEveryControlRead()

        activate(hasContentDescription(string(R.string.app_map_show)))
        val search = hasSetTextAction() and hasText(string(R.string.app_map_search))
        waitFor(search)
        compose.onNode(hasTestTag(GAME_TITLE_TAG)).assertIsDisplayed()
        compose.onNode(message).assertIsDisplayed()
        val title = bounds(hasTestTag(GAME_TITLE_TAG))
        val shown = bounds(banner)
        val room = bounds(search)
        assertTrue("the banner, at $shown, is below the title bar's game title, at $title", shown.top >= title.bottom)
        assertTrue("the room search, at $room, is below the banner, at $shown", room.top >= shown.bottom)
    }

    @Test
    fun theRowBelowTheInputLineTakesNoRoomWithNothingInIt() {
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { CommandSuggestions.profile } == game.name }
        compose.waitForIdle()
        val alone = bounds(input).bottom

        // Pins loaded from a file rather than pinned from the sheet: the keyboard that typing brings would move the line too
        pins.parentFile?.mkdirs()
        pins.writeText(listOf(PinnedCommands.HEADER, PINNED).joinToString("\n", postfix = "\n"))
        session.status("profile", "$pinnedProfile loaded")
        val pinned = hasContentDescription(string(R.string.pinned_command, PINNED)) and hasClickAction()
        waitFor(pinned)
        compose.waitForIdle()

        // The row pushes the input line up by its own height, which it would not if it took that room while empty
        val raised = alone - bounds(input).bottom
        val row = bounds(pinned).height
        val minimum = with(compose.density) { 48.dp.toPx() }
        assertTrue("the input line rose $raised px for a row of $row px, at least 48 dp ($minimum px)", row >= minimum && raised >= row - SLACK_PX)
    }

    private fun bounds(matcher: SemanticsMatcher): Rect = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntilGone(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on every window. */
    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        val roots = compose.onAllNodes(isRoot())
        for (i in roots.fetchSemanticsNodes().indices) roots[i].tryPerformAccessibilityChecks()
        compose.onNode(label and hasClickAction()).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        const val INSTANCE = "fake-controls"
        const val CONSOLE_LINE = "the main console"
        const val PINNED = "north"
        const val WAIT_MS = 10_000L
        const val TIMEOUT_MS = 240_000L
        const val SHORT_WAIT_MS = 3_000L
        val CERTIFICATE = RefusedCertificate("localhost", "localhost", "", "4A:2B", false, true, false, listOf("The certificate is self-signed, and untrusted"))

        // Rounding of the bounds to pixels
        const val SLACK_PX = 1f
    }
}
