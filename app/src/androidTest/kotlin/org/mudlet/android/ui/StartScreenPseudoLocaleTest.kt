package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.ui.StartScreenHarness.Companion.ACHAEA
import org.mudlet.android.ui.StartScreenHarness.Companion.ALPHA
import org.mudlet.android.ui.StartScreenHarness.Companion.BETA
import org.mudlet.android.ui.profiles.HiddenGames

/**
 * The start screen in the debug build's pseudo-locales, further than PseudoLocaleTest goes: no text is cut off, overflows
 * its box or leaves the screen, and the accessibility checks pass.
 */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class StartScreenPseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val t = StartScreenHarness(compose)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(StartScreenHarness.TIMEOUT_MS)).around(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(compose)

    private lateinit var engine: FakeEngine.Session

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        forget()
        engine = fake.engine.nextSession()
    }

    @After
    fun forget() = compose.runOnIdle { HiddenGames.reset(compose.activity) }

    @Test
    fun theFirstScreenANewcomerSeesFits() {
        t.listed(engine)
        val welcome = hasText(t.string(R.string.start_welcome_title))
        t.waitFor(welcome)
        assertTextFits("a newcomer's first screen", welcome)
        t.bringIn(t.offered(t.game(ACHAEA)))
        assertTextFits("further down", hasContentDescription(t.string(R.string.settings_title)))
    }

    @Test
    fun theGamesAndWhatIsDoneWithThemFit() {
        t.listed(engine, ALPHA, BETA)
        fake.engine.openAlongside(BETA.name)
        engine.openProfiles()
        val open = t.openGame(BETA.name, t.string(R.string.connection_disconnected))
        t.waitFor(open)
        assertTextFits("with a game open", open)
        t.bringIn(t.import)
        assertTextFits("the ways to add one", hasText(t.string(R.string.profiles_import)))
    }

    @Test
    fun mudletsGamesAndTheirSearchFit() {
        compose.runOnIdle { HiddenGames.hide(compose.activity, ACHAEA) }
        t.listed(engine, ALPHA)
        compose.findAGame()
        val hidden = hasText(compose.activity.resources.getQuantityString(R.plurals.default_games_show_hidden, 1, 1))
        t.bringIn(hidden)
        assertTextFits("the hidden games' button", hidden)
        t.activate(hidden)
        val show = hasContentDescription(t.string(R.string.default_game_show_label, ACHAEA))
        t.bringIn(show)
        assertTextFits("a hidden game", show)
        compose.onNode(hasSetTextAction()).performTextReplacement("no such game")
        val none = hasText(t.string(R.string.start_search_none, "no such game"))
        t.waitFor(none)
        assertTextFits("a search that finds none", none)
    }

    // PseudoLocaleTest's check, copied rather than shared so the files change apart; on the window that has [marker]
    private fun assertTextFits(where: String, marker: SemanticsMatcher) {
        compose.waitForIdle()
        val rootMatcher = isRoot() and hasAnyDescendant(marker)
        compose.onNode(rootMatcher).tryPerformAccessibilityChecks()
        val root = compose.onNode(rootMatcher, useUnmergedTree = true).fetchSemanticsNode()
        val width = root.size.width
        val problems = ArrayList<String>()
        var checked = 0
        fun visit(node: SemanticsNode) {
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
                ?: node.config.getOrNull(SemanticsProperties.EditableText)?.text
            val layouts = ArrayList<TextLayoutResult>()
            if (!text.isNullOrEmpty()) node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            checked += layouts.size
            for (layout in layouts) {
                if ((0 until layout.lineCount).any { layout.isLineEllipsized(it) }) problems += "\"$text\" is cut short"
                if (layout.multiParagraph.didExceedMaxLines) problems += "\"$text\" has more lines than it may show"
                if (layout.multiParagraph.height > layout.size.height + SLACK_PX) {
                    problems += "\"$text\" is ${layout.multiParagraph.height} px tall in its ${layout.size} box"
                }
            }
            val bounds = node.boundsInRoot
            if (layouts.isNotEmpty() && (bounds.left < -SLACK_PX || bounds.right > width + SLACK_PX)) {
                problems += "\"$text\" at $bounds is outside the screen's width $width"
            }
            node.children.forEach(::visit)
        }
        visit(root)
        // A window with no text laid out would pass without being checked
        assertTrue("$locale, $where: no text in the window gave its layout", checked > 0)
        assertTrue("$locale, $where: ${problems.joinToString("; ")}", problems.isEmpty())
    }

    companion object {
        // Rounding of the bounds to pixels
        private const val SLACK_PX = 1f

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
