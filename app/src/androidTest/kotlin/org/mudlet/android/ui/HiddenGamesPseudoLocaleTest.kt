package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.profiles.DefaultGames
import org.mudlet.android.ui.profiles.HiddenGames

/**
 * Hiding one of Mudlet's games (HiddenGamesTest) in the debug build's pseudo-locales, as PseudoLocaleTest checks the
 * screens: a swipe either way hides a game in ar-XB's right-to-left too, and what tells of hidden games is not cut short.
 */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class HiddenGamesPseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(compose)

    private lateinit var engine: FakeEngine.Session

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        forget()
        engine = fake.engine.nextSession()
        engine.profiles(listOf(ALPHA), engine.receive("listProfiles"))
        compose.waitUntil(10_000) { EngineClient.profiles == listOf(ALPHA) }
        compose.findAGame()
    }

    @After
    fun forget() {
        compose.runOnIdle { HiddenGames.reset(compose.activity) }
    }

    @Test
    fun aSwipeEitherWayHidesAndWhatTellsOfItFits() {
        val achaea = gameRow(ACHAEA)
        scrollTo(achaea)
        compose.onNode(achaea).performTouchInput { swipeRight() }
        waitFor(hasText(string(R.string.default_game_hidden, ACHAEA)))
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(string(R.string.default_game_hidden, ACHAEA))
        assertFits(string(R.string.default_game_hidden_undo))

        val aetolia = gameRow(AETOLIA)
        scrollTo(aetolia)
        // Clear of what tells that the first is hidden, which floats over the list's foot
        val row = compose.onNode(aetolia).fetchSemanticsNode().boundsInRoot
        val middle = compose.onRoot().fetchSemanticsNode().size.height / 2f
        compose.onNode(hasScrollToNodeAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, row.top - middle) }
        compose.onNode(aetolia).performTouchInput { swipeLeft() }
        waitFor(hasText(string(R.string.default_game_hidden, AETOLIA)))
        compose.runOnIdle { assertEquals("$locale: hidden by a swipe each way", setOf(ACHAEA, AETOLIA), HiddenGames.names(compose.activity)) }
    }

    @Test
    fun theHiddenGamesButtonAndShowFit() {
        compose.runOnIdle {
            HiddenGames.hide(compose.activity, ACHAEA)
            HiddenGames.hide(compose.activity, AETOLIA)
        }
        val more = compose.activity.resources.getQuantityString(R.plurals.default_games_show_hidden, 2, 2)
        scrollTo(hasText(more) and hasClickAction())
        assertFits(more)
        compose.onNode(hasText(more) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        val show = hasContentDescription(string(R.string.default_game_show_label, AETOLIA)) and hasClickAction()
        scrollTo(show)
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(string(R.string.default_games_show_fewer))
        assertFits(string(R.string.default_game_show))
    }

    private fun gameRow(name: String): SemanticsMatcher {
        val game = compose.activity.assets.open(DefaultGames.FILE).bufferedReader().use { DefaultGames.parse(it.readText()) }.single { it.name == name }
        return hasContentDescription(string(R.string.default_game_description, game.name, game.summary)) and hasClickAction()
    }

    // The list is lazy: a row far down is not laid out, so not found, until scrolled to
    private fun scrollTo(matcher: SemanticsMatcher) {
        compose.waitUntil(10_000) { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(matcher) }.isSuccess }
        compose.onNode(matcher).assertIsDisplayed()
    }

    private fun assertFits(text: String) {
        val nodes = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("$locale: \"$text\" is not shown", nodes.isNotEmpty())
        for (node in nodes) {
            val layouts = ArrayList<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val layout = layouts.singleOrNull() ?: throw AssertionError("$locale: no layout for \"$text\"")
            assertFalse("$locale: \"$text\" is cut short", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
            assertFalse("$locale: \"$text\" has more lines than it may show", layout.multiParagraph.didExceedMaxLines)
            val width = generateSequence(node) { it.parent }.last().size.width
            val bounds = node.boundsInRoot
            assertTrue("$locale: \"$text\" at $bounds leaves its $width px window", bounds.left >= 0f && bounds.right <= width)
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    companion object {
        private val ALPHA = Profile("Alpha", "a.example", 23, false, "", false)

        // Two of Mudlet's games (app/src/main/assets/games), next to each other in the list
        private const val ACHAEA = "Achaea"
        private const val AETOLIA = "Aetolia"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
