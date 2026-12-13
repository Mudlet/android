package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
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
import org.mudlet.android.ui.game.Announcer
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.theme.mudletColorScheme
import kotlin.math.roundToInt

/**
 * The button back to the newest line, shown while the player is scrolled back: at rest the console's background shows
 * through its fill, though not through the plate its label sits on, whose contrast with the label is at least WCAG's 4.5:1;
 * pressed, under a mouse, or while TalkBack is on, it does not show through at all. Its label is read once. Each is
 * read off the screen over a black background, then a white one.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class JumpToNewestTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session

    private val console = hasScrollToIndexAction()

    @Before
    fun openTheGameScreen() {
        compose.enableAccessibilityChecksOfWhatShows()
        // TalkBack's question would show over the game once a test turns touch exploration on
        compose.runOnIdle { Settings.screenReaderOffered.set(true) }
        session = fake.engine.nextSession()
        // EngineClient lives as long as the process, so an earlier test's lines would still be there
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(compose.activity.getString(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
    }

    // The Announcer and the settings live as long as the process
    @After
    fun reset() = compose.runOnIdle {
        Announcer.touchExplorationOverride = null
        Settings.screenReaderOffered.reset()
    }

    @Test
    fun theGameShowsThroughItAtRest() {
        val jump = scrollBack()
        assertEquals("TalkBack reads the label once", listOf(compose.jumpLabel()), compose.onNode(jump).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
        compose.onRoot().tryPerformAccessibilityChecks()

        val black = compose.jumpOver(session, console, jump, BLACK).spot
        val white = compose.jumpOver(session, console, jump, WHITE).spot
        val distance = colourDistance(black, white)
        assertTrue("at rest the console's background does not show through the button: $black over black, $white over white", distance > SHOWS_THROUGH)
        assertTrue("at rest the button's fill is all but gone: $black over black, $white over white", distance < FILL_SHOWS)
    }

    @Test
    fun theLabelSitsOnAnOpaquePlateAtRest() {
        val jump = scrollBack()
        val black = compose.jumpOver(session, console, jump, BLACK)
        val white = compose.jumpOver(session, console, jump, WHITE)
        assertTrue("at rest the console's background does not show through the button: ${black.spot} over black, ${white.spot} over white", colourDistance(black.spot, white.spot) > SHOWS_THROUGH)

        // Nowhere on the label's line, between or round its letters, does the console's background show through
        val label = compose.jumpLabelBounds(console)
        val xs = label.left.roundToInt() + 1 until label.right.roundToInt() - 1
        val ys = label.top.roundToInt() + 1 until label.bottom.roundToInt() - 1
        val through = ys.sumOf { y -> xs.count { x -> colourDistance(black.image[x, y], white.image[x, y]) > JUMP_OPAQUE } }
        assertEquals("the console's background shows through $through pixels of the label's ${xs.count() * ys.count()}", 0, through)

        // The label's ink, as JumpToNewest takes it from the theme, against what is round its letters at the corners of its
        // line, over each background
        val ink = compose.runOnIdle { mudletColorScheme(compose.activity, compose.darkTheme, Settings.wallpaperColours.value) }.onPrimaryContainer
        for ((name, shot) in listOf(BLACK to black, WHITE to white)) {
            for (x in listOf(xs.first, xs.last)) {
                for (y in listOf(ys.first, ys.last)) {
                    val ratio = contrast(ink, shot.image[x, y])
                    assertTrue("over $name the label's contrast at ($x, $y) is $ratio:1, ${shot.image[x, y]} round $ink", ratio >= WCAG_TEXT)
                }
            }
        }
    }

    @Test
    fun itIsOpaqueWhilePressed() {
        val jump = scrollBack()
        compose.onNode(jump).performTouchInput { down(center) }
        assertOpaque("pressed", jump)
        // Cancelled, the press does not jump
        compose.onNode(jump).performTouchInput { cancel() }
        compose.onNodeWithText("line 1").assertIsDisplayed()
    }

    @Test
    fun itIsOpaqueUnderAMouse() {
        val jump = scrollBack()
        compose.onNode(jump).performMouseInput { moveTo(center) }
        assertOpaque("under a mouse", jump)
    }

    @Test
    fun itIsOpaqueWhileTalkBackIsOn() {
        compose.runOnIdle { Announcer.touchExplorationOverride = true }
        val jump = scrollBack()
        assertOpaque("while TalkBack is on", jump)
        activate(jump)
        val any = hasText(compose.activity.getString(R.string.console_jump_to_bottom), substring = true)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(any).fetchSemanticsNodes().isEmpty() }
    }

    private fun assertOpaque(state: String, jump: SemanticsMatcher) {
        val black = compose.jumpOver(session, console, jump, BLACK).spot
        val white = compose.jumpOver(session, console, jump, WHITE).spot
        assertTrue("$state the console's background shows through the button: $black over black, $white over white", colourDistance(black, white) <= JUMP_OPAQUE)
    }

    private fun scrollBack() = compose.scrollBackForJump(session, console)

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun activate(label: SemanticsMatcher) {
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(label and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(label and hasClickAction()).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        val GAME = Profile("Jump", "127.0.0.1", 4000, false, "", false)
        const val BLACK = "#000000"
        const val WHITE = "#ffffff"

        // At rest the fill lets 0.4 of the background through: one that lets through less than half that fails, and so
        // does one so faint that the button hardly shows
        const val SHOWS_THROUGH = 0.2f
        const val FILL_SHOWS = 0.8f

        // WCAG's least contrast for normal text
        const val WCAG_TEXT = 4.5f
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
