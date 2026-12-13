package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.data.Settings.MovementPadDesign
import org.mudlet.android.protocol.LayoutMode
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineMessages.appMap
import org.mudlet.android.ui.EngineMessages.bar
import org.mudlet.android.ui.EngineMessages.button
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.game.HardwareKeyboard
import org.mudlet.android.ui.game.MOVEMENT_PAD_TAG

/**
 * The order TalkBack moves through the game screen in (docs/architecture.md, "On-device checklist"), against a fake
 * engine, over a screen with a mini console, a button bar and the map behind the text: the game title, then the rest
 * of the title bar, the console, the input line and its buttons, then the script windows, then the button bars, and
 * last the last announcement; with the map in front, the title bar, the map and the input line, and nothing the map
 * covers; with the map beside the text on a tablet, the whole game screen, then the map, then the last announcement;
 * and the movement pad over the text where the pad under the input line is read, after the input line.
 * The order is the one Compose hands TalkBack, each node's traversalBefore, not one worked out here.
 */
@RunWith(AndroidJUnit4::class)
class TalkBackOrderTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(TabletScreen { it.methodName == ::withTheMapBesideTheTextTheGameScreenThenTheMapThenTheLastAnnouncement.name })
        .around(compose)

    private lateinit var session: FakeEngine.Session

    @Before
    fun openTheGameScreen() {
        if (Build.VERSION.SDK_INT >= 34) compose.enableAccessibilityChecks()
        // Off by default; the first test reads past the map behind the text
        compose.runOnIdle { Settings.mapBehindText.set(true) }
        // A new engine instance, so no window or bar of an earlier test is left
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        session = fake.engine.nextSession()
        session.clear()
        session.line(1, CONSOLE_LINE)
        session.synced(1)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasText(CONSOLE_LINE))
        compose.runOnIdle { ScriptWindowsClient.layoutMode = LayoutMode.FITTED }
    }

    @After
    fun defaults() {
        compose.runOnIdle {
            ScriptWindowsClient.layoutMode = LayoutMode.AUTO
            Settings.mapBehindText.reset()
            Settings.movementPadOverText.reset()
            HardwareKeyboard.attachedOverride = null
        }
    }

    @Test
    fun theConsoleInputAndButtonsThenTheWindowsThenTheBarsThenTheLastAnnouncement() {
        showWindowAndBar()
        // Any size: the map behind the text fits whatever frame comes
        session.send(appMap(100, 100))
        session.announce(ANNOUNCEMENT, assertive = false)
        waitFor(hasText(WINDOW_ROW))
        waitFor(hasText("North") and hasClickAction())
        waitFor(hasContentDescription(ANNOUNCEMENT))
        compose.waitUntil(WAIT_MS) { EngineClient.front.appMap.map != null }
        compose.onRoot().tryPerformAccessibilityChecks()

        val reading = TalkBackReading(compose)
        val window = hasContentDescription(string(R.string.window_description, "chat"))
        val expected = listOf(
            "the game title" to hasTestTag(GAME_TITLE_TAG),
            "the title bar's Connect button" to (hasContentDescription(string(R.string.connection_connect_to, GAME.name)) and hasClickAction()),
            "the title bar's scripts button" to (hasContentDescription(string(R.string.scripts_open, GAME.name)) and hasClickAction()),
            "the title bar's map button" to (hasContentDescription(string(R.string.app_map_show)) and hasClickAction()),
            "the title bar's menu" to (hasContentDescription(string(R.string.game_menu)) and hasClickAction()),
            "the console" to hasText(CONSOLE_LINE),
            "the input line" to hasSetTextAction(),
            "its History button" to (hasContentDescription(string(R.string.history_open)) and hasClickAction()),
            "its Send button" to (hasContentDescription(string(R.string.input_send)) and hasClickAction()),
            "the mini console" to window,
            "the button bar" to hasContentDescription(string(R.string.bar_description, "Moves")),
            "the last announcement" to hasContentDescription(ANNOUNCEMENT),
        )
        val places = reading.assertInOrder(expected).toMap()

        // The map behind the text adds nothing between the console's lines and the input line
        val console = compose.onNode(hasScrollToIndexAction() and !hasAnyAncestor(window)).fetchSemanticsNode().id
        val beforeInput = reading.order.subList(places.getValue("the console"), places.getValue("the input line"))
        assertTrue("only the console's lines before the input line: ${reading.read}", beforeInput.all { console in reading.nodes.getValue(it).ancestorIds() })

        reading.assertEveryControlRead()
    }

    @Test
    fun theMovementPadAPlayerHasFromTheStartIsTheSwipePadReadAfterTheInputLineAndBeforeTheWindows() {
        // On, as it is from the start: the fake engine's rule turns it off for the tests that are not about it
        compose.runOnIdle {
            HardwareKeyboard.attachedOverride = false
            Settings.movementPad.reset()
        }
        showWindowAndBar()
        waitFor(hasText(WINDOW_ROW))
        waitFor(hasText("North") and hasClickAction())
        waitFor(hasTestTag(MOVEMENT_PAD_TAG))

        val reading = TalkBackReading(compose)

        fun key(@StringRes name: Int) = string(name) to (hasContentDescription(string(name)) and hasClickAction())
        val expected = listOf(
            "the input line's Send button" to (hasContentDescription(string(R.string.input_send)) and hasClickAction()),
            key(R.string.movement_pad_hide),
            key(R.string.settings_movement_pad_design),
            "the swipe strip" to (hasText(string(R.string.movement_swipe)) and hasClickAction()),
            "the mini console" to hasContentDescription(string(R.string.window_description, "chat")),
            "the button bar" to hasContentDescription(string(R.string.bar_description, "Moves")),
        )
        reading.assertInOrder(expected)
        reading.assertEveryControlRead()
    }

    @Test
    fun eachMovementPadDesignIsReadAfterTheInputLineItsButtonsTogetherAndItsKeysTogether() {
        compose.runOnIdle {
            HardwareKeyboard.attachedOverride = false
            Settings.movementPad.reset()
        }
        showWindowAndBar()
        waitFor(hasText(WINDOW_ROW))
        waitFor(hasText("North") and hasClickAction())

        fun key(@StringRes name: Int, vararg args: Any) = string(name, *args) to (hasContentDescription(string(name, *args)) and hasClickAction())
        val send = "the input line's Send button" to (hasContentDescription(string(R.string.input_send)) and hasClickAction())
        val windows = listOf(
            "the mini console" to hasContentDescription(string(R.string.window_description, "chat")),
            "the button bar" to hasContentDescription(string(R.string.bar_description, "Moves")),
        )
        // On the right, as by default: the buttons inside the keys, at the row's start, read first
        val designs = listOf(
            // The keys row by row, after the buttons at the row's end
            MovementPadDesign.CURRENT to listOf(
                key(R.string.movement_pad_hide),
                key(R.string.settings_movement_pad_design),
                key(R.string.movement_in),
                key(R.string.movement_northwest),
                key(R.string.movement_north),
                key(R.string.movement_northeast),
                key(R.string.movement_up),
                key(R.string.movement_west),
                key(R.string.movement_east),
                key(R.string.movement_out),
                key(R.string.movement_southwest),
                key(R.string.movement_south),
                key(R.string.movement_southeast),
                key(R.string.movement_down),
            ),
            MovementPadDesign.THUMB to listOf(
                key(R.string.movement_pad_fold),
                key(R.string.movement_pad_to_left),
                key(R.string.settings_movement_pad_design),
                key(R.string.movement_in),
                key(R.string.movement_northwest),
                key(R.string.movement_north),
                key(R.string.movement_northeast),
                key(R.string.movement_up),
                key(R.string.movement_west),
                string(R.string.movement_again_none) to hasContentDescription(string(R.string.movement_again_none)),
                key(R.string.movement_east),
                key(R.string.movement_out),
                key(R.string.movement_southwest),
                key(R.string.movement_south),
                key(R.string.movement_southeast),
                key(R.string.movement_down),
            ),
            MovementPadDesign.SWIPE to listOf(
                key(R.string.movement_pad_hide),
                key(R.string.settings_movement_pad_design),
                "the swipe strip" to (hasText(string(R.string.movement_swipe)) and hasClickAction()),
            ),
            // No map, so the twelve
            MovementPadDesign.EXITS to listOf(
                key(R.string.movement_pad_hide),
                key(R.string.settings_movement_pad_design),
                key(R.string.movement_in),
                key(R.string.movement_northwest),
                key(R.string.movement_north),
                key(R.string.movement_northeast),
                key(R.string.movement_up),
                key(R.string.movement_west),
                key(R.string.movement_east),
                key(R.string.movement_out),
                key(R.string.movement_southwest),
                key(R.string.movement_south),
                key(R.string.movement_southeast),
                key(R.string.movement_down),
            ),
        )
        for ((design, pad) in designs) {
            compose.runOnIdle { Settings.movementPadDesign.set(design) }
            waitFor(pad.last().second)
            compose.onRoot().tryPerformAccessibilityChecks()
            val reading = TalkBackReading(compose)
            reading.assertInOrder(listOf(send) + pad + windows)
            reading.assertEveryControlRead()
        }
    }

    @Test
    fun thePadOverTheTextIsReadWhereThePadUnderTheInputLineIsItsButtonsTogetherAndItsKeysTogether() {
        compose.runOnIdle {
            HardwareKeyboard.attachedOverride = false
            Settings.movementPad.reset()
            Settings.movementPadDesign.set(MovementPadDesign.CURRENT)
            Settings.movementPadOverText.set(true)
        }
        showWindowAndBar()
        waitFor(hasText(WINDOW_ROW))
        waitFor(hasText("North") and hasClickAction())
        waitFor(hasTestTag(MOVEMENT_PAD_TAG))
        compose.onRoot().tryPerformAccessibilityChecks()

        fun key(@StringRes name: Int) = string(name) to (hasContentDescription(string(name)) and hasClickAction())
        // Over the text, in its right-hand corner: the buttons, on the inner side, then the keys row by row
        val expected = listOf(
            "the console" to hasText(CONSOLE_LINE),
            "the input line" to hasSetTextAction(),
            "the input line's Send button" to (hasContentDescription(string(R.string.input_send)) and hasClickAction()),
            key(R.string.movement_pad_hide),
            key(R.string.movement_pad_to_left),
            key(R.string.settings_movement_pad_design),
            key(R.string.movement_in),
            key(R.string.movement_northwest),
            key(R.string.movement_north),
            key(R.string.movement_northeast),
            key(R.string.movement_up),
            key(R.string.movement_west),
            key(R.string.movement_east),
            key(R.string.movement_out),
            key(R.string.movement_southwest),
            key(R.string.movement_south),
            key(R.string.movement_southeast),
            key(R.string.movement_down),
            "the mini console" to hasContentDescription(string(R.string.window_description, "chat")),
            "the button bar" to hasContentDescription(string(R.string.bar_description, "Moves")),
        )
        val reading = TalkBackReading(compose)
        reading.assertInOrder(expected)
        reading.assertEveryControlRead()
    }

    @Test
    fun withTheMapInFrontTheTitleBarThenTheMapThenTheInputLine() {
        showWindowAndBar()
        waitFor(hasText(WINDOW_ROW))
        waitFor(hasText("North") and hasClickAction())
        activate(hasContentDescription(string(R.string.app_map_show)))
        val map = hasContentDescription(string(R.string.map_description)) or hasContentDescription(string(R.string.map_not_drawn))
        waitFor(map)
        compose.onRoot().tryPerformAccessibilityChecks()

        val reading = TalkBackReading(compose)
        val expected = listOf(
            "the game title" to hasTestTag(GAME_TITLE_TAG),
            "the title bar's map button" to (hasContentDescription(string(R.string.app_map_show)) and hasClickAction()),
            "the room search" to (hasSetTextAction() and hasText(string(R.string.app_map_search))),
            "the map" to map,
            "the input line" to (hasSetTextAction() and hasText(string(R.string.input_label))),
            "its History button" to (hasContentDescription(string(R.string.history_open)) and hasClickAction()),
            "its Send button" to (hasContentDescription(string(R.string.input_send)) and hasClickAction()),
        )
        reading.assertInOrder(expected)

        // Nothing the map covers is read, though the console's text shows faintly behind it
        val covered = listOf(
            "the console" to hasText(CONSOLE_LINE),
            "the mini console" to hasContentDescription(string(R.string.window_description, "chat")),
            "the button bar" to hasContentDescription(string(R.string.bar_description, "Moves")),
        )
        for ((name, matcher) in covered) {
            assertTrue("$name is not read: TalkBack reads ${reading.read}", compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty())
        }
        reading.assertEveryControlRead()
    }

    @Test
    fun withTheMapBesideTheTextTheGameScreenThenTheMapThenTheLastAnnouncement() {
        showWindowAndBar()
        session.announce(ANNOUNCEMENT, assertive = false)
        waitFor(hasText(WINDOW_ROW))
        waitFor(hasText("North") and hasClickAction())
        waitFor(hasContentDescription(ANNOUNCEMENT))
        val map = hasContentDescription(string(R.string.map_description)) or hasContentDescription(string(R.string.map_not_drawn))
        waitFor(map)
        compose.onRoot().tryPerformAccessibilityChecks()

        val reading = TalkBackReading(compose)
        val expected = listOf(
            "the game title" to hasTestTag(GAME_TITLE_TAG),
            "the title bar's map button" to (hasContentDescription(string(R.string.app_map_show)) and hasClickAction()),
            "the console" to hasText(CONSOLE_LINE),
            "the input line" to (hasSetTextAction() and hasText(string(R.string.input_label))),
            "its Send button" to (hasContentDescription(string(R.string.input_send)) and hasClickAction()),
            "the mini console" to hasContentDescription(string(R.string.window_description, "chat")),
            "the button bar" to hasContentDescription(string(R.string.bar_description, "Moves")),
            "the room search" to (hasSetTextAction() and hasText(string(R.string.app_map_search))),
            "the map" to map,
            "the last announcement" to hasContentDescription(ANNOUNCEMENT),
        )
        reading.assertInOrder(expected)
        reading.assertEveryControlRead()
    }

    @Test
    fun aDockedMapsPageReadsItsSearchAndButtonsThenTheMapTheyAreOver() {
        session.mainArea(800, 600, 100, 40, 0, 0, 800, 600)
        // The starter UI's mapper, a page of the pane: its controls over the map, read as the app's own map reads them
        session.windows(listOf(FakeEngine.window("mapper", kind = "mapper", w = 120, h = 200).put("inDock", true)), full = true)
        val tab = hasText(string(R.string.map_title)) and hasClickAction()
        waitFor(tab)
        activate(tab)
        val map = hasContentDescription(string(R.string.map_description)) or hasContentDescription(string(R.string.map_not_drawn))
        waitFor(map)
        compose.onRoot().tryPerformAccessibilityChecks()

        val reading = TalkBackReading(compose)
        val expected = listOf(
            "the room search" to (hasSetTextAction() and hasText(string(R.string.app_map_search))),
            "the zoom out button" to (hasContentDescription(string(R.string.map_zoom_out)) and hasClickAction()),
            "the zoom in button" to (hasContentDescription(string(R.string.map_zoom_in)) and hasClickAction()),
            "the switch to editing" to (hasContentDescription(string(R.string.map_edit)) and hasClickAction()),
            "the map" to map,
        )
        reading.assertInOrder(expected)
        reading.assertEveryControlRead()
    }

    // The chat is the top right quarter of Mudlet's 800 by 600 main window; a bar above the console
    private fun showWindowAndBar() {
        session.mainArea(800, 600, 100, 40, 0, 0, 800, 600)
        session.windows(listOf(FakeEngine.window("chat", x = 400, y = 0, w = 400, h = 300, columns = 50)), full = true)
        session.windowText("chat", listOf(WINDOW_ROW))
        session.buttonBars(bar(1, "Moves", "top", listOf(button(10, "North"))))
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on the whole screen. */
    private fun activate(label: SemanticsMatcher) {
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)

        const val INSTANCE = "fake-talkback"
        const val CONSOLE_LINE = "the main console"
        const val WINDOW_ROW = "hello from chat"
        const val ANNOUNCEMENT = "You are hungry."

        const val WAIT_MS = 10_000L
        const val TIMEOUT_MS = 240_000L
    }
}
