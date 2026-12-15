package org.mudlet.android.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.data.Settings.MovementPadDesign
import org.mudlet.android.engine.EngineService
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineMessages.appMap
import org.mudlet.android.ui.EngineMessages.exit
import org.mudlet.android.ui.EngineMessages.mapView
import org.mudlet.android.ui.EngineMessages.room
import org.mudlet.android.ui.game.HardwareKeyboard
import org.mudlet.android.ui.game.MOVEMENT_PAD_TAG

/**
 * A game's "Diagonal directions" (docs/architecture.md, "The movement pad") against a fake engine: a game has them
 * until the switch under the pad's designs turns them off for it, which is kept by the game's name; without them a
 * swipe near a diagonal walks the straight way nearest it, and no design draws, lists or has a TalkBack action for a
 * diagonal, the Room exits pad leaves the map's diagonal ways out and the Thumb pad's middle key a diagonal walked
 * last. Controls are found by the names TalkBack reads and pressed through their accessibility actions.
 */
@RunWith(AndroidJUnit4::class)
class MovementPadDiagonalsTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session

    private val pad = hasTestTag(MOVEMENT_PAD_TAG)
    private val strip get() = hasText(string(R.string.movement_swipe)) and hasClickAction()
    private val diagonals get() = hasText(string(R.string.movement_pad_diagonals)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState) and hasAnyAncestor(isDialog())

    @Before
    fun setUp() {
        // enableAccessibilityChecks() needs API 34: the API 36 emulator runs the checks, API 28 does not
        if (Build.VERSION.SDK_INT >= 34) compose.enableAccessibilityChecks()
        compose.runOnIdle {
            HardwareKeyboard.attachedOverride = false
            // The fake engine's rule turns the pad off for the tests that are not about it
            Settings.movementPad.reset()
        }
        // A new engine instance, so no map frame of an earlier test names the player's room
        val first = fake.engine.nextSession()
        fake.engine.instance = "fake-pad-diagonals-${System.nanoTime()}"
        first.close()
    }

    // FakeEngineRule puts the settings back, and forgets every game's diagonals as the next test starts
    @After
    fun reset() = compose.runOnIdle { HardwareKeyboard.attachedOverride = null }

    @Test
    fun aGameHasTheDiagonalsUntilThePadsSwitchTurnsThemOffAndThenASwipeWalksTheStraightWayNearest() {
        openTheGame()
        waitFor(strip)
        assertEquals(KEYS.map { string(it) }.toSet(), actionLabels())
        swipe(dx = 40f, dy = -36f)
        assertEquals("with them, a swipe a little under north-east walks it", "ne", sent())

        activate(key(R.string.settings_movement_pad_design))
        waitFor(diagonals)
        compose.onNode(diagonals).performScrollTo().assertIsOn()
        checkAccessibility()
        activate(diagonals)
        compose.onNode(diagonals).assertIsOff()
        compose.runOnIdle { assertFalse("kept by the game's name, ignoring case", enginePrefs().getBoolean(STORED, true)) }
        // The list stays open for another choice; its button is Done, not a Cancel that would read as undoing the switch,
        // and leaves the design as it was and the switch as flipped
        compose.onNode(hasText(string(R.string.settings_choice_cancel))).assertDoesNotExist()
        closeDesigns()
        compose.runOnIdle { assertEquals(MovementPadDesign.SWIPE, Settings.movementPadDesign.value) }
        compose.runOnIdle { assertFalse(enginePrefs().getBoolean(STORED, true)) }
        activate(key(R.string.settings_movement_pad_design))
        waitFor(diagonals)
        compose.onNode(diagonals).performScrollTo().assertIsOff()
        closeDesigns()

        // TalkBack's actions here and the list below have north, east, south, west, up, down, in and out; the swipes the
        // first four
        assertEquals(STRAIGHT.map { string(it) }.toSet(), actionLabels())
        checkAccessibility()
        swipe(dx = 40f, dy = -36f)
        assertEquals("a little under north-east", "e", sent())
        swipe(dx = 36f, dy = -40f)
        assertEquals("a little over north-east", "n", sent())
        swipe(dx = -40f, dy = 36f)
        assertEquals("a little toward west from south-west", "w", sent())
        swipe(dx = -36f, dy = 40f)
        assertEquals("a little toward south from south-west", "s", sent())
        activate(strip)
        assertStraight { hasText(string(it)) and hasClickAction() }
        activate(hasText(string(R.string.movement_south)))
        assertEquals("s", sent())
        session.assertNoRequest("send", QUIET_MS)
    }

    @Test
    fun aGameStoredWithoutTheDiagonalsOpensWithoutThemInEveryDesign() {
        enginePrefs().edit(commit = true) { putBoolean(STORED, false) }
        openTheGame()
        design(MovementPadDesign.THUMB)
        waitFor(key(R.string.movement_pad_fold))
        assertStraight()
        design(MovementPadDesign.CURRENT)
        waitForNo(key(R.string.movement_pad_fold))
        compose.onNode(strip).assertDoesNotExist()
        assertStraight()

        // Room exits: the map's diagonal ways out are left out, and its button shows all eight
        design(MovementPadDesign.EXITS)
        session.send(appMap(FRAME_W, FRAME_H, view = mapView(FRAME_W, FRAME_H, player = 7)))
        val asked = session.receive("roomInfo")
        session.send(room(asked, 7, "Crossroads", steps = 0, exits = listOf(exit("ne", 8, "Oak"), exit("n", 9, "Square"))))
        val all = key(R.string.movement_exits_all_eight)
        waitFor(all)
        waitFor(key(R.string.movement_north))
        for (name in KEYS - R.string.movement_north) compose.onNode(key(name)).assertDoesNotExist()
        checkAccessibility()
        activate(all)
        val roomOnly = key(R.string.movement_exits_room)
        waitFor(roomOnly)
        assertStraight()
        // Into a room whose only way out the map knows is a diagonal, all still shown: it has some way out still, so
        // all eight, not "no way out", and no button, which would change nothing
        session.send(appMap(FRAME_W, FRAME_H, view = mapView(FRAME_W, FRAME_H, player = 12)))
        session.send(room(session.receive("roomInfo"), 12, "Glade", steps = 0, exits = listOf(exit("sw", 13, "Brook"))))
        waitForNo(roomOnly)
        assertStraight()
        compose.onNode(hasText(string(R.string.movement_exits_none))).assertDoesNotExist()
        compose.onNode(all).assertDoesNotExist()
        activate(key(R.string.movement_west))
        assertEquals("w", sent())

        // The pad's switch shows it off, and turns them on again: nothing is kept then
        activate(key(R.string.settings_movement_pad_design))
        waitFor(diagonals)
        compose.onNode(diagonals).performScrollTo().assertIsOff()
        activate(diagonals)
        compose.onNode(diagonals).assertIsOn()
        compose.runOnIdle { assertFalse(enginePrefs().contains(STORED)) }
        closeDesigns()
        // All twelve, as all is still shown, and the button that shows the room's own way out, south-west, again
        for (name in KEYS) waitFor(key(name))
        activate(roomOnly)
        waitFor(key(R.string.movement_exits_all))
        waitForNo(key(R.string.movement_west))
        activate(key(R.string.movement_southwest))
        assertEquals("sw", sent())
    }

    @Test
    fun theThumbPadsMiddleKeyDoesNotWalkADiagonalAgainOnceTheyAreOff() {
        openTheGame()
        design(MovementPadDesign.THUMB)
        activate(key(R.string.movement_northeast))
        assertEquals("ne", sent())
        val again = hasContentDescription(string(R.string.movement_again, string(R.string.movement_northeast))) and hasClickAction()
        waitFor(again)

        activate(key(R.string.settings_movement_pad_design))
        waitFor(diagonals)
        activate(diagonals)
        closeDesigns()
        waitForNo(again)
        waitFor(hasContentDescription(string(R.string.movement_again_none)))
        compose.onNode(hasContentDescription(string(R.string.movement_again_none))).assertIsNotEnabled()
        checkAccessibility()
        session.assertNoRequest("send", QUIET_MS)
    }

    /** The pad's keys, as [shown] finds one by its name, are north, east, south, west, up, down, in and out, no diagonal. */
    private fun assertStraight(shown: (Int) -> SemanticsMatcher = ::key) {
        for (name in STRAIGHT) waitFor(shown(name))
        for (name in DIAGONAL_NAMES) compose.onNode(shown(name)).assertDoesNotExist()
        checkAccessibility()
    }

    /** Closes the list of designs the pad's button opened with Done, which leaves the design as it was. */
    private fun closeDesigns() {
        activate(hasText(string(R.string.movement_pad_designs_done)))
        waitForNo(isDialog())
    }

    private fun openTheGame() {
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        session.line(1, CONSOLE_LINE)
        waitFor(hasText(CONSOLE_LINE))
        waitFor(pad)
    }

    private fun design(design: MovementPadDesign) {
        compose.runOnIdle { Settings.movementPadDesign.set(design) }
        compose.waitForIdle()
        waitFor(pad)
    }

    /** A swipe across the strip from its middle, [dx] dp right and [dy] dp down. */
    private fun swipe(dx: Float, dy: Float) {
        val by = with(compose.density) { Offset(dx.dp.toPx(), dy.dp.toPx()) }
        compose.onNode(strip).performTouchInput { swipe(center, center + by) }
    }

    private fun actionLabels() = compose.onNode(strip).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }.toSet()

    private fun sent(): String = session.receive("send").getString("text")

    private fun enginePrefs() = compose.activity.getSharedPreferences(EngineService.PREFS, Context.MODE_PRIVATE)

    private fun checkAccessibility() = compose.onRoot().tryPerformAccessibilityChecks()

    private fun key(@StringRes name: Int) = hasContentDescription(string(name)) and hasClickAction()

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForNo(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on the whole screen. */
    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        checkAccessibility()
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        val GAME = Profile("Walk", "127.0.0.1", 4000, false, "", false)

        // A stored name (CLAUDE.md): the game's choice, by its name in lower case
        const val STORED = "movementPadDiagonals:walk"

        val KEYS = listOf(
            R.string.movement_north,
            R.string.movement_northeast,
            R.string.movement_east,
            R.string.movement_southeast,
            R.string.movement_south,
            R.string.movement_southwest,
            R.string.movement_west,
            R.string.movement_northwest,
            R.string.movement_up,
            R.string.movement_down,
            R.string.movement_in,
            R.string.movement_out,
        )
        val DIAGONAL_NAMES = setOf(R.string.movement_northeast, R.string.movement_southeast, R.string.movement_southwest, R.string.movement_northwest)
        val STRAIGHT = KEYS - DIAGONAL_NAMES

        const val CONSOLE_LINE = "You stand at a crossroads."
        const val FRAME_W = 200
        const val FRAME_H = 150

        const val WAIT_MS = 10_000L
        const val QUIET_MS = 500

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
