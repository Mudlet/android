package org.mudlet.android.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.BuildConfig
import org.mudlet.android.R
import org.mudlet.android.data.PasswordStore
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.StartScreenHarness.Companion.ACHAEA
import org.mudlet.android.ui.StartScreenHarness.Companion.ALPHA
import org.mudlet.android.ui.StartScreenHarness.Companion.BETA
import org.mudlet.android.ui.StartScreenHarness.Companion.STICKMUD
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.profiles.DeletedProfile
import org.mudlet.android.ui.profiles.HiddenGames
import org.mudlet.android.ui.profiles.Imports
import org.mudlet.android.update.PtbUpdates
import java.io.File

/**
 * What the start screen does (docs/architecture.md, "The start screen"), as a TalkBack user works it against a fake
 * engine, with the accessibility checks: the games and what is done with them, what the player is told where it is seen,
 * the last played game large, and Mudlet's games on a page of their own with a search. ProfilesTest and HiddenGamesTest
 * have more.
 */
@RunWith(AndroidJUnit4::class)
class StartScreenTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val t = StartScreenHarness(compose)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(StartScreenHarness.TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var engine: FakeEngine.Session

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        forget()
        engine = fake.engine.nextSession()
    }

    @After
    fun forget() {
        val passwords = PasswordStore(compose.activity)
        for (name in listOf(ALPHA.name, STICKMUD, ACHAEA)) {
            passwords.forget(name)
            Settings.setAwaitsDefaults(name, false)
        }
        compose.runOnIdle {
            HiddenGames.reset(compose.activity)
            DeletedProfile.name = null
            Imports.forgetEnded()
            PtbUpdates.applies = false
            PtbUpdates.resetForTest(compose.activity)
        }
    }

    @Test
    fun listsTheGamesInTheEnginesOrder_eachWithItsPlayAndEdit() {
        t.listed(engine, BETA, ALPHA)
        val (beta, alpha) = listOf(BETA, ALPHA).map { profile ->
            compose.onNode(hasContentDescription(t.string(R.string.profile_edit, profile.name)) and hasClickAction()).assertIsDisplayed()
            compose.onNode(t.play(profile.name)).assertIsDisplayed().fetchSemanticsNode()
        }
        assertTrue("the last used first", beta.boundsInRoot.top < alpha.boundsInRoot.top)
        t.checkAccessibility()
    }

    @Test
    fun playsAGameWithItsStoredPassword_andShowsWhyOneIsRefused() {
        assertTrue(PasswordStore(compose.activity).set(ALPHA.name, "alpha secret"))
        t.listed(engine, BETA, ALPHA)
        t.checkAccessibility()
        t.activate(t.play(BETA.name))
        engine.refuse(engine.receive("openProfile"), "there is no profile named \"Beta\"")
        val why = hasText("openProfile: there is no profile named \"Beta\"")
        t.waitFor(why)
        compose.onNode(why).assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        t.checkAccessibility()

        t.activate(t.play(ALPHA.name))
        val open = engine.receive("openProfile")
        assertEquals(ALPHA.name, open.getString("name"))
        assertEquals("alpha secret", open.getString("password"))
        engine.profiles(listOf(ALPHA, BETA), open)
        t.waitFor(hasTestTag(GAME_TITLE_TAG))
    }

    @Test
    fun aNewcomerIsInAGameOneTapFromTheFirstScreen() {
        t.listed(engine)
        val first = t.game(FIRST_GAME)
        t.waitFor(t.offered(first))
        t.checkAccessibility()
        t.playOffered(first)
        val save = engine.receive("saveProfile")
        assertEquals(listOf(first.name, first.host, first.port), listOf(save.getString("name"), save.getString("host"), save.getInt("port")))
        engine.profiles(listOf(first.newProfile()), save)
        val open = engine.receive("openProfile")
        assertEquals(first.name, open.getString("name"))
        engine.profiles(listOf(first.newProfile()), open)
        t.waitFor(hasTestTag(GAME_TITLE_TAG))
        Settings.setAwaitsDefaults(first.name, false)
    }

    @Test
    fun aGameThatCannotBeAddedSaysWhyWhereThePlayerIs() {
        t.listed(engine, ALPHA)
        compose.findAGame()
        // Far down the list, so what is told only at the list's top would be out of view
        t.playOffered(t.game(STICKMUD))
        engine.refuse(engine.receive("saveProfile"), "the disk is full")
        val why = hasText("saveProfile: the disk is full")
        t.waitFor(why)
        compose.waitForIdle()
        compose.onNode(why).assertIsDisplayed()
    }

    @Test
    fun aGameOfMudletsTellsOfItself() {
        t.listed(engine, ALPHA)
        compose.findAGame()
        val achaea = t.game(ACHAEA)
        t.bringIn(t.offered(achaea))
        t.tellOf(achaea)
        val address = hasText(t.string(R.string.profile_address, achaea.host, achaea.port)) and hasAnyAncestor(isDialog())
        t.waitFor(address)
        compose.onNode(address).assertIsDisplayed()
        t.checkAccessibility()
        t.activate(hasText(t.string(R.string.default_game_close)) and hasAnyAncestor(isDialog()))
        t.waitGone(address)
    }

    @Test
    fun theOpenGamesShowTheirStateAndUnreadLines_andATapGoesToOne() {
        t.listed(engine, ALPHA, BETA)
        fake.engine.openAlongside(BETA.name)
        fake.engine.openAlongside(ALPHA.name)
        fake.engine.counts(BETA.name, lastSeq = 12, unread = 12, attention = false)
        engine.openProfiles()
        compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.sessions.size == 2 }
        engine.forProfile(ALPHA.name).status("connection", "connected")
        val alpha = t.openGame(ALPHA.name, t.string(R.string.connection_connected))
        t.waitFor(alpha)
        val beta = t.openGame(BETA.name, t.string(R.string.connection_disconnected), unread = 12)
        t.bringIn(beta)
        compose.onNode(hasText("12"), useUnmergedTree = true).assertIsDisplayed()
        t.checkAccessibility()

        t.activate(beta)
        t.waitFor(hasTestTag(GAME_TITLE_TAG))
        compose.runOnIdle { assertEquals(BETA.name, EngineClient.front.name) }
    }

    @Test
    fun theGameInFrontIsReconnectedFromHereWhileItIsNotConnected() {
        t.listed(engine, ALPHA)
        fake.engine.openAlongside(ALPHA.name)
        engine.openProfiles()
        compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.sessions.size == 1 }
        val reconnect = hasContentDescription(t.string(R.string.connection_reconnect_to, ALPHA.name))
        t.waitFor(reconnect)
        t.checkAccessibility()
        val alpha = engine.forProfile(ALPHA.name)
        alpha.status("connection", "connected")
        t.waitGone(reconnect)

        alpha.status("connection", "disconnected")
        t.waitFor(reconnect)
        t.activate(reconnect)
        // On the game's own socket: an openProfile does not dial a game the engine still means to connect
        val connect = alpha.receive("connect")
        assertEquals(listOf(ALPHA.host, ALPHA.port), listOf(connect.getString("host"), connect.getInt("port")))
        t.waitFor(hasTestTag(GAME_TITLE_TAG))
    }

    @Test
    fun aConnectedGameIsClosedOnlyOnceConfirmed_andAnotherAtOnce() {
        t.listed(engine, ALPHA, BETA)
        fake.engine.openAlongside(BETA.name)
        fake.engine.openAlongside(ALPHA.name)
        engine.openProfiles()
        compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.sessions.size == 2 }
        engine.forProfile(ALPHA.name).status("connection", "connected")
        t.waitFor(t.openGame(ALPHA.name, t.string(R.string.connection_connected)))

        t.close(ALPHA.name)
        t.waitFor(hasText(t.string(R.string.game_close_title, ALPHA.name)))
        t.checkAccessibility()
        engine.assertNoRequest("closeProfile", 500)
        t.activate(hasText(t.string(R.string.game_close_confirm)) and hasAnyAncestor(isDialog()))
        assertEquals(ALPHA.name, engine.receive("closeProfile").getString("name"))

        t.close(BETA.name)
        assertEquals("a game that is not connected closes at once", BETA.name, engine.receive("closeProfile").getString("name"))
    }

    @Test
    fun gamesTheEngineTellsOfOnceTheProfilesShowComeIntoView() {
        val many = (1..15).map { Profile("Profile $it", "p$it.example", 23, false, "", false) }
        t.listed(engine, *many.toTypedArray())
        t.waitFor(t.play(many[1].name))
        fake.engine.openAlongside(many[7].name)
        engine.openProfiles()
        val open = t.openGame(many[7].name, t.string(R.string.connection_disconnected))
        t.waitFor(open)
        compose.waitForIdle()
        compose.onNode(open).assertIsDisplayed()
        // And the last of the fifteen is there to play
        t.bringIn(t.play(many.last().name))
        t.checkAccessibility()
    }

    @Test
    fun manyGamesListedStartAtTheTop_evenLaidOutBeforeTheScreenIsComposedForThem() {
        val many = (1..15).map { Profile("Profile $it", "p$it.example", 23, false, "", false) }
        compose.waitForIdle()
        // A layout between the engine's answer and the frame that composes the screen for it: the list may not hold only
        // what is below the games then, as it would keep that in place and the games would come above it, out of view
        compose.mainClock.autoAdvance = false
        engine.profiles(many, engine.receive("listProfiles"))
        compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.profiles == many }
        compose.runOnUiThread {
            Snapshot.sendApplyNotifications()
            val window = compose.activity.window.decorView
            window.findViewById<View>(android.R.id.content).let { it.requestLayout() }
            window.measure(View.MeasureSpec.makeMeasureSpec(window.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(window.height, View.MeasureSpec.EXACTLY))
            window.layout(0, 0, window.width, window.height)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNode(t.play(many[0].name)).assertIsDisplayed()
    }

    @Test
    fun editsAGame_andAddsOneByItsAddress() {
        t.listed(engine, ALPHA, BETA)
        for (profile in listOf(BETA, ALPHA)) {
            t.edit(profile.name)
            val host = hasSetTextAction() and hasText(profile.host)
            t.waitFor(host)
            back()
            t.waitGone(host)
        }
        t.activate(t.add)
        t.waitFor(hasText(t.string(R.string.profile_new_title)))
    }

    @Test
    fun anOpenGameIsEditedToo() {
        t.listed(engine, ALPHA, BETA)
        fake.engine.openAlongside(BETA.name)
        fake.engine.openAlongside(ALPHA.name)
        engine.openProfiles()
        compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.sessions.size == 2 }
        for (profile in listOf(ALPHA, BETA)) {
            t.edit(profile.name)
            val host = hasSetTextAction() and hasText(profile.host)
            t.waitFor(host)
            back()
            t.waitGone(host)
        }
    }

    @Test
    fun aSwipeHidesAGame_undoBringsItBack_andTalkBackHidesItToo() {
        t.listed(engine, ALPHA)
        compose.findAGame()
        val achaea = t.offered(t.game(ACHAEA))
        t.bringIn(achaea)
        compose.onNode(achaea).performTouchInput { swipeRight() }
        t.waitGone(achaea)
        t.waitFor(hasText(t.string(R.string.default_game_hidden, ACHAEA)))
        t.checkAccessibility()
        compose.runOnIdle { assertEquals(setOf(ACHAEA), HiddenGames.names(compose.activity)) }
        t.activate(hasText(t.string(R.string.default_game_hidden_undo)))
        t.bringIn(achaea)
        compose.runOnIdle { assertEquals(emptySet<String>(), HiddenGames.names(compose.activity)) }

        val hide = compose.onNode(achaea).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == t.string(R.string.default_game_hide, ACHAEA) }
        compose.runOnIdle { hide.action() }
        t.waitGone(achaea)

        t.activate(hasText(compose.activity.resources.getQuantityString(R.plurals.default_games_show_hidden, 1, 1)))
        val show = hasContentDescription(t.string(R.string.default_game_show_label, ACHAEA)) and hasClickAction()
        t.bringIn(show)
        t.checkAccessibility()
        t.activate(show)
        t.waitGone(show)
        t.bringIn(achaea)
    }

    @Test
    fun anImportIsOfferedAndSaysHowItEnded() {
        t.listed(engine, ALPHA)
        t.bringIn(t.import)
        compose.onNode(t.import).assertIsEnabled()
        val file = File(compose.activity.cacheDir, "start-screen-not-a.zip").apply { writeText("no zip") }
        try {
            compose.runOnUiThread { Imports.start(compose.activity.applicationContext, Uri.fromFile(file)) }
            val why = hasText(t.string(R.string.profile_import_not_a_zip))
            t.bringIn(why)
            compose.onNode(why).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            t.checkAccessibility()
        } finally {
            file.delete()
        }
    }

    @Test
    fun aNewerTestBuildAndADeletedGamesProfileAreToldOf() {
        t.listed(engine, ALPHA)
        compose.runOnIdle {
            PtbUpdates.applies = true
            PtbUpdates.foundForTest(BuildConfig.VERSION_CODE + 1L)
            DeletedProfile.name = STICKMUD
        }
        for (told in listOf(t.string(R.string.ptb_notice_text), t.string(R.string.profile_deleted_game_stays, STICKMUD))) {
            t.waitFor(hasText(told))
            compose.onNode(hasText(told)).assertIsDisplayed()
        }
        t.checkAccessibility()
        t.activate(hasContentDescription(t.string(R.string.ptb_notice_dismiss_description)))
        t.waitGone(hasText(t.string(R.string.ptb_notice_text)))
        t.activate(t.play(ALPHA.name))
        engine.receive("openProfile")
        t.waitGone(hasText(t.string(R.string.profile_deleted_game_stays, STICKMUD)))
    }

    @Test
    fun saysTheEngineIsStartingUntilItListsTheGames() {
        compose.runOnIdle { EngineClient.profiles = null }
        val starting = hasText(t.string(R.string.profiles_waiting))
        t.waitFor(starting)
        compose.onNode(starting).assertIsDisplayed()
        t.checkAccessibility()
        t.listed(engine, ALPHA)
        t.waitGone(starting)
        t.waitFor(t.play(ALPHA.name))
    }

    @Test
    fun mudletsGamesSayTheEngineIsStartingToo_asWhenTheAppComesBackToThemFirst() {
        t.listed(engine, ALPHA)
        compose.findAGame()
        t.waitFor(t.offered(t.game(FIRST_GAME)))
        compose.runOnIdle { EngineClient.profiles = null }
        val starting = hasText(t.string(R.string.profiles_waiting))
        t.waitFor(starting)
        compose.onNode(starting).assertIsDisplayed()
        t.checkAccessibility()
    }

    @Test
    fun mudletsGamesComeBackWhereThePlayerLeftThem_onceTheEngineIsThere() {
        t.listed(engine, ALPHA)
        compose.findAGame()
        val stickmud = t.offered(t.game(STICKMUD))
        t.bringIn(stickmud)
        // As when Android ends the app in the background: what is saved comes back before the engine answers
        compose.runOnIdle { EngineClient.profiles = null }
        compose.activityRule.scenario.recreate()
        t.waitFor(hasText(t.string(R.string.profiles_waiting)))
        t.listed(fake.engine.nextSession(), ALPHA)
        t.waitFor(stickmud)
        compose.onNode(stickmud).assertIsDisplayed()
    }

    @Test
    fun settingsHelpAndTheSelfTestAreReached() {
        t.listed(engine, ALPHA)
        for ((control, title) in listOf(
            hasContentDescription(t.string(R.string.settings_title)) to R.string.settings_title,
            hasContentDescription(t.string(R.string.about_title)) to R.string.about_title,
            hasText(t.string(R.string.selftest_title)) to R.string.selftest_title,
        )) {
            t.waitFor(t.play(ALPHA.name))
            t.activate(control)
            t.waitGone(t.play(ALPHA.name))
            t.waitFor(hasText(t.string(title)))
            back()
        }
    }

    @Test
    fun mudletsGamesAreOnAPageOfTheirOwnThatBackLeaves_withASearch() {
        t.listed(engine, ALPHA)
        val stickmud = t.offered(t.game(STICKMUD))
        t.waitFor(t.play(ALPHA.name))
        assertEquals("not among the player's own", 0, compose.onAllNodes(stickmud).fetchSemanticsNodes().size)
        compose.findAGame()

        val search = hasSetTextAction() and hasText(t.string(R.string.start_search))
        t.waitFor(search)
        compose.onNode(search).performTextReplacement("stickm")
        t.waitFor(stickmud)
        t.waitGone(t.offered(t.game(ACHAEA)))
        t.checkAccessibility()
        compose.onNode(hasSetTextAction()).performTextReplacement("no such game")
        t.waitFor(hasText(t.string(R.string.start_search_none, "no such game")))
        t.checkAccessibility()
        t.activate(hasContentDescription(t.string(R.string.settings_search_clear)))
        t.waitGone(hasText(t.string(R.string.start_search_none, "no such game")))

        // The game that was first says "dragon" of itself, and one with it in its name comes before that
        t.waitFor(t.offered(t.game("3Kingdoms")))
        compose.onNode(hasSetTextAction()).performTextReplacement("dragon")
        val named = t.offered(t.game("Dragonfire MUD"))
        t.waitFor(named)
        compose.waitForIdle()
        compose.onNode(named).assertIsDisplayed()

        back()
        t.waitFor(t.play(ALPHA.name))
        t.waitGone(search)
    }

    @Test
    fun aGameAddedAnyWayBringsThePlayersOwnBack_andOneChangedOrGoneDoesNot() {
        t.listed(engine, ALPHA, BETA)
        compose.findAGame()
        val first = t.offered(t.game("3Kingdoms"))
        t.waitFor(first)
        val changed = ALPHA.copy(port = 2323)
        engine.profiles(listOf(changed))
        compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.profiles == listOf(changed) }
        compose.waitForIdle()
        compose.onNode(first).assertIsDisplayed()

        // As an import, a link or an editor beside the games adds one
        engine.profiles(listOf(BETA, changed))
        t.waitFor(t.play(BETA.name))
        t.waitGone(first)
    }

    @Test
    fun aSearchFindsAHiddenGameToo_withShow() {
        compose.runOnIdle { HiddenGames.hide(compose.activity, ACHAEA) }
        t.listed(engine, ALPHA)
        compose.findAGame()
        val achaea = t.offered(t.game(ACHAEA))
        compose.onNode(hasSetTextAction()).performTextReplacement("achaea")
        t.bringIn(achaea)
        compose.onNode(hasText(t.string(R.string.start_search_none, "achaea"))).assertDoesNotExist()
        t.checkAccessibility()
        val show = hasContentDescription(t.string(R.string.default_game_show_label, ACHAEA))
        t.activate(show)
        t.waitGone(show)
        t.bringIn(achaea)
        compose.runOnIdle { assertEquals(emptySet<String>(), HiddenGames.names(compose.activity)) }
    }

    // Before Android 11 a window has no insets of the keyboard's own that a test could make up
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun theUndoOfAHiddenGameIsAboveTheKeyboard() {
        t.listed(engine, ALPHA)
        compose.findAGame()
        // A keyboard over the lower half, as the window is told of one, so that the test needs none of the device's
        val keyboard = compose.runOnUiThread<Int> {
            val half = compose.activity.window.decorView.height / 2
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, half)).setVisible(WindowInsetsCompat.Type.ime(), true).build()
            val content = compose.activity.findViewById<View>(android.R.id.content)
            // In place of what the system tells, which it may tell again at any time
            ViewCompat.setOnApplyWindowInsetsListener(content) { _, _ -> insets }
            ViewCompat.dispatchApplyWindowInsets(content, insets)
            compose.activity.window.decorView.height - half
        }
        val first = t.offered(t.game("3Kingdoms"))
        t.waitFor(first)
        val hide = compose.onNode(first).fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        compose.runOnIdle { hide.action() }
        val undo = hasText(t.string(R.string.default_game_hidden_undo))
        t.waitFor(undo)
        compose.waitForIdle()
        val bottom = compose.onNode(undo).fetchSemanticsNode().boundsInWindow.bottom
        assertTrue("Undo ends at $bottom, under the keyboard from $keyboard down", bottom <= keyboard)
    }

    @Test
    fun theLastPlayedIsLarge_andTheOneInFrontOnceOneIsOpen() {
        compose.runOnIdle { EngineClient.lastProfile = BETA.name }
        t.listed(engine, BETA, ALPHA)
        // The large card's name is a heading, and the other games' are only in their buttons
        val lastPlayed = isHeading() and hasContentDescription("${BETA.name}, ${t.string(R.string.start_last_played)}")
        t.waitFor(lastPlayed)
        compose.onNode(isHeading() and hasContentDescription(ALPHA.name, substring = true)).assertDoesNotExist()
        t.waitFor(t.play(ALPHA.name))

        // The engine lists a game just added first, though it was never played
        engine.profiles(listOf(ALPHA, BETA))
        compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.profiles == listOf(ALPHA, BETA) }
        compose.waitForIdle()
        t.waitFor(lastPlayed)

        fake.engine.openAlongside(ALPHA.name)
        engine.openProfiles()
        t.waitFor(isHeading() and t.openGame(ALPHA.name, t.string(R.string.connection_disconnected)))
        t.waitGone(lastPlayed)
        t.waitFor(t.play(BETA.name))
    }

    @Test
    fun aGameAddedOfMudletsIsAmongThePlayersOwnOnTheWayBack() {
        t.listed(engine, ALPHA)
        compose.findAGame()
        val achaea = t.game(ACHAEA)
        t.playOffered(achaea)
        engine.profiles(listOf(achaea.newProfile(), ALPHA), engine.receive("saveProfile"))
        engine.refuse(engine.receive("openProfile"), "no room")
        t.waitFor(hasText("openProfile: no room"))
        t.waitFor(t.play(ALPHA.name))
        t.bringIn(t.play(ACHAEA))
        Settings.setAwaitsDefaults(ACHAEA, false)
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    companion object {
        // The first of Mudlet's games by name
        private const val FIRST_GAME = "3Kingdoms"
    }
}
