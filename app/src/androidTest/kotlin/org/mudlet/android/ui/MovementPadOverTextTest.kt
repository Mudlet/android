package org.mudlet.android.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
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
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineMessages.bar
import org.mudlet.android.ui.EngineMessages.button
import org.mudlet.android.ui.game.Announcer
import org.mudlet.android.ui.game.HardwareKeyboard
import org.mudlet.android.ui.game.MOVEMENT_PAD_TAG
import org.mudlet.android.ui.game.PadPlaces

/**
 * The movement pad over the game's text (docs/architecture.md, "The movement pad over the text") against a fake engine:
 * it is there with nothing stored, and the Appearance page's switch sends it under the input line; with the setting the
 * text takes the height of the band the pad had under the input line, and the pad is drawn over its bottom corner, clear
 * of the input line and of the jump to the newest line; at rest more than two fifths of the console's background shows
 * through it, read off the screen over black and then white, and a finger on it or TalkBack makes it opaque. A drag on
 * its move button carries it anywhere over the text, where it stays across a restart, its list and TalkBack's actions
 * move it a step or to a corner and TalkBack says where, and it stays inside the console as a script's bar takes some of
 * it. It is over the console alone, clear of a script's bottom bar, and keeps the Thumb pad's last walk as the map in
 * front sends it under the input line and back, and the Classic pad its open list of designs.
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
        // A floating bar lies along the game area's bottom (ButtonBarLayout); many buttons, so it reaches across the pad's
        // corner
        session.buttonBars(bar(1, "Moves", "floating", (1..BAR_BUTTONS).map { button(100 + it, "Gate $it") }))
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
        assertTrue("at rest no more than $SHOWS_THROUGH of the console's background shows through the pad: $atRest", atRest > SHOWS_THROUGH)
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
    fun withNothingStoredItIsOverTheText() {
        assertTrue("under the input line as the test set it", bounds(pad).top >= bounds(input).bottom)
        // Read as the app starts with the switch never touched
        compose.runOnIdle {
            val prefs = compose.activity.getSharedPreferences("settings", Context.MODE_PRIVATE)
            prefs.edit(commit = true) { remove(STORED_OVER_TEXT) }
            Settings.movementPadOverText.load(prefs)
        }
        compose.waitUntil(WAIT_MS) { bounds(pad).bottom <= bounds(input).top }
        val over = bounds(pad)
        val text = bounds(console)
        assertTrue("the pad $over is in the text's bottom right corner $text", text.right - over.right < over.left - text.left && text.bottom - over.bottom < over.top - text.top)
    }

    @Test
    fun theAppearancePagesSwitchSendsItUnderTheInputLine() {
        overText()
        val row = hasText(string(R.string.settings_movement_pad_over_text)) and hasClickAction()
        compose.pickFromGameMenu(string(R.string.settings_title))
        val page = hasText(string(R.string.settings_appearance)) and hasClickAction()
        compose.scrollSettingsHubTo(page)
        activate(page)
        waitFor(row)
        compose.onNode(row).performScrollTo()
        compose.onNode(row).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        compose.onRoot().tryPerformAccessibilityChecks()
        activate(row)
        compose.onNode(row).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        compose.runOnIdle { assertEquals(false, Settings.movementPadOverText.value) }
        activate(hasContentDescription(string(R.string.navigate_back)))
        activate(hasContentDescription(string(R.string.navigate_back)))
        waitFor(hasText(CONSOLE_LINE))
        compose.waitUntil(WAIT_MS) { bounds(pad).top >= bounds(input).bottom }
    }

    @Test
    fun aDragOnItsMoveButtonCarriesItAnywhereOverTheText_whereItStaysAcrossARestart() {
        overText()
        val text = bounds(console)
        // Into the top left corner, past it; across the middle the keys go to the left edge, the thumb's
        drag(-text.width, -text.height)
        compose.waitUntil(WAIT_MS) { inTopLeftCorner() }
        compose.runOnIdle { assertEquals(MovementPadSide.LEFT, Settings.movementPadSide.value) }
        assertTrue("the keys ${bounds(key(R.string.movement_west))} are at the left edge, left of the buttons ${bounds(key(R.string.movement_pad_hide))}", bounds(key(R.string.movement_west)).right <= bounds(key(R.string.movement_pad_hide)).left)
        assertEquals(0f, storedPlace().first)
        assertEquals(0f, storedPlace().second)
        compose.onRoot().tryPerformAccessibilityChecks()

        // A short drag down and right from there moves it as far, or as far as the room the pad has, as on a narrow
        // phone where the Classic pad is nearly as wide as the text
        val before = bounds(pad)
        val margin = with(compose.density) { 8.dp.toPx() }
        val across = minOf(DRAG_PX, text.right - margin - before.right)
        val down = minOf(DRAG_PX, text.bottom - margin - before.bottom)
        assertTrue("the pad $before has room to move down in the text $text", down > DRAG_SLOP_PX)
        drag(DRAG_PX, DRAG_PX)
        compose.waitUntil(WAIT_MS) { bounds(pad).top > before.top }
        val after = bounds(pad)
        assertEquals("across, with room for $across", across, after.left - before.left, DRAG_SLOP_PX)
        assertEquals("down, with room for $down", down, after.top - before.top, DRAG_SLOP_PX)
        assertTrue("stored as a share of the room: ${storedPlace()}", storedPlace().second > 0f)

        // A new process reads it from the preferences
        drag(-text.width, -text.height)
        compose.waitUntil(WAIT_MS) { inTopLeftCorner() }
        compose.runOnIdle { PadPlaces.newSession() }
        compose.activityRule.scenario.recreate()
        waitFor(hasText(CONSOLE_LINE))
        waitFor(pad)
        compose.waitUntil(WAIT_MS) { inTopLeftCorner() }
    }

    @Test
    fun itsListAndTalkBacksActionsMoveItAStepOrToACorner_andTalkBackSaysWhere() {
        compose.runOnIdle { Announcer.touchExplorationOverride = true }
        overText()
        val labels = listOf(
            R.string.movement_pad_move_left,
            R.string.movement_pad_move_right,
            R.string.movement_pad_move_up,
            R.string.movement_pad_move_down,
            R.string.movement_pad_move_top_left,
            R.string.movement_pad_move_top_right,
            R.string.movement_pad_move_bottom_left,
            R.string.movement_pad_move_bottom_right,
        ).map { string(it) }
        assertEquals(labels, compose.onNode(move).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })

        moveBy(R.string.movement_pad_move_top_left)
        compose.waitUntil(WAIT_MS) { inTopLeftCorner() }
        assertSaid(0, 0)
        val corner = bounds(pad)
        moveBy(R.string.movement_pad_move_right)
        compose.waitUntil(WAIT_MS) { bounds(pad).left > corner.left }
        assertSaid(25, 0)
        moveBy(R.string.movement_pad_move_down)
        compose.waitUntil(WAIT_MS) { bounds(pad).top > corner.top }
        assertSaid(25, 25)
        moveBy(R.string.movement_pad_move_left)
        moveBy(R.string.movement_pad_move_left)
        assertSaid(0, 25)
        assertEquals("no further than the edge", corner.left, bounds(pad).left, PX)

        // The list a tap, Enter or TalkBack's double tap opens has the same moves
        activate(move)
        waitFor(hasText(string(R.string.movement_pad_move_bottom_right)) and hasClickAction())
        compose.onRoot().tryPerformAccessibilityChecks()
        activate(hasText(string(R.string.movement_pad_move_bottom_right)))
        compose.waitUntil(WAIT_MS) { bounds(console).right - bounds(pad).right < bounds(pad).left - bounds(console).left }
        assertSaid(100, 100)
        compose.runOnIdle { assertEquals(MovementPadSide.RIGHT, Settings.movementPadSide.value) }
    }

    @Test
    fun itStaysInsideTheConsoleAsAScriptsBarTakesTheTopOfIt_andClearOfTheJumpWhereverItIs() {
        overText()
        moveBy(R.string.movement_pad_move_top_left)
        compose.waitUntil(WAIT_MS) { inTopLeftCorner() }
        val before = bounds(console)
        session.buttonBars(bar(1, "Moves", "top", (1..BAR_BUTTONS).map { button(100 + it, "Gate $it") }))
        waitFor(hasText("Gate $BAR_BUTTONS") and hasClickAction())
        compose.waitUntil(WAIT_MS) { bounds(console).top > before.top }
        compose.waitUntil(WAIT_MS) { bounds(pad).top >= bounds(console).top }
        val over = bounds(pad)
        val text = bounds(console)
        assertTrue("the pad $over is inside the console $text", over.top >= text.top && over.bottom <= text.bottom && over.left >= text.left && over.right <= text.right)
        for (n in 1..BAR_BUTTONS) {
            val button = bounds(hasText("Gate $n") and hasClickAction())
            assertTrue("the pad $over is clear of the bar's button $n at $button", !button.overlaps(over))
        }

        // Along the bottom under the jump to the newest line, which rises above it
        moveBy(R.string.movement_pad_move_bottom_left)
        moveBy(R.string.movement_pad_move_right)
        moveBy(R.string.movement_pad_move_right)
        moveBy(R.string.movement_pad_move_right)
        val jump = compose.scrollBackForJump(session, console)
        compose.waitUntil(WAIT_MS) { !bounds(jump).overlaps(bounds(pad)) }
        assertTrue("the jump ${bounds(jump)} is inside the console ${bounds(console)}", bounds(jump).top >= bounds(console).top)
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    private fun overText() {
        compose.runOnIdle { Settings.movementPadOverText.set(true) }
        compose.waitUntil(WAIT_MS) { bounds(pad).bottom <= bounds(input).top }
        compose.waitForIdle()
    }

    private val move by lazy { key(R.string.movement_pad_move) }

    /** A finger's drag on the move button, [dx] and [dy] pixels, in steps as a finger moves. */
    private fun drag(dx: Float, dy: Float) {
        compose.onNode(move).performTouchInput {
            down(center)
            repeat(DRAG_STEPS) { moveBy(Offset(dx / DRAG_STEPS, dy / DRAG_STEPS)) }
            up()
        }
        compose.waitForIdle()
    }

    /** TalkBack's action [label] on the move button. */
    private fun moveBy(@StringRes label: Int) {
        val name = string(label)
        val action = compose.onNode(move).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == name }
        compose.runOnIdle { action.action() }
        compose.waitForIdle()
    }

    private fun assertSaid(across: Int, down: Int) {
        val said = compose.runOnIdle { Announcer.current?.text.orEmpty() }
        val expected = string(R.string.movement_pad_moved, across, down)
        assertTrue("TalkBack says \"$said\", not \"$expected\"", said.endsWith(expected))
    }

    // The pad's margin from the console's edges, and a pixel for rounding
    private fun inTopLeftCorner(): Boolean {
        val over = bounds(pad)
        val text = bounds(console)
        val margin = with(compose.density) { 8.dp.toPx() } + PX
        return over.left - text.left <= margin && over.top - text.top <= margin
    }

    private fun storedPlace(): Pair<Float, Float> {
        val prefs = compose.activity.getSharedPreferences("ui", Context.MODE_PRIVATE)
        return prefs.getFloat(STORED_X, -1f) to prefs.getFloat(STORED_Y, -1f)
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

        // At rest the fill lets 0.45 of the background through: one that lets through no more than 0.4 fails, and so does
        // one so faint that the pad hardly shows
        const val SHOWS_THROUGH = 0.4f
        const val FILL_SHOWS = 0.5f

        // The stored names of the switch and of where the player put the pad: players' apps have them
        const val STORED_OVER_TEXT = "movementPadOverText"
        const val STORED_X = "movementPadOverTextX"
        const val STORED_Y = "movementPadOverTextY"

        // A drag in steps, as a finger's; the touch slop the first step crosses before the drag moves the pad
        const val DRAG_STEPS = 20
        const val DRAG_PX = 200f
        const val DRAG_SLOP_PX = 40f

        // Bounds in pixels round each on its own
        const val PX = 1f

        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
