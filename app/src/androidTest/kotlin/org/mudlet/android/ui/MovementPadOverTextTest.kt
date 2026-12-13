package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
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
import org.mudlet.android.data.Settings.MovementPadDesign
import org.mudlet.android.data.Settings.MovementPadSide
import org.mudlet.android.protocol.LayoutMode
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineMessages.bar
import org.mudlet.android.ui.EngineMessages.button
import org.mudlet.android.ui.game.Announcer
import org.mudlet.android.ui.game.HardwareKeyboard
import org.mudlet.android.ui.game.MOVEMENT_PAD_TAG

/**
 * The movement pad over the game's text (docs/architecture.md, "The movement pad over the text") against a fake engine:
 * with the setting the text takes the height of the band the pad had under the input line, and the pad is drawn over
 * its bottom corner, clear of the input line and of the jump to the newest line; at rest the console's background shows
 * through it, read off the screen over black and then white, and a finger on it or TalkBack makes it opaque; its button
 * moves it to the other corner. It is over the console alone, clear of a script's bottom bar, and keeps the Thumb pad's
 * last walk as the map in front sends it under the input line and back, and the Classic pad its open list of designs.
 */
@RunWith(AndroidJUnit4::class)
class MovementPadOverTextTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session

    private val pad = hasTestTag(MOVEMENT_PAD_TAG)
    private val console = hasScrollToIndexAction()

    // The input line, not the room search the map in front has
    private val input by lazy { hasSetTextAction() and hasText(string(R.string.input_label)) }

    @Before
    fun openTheGameScreen() {
        compose.enableAccessibilityChecksOfWhatShows()
        compose.runOnIdle {
            HardwareKeyboard.attachedOverride = false
            // TalkBack's question would show over the game once a test turns touch exploration on
            Settings.screenReaderOffered.set(true)
            // The fake engine's rule turns the pad off for the tests that are not about it, and puts these back
            Settings.movementPad.reset()
            Settings.movementPadDesign.set(MovementPadDesign.CURRENT)
        }
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        session.line(1, CONSOLE_LINE)
        waitFor(hasText(CONSOLE_LINE))
        waitFor(pad)
    }

    @After
    fun reset() = compose.runOnIdle {
        HardwareKeyboard.attachedOverride = null
        Announcer.touchExplorationOverride = null
        ScriptWindowsClient.layoutMode = LayoutMode.AUTO
        Settings.screenReaderOffered.reset()
    }

    @Test
    fun theTextTakesTheBandsHeightAndThePadIsDrawnOverItsCorner() {
        val docked = bounds(pad)
        val textBefore = bounds(console)
        assertTrue("without the setting the pad $docked is under the input line ${bounds(input)}", docked.top >= bounds(input).bottom)

        overText()
        val text = bounds(console)
        val over = bounds(pad)
        assertEquals("the text $textBefore, then $text, grows by the band's height ${docked.height}", docked.height, text.height - textBefore.height, PX)
        assertTrue("the pad $over is over the text $text", over.top >= text.top && over.bottom <= text.bottom && over.left >= text.left && over.right <= text.right)
        assertTrue("the pad $over is above the input line ${bounds(input)}", over.bottom <= bounds(input).top)
        assertTrue("the pad $over keeps to the right, as by default, of the text $text", text.right - over.right < over.left - text.left)
        compose.onRoot().tryPerformAccessibilityChecks()

        val jump = compose.scrollBackForJump(session, console)
        val button = bounds(jump)
        assertTrue("the jump to the newest line $button is clear of the pad ${bounds(pad)}", !button.overlaps(bounds(pad)))
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun itIsOverTheConsoleAloneNotTheScriptsBottomBar() {
        // Fitted, as a phone's automatic layout may leave a script's bars out; many buttons, so the bar reaches across the
        // pad's corner
        compose.runOnIdle { ScriptWindowsClient.layoutMode = LayoutMode.FITTED }
        session.buttonBars(bar(1, "Moves", "bottom", (1..BAR_BUTTONS).map { button(it, "Gate $it") }))
        val last = hasText("Gate $BAR_BUTTONS") and hasClickAction()
        waitFor(last)
        overText()
        val over = bounds(pad)
        val text = bounds(console)
        assertTrue("the pad $over is over the console $text", over.bottom <= text.bottom && over.right <= text.right)
        for (n in 1..BAR_BUTTONS) {
            val button = bounds(hasText("Gate $n") and hasClickAction())
            assertTrue("the pad $over is clear of the bar's button $n at $button", !button.overlaps(over))
        }
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun theThumbPadsLastWalkStaysAsTheMapComesInFrontAndGoes() {
        compose.runOnIdle { Settings.movementPadDesign.set(MovementPadDesign.THUMB) }
        overText()
        activate(key(R.string.movement_east))
        assertEquals("e", session.receive("send").getString("text"))
        val again = key(R.string.movement_again, string(R.string.movement_east))
        waitFor(again)

        activate(hasContentDescription(string(R.string.app_map_show)))
        compose.waitUntil(WAIT_MS) { bounds(pad).top >= bounds(input).bottom }
        compose.onNode(again).assertExists()
        activate(hasContentDescription(string(R.string.app_map_show)))
        compose.waitUntil(WAIT_MS) { bounds(pad).bottom <= bounds(input).top }
        compose.onNode(again).assertExists()
    }

    @Test
    fun theClassicPadsListOfDesignsStaysOpenAsThePadMoves() {
        overText()
        activate(key(R.string.settings_movement_pad_design))
        val list = hasText(string(R.string.settings_movement_pad_swipe)) and isSelectable()
        waitFor(list)
        compose.runOnIdle { Settings.movementPadOverText.set(false) }
        compose.waitUntil(WAIT_MS) { bounds(pad).top >= bounds(input).bottom }
        compose.onNode(list).assertExists()
    }

    @Test
    fun atRestTheTextShowsThroughAndAFingerOnItMakesItOpaque() {
        overText()
        val atRest = colourDistance(gapOver(BLACK), gapOver(WHITE))
        assertTrue("at rest the console's background does not show through the pad: $atRest", atRest > SHOWS_THROUGH)
        assertTrue("at rest the pad's fill is all but gone: $atRest", atRest < FILL_SHOWS)

        compose.onNode(key(R.string.movement_east)).performTouchInput { down(center) }
        assertOpaque("with a finger on a key")
        // Cancelled, the press walks nowhere
        compose.onNode(key(R.string.movement_east)).performTouchInput { cancel() }
        // A tap on a key over the text walks, and once it is done the text shows through again
        compose.onNode(key(R.string.movement_east)).performTouchInput { click(center) }
        assertEquals("e", session.receive("send").getString("text"))
        val again = colourDistance(gapOver(BLACK), gapOver(WHITE))
        assertTrue("once the finger is off the console's background does not show through again: $again", again > SHOWS_THROUGH)
    }

    @Test
    fun itIsOpaqueWhileTalkBackIsOn() {
        compose.runOnIdle { Announcer.touchExplorationOverride = true }
        overText()
        assertOpaque("while TalkBack is on")
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun itsButtonMovesItToTheOtherCornerAndBack() {
        overText()
        activate(key(R.string.movement_pad_to_left))
        compose.runOnIdle { assertEquals(MovementPadSide.LEFT, Settings.movementPadSide.value) }
        compose.waitUntil(WAIT_MS) { bounds(pad).left - bounds(console).left < bounds(console).right - bounds(pad).right }
        assertTrue("west ${bounds(key(R.string.movement_west))} is left of east", bounds(key(R.string.movement_west)).right <= bounds(key(R.string.movement_east)).left)

        activate(key(R.string.movement_pad_to_right))
        compose.runOnIdle { assertEquals(MovementPadSide.RIGHT, Settings.movementPadSide.value) }
        compose.waitUntil(WAIT_MS) { bounds(console).right - bounds(pad).right < bounds(pad).left - bounds(console).left }
    }

    private fun overText() {
        compose.runOnIdle { Settings.movementPadOverText.set(true) }
        compose.waitUntil(WAIT_MS) { bounds(pad).bottom <= bounds(input).top }
        compose.waitForIdle()
    }

    private fun assertOpaque(state: String) {
        val distance = colourDistance(gapOver(BLACK), gapOver(WHITE))
        assertTrue("$state the console's background shows through the pad: $distance", distance <= JUMP_OPAQUE)
    }

    /**
     * The colour of the Classic pad's middle gap, where nothing is drawn on its fill, once the engine has made the
     * console's background [background] (`#rrggbb`): read until the console's top corner, clear of the pad, shows that
     * background and two reads in a row agree at the gap, as a fade may still be moving.
     */
    private fun gapOver(background: String): Color {
        session.status("consoleColors", "#c0c0c0 $background")
        val shown = Color(android.graphics.Color.parseColor(background))
        var last: Color? = null
        var settled: Color? = null
        try {
            compose.waitUntil(WAIT_MS) {
                val west = bounds(key(R.string.movement_west))
                val east = bounds(key(R.string.movement_east))
                val text = bounds(console)
                val image = compose.onRoot().captureToImage().toPixelMap()
                val gap = image[((west.right + east.left) / 2).toInt(), west.center.y.toInt()]
                val ready = image[text.right.toInt() - 2, text.top.toInt() + 2] == shown && gap == last
                last = gap
                if (ready) settled = gap
                ready
            }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("the pad over $background did not settle: its gap $last", e)
        }
        return checkNotNull(settled)
    }

    private fun key(@StringRes name: Int, vararg args: Any) = hasContentDescription(string(name, *args)) and hasClickAction()

    private fun bounds(matcher: SemanticsMatcher) = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on the whole screen. */
    private fun activate(label: SemanticsMatcher) {
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(label and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private companion object {
        val GAME = Profile("Walk", "127.0.0.1", 4000, false, "", false)
        const val CONSOLE_LINE = "You stand at a crossroads."
        const val BLACK = "#000000"
        const val WHITE = "#ffffff"
        const val BAR_BUTTONS = 12

        // At rest the fill lets 0.3 of the background through: one that lets through less than two thirds of that fails,
        // and so does one so faint that the pad hardly shows
        const val SHOWS_THROUGH = 0.2f
        const val FILL_SHOWS = 0.5f

        // Bounds in pixels round each on its own
        const val PX = 1f

        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
