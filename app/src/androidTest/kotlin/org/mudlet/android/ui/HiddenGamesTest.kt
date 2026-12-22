package org.mudlet.android.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.tryPerformAccessibilityChecks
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
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.profiles.DefaultGame
import org.mudlet.android.ui.profiles.DefaultGames
import org.mudlet.android.ui.profiles.HiddenGames

/**
 * Hiding those of Mudlet's games the player does not want offered, against a fake engine: by a swipe either way or
 * TalkBack's action, with an Undo, kept in the `ui` preferences as `hiddenGames`, listed again under "Show N hidden
 * games" with a button that shows each, and forgotten once the game has a profile.
 */
@RunWith(AndroidJUnit4::class)
class HiddenGamesTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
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
        compose.runOnIdle { HiddenGames.reset(compose.activity) }
        Settings.setAwaitsDefaults(ACHAEA, false)
    }

    @Test
    fun aSwipeEitherWayHidesAGameAndUndoBringsItBack() {
        listed(ALPHA)
        compose.findAGame()
        val achaea = gameRow(game(ACHAEA))
        scrollToGame(achaea)
        compose.onNode(achaea).performTouchInput { swipeRight() }
        waitGone(achaea)
        val hidden = string(R.string.default_game_hidden, ACHAEA)
        waitFor(hasText(hidden))
        assertEquals(setOf(ACHAEA), stored())
        compose.onRoot().tryPerformAccessibilityChecks()

        activate(hasText(string(R.string.default_game_hidden_undo)))
        scrollToGame(achaea)
        assertEquals(emptySet<String>(), stored())

        val aetolia = gameRow(game(AETOLIA))
        scrollToGame(aetolia)
        compose.onNode(aetolia).performTouchInput { swipeLeft() }
        waitGone(aetolia)
        waitFor(hasText(string(R.string.default_game_hidden, AETOLIA)))
        assertEquals(setOf(AETOLIA), stored())
    }

    @Test
    fun talkBackOffersHidingAsTheRowsAction() {
        listed(ALPHA)
        compose.findAGame()
        val achaea = gameRow(game(ACHAEA))
        scrollToGame(achaea)
        hideByTalkBack(achaea, ACHAEA)
        waitFor(hasText(string(R.string.default_game_hidden, ACHAEA)))
        assertEquals(setOf(ACHAEA), stored())
    }

    @Test
    fun showHiddenGamesListsThemBelowItEachWithShowAndItsDetails() {
        compose.runOnIdle {
            HiddenGames.hide(compose.activity, ACHAEA)
            HiddenGames.hide(compose.activity, AETOLIA)
        }
        listed(ALPHA)
        compose.findAGame()
        val achaea = gameRow(game(ACHAEA))
        val toggle = hasText(plural(R.plurals.default_games_show_hidden, 2)) and hasClickAction()
        scrollToGame(toggle)
        compose.onNode(achaea).assertDoesNotExist()

        activate(toggle)
        val showAchaea = hasContentDescription(string(R.string.default_game_show_label, ACHAEA)) and hasClickAction()
        scrollToGame(showAchaea)
        scrollToGame(achaea)
        val fewer = hasText(string(R.string.default_games_show_fewer)) and hasClickAction()
        val top = compose.onNode(fewer).fetchSemanticsNode().boundsInRoot.top
        assertTrue("listed below the button", top < compose.onNode(achaea).fetchSemanticsNode().boundsInRoot.top)
        compose.onRoot().tryPerformAccessibilityChecks()

        activate(hasContentDescription(string(R.string.default_game_info, ACHAEA)) and hasClickAction())
        compose.onNode(hasText(ACHAEA) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        activate(hasText(string(R.string.default_game_close)) and hasAnyAncestor(isDialog()))

        activate(showAchaea)
        compose.waitUntil(10_000) { compose.onAllNodes(showAchaea).fetchSemanticsNodes().isEmpty() }
        assertEquals(setOf(AETOLIA), stored())
        scrollToGame(achaea)
        scrollToGame(hasContentDescription(string(R.string.default_game_show_label, AETOLIA)) and hasClickAction())

        activate(fewer)
        val oneHidden = hasText(plural(R.plurals.default_games_show_hidden, 1)) and hasClickAction()
        scrollToGame(oneHidden)
        compose.onNode(hasContentDescription(string(R.string.default_game_show_label, AETOLIA))).assertDoesNotExist()
    }

    @Test
    fun aHiddenGameStaysHiddenWhenTheScreenComesBackInANewSession() {
        listed(ALPHA)
        compose.findAGame()
        val achaea = gameRow(game(ACHAEA))
        scrollToGame(achaea)
        hideByTalkBack(achaea, ACHAEA)
        assertEquals(setOf(ACHAEA), stored())

        compose.runOnIdle { HiddenGames.newSession() }
        compose.activityRule.scenario.recreate()
        // The new Activity attaches to the engine again
        engine = fake.engine.nextSession()
        listed(ALPHA)
        // Still on Mudlet's games
        scrollToGame(hasText(plural(R.plurals.default_games_show_hidden, 1)) and hasClickAction())
        compose.onNode(achaea).assertDoesNotExist()
    }

    @Test
    fun aHiddenGameConnectedToIsHiddenNoMore() {
        compose.runOnIdle { HiddenGames.hide(compose.activity, ACHAEA) }
        listed(ALPHA)
        compose.findAGame()
        val game = game(ACHAEA)
        val toggle = hasText(plural(R.plurals.default_games_show_hidden, 1)) and hasClickAction()
        scrollToGame(toggle)
        activate(toggle)
        val row = gameRow(game)
        scrollToGame(row)
        activate(row)
        val save = engine.receive("saveProfile")
        engine.profiles(listOf(ALPHA, game.newProfile()), save)
        compose.waitUntil(10_000) { stored().isEmpty() }
        engine.profiles(listOf(game.newProfile(), ALPHA), engine.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        compose.runOnIdle { assertEquals(emptySet<String>(), HiddenGames.names(compose.activity)) }
    }

    private fun hideByTalkBack(row: SemanticsMatcher, name: String) {
        val actions = compose.onNode(row).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf(string(R.string.default_game_hide, name)), actions.map { it.label })
        compose.runOnIdle { assertTrue(actions.single().action()) }
        waitGone(row)
    }

    // What the app keeps, by the stored name the player's data is under
    private fun stored(): Set<String> = compose.activity.getSharedPreferences("ui", Context.MODE_PRIVATE).getStringSet("hiddenGames", null).orEmpty()

    private fun game(name: String): DefaultGame = compose.activity.assets.open(DefaultGames.FILE).bufferedReader().use { DefaultGames.parse(it.readText()) }
        .single { it.name == name }

    private fun gameRow(game: DefaultGame) = hasContentDescription(string(R.string.default_game_description, game.name, game.summary.ifEmpty { string(R.string.profile_address, game.host, game.port) })) and hasClickAction()

    // The list is lazy: a row far down is not laid out, so not found, until scrolled to
    private fun scrollToGame(matcher: SemanticsMatcher) {
        compose.waitUntil(10_000) { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(matcher) }.isSuccess }
        compose.onNode(matcher).assertIsDisplayed()
    }

    private fun listed(vararg profiles: Profile) {
        engine.profiles(profiles.toList(), engine.receive("listProfiles"))
        compose.waitUntil(10_000) { EngineClient.profiles == profiles.toList() }
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(matcher: SemanticsMatcher) = compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    /** What a double tap does under TalkBack: the node's accessibility click. */
    private fun activate(label: SemanticsMatcher) {
        val control = label and hasClickAction()
        if (compose.onAllNodes(control and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) compose.onNode(control).performScrollTo()
        compose.onNode(control).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun plural(@PluralsRes id: Int, count: Int) = compose.activity.resources.getQuantityString(id, count, count)

    private companion object {
        val ALPHA = Profile("Alpha", "a.example", 23, false, "", false)

        // Two of Mudlet's games (app/src/main/assets/games), next to each other in the list
        const val ACHAEA = "Achaea"
        const val AETOLIA = "Aetolia"

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
