package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R

/**
 * The profile list's About button, an icon alone, with a mouse or a trackpad as on a Chromebook: resting on it shows
 * its label in a tooltip, which TalkBack skips as the button already says it, and leaving it or pressing it hides the
 * tooltip; a finger on it shows none.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class HoverTipTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(FakeEngineRule())
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private val label get() = string(R.string.about_title)
    private val button get() = hasContentDescription(label) and hasClickAction()

    @Before
    fun showTheProfileList() {
        compose.enableAccessibilityChecksOfWhatShows()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("\"$label\" is on the screen before the pointer is", tips().isEmpty())
    }

    @Test
    fun aMouseRestingOnTheButtonShowsItsLabelUntilItLeaves() {
        compose.onNode(button).performMouseInput { moveTo(center) }
        waitForTip()
        compose.onNode(hasText(label), useUnmergedTree = true).assert(isHidden)
        compose.onNode(button).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(label)))
        val roots = compose.onAllNodes(isRoot())
        for (i in roots.fetchSemanticsNodes().indices) roots[i].tryPerformAccessibilityChecks()

        compose.onNode(button).performMouseInput { moveTo(Offset(centerX, height * 4f)) }
        compose.waitUntil(WAIT_MS) { tips().isEmpty() }
    }

    @Test
    fun aPressHidesTheTip() {
        compose.onNode(button).performMouseInput { moveTo(center) }
        waitForTip()
        compose.onNode(button).performMouseInput { press() }
        compose.waitUntil(WAIT_MS) { tips().isEmpty() }
        // Released away from the button, which then does nothing
        compose.onNode(button).performMouseInput {
            moveTo(Offset(centerX, height * 4f))
            release()
        }
    }

    @Test
    fun aFingerShowsNoTip() {
        compose.onNode(button).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertTrue("a touch showed \"$label\"", tips().isEmpty())
        compose.onNode(button).performTouchInput { cancel() }
    }

    private val isHidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)

    private fun tips() = compose.onAllNodes(hasText(label), useUnmergedTree = true).fetchSemanticsNodes()

    private fun waitForTip() = compose.waitUntil(WAIT_MS) { tips().isNotEmpty() }

    private fun string(@StringRes id: Int) = compose.activity.getString(id)

    private companion object {
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
