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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.update.PtbUpdates

/**
 * What About says of updates, in each kind of copy, in the debug build's pseudo-locales, as PseudoLocaleTest checks
 * the screens: none of it is cut short or leaves its window. AboutUpdatesTest has what each does.
 */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class AboutUpdatesPseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(compose)

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        val engine = fake.engine.nextSession()
        engine.clear()
        engine.synced(0)
        compose.runOnIdle { PtbUpdates.resetForTest(compose.activity) }
    }

    @After
    fun tearDown() {
        compose.runOnIdle {
            PtbUpdates.applies = false
            PtbUpdates.installedByPlay = false
            PtbUpdates.resetForTest(compose.activity)
        }
    }

    @Test
    fun aTestBuildFromGitHubsCheckAndItsAnswerFit() {
        compose.runOnIdle {
            PtbUpdates.applies = true
            PtbUpdates.answerForTest = { null }
        }
        openAbout()
        val check = string(R.string.about_updates_check)
        waitFor(hasText(check) and hasClickAction())
        compose.onNode(hasText(check) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        val failed = string(R.string.about_updates_failed)
        waitFor(hasText(failed))
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(check)
        assertFits(failed)
    }

    @Test
    fun aCopyGooglePlayInstalledFits() {
        compose.runOnIdle { PtbUpdates.installedByPlay = true }
        openAbout()
        waitFor(hasText(string(R.string.about_updates_play)))
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(string(R.string.about_updates_play))
        assertFits(string(R.string.about_updates_open_play))
    }

    @Test
    fun anyOtherCopyFits() {
        openAbout()
        waitFor(hasText(string(R.string.about_updates_releases)))
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(string(R.string.about_updates_releases))
        assertFits(string(R.string.about_updates_open_releases))
    }

    private fun openAbout() {
        val about = hasContentDescription(string(R.string.about_title)) and hasClickAction()
        waitFor(about)
        compose.onNode(about).performSemanticsAction(SemanticsActions.OnClick)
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
        private const val WAIT_MS = 10_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
