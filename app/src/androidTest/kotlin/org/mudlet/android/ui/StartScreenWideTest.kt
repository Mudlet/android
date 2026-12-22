package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.StartScreenHarness.Companion.ALPHA
import org.mudlet.android.ui.StartScreenHarness.Companion.BETA

/**
 * The start screen on a tablet, with the accessibility checks: it fills the screen until a game's editor opens beside the
 * games, which mark it, and Back closes it.
 */
@RunWith(AndroidJUnit4::class)
class StartScreenWideTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val t = StartScreenHarness(compose)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(StartScreenHarness.TIMEOUT_MS)).around(TabletScreen()).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    @Before
    fun attach() = compose.enableAccessibilityChecksOfWhatShows()

    @Test
    fun theEditorOpensBesideTheGames_whichMarkIt_andBackClosesIt() {
        val engine = fake.engine.nextSession()
        t.listed(engine, ALPHA, BETA)
        t.waitFor(t.play(BETA.name))
        t.checkAccessibility()
        val help = hasContentDescription(t.string(R.string.about_title)) and hasClickAction()
        val wide = compose.onRoot().fetchSemanticsNode().size.width
        fun gamesReach() = compose.onNode(help).fetchSemanticsNode().boundsInRoot.right / wide
        assertTrue("the games have the whole width", gamesReach() > 0.9f)

        t.edit(BETA.name)
        val host = hasSetTextAction() and hasText(BETA.host)
        t.waitFor(host)
        compose.waitForIdle()
        compose.onNode(host).assertIsDisplayed()
        t.bringIn(t.play(BETA.name))
        assertTrue("the games are beside the editor", gamesReach() < 0.5f)
        assertMarked(BETA.name, not = ALPHA.name)
        t.checkAccessibility()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        t.waitGone(host)
        // The first, which is large
        t.edit(ALPHA.name)
        t.waitFor(hasSetTextAction() and hasText(ALPHA.host))
        compose.waitForIdle()
        assertMarked(ALPHA.name, not = BETA.name)
    }

    @Test
    fun theLargeCardIsStillInViewOnceItNoLongerStandsBesideTheRest() {
        val engine = fake.engine.nextSession()
        // More than the list shows at once, which would keep its first row in place with the card out of view above it
        val many = (1..40).map { Profile("Profile $it", "p$it.example", 23, false, "", false) }
        t.listed(engine, *many.toTypedArray())
        t.waitFor(t.play(many[0].name))
        t.edit(many[0].name)
        t.waitFor(hasSetTextAction() and hasText(many[0].host))
        compose.waitForIdle()
        compose.onNode(t.play(many[0].name)).assertIsDisplayed()
    }

    private fun assertMarked(name: String, not: String) {
        fun marked(name: String) = hasContentDescription(name, substring = true) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)
        compose.onNode(marked(name)).assertExists()
        compose.onNode(marked(not)).assertDoesNotExist()
    }

    @Test
    fun backClosesTheEditorBesideMudletsGames_notTheGames() {
        val engine = fake.engine.nextSession()
        t.listed(engine, ALPHA)
        t.edit(ALPHA.name)
        val editor = hasSetTextAction() and hasText(ALPHA.host)
        t.waitFor(editor)
        compose.findAGame()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        t.waitGone(editor)
        t.waitFor(t.offered(t.game("3Kingdoms")))
    }
}
