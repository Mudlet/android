package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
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

/**
 * The profile editor's "Close game" with the question it asks of a connected game, and the close button of an open game
 * on the profile list, in the debug build's pseudo-locales, as PseudoLocaleTest checks the screens: none of it is cut
 * short or leaves its window.
 */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class CloseGamePseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(compose)

    private lateinit var engine: FakeEngine.Session
    private lateinit var game: FakeEngine.Session

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        engine = fake.engine.nextSession()
        engine.clear()
        engine.synced(0)
    }

    @Test
    fun theEditorsCloseAndItsQuestionFit() {
        openConnected()
        val edit = hasContentDescription(string(R.string.profile_edit, NAME)) and hasClickAction()
        waitFor(edit)
        compose.onNode(edit).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        game.proxy(false, "", 0, "", game.receive("getProxy").get("id"))
        val manage = hasText(string(R.string.profile_manage_section)) and hasClickAction()
        waitFor(manage)
        compose.onNode(manage).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        val close = string(R.string.profile_close_game)
        waitFor(hasText(close))
        compose.onNode(hasText(close) and hasClickAction()).performScrollTo()
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(close)

        compose.onNode(hasText(close) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        val title = string(R.string.game_close_title, NAME)
        waitFor(hasText(title))
        assertFits(title)
        assertFits(string(R.string.game_close_text))
    }

    @Test
    fun theListsCloseButtonFits() {
        openConnected()
        val close = hasContentDescription(string(R.string.game_close, NAME)) and hasClickAction()
        waitFor(close)
        compose.onRoot().tryPerformAccessibilityChecks()
        val node = compose.onNode(close).fetchSemanticsNode()
        val width = generateSequence(node) { it.parent }.last().size.width
        val bounds = node.boundsInRoot
        assertTrue("$locale: the close button at $bounds leaves its $width px window", bounds.left >= 0f && bounds.right <= width)
        val least = with(compose.density) { 48.dp.toPx() }
        assertTrue("$locale: the close button at $bounds is under 48 dp", bounds.width >= least - 1f && bounds.height >= least - 1f)
    }

    private fun openConnected() {
        engine.profiles(listOf(Profile(NAME, "g.example", 23, false, "", false)), engine.receive("listProfiles"))
        fake.engine.openAlongside(NAME)
        fake.engine.passwordGiven(NAME, false)
        engine.openProfiles()
        compose.waitUntil(WAIT_MS) { EngineClient.sessions.size == 1 }
        game = engine.forProfile(NAME)
        game.status("profile", "$NAME loaded")
        game.status("connection", "connected")
        compose.waitUntil(WAIT_MS) {
            compose.runOnIdle { EngineClient.session(NAME)?.let { it.settingsAvailable && it.status["connection"] == "connected" } == true }
        }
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

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    companion object {
        private const val NAME = "Game"
        private const val WAIT_MS = 10_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
