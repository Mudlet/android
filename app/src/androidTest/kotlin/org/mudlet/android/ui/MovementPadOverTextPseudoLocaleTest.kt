package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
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
import org.mudlet.android.data.Settings
import org.mudlet.android.data.Settings.MovementPadDesign
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.HardwareKeyboard
import org.mudlet.android.ui.game.MOVEMENT_PAD_TAG

/**
 * The movement pad over the game's text (MovementPadOverTextTest) in the debug build's pseudo-locales, as
 * PseudoLocaleTest checks the screens: it passes the accessibility checks; it is over the text's bottom right-hand
 * corner where the language is written from the right too, with west left of east and its buttons on the inner side;
 * the Swipe pad's strip shows its text whole there; and the switch on the Experimental page shows its text whole.
 */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class MovementPadOverTextPseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(compose)

    private val pad = hasTestTag(MOVEMENT_PAD_TAG)

    @Before
    fun enableChecks() = compose.enableAccessibilityChecksOfWhatShows()

    // FakeEngineRule puts the settings back
    @After
    fun reset() = compose.runOnIdle { HardwareKeyboard.attachedOverride = null }

    @Test
    fun thePadIsOverTheTextsRightCornerWithTheCompassAsOnAMap() {
        openTheGameScreen()
        // The Swipe pad a player has from the start
        val strip = hasText(string(R.string.movement_swipe)) and hasClickAction()
        waitFor(strip)
        assertOverTheTextsRightCorner()
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(string(R.string.movement_swipe))
        assertTrue("$locale: the strip is right of its buttons", bounds(strip).left >= bounds(key(R.string.movement_pad_to_left)).right)

        compose.runOnIdle { Settings.movementPadDesign.set(MovementPadDesign.CURRENT) }
        waitFor(key(R.string.movement_in))
        assertOverTheTextsRightCorner()
        compose.onRoot().tryPerformAccessibilityChecks()
        val west = bounds(key(R.string.movement_west))
        val east = bounds(key(R.string.movement_east))
        assertTrue("$locale: west $west is left of east $east", west.right <= east.left && west.top == east.top)
        assertTrue("$locale: the keys are right of their buttons", west.left >= bounds(key(R.string.movement_pad_hide)).right)
    }

    @Test
    fun theSwitchOnTheExperimentalPageShowsWhole() {
        activate(hasContentDescription(string(R.string.settings_title)))
        val page = hasText(string(R.string.settings_experimental_page)) and hasClickAction()
        compose.scrollSettingsHubTo(page)
        activate(page)
        waitFor(hasText(string(R.string.settings_movement_pad_side)))
        compose.onNode(hasText(string(R.string.settings_movement_pad_over_text)), useUnmergedTree = true).performScrollTo()
        compose.onRoot().tryPerformAccessibilityChecks()
        assertFits(string(R.string.settings_movement_pad_over_text))
        assertFits(string(R.string.settings_movement_pad_over_text_hint))
    }

    private fun openTheGameScreen() {
        compose.runOnIdle {
            HardwareKeyboard.attachedOverride = false
            Settings.movementPad.reset()
            Settings.movementPadOverText.set(true)
        }
        val session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(pad)
    }

    private fun assertOverTheTextsRightCorner() {
        compose.waitForIdle()
        val text = bounds(hasScrollToIndexAction())
        val over = bounds(pad)
        assertTrue("$locale: the pad $over is over the text $text", over.top >= text.top && over.bottom <= text.bottom && over.left >= text.left && over.right <= text.right)
        assertTrue("$locale: the pad $over is above the input line", over.bottom <= bounds(hasSetTextAction()).top)
        assertTrue("$locale: the pad $over keeps to the right of the text $text", text.right - over.right < over.left - text.left)
    }

    private fun assertFits(text: String) {
        val layouts = ArrayList<TextLayoutResult>()
        val node = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: throw AssertionError("$locale: \"$text\" is not shown")
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.singleOrNull() ?: throw AssertionError("$locale: no layout for \"$text\"")
        assertFalse("$locale: \"$text\" is cut short", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
        assertFalse("$locale: \"$text\" has more lines than it may show", layout.multiParagraph.didExceedMaxLines)
    }

    private fun key(@StringRes name: Int) = hasContentDescription(string(name)) and hasClickAction()

    private fun bounds(matcher: SemanticsMatcher) = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    companion object {
        private val GAME = Profile("Walk", "127.0.0.1", 4000, false, "", false)
        private const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        private const val TIMEOUT_MS = 240_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
