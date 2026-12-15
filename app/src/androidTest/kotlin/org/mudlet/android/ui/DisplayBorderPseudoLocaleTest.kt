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
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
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
 * The border sizes and "No borders" on a game's Display page (DisplayBorderTest) in the debug build's pseudo-locales,
 * as PseudoLocaleTest checks the screens: none of their text, nor why a number is refused, is cut short, and the clear
 * row's button word stays on the row's end.
 */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class DisplayBorderPseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(compose)

    @Before
    fun enableChecks() = compose.enableAccessibilityChecksOfWhatShows()

    @Test
    fun theBordersTextFits() {
        val session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        session.status("profile", "${GAME.name} loaded")
        session.settings(emptyMap(), session.receive("getSettings").getLong("id"))
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.settingsAvailable } }

        compose.pickFromGameMenu(string(R.string.settings_title))
        val page = hasText(string(R.string.settings_display)) and hasClickAction()
        compose.scrollSettingsHubTo(page)
        activate(page)
        session.settings(mapOf("borderLeft" to 300), session.receive("getSettings").getLong("id"))
        val clear = hasText(string(R.string.settings_borders_clear)) and hasClickAction()
        waitFor(clear)
        compose.onNode(clear).performScrollTo().assertIsDisplayed()
        compose.onRoot().tryPerformAccessibilityChecks()

        val texts = listOf(
            R.string.settings_border_top,
            R.string.settings_border_top_hint,
            R.string.settings_border_bottom,
            R.string.settings_border_bottom_hint,
            R.string.settings_border_left,
            R.string.settings_border_left_hint,
            R.string.settings_border_right,
            R.string.settings_border_right_hint,
            R.string.settings_borders_clear,
            R.string.settings_borders_clear_hint,
            R.string.settings_borders_clear_button,
        ).map(::string)
        texts.forEach(::assertFits)
        // The button word ends the row in the layout's direction: right of the label in en-XA, left of it in ar-XB
        val label = compose.onNode(hasText(string(R.string.settings_borders_clear)), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val button = compose.onNode(hasText(string(R.string.settings_borders_clear_button)), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        if (locale == "ar-XB") {
            assertTrue("$locale: the button word is not at the row's end", button.right <= label.left)
        } else {
            assertTrue("$locale: the button word is not at the row's end", button.left >= label.right)
        }

        val right = hasSetTextAction() and hasText(string(R.string.settings_border_right))
        compose.onNode(right).performScrollTo().performTextClearance()
        compose.onNode(right).performTextInput("1000001")
        compose.waitForIdle()
        assertFits(string(R.string.settings_whole_number_refused, -1_000_000, 1_000_000))
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    private fun assertFits(text: String) {
        compose.onNode(hasText(text), useUnmergedTree = true).performScrollTo()
        val layouts = ArrayList<TextLayoutResult>()
        compose.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.singleOrNull() ?: throw AssertionError("$locale: no layout for \"$text\"")
        assertFalse("$locale: \"$text\" is cut short", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
        assertFalse("$locale: \"$text\" has more lines than it may show", layout.multiParagraph.didExceedMaxLines)
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    companion object {
        private val GAME = Profile("Borders", "127.0.0.1", 4000, false, "", false)
        private const val WAIT_MS = 10_000L
        private const val TIMEOUT_MS = 240_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
