package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.ui.about.ChangelogScreen
import org.mudlet.android.ui.profiles.ProfileEditor
import org.mudlet.android.ui.report.ReportProblemScreen
import org.mudlet.android.ui.settings.MAX_WIDTH
import org.mudlet.android.ui.theme.MudletTheme

/**
 * On a tablet's screen ([TabletScreen]), the screens of a column of text or fields keep it as narrow as the settings
 * pages do ([MAX_WIDTH]), centred, rather than stretched across the screen: the new game's editor, the changelog and the
 * problem report. In the debug build's pseudo-locales, as PseudoLocaleTest checks the screens, no text of theirs is cut
 * off, overflows its box or leaves its column.
 */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class ReadingWidthPseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(TabletScreen())
        .around(compose)

    @Before
    fun enableChecks() = compose.enableAccessibilityChecksOfWhatShows()

    @Test
    fun theNewGamesEditorIsAColumn() {
        show { ProfileEditor(null, onClose = {}) }
        waitFor(hasSetTextAction() and hasText(string(R.string.profile_host)))
        assertInColumn("the new game's editor", string(R.string.profile_new_title))
    }

    @Test
    fun theChangelogIsAColumn() {
        show { ChangelogScreen(onBack = {}) }
        // A release's heading, once the notes are read: what comes before the version, which pseudo-locales pad after it
        waitFor(hasText(string(R.string.changelog_version, VERSION).substringBefore(VERSION), substring = true))
        assertInColumn("the changelog", string(R.string.changelog_title))
    }

    @Test
    fun theReportIsAColumn() {
        show { ReportProblemScreen(onBack = {}) }
        waitFor(hasText(string(R.string.report_ready)))
        assertInColumn("the problem report", string(R.string.report_title))
    }

    private fun show(screen: @Composable () -> Unit) = compose.runOnUiThread { compose.activity.setContent { MudletTheme { screen() } } }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /**
     * Below the title bar, every text and field is in the column no wider than [MAX_WIDTH] in the middle of the screen,
     * and every text is laid out whole within its box (no ellipsis, no line left out, nothing clipped below its last
     * line), after the accessibility checks.
     */
    private fun assertInColumn(where: String, title: String) {
        compose.onRoot().tryPerformAccessibilityChecks()
        val root = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val width = root.size.width
        val column = with(compose.density) { MAX_WIDTH.toPx() }
        assertTrue("$locale, $where: the screen, $width px, is no wider than the column, $column px", width > column + 2 * SLACK_PX)
        val start = (width - column) / 2 - SLACK_PX
        val end = (width + column) / 2 + SLACK_PX
        val below = compose.onNode(hasText(title), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
        val problems = ArrayList<String>()
        var checked = 0
        fun visit(node: SemanticsNode) {
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
            val field = node.config.contains(SemanticsActions.SetText)
            val bounds = node.boundsInRoot
            if ((!text.isNullOrEmpty() || field) && bounds.top >= below) {
                checked++
                if (bounds.left < start || bounds.right > end) problems += "\"${text.orEmpty()}\" at $bounds is outside the column from $start to $end"
                val layouts = ArrayList<TextLayoutResult>()
                if (!text.isNullOrEmpty()) node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                for (layout in layouts) {
                    if ((0 until layout.lineCount).any { layout.isLineEllipsized(it) }) problems += "\"$text\" is cut short"
                    if (layout.multiParagraph.didExceedMaxLines) problems += "\"$text\" has more lines than it may show"
                    if (layout.multiParagraph.height > layout.size.height + SLACK_PX) {
                        problems += "\"$text\" is ${layout.multiParagraph.height} px tall in its ${layout.size} box"
                    }
                }
            }
            node.children.forEach(::visit)
        }
        visit(root)
        // A screen with nothing below its title would pass without being checked
        assertTrue("$locale, $where: nothing below the title bar was checked", checked > 0)
        assertTrue("$locale, $where: ${problems.joinToString("; ")}", problems.isEmpty())
    }

    companion object {
        private const val VERSION = "0.0.0"

        // Rounding of the bounds to pixels
        private const val SLACK_PX = 1f

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        private const val TIMEOUT_MS = 240_000L
        private const val WAIT_MS = 10_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
