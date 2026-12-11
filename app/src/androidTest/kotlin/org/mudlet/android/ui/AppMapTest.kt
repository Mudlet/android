package org.mudlet.android.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.BackEventCompat
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.MapFileStaging
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.LayoutMode
import org.mudlet.android.protocol.MapBehindText
import org.mudlet.android.protocol.POINTER_LEFT
import org.mudlet.android.protocol.Profile
import org.mudlet.android.protocol.TextBehindMap
import org.mudlet.android.ui.EngineMessages.appMap
import org.mudlet.android.ui.EngineMessages.areas
import org.mudlet.android.ui.EngineMessages.mapView
import org.mudlet.android.ui.EngineMessages.room
import org.mudlet.android.ui.EngineMessages.rooms
import org.mudlet.android.ui.game.Announcer
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The app's own map (docs/architecture.md, "The map behind the text"), against a fake engine: asked for at the
 * console's size and drawn faintly behind its text, which TalkBack reads and touches reach as before; not drawn there
 * with the setting off, and let go while a script's mapper window shows the map; brought to the front by the title bar's
 * button, with the frame the engine drew last and without letting go of the map, over the input line and the quick bar,
 * where a tap selects, a double tap walks, a drag moves it, the buttons zoom and TalkBack's actions do the same, and
 * Back sends it back, following the player again; the bar under it that shows another area or
 * level; the room search, whose results say how many, filter by area, centre the map on a room and walk there; the
 * download of the map the game offers; and loading and saving the map as a file.
 */
@RunWith(AndroidJUnit4::class)
class AppMapTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session

    private val console = hasScrollToIndexAction()

    // The title bar's map button, once the activity's strings can be read
    private lateinit var button: SemanticsMatcher

    @Before
    fun openTheGameScreen() {
        if (Build.VERSION.SDK_INT >= 34) compose.enableAccessibilityChecks()
        // Off by default, and most of these tests are of the map behind the text
        compose.runOnIdle { Settings.mapBehindText.set(true) }
        button = hasContentDescription(string(R.string.app_map_show)) and hasClickAction()
        // A new engine instance for each test, so no map of an earlier test is left
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        session = fake.engine.nextSession()
        session.clear()
        session.line(1, "the main console")
        session.synced(1)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("the main console")).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { ScriptWindowsClient.layoutMode = LayoutMode.FITTED }
        session.mainArea(800, 600, 100, 40, 0, 0, 800, 600)
    }

    @After
    fun defaults() {
        compose.runOnIdle {
            ScriptWindowsClient.layoutMode = LayoutMode.AUTO
            Settings.mapBehindText.reset()
        }
    }

    @Test
    fun theMapIsDrawnFaintlyBehindTheTextWhichTalkBackAndTouchesStillReach() {
        // The first ask may come before the game screen's openProfile, which the test reads past
        val size = lastRequest("setAppMapSize", readPast = true)
        val bounds = bounds(console)
        val density = compose.density.density
        // The console's size in dp, drawn as sharp as the screen
        assertEquals("w of $size", bounds.width / density, size.getInt("w").toFloat(), 1f)
        assertEquals("h of $size", bounds.height / density, size.getInt("h").toFloat(), 1f)
        assertEquals(density.toDouble().coerceIn(1.0, 4.0), size.getDouble("scale"), 0.01)
        assertBackground(Color.Black)

        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        // White rooms behind the default grey on black, as faint as keeps it readable: about 30% of white
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - 0.3f) < 0.03f }
        val pixel = backgroundPixel()
        assertTrue("the map is grey behind the text: $pixel", abs(pixel.green - pixel.red) < 0.02f && abs(pixel.blue - pixel.red) < 0.02f)

        // Not read, and the console's text is, as before
        assertTrue(compose.onAllNodes(hasContentDescription(string(R.string.map_description)), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription(string(R.string.map_not_drawn)), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        compose.onNode(hasText("the main console")).assertIsDisplayed()
        checkAccessibility()
        // A tap on the console is the console's, not the map's
        compose.onNode(console).performTouchInput { click(center) }
        noRequest("appMapPointer")
    }

    @Test
    fun noMapIsDrawnBehindTheTextWhenTheSettingIsOffOrAScriptsMapperShowsIt() {
        val size = lastRequest("setAppMapSize", readPast = true)
        assertTrue("asked for at $size", size.getInt("w") > 0)
        compose.runOnIdle { Settings.mapBehindText.set(false) }
        // Not drawn, but still asked for: the map in front has the engine's last frame the moment it opens
        noRequest("setAppMapSize")
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        waitFor("the frame comes") { EngineClient.front.appMap.map != null }
        assertBackground(Color.Black)

        // On again, the frame that came meanwhile is drawn, and no other asked for
        compose.runOnIdle { Settings.mapBehindText.set(true) }
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - 0.3f) < 0.03f }
        noRequest("setAppMapSize")

        // A Geyser.Mapper shows the map: one map on the screen
        val mapper = FakeEngine.window("mapper", kind = "mapper", x = 400, y = 0, w = 400, h = 300)
        session.windows(listOf(mapper), full = true)
        assertNone(lastRequest("setAppMapSize"))
        // Hidden by its script, the map goes back behind the text
        session.windows(listOf(FakeEngine.window("mapper", kind = "mapper", x = 400, y = 0, w = 400, h = 300).put("shown", false)), full = true)
        assertTrue(lastRequest("setAppMapSize").getInt("w") > 0)
    }

    @Test
    fun aMapperWindowThatIsOnlyATabLeavesTheMapBehindTheTextUntilItsPageIsOpen() {
        assertTrue(lastRequest("setAppMapSize", readPast = true).getInt("w") > 0)
        // The starter UI's map beside the text: in the stacked layout a page, of which only its tab is on the screen
        compose.runOnIdle { ScriptWindowsClient.layoutMode = LayoutMode.STACKED }
        session.mainArea(1000, 500, 100, 25, 100, 50, 800, 400)
        session.windows(listOf(FakeEngine.window("mapper", kind = "mapper", x = 900, y = 50, w = 100, h = 400)), full = true)
        val tab = hasText(string(R.string.map_title)) and hasClickAction()
        waitFor("the map's tab shows") { compose.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() }
        val size = lastRequest("setAppMapSize", "a mapper that is only a tab leaves the map behind the text")
        assertTrue("asked for at $size", size.getInt("w") > 0)
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - 0.3f) < 0.03f }

        // Its page open, the mapper's map is on the screen: one map
        activate(tab)
        assertNone(lastRequest("setAppMapSize", "the mapper's page open lets go of the map behind the text"))
        activate(tab)
        assertTrue(lastRequest("setAppMapSize", "the page closed, the map is behind the text again").getInt("w") > 0)
    }

    @Test
    fun theSettingsSwitchIsOffForAPlayerWhoNeverChoseAndTurnsTheMapBehindTheTextOnAndOff() {
        assertTrue(lastRequest("setAppMapSize", readPast = true).getInt("w") > 0)
        compose.pickFromGameMenu(string(R.string.settings_title))
        activate(hasText(string(R.string.settings_appearance)))
        val row = hasText(string(R.string.settings_map_behind_text)) and hasClickAction()
        compose.runOnIdle { Settings.mapBehindText.reset() }
        // The settings screen scrolls, and TalkBack scrolls to what it moves to
        compose.onNode(row).performScrollTo()
        compose.onNode(row).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        activate(row)
        compose.onNode(row).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        compose.runOnIdle { assertTrue(Settings.mapBehindText.value) }
        activate(row)
        compose.onNode(row).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        compose.runOnIdle { assertFalse(Settings.mapBehindText.value) }
        // Back on the game screen, past the settings, the map is asked for, for the map in front, and not drawn
        activate(hasContentDescription(string(R.string.navigate_back)))
        activate(hasContentDescription(string(R.string.navigate_back)))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("the main console")).fetchSemanticsNodes().isNotEmpty() }
        val size = lastRequest("setAppMapSize")
        assertTrue("asked for at $size", size.getInt("w") > 0)
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        waitFor("the frame comes") { EngineClient.front.appMap.map != null }
        assertBackground(Color.Black)
    }

    @Test
    fun theMapIsAsFaintAsTheConsolesColoursNeedAndNoneWhereTheyLeaveNoRoom() {
        val size = lastRequest("setAppMapSize", readPast = true)
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - 0.3f) < 0.03f }
        // Dimmer text, as a profile may set: a fainter map
        session.status("consoleColors", "#808080 #000000")
        val dim = MapBehindText.alpha(0x808080, 0x000000)
        assertTrue("fainter than 30%: $dim", dim > 0f && dim < 0.25f)
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - dim) < 0.03f }
        // Text too faint on its own background already: no map at all behind it
        session.status("consoleColors", "#000080 #000000")
        compose.waitUntil(WAIT_MS) { backgroundPixel() == Color.Black }
        noRequest("setAppMapSize")
    }

    @Test
    fun aDarkMapShowsMoreStronglyThanALightOne() {
        val size = lastRequest("setAppMapSize", readPast = true)
        // Mudlet's default room colour, DarkGreen, all over the frame: far darker than white, so as strong as it goes
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale"), colour = DARK_GREEN))
        val green = Color(DARK_GREEN).green
        val strong = MapBehindText.MAX_ALPHA * green
        assertTrue("stronger than white's 30%: $strong", strong > 0.3f * green + 0.05f)
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().green - strong) < 0.02f }
        // A white frame after it: as faint as white needs
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - MapBehindText.alpha(0xC0C0C0, 0x000000)) < 0.02f }
    }

    @Test
    fun theEngineIsAskedForTheMapAgainAtEachAttachAndAnEmptyFrameClearsIt() {
        val size = lastRequest("setAppMapSize", readPast = true)
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - 0.3f) < 0.03f }

        // The UI went and came back to the same engine, which forgot the size as the UI went: it is asked again
        session.close()
        session = fake.engine.nextSession()
        assertEquals(size.toString(), lastRequest("setAppMapSize", "the same engine is asked again when the UI comes back").toString())

        // Android restarted the engine: the new one draws nothing until asked, which the UI does without the player
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        session.close()
        session = fake.engine.nextSession()
        assertEquals(size.toString(), lastRequest("setAppMapSize", "a restarted engine is asked").toString())
        assertBackground(Color.Black)
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - 0.3f) < 0.03f }

        // Nothing to draw, as when the profile has no rooms: no map behind the text, nor in front
        session.send(JSONObject().put("t", "appMap").put("png", "").put("w", 0).put("h", 0).put("viewOnly", true))
        compose.waitUntil(WAIT_MS) { backgroundPixel() == Color.Black }
        activate(button)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasContentDescription(string(R.string.map_not_drawn))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theMapInfoIsReadAtTheTopOfTheMapInFrontAndNotShownBehindTheText() {
        val behind = lastRequest("setAppMapSize", readPast = true)
        val info = JSONObject("""{"lines":[{"text":"Great Hall / 7 (Castle)\n","bold":false,"italic":false,"color":"#ff0000"}],"bg":"#204060","bgAlpha":255}""")
        val shown = hasContentDescription(string(R.string.map_info, "Great Hall / 7 (Castle)"))
        session.send(appMap(behind.getInt("w"), behind.getInt("h"), scale = behind.getDouble("scale")).put("info", info))
        compose.waitUntil(WAIT_MS) { abs(backgroundPixel().red - 0.3f) < 0.03f }
        assertTrue("the map behind the text shows its info", compose.onAllNodes(shown, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())

        // In front the frame drawn behind the text shows at once, with its info, until the one at the new size comes
        activate(button)
        val size = lastRequest("setAppMapSize")
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")).put("info", info))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(shown).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(shown).assertIsDisplayed()
        val map = bounds(drawnMap())
        val box = bounds(shown)
        assertTrue("the info $box is not in the top half of the map $map", box.top >= map.top && box.bottom <= map.center.y && box.right <= map.right)
        // In the engine's colours: the box's above the text, and the part's somewhere in it
        val pixels = compose.onNode(shown).captureToImage().toPixelMap()
        val edge = pixels[pixels.width / 2, 2]
        assertTrue("the box is $edge", abs(edge.red - 0x20 / 255f) < 0.03f && abs(edge.green - 0x40 / 255f) < 0.03f && abs(edge.blue - 0x60 / 255f) < 0.03f)
        val inRed = (0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y].run { red > 0.8f && green < 0.3f && blue < 0.3f } } }
        assertTrue("none of the text is the part's red", inRed)
        checkAccessibility()
    }

    @Test
    fun theButtonBringsTheMapToTheFrontWhereATapSelectsADoubleTapWalksAndBackSendsItBack() {
        val behind = lastRequest("setAppMapSize", readPast = true)
        compose.onNode(button).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        assertTouchTarget(button)
        val (w, h) = openMap()
        compose.onNode(button).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        val map = drawnMap()
        compose.onNode(map).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(R.string.map_viewing)))
        // What the map covers is not read
        assertTrue(compose.onAllNodes(hasText("the main console")).fetchSemanticsNodes().isEmpty())
        checkAccessibility()

        val drawn = bounds(map)
        compose.onNode(map).performTouchInput { click(at(drawn, w, h, w * 0.25, h * 0.75)) }
        val press = request("appMapPointer", "a tap on the map in front is its press")
        assertEquals("press", press.getString("type"))
        assertEquals(POINTER_LEFT, press.getInt("button"))
        assertPoint(w * 0.25, h * 0.75, press)
        noRequest("mapPointer")

        compose.onNode(map).performTouchInput { doubleClick(at(drawn, w, h, w * 0.75, h * 0.25)) }
        assertEquals("press", request("appMapPointer", "a double tap on the map in front presses first").getString("type"))
        val walk = request("appMapPointer", "and then walks")
        assertEquals("doubleClick", walk.getString("type"))
        assertPoint(w * 0.75, h * 0.25, walk)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(map).fetchSemanticsNodes().isEmpty() }
        compose.onNode(button).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        compose.onNode(hasText("the main console")).assertIsDisplayed()
        // Behind the text again, at the console's size
        assertEquals(behind.toString(), lastRequest("setAppMapSize").toString())

        // The button sends it back too
        activate(button)
        drawnMap()
        assertEquals(w.toInt(), lastRequest("setAppMapSize").getInt("w"))
        activate(button)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(map).fetchSemanticsNodes().isEmpty() }
        compose.onNode(button).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        compose.onNode(hasText("the main console")).assertIsDisplayed()
        assertEquals(behind.toString(), lastRequest("setAppMapSize").toString())
    }

    @Test
    fun theMapComesToTheFrontWithTheFrameTheEngineDrewLastAndIsNotLetGoOnTheSwap() {
        val behind = lastRequest("setAppMapSize", readPast = true)
        val w = behind.getInt("w").toDouble()
        val h = behind.getInt("h").toDouble()
        session.send(appMap(behind.getInt("w"), behind.getInt("h"), scale = behind.getDouble("scale"), colour = android.graphics.Color.BLACK, rooms = DARK_GREEN))
        waitFor("the frame comes") { EngineClient.front.appMap.map != null }

        // With no word from the engine, the frame it drew for behind the text is in front, as large as it was and its
        // middle in the map's: its squares are a tenth of its narrow side across, with as much between them
        var before = session.received.size
        activate(button)
        val map = drawnMap()
        val side = min(w, h) / 10
        val row = side * (1.5 + 2 * ((h / 2 / side - 1.5) / 2).roundToInt())
        assertEquals("inside the first room of the row in the middle. ${screen()}", Color(DARK_GREEN), pixelOf(map, atRedrawn(bounds(map), w, h, side * (1 + ROOM_EDGE), row)))
        assertEquals("left of that room. ${screen()}", Color.Black, pixelOf(map, atRedrawn(bounds(map), w, h, side * (1 - ROOM_EDGE), row)))
        // At 0 by 0 the engine deletes its map and draws the next from nothing
        val front = lastRequest("setAppMapSize", "the map in front is asked for at its own size")
        assertEquals("only the size in front is asked for", listOf(front.toString()), mapSizesSince(before))
        assertTrue("asked for at $front", front.getInt("w") > 0 && front.getInt("h") < behind.getInt("h"))

        before = session.received.size
        activate(button)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(map).fetchSemanticsNodes().isEmpty() }
        lastRequest("setAppMapSize", "the map behind the text is asked for again")
        assertEquals("only the console's size is asked for", listOf(behind.toString()), mapSizesSince(before))
    }

    @Test
    fun theTextIsBehindTheMapFromTheMomentItComesToTheFront() {
        for (seq in 2L..LINES) session.line(seq, "M".repeat(LINE_LENGTH))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("M".repeat(LINE_LENGTH))).fetchSemanticsNodes().isNotEmpty() }
        val behind = lastRequest("setAppMapSize", readPast = true)
        session.send(appMap(behind.getInt("w"), behind.getInt("h"), scale = behind.getDouble("scale"), colour = android.graphics.Color.BLACK, rooms = DARK_GREEN))
        waitFor("the frame behind the text is cut out ahead of the swap") { EngineClient.front.appMap.overText != null }

        // With no word from the engine: the frame drawn for behind the text shows the text behind it
        activate(button)
        val map = drawnMap()
        val faintest = TextBehindMap.alpha(TextBehindMap.Ground(0x000000, listOf(DARK_GREEN and 0xFFFFFF)), 0xC0C0C0, 0x000000) * (0xC0 / 255f)
        waitFor("the text shows behind the map, no stronger than $faintest") {
            val greys = greys(map)
            greys.isNotEmpty() && greys.max() <= faintest + GREY_TOLERANCE
        }
    }

    @Test
    fun withTheKeyboardUpTheMapInFrontIsAskedForOnceAtTheSizeItHasWithTheKeyboardGone() {
        val input = hasSetTextAction() and hasText(string(R.string.input_label))
        withScreen { compose.onNode(input).performSemanticsAction(SemanticsActions.RequestFocus) }
        keyboardUp()
        assumeTrue("a keyboard on the screen", keyboardShown())
        val short = lastRequest("setAppMapSize", "the map behind the text is asked for above the keyboard", readPast = true)

        val before = session.received.size
        activate(button)
        waitFor("the map comes to the front") { compose.onAllNodes(mapShown()).fetchSemanticsNodes().isNotEmpty() }
        waitFor("the input line's keyboard goes") { !keyboardShown() }
        val front = lastRequest("setAppMapSize", "the map in front is asked for")
        compose.waitForIdle()
        // Not above the keyboard first and again as it goes, each of which the engine would draw
        assertEquals("asked for once", listOf(front.toString()), mapSizesSince(before))
        assertEquals("h of $front, the map's with the keyboard gone", bounds(mapShown()).height / compose.density.density, front.getInt("h").toFloat(), 1f)
        assertTrue("taller than above the keyboard, $short: $front", front.getInt("h") > short.getInt("h"))
    }

    // Each `setAppMapSize` the UI sent after the first [before] of what the test read from it
    private fun mapSizesSince(before: Int): List<String> = session.received.drop(before).filter { it.optString("t") == "setAppMapSize" }.map { it.toString() }

    @Test
    fun theMapInFrontLeavesTheInputLineToTypeInWithoutOpeningTheKeyboardAndItsFocusIsKept() {
        val input = hasSetTextAction() and hasText(string(R.string.input_label))
        val history = hasContentDescription(string(R.string.history_open)) and hasClickAction()

        // Without the focus: the swap opens no keyboard, and the line and History stay, read and reached, under the map
        activate(button)
        waitFor("the map comes to the front") { compose.onAllNodes(mapShown()).fetchSemanticsNodes().isNotEmpty() }
        assertUnderTheMap(input, history)
        assertNoKeyboardFor(STEADY_MS)
        checkAccessibility()
        // A tap on the line opens the keyboard, and what is typed is sent, with the map still in front
        compose.onNode(input).performTouchInput { click(center) }
        keyboardUp()
        compose.onNode(input).performTextInput("look")
        compose.onNode(input).performImeAction()
        assertEquals("look", request("send", "the line sends under the map in front").getString("text"))
        compose.onNode(button).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        assertUnderTheMap(input, history)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("the map goes back") { compose.onAllNodes(mapShown()).fetchSemanticsNodes().isEmpty() }

        // With the focus, the keyboard goes while the map is in front, and the line keeps the focus, so a hardware
        // keyboard types in it; Back gives the keyboard back
        withScreen { compose.onNode(input).performSemanticsAction(SemanticsActions.RequestFocus) }
        keyboardUp()
        activate(button)
        waitFor("the map comes to the front") { compose.onAllNodes(mapShown()).fetchSemanticsNodes().isNotEmpty() }
        waitFor("the input line's keyboard goes") { !keyboardShown() }
        compose.onNode(input).assertIsFocused()
        assertUnderTheMap(input, history)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("the map goes back") { compose.onAllNodes(mapShown()).fetchSemanticsNodes().isEmpty() }
        compose.onNode(input).assertIsFocused()
        keyboardUp()
    }

    @Test
    fun theTextShowsFaintlyBehindTheMapInFrontWhichTakesTheTapsAndNotWithTheSettingOff() {
        // Text all down the console, so some is behind the map below its search
        for (seq in 2L..LINES) session.line(seq, "M".repeat(LINE_LENGTH))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("M".repeat(LINE_LENGTH))).fetchSemanticsNodes().isNotEmpty() }
        val (w, h) = openMap(colour = android.graphics.Color.BLACK, rooms = DARK_GREEN)
        val map = drawnMap()
        // As faint as keeps the rooms at 3:1 against the default grey text: DarkGreen on black allows about a fifth
        val alpha = TextBehindMap.alpha(TextBehindMap.Ground(0x000000, listOf(DARK_GREEN and 0xFFFFFF)), 0xC0C0C0, 0x000000)
        assertTrue("some, and fainter than the map behind the text: $alpha", alpha > 0.1f && alpha < 0.3f)
        val faintest = alpha * (0xC0 / 255f)
        waitFor("the text shows behind the map, no stronger than $faintest") {
            val greys = greys(map)
            greys.isNotEmpty() && greys.max() <= faintest + GREY_TOLERANCE
        }
        // The rooms are drawn over it whole, and the console's text is not read
        val room = min(w, h) * 0.15
        assertEquals(Color(DARK_GREEN), pixelOf(map, at(bounds(map), w, h, room, room)))
        assertTrue(compose.onAllNodes(hasText("M".repeat(LINE_LENGTH))).fetchSemanticsNodes().isEmpty())
        checkAccessibility()
        // A tap is the map's, not the text's
        compose.onNode(map).performTouchInput { click(at(bounds(map), w, h, w * 0.5, h * 0.5)) }
        assertEquals("press", request("appMapPointer", "a tap on the map in front over the text is its press").getString("type"))
        // Swapped back, the text is in front again
        activate(button)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(map).fetchSemanticsNodes().isEmpty() }
        compose.onAllNodes(hasText("M".repeat(LINE_LENGTH)))[0].assertIsDisplayed()

        // With the setting off, the map in front covers the text: the frame is drawn as it came
        compose.runOnIdle { Settings.mapBehindText.set(false) }
        activate(button)
        drawnMap()
        compose.waitForIdle()
        assertTrue("no text behind the map", greys(map).isEmpty())
    }

    // The grey pixels of [map] as drawn on the screen, the text's, by their brightness: the frame is DarkGreen on black
    private fun greys(map: SemanticsMatcher): List<Float> {
        val image = compose.onNode(map).captureToImage().toPixelMap()
        val greys = ArrayList<Float>()
        for (y in 0 until image.height step 2) {
            for (x in 0 until image.width step 2) {
                val pixel = image[x, y]
                if (pixel.red > GREY_TOLERANCE && abs(pixel.green - pixel.red) < GREY_TOLERANCE && abs(pixel.blue - pixel.red) < GREY_TOLERANCE) greys.add(pixel.red)
            }
        }
        return greys
    }

    private fun pixelOf(map: SemanticsMatcher, at: Offset): Color {
        val image = compose.onNode(map).captureToImage().toPixelMap()
        return image[at.x.toInt(), at.y.toInt()]
    }

    // Under the map in front the [input] line and the [history] button are read and shown, and the map ends above the line
    private fun assertUnderTheMap(input: SemanticsMatcher, history: SemanticsMatcher) {
        compose.onNode(input).assertIsDisplayed()
        compose.onNode(history).assertIsDisplayed()
        val map = bounds(mapShown())
        val inputTop = bounds(input).top
        assertTrue("the map, at $map, ends above the input line, at $inputTop. ${screen()}", map.bottom <= inputTop + EDGE_PX)
    }

    // No keyboard shows for [ms], as one asked for comes in its own time
    private fun assertNoKeyboardFor(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            compose.waitForIdle()
            assertFalse("no keyboard opens. ${screen()}", keyboardShown())
        }
    }

    @Test
    fun aBackGestureLetGoOfBeforeItEndsLeavesTheMapInFront() {
        openMap()
        val map = drawnMap()
        val back = compose.activity.onBackPressedDispatcher
        compose.runOnUiThread {
            back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            back.dispatchOnBackProgressed(BackEventCompat(100f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        compose.waitForIdle()
        compose.runOnUiThread { back.dispatchOnBackCancelled() }
        compose.waitForIdle()
        compose.onNode(map).assertIsDisplayed()
        compose.onNode(button).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        // Still asked for at the size in front, not sent back behind the text
        noRequest("setAppMapSize")
    }

    @Test
    fun theZoomButtonsTheEditSwitchAndTalkBacksActionsWorkOnTheMapInFront() {
        val (w, h) = openMap()
        val map = drawnMap()
        val zoomIn = hasContentDescription(string(R.string.map_zoom_in)) and hasClickAction()
        // None over the map, whose top line is Mudlet's name of the room
        for (id in listOf(R.string.map_zoom_out, R.string.map_zoom_in, R.string.map_edit)) {
            val at = bounds(hasContentDescription(string(id)) and hasClickAction())
            assertFalse("${string(id)} at $at is over the map at ${bounds(map)}", at.overlaps(bounds(map)))
        }
        assertTouchTarget(zoomIn)
        activate(zoomIn)
        val wheel = request("appMapPointer", "the zoom button zooms the map in front")
        assertEquals("wheel", wheel.getString("type"))
        assertEquals(360, wheel.getInt("wheelY"))
        assertPoint(w / 2.0, h / 2.0, wheel)

        val edit = hasContentDescription(string(R.string.map_edit)) and hasClickAction()
        activate(edit)
        assertFalse(request("setMapViewOnly", "the edit switch asks to edit").getBoolean("viewOnly"))
        session.send(appMap(w.toInt(), h.toInt(), viewOnly = false))
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(edit and SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(map).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(R.string.map_editing)))
        // Its refusal is shown with this map, not the mapper window's
        activate(edit)
        val view = request("setMapViewOnly", "the edit switch asks to view again")
        assertTrue(view.getBoolean("viewOnly"))
        session.refuse(view, "no profile running")
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(string(R.string.map_refused, "no profile running"))).fetchSemanticsNodes().isNotEmpty() }
        activate(hasContentDescription(string(R.string.map_refusal_dismiss)))

        checkAccessibility()
        val actions = compose.onNode(map).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { actions.single { it.label == string(R.string.map_walk_to_middle) }.action() }
        val walk = request("appMapPointer", "TalkBack's action walks to the middle")
        assertEquals("doubleClick", walk.getString("type"))
        assertPoint(w / 2.0, h / 2.0, walk)

        // The engine's refusal of a request of this map's is shown with it
        session.send(JSONObject().put("t", "error").put("message", "appMapPointer: no profile running"))
        val refusal = hasText(string(R.string.map_refused, "no profile running"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(refusal).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aDragPansTheMapInFrontWhichFollowsThePlayerAgainOnceItGoesBehindTheText() {
        val (w, h) = openMap(withView = true)
        val map = drawnMap()
        val drawn = bounds(map)
        val scale = min(drawn.width / w, drawn.height / h)
        compose.onNode(map).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, (10 * scale).toFloat())) }
            advanceEventTime(300)
            up()
        }
        val move = request("moveMap", "a drag on the map in front moves it")
        assertEquals("app", move.getString("map"))
        assertTrue("moved by ${move.getDouble("dy")}", move.getDouble("dy") > 0)
        noRequest("appMapPointer")
        val follow = hasContentDescription(string(R.string.map_follow)) and hasClickAction()
        waitFor("the button that centres the map shows") { compose.onAllNodes(follow).fetchSemanticsNodes().isNotEmpty() }

        // A rotation keeps the map in front where the player moved it: the UI attaches again, and the engine, which
        // drew the move, sends the frame again
        compose.activityRule.scenario.recreate()
        session = fake.engine.nextSession()
        val again = lastRequest("setAppMapSize", "the map is asked for again after a rotation")
        session.send(appMap(again.getInt("w"), again.getInt("h"), scale = again.getDouble("scale"), view = mapView(again.getInt("w"), again.getInt("h"), following = false, moved = move.getInt("seq"))))
        waitFor("the button shows again after a rotation") { compose.onAllNodes(follow).fetchSemanticsNodes().isNotEmpty() }
        noRequest("followPlayer")

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(map).fetchSemanticsNodes().isEmpty() }
        assertEquals("app", request("followPlayer", "the map behind the text follows the player").getString("map"))
    }

    @Test
    fun aRoomFoundByNameIsWhereTheMapGoes() {
        openMap()
        drawnMap()
        search("hall")
        val find = request("findRooms", "the search is sent")
        assertEquals("hall", find.getString("text"))
        waitFor("the search says it is searching") { compose.onAllNodes(hasText(string(R.string.app_map_searching))).fetchSemanticsNodes().isNotEmpty() }

        session.send(rooms(find, "hall", listOf(Triple(1, "Great Hall", "Castle"), Triple(3, "hallway", "Castle"))))
        val hallway = result("hallway", "Castle", 3)
        waitFor("the rooms found are listed") { compose.onAllNodes(hallway).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(result("Great Hall", "Castle", 1)).assertIsDisplayed()
        assertTouchTarget(hallway)
        assertResultsFit()
        checkAccessibility()

        activate(hallway)
        val show = request("showRoom", "a room found is shown on the map")
        assertEquals(3, show.getInt("room"))
        assertEquals("the app's own map", "app", show.getString("map"))
        waitFor("the list goes once a room is shown") { compose.onAllNodes(hallway).fetchSemanticsNodes().isEmpty() }
        // The map in front stays
        drawnMap()
        // And says why, when the room is gone
        session.refuse(show, "There is no room 3 in the map.")
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(string(R.string.map_refused, "There is no room 3 in the map."))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theResultsSayHowManyMarkTheMatchFilterByAreaAndWalkThere() {
        openMap(withView = true)
        drawnMap()
        val field = search("hall")
        val found = listOf(
            RankedRoom(3, "Hallway", "Keep", 1, 1),
            RankedRoom(1, "Great Hall", "Keep", 1, 0),
            RankedRoom(9, "Hall of Fame", "Town", 2, -1),
            RankedRoom(5, "Hall pond", "Garden", 3, 2),
        )
        session.send(rankedRooms(request("findRooms", "the search is sent"), "hall", found))
        val count = hasText(compose.activity.resources.getQuantityString(R.plurals.app_map_results_count, 4, 4))
        waitFor("the results say how many") { compose.onAllNodes(count).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(count).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        val hallway = result("Hallway", "Keep", 3, 1)
        compose.onNode(hallway).assertIsDisplayed()
        // What was searched for is marked in each name, whatever its case
        val great = compose.onNode(result("Great Hall", "Keep", 1, 0)).fetchSemanticsNode().config[SemanticsProperties.Text].single { it.text == "Great Hall" }
        assertEquals(listOf(6 until 10), great.spanStyles.map { it.start until it.end })
        assertTouchTarget(hallway)
        assertResultsFit()
        checkAccessibility()

        // In three areas, they filter by each
        activate(hasText("Town") and hasClickAction())
        waitFor("only Town's rooms are listed") { compose.onAllNodes(hallway).fetchSemanticsNodes().isEmpty() }
        compose.onNode(result("Hall of Fame", "Town", 9, -1)).assertIsDisplayed()
        activate(hasText(string(R.string.app_map_all_areas)) and hasClickAction())
        waitFor("all are listed again") { compose.onAllNodes(hallway).fetchSemanticsNodes().isNotEmpty() }

        // A walk from a result, where there is a known way and the player is not there already, which closes them
        compose.onNode(walkTo("Great Hall")).assertIsNotEnabled()
        compose.onNode(walkTo("Hall of Fame")).assertIsNotEnabled()
        activate(walkTo("Hallway"))
        assertEquals(3, request("walkToRoom", "a result walks there").getInt("room"))
        waitFor("the results close once the walk is sent") { compose.onAllNodes(resultsClose()).fetchSemanticsNodes().isEmpty() }

        // Back closes them, keeping what was searched for, and the map in front
        searchAgain(field)
        session.send(rankedRooms(request("findRooms", "the search is sent again"), "hall", found))
        waitFor("the rooms found are listed again") { compose.onAllNodes(hallway).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Back closes the results") { compose.onAllNodes(resultsClose()).fetchSemanticsNodes().isEmpty() }
        drawnMap()
        compose.onNode(field).assert(hasText("hall"))

        // A result centres the map on its room and shows it, which Back closes before the map
        searchAgain(field)
        session.send(rankedRooms(request("findRooms", "the search is sent a third time"), "hall", found))
        waitFor("the rooms found are listed a third time") { compose.onAllNodes(hallway).fetchSemanticsNodes().isNotEmpty() }
        activate(hallway)
        assertEquals(3, request("showRoom", "a result is shown on the map").getInt("room"))
        val ask = request("roomInfo", "the room shown is asked for")
        assertEquals(3, ask.getInt("room"))
        session.send(room(ask, 3, "Hallway", steps = 1))
        val shown = hasText(string(R.string.room_place, "Castle", 3))
        waitFor("the room is shown") { compose.onAllNodes(shown).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(field).assert(hasText("hall"))
        // A rotation keeps the room shown, the UI attached again
        compose.activityRule.scenario.recreate()
        session = fake.engine.nextSession()
        waitFor("the room shows again after a rotation") { compose.onAllNodes(shown).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Back closes the room") { compose.onAllNodes(shown).fetchSemanticsNodes().isEmpty() }
        drawnMap()
    }

    @Test
    fun theBarUnderTheMapShowsAnotherAreaAndTheLevelsAboveAndBelow() {
        val (w, h) = openMap()
        session.send(appMap(w.toInt(), h.toInt(), view = mapView(w.toInt(), h.toInt(), levels = listOf(0, 2))))
        val area = hasText(string(R.string.map_area, "Castle")) and hasClickAction()
        waitFor("the bar names the area shown") { compose.onAllNodes(area).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText(string(R.string.map_level, 0))).assertIsDisplayed()
        val down = hasContentDescription(string(R.string.map_level_down)) and hasClickAction()
        val up = hasContentDescription(string(R.string.map_level_up)) and hasClickAction()
        compose.onNode(down).assertIsNotEnabled()
        assertTouchTarget(area)
        assertTouchTarget(up)
        activate(up)
        val level = request("showMapLevel", "the level above is shown")
        assertEquals("app" to 2, level.getString("map") to level.getInt("level"))

        activate(area)
        val asked = request("mapAreas", "the areas are asked for")
        val garden = hasText("Garden") and hasClickAction()
        session.send(areas(asked, 2 to "Garden", 1 to "Castle"))
        waitFor("the areas are listed") { compose.onAllNodes(garden).fetchSemanticsNodes().isNotEmpty() }
        // In a popup, which the screen's accessibility check does not reach as one root
        compose.onNode(garden).performSemanticsAction(SemanticsActions.OnClick)
        val shown = request("showMapArea", "another area is shown")
        assertEquals("app" to 2, shown.getString("map") to shown.getInt("area"))
        waitFor("the list closes") { compose.onAllNodes(garden).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aFingerThatMovesALittleStillTapsTheMapInFrontsControls() {
        val (w, h) = openMap()
        drawnMap()
        // A finger moves a little between down and up, under the touch slop: still a tap
        val jitter: TouchInjectionScope.() -> Unit = {
            down(center)
            moveBy(Offset(3f, 2f))
            moveBy(Offset(-2f, 1f))
            up()
        }
        compose.onNode(hasContentDescription(string(R.string.map_zoom_in)) and hasClickAction()).performTouchInput(jitter)
        val wheel = request("appMapPointer", "a finger that moves a little still taps the zoom button")
        assertEquals("wheel", wheel.getString("type"))
        assertEquals(360, wheel.getInt("wheelY"))
        assertPoint(w / 2.0, h / 2.0, wheel)

        search("hall")
        session.send(rooms(request("findRooms", "the search is sent"), "hall", listOf(Triple(1, "Great Hall", "Castle"), Triple(3, "hallway", "Castle"))))
        val hallway = result("hallway", "Castle", 3)
        waitFor("the rooms found are listed") { compose.onAllNodes(hallway).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hallway and hasClickAction()).performTouchInput(jitter)
        assertEquals(3, request("showRoom", "a finger that moves a little still taps a room found").getInt("room"))
    }

    @Test
    fun aSearchSaysWhenNothingOrTooMuchMatchesAndWhyTheEngineRefusedIt() {
        openMap()
        val field = search("cellar")
        session.send(rooms(request("findRooms", "the search is sent"), "cellar", emptyList()))
        val none = hasText(string(R.string.app_map_no_rooms, "cellar"))
        waitFor("the search says nothing matched") { compose.onAllNodes(none).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(none).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        assertResultsFit()
        activate(hasContentDescription(string(R.string.app_map_results_close)))
        waitFor("the results close") { compose.onAllNodes(none).fetchSemanticsNodes().isEmpty() }

        searchAgain(field)
        session.send(rooms(request("findRooms", "the search is sent again"), "cellar", listOf(Triple(7, "Wine cellar", "Keep")), more = true))
        waitFor("the search says there were more") { compose.onAllNodes(hasText(string(R.string.app_map_more_rooms))).fetchSemanticsNodes().isNotEmpty() }

        // A refused search is over: a late answer to it is not shown. While the search is edited, its last results go
        searchAgain(field) {
            waitFor("the last results go while the search is edited") { compose.onAllNodes(resultsClose()).fetchSemanticsNodes().isEmpty() }
            checkAccessibility()
        }
        val refused = request("findRooms", "the search is sent a third time")
        session.refuse(refused, "no profile running")
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(string(R.string.map_refused, "no profile running"))).fetchSemanticsNodes().isNotEmpty() }
        session.send(rooms(refused, "cellar", listOf(Triple(7, "Wine cellar", "Keep"))))
        // Time for the answer to arrive, were it to show
        noRequest("findRooms")
        compose.waitForIdle()
        assertTrue(
            "a late answer to a refused search is not shown",
            compose.onAllNodes(result("Wine cellar", "Keep", 7)).fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun theMapTheGameOffersIsDownloadedWithItsProgressAndHowItEnded() {
        val download = openUndrawnMap()
        // Where it starts, with no map offered: no button
        assertTrue("no download without a map offered", compose.onAllNodes(download).fetchSemanticsNodes().isEmpty())

        // Offered, with no map drawn: the offer is in the map's middle, its button a touch target TalkBack can press
        session.send(mapDownload())
        val offered = hasText(string(R.string.map_download_offered, HOST))
        waitFor("the offer shows where no map is drawn") { compose.onAllNodes(offered).fetchSemanticsNodes().isNotEmpty() }
        assertTouchTarget(download)
        activate(download)
        request("downloadMap", "the button downloads the map")
        // Until the engine answers, a second tap sends no second downloadMap
        compose.onNode(download).assertIsNotEnabled()

        // Mudlet's progress, the bar's a quarter of the way, and Cancel while it can be stopped; the offer waits
        showDownloadProgress()
        val bar = hasContentDescription(string(R.string.map_download_progress))
        compose.onNode(bar).assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.25f, 0f..1f)))
        // Past Mudlet's guess at the size, how far is not known
        session.send(mapDownload("downloading", label = LABEL, value = 5_000_000, maximum = 4_000_000, cancelable = true))
        waitFor("a download past the guessed size has no fraction") {
            compose.onAllNodes(bar and SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue("no second download while one runs", compose.onAllNodes(download).fetchSemanticsNodes().isEmpty())
        val cancel = hasText(string(R.string.map_download_cancel)) and hasClickAction()
        assertTouchTarget(cancel)
        activate(cancel)
        request("cancelMapDownload", "Cancel stops the download")
        session.send(mapDownload("cancelled"))
        val cancelled = hasText(string(R.string.map_download_cancelled))
        waitFor("the download says it was cancelled") { compose.onAllNodes(cancelled).fetchSemanticsNodes().isNotEmpty() }
        // Told last, though an announcement just before it may share its turn (Announcer's MERGE_MS)
        compose.runOnIdle { assertTrue("TalkBack is told: ${Announcer.current?.text}", Announcer.current!!.text.endsWith(string(R.string.map_download_cancelled))) }

        // A failure says Mudlet's reason, read out at once, until dismissed
        activate(download)
        request("downloadMap", "the button downloads the map again")
        session.send(mapDownload("downloading", label = LABEL, cancelable = true))
        waitFor("the download's progress shows again") { compose.onAllNodes(hasText(LABEL)).fetchSemanticsNodes().isNotEmpty() }
        val reason = "Map download encountered an error: Error transferring http://$HOST - server replied: Not Found"
        session.send(mapDownload("failed", error = reason))
        val failed = hasText(string(R.string.map_download_failed, reason))
        waitFor("the download says why it failed") { compose.onAllNodes(failed).fetchSemanticsNodes().isNotEmpty() }
        // Told once, by the Announcer, and not again by the text as a live region
        compose.onNode(failed).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        compose.runOnIdle {
            assertTrue("TalkBack is told: ${Announcer.current?.text}", Announcer.current!!.text.endsWith(string(R.string.map_download_failed, reason)))
            assertTrue("a failure interrupts TalkBack", Announcer.current!!.assertive)
        }
        checkAccessibility()

        // The UI went and came back to the same engine, which says the same again: shown, but not told again. The
        // refusal after it shows once the UI has read the frames before it.
        val attaches = EngineClient.attachCount
        session.close()
        session = fake.engine.nextSession()
        val again = lastRequest("setAppMapSize", "the same engine is asked again when the UI comes back")
        // Composed between losing the engine and reading its hello, the game screen tells TalkBack it waits for the
        // engine, which is up to the threads: what was told once the UI is attached again is the baseline
        waitFor("the UI is attached again") { EngineClient.attachCount > attaches }
        val back = compose.runOnIdle { Announcer.current }
        session.send(mapDownload("failed", error = reason))
        session.refuse(again, "read")
        waitFor("the UI read what the engine said again") { compose.onAllNodes(hasText(string(R.string.map_refused, "read"))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(failed).assertIsDisplayed()
        compose.runOnIdle { assertSame("a UI that comes back is not told again: ${Announcer.current?.text}", back, Announcer.current) }
        // The refusal is at the map's bottom, which the offer in its middle could reach: the offer waits in the bar
        assertTrue("with a refusal shown the offer is not in the map's middle", compose.onAllNodes(offered).fetchSemanticsNodes().isEmpty())
        compose.onNode(download).assertIsDisplayed()
        activate(hasContentDescription(string(R.string.map_download_dismiss)))
        waitFor("the failure goes once dismissed") { compose.onAllNodes(failed).fetchSemanticsNodes().isEmpty() }

        // The engine's refusal is shown with the map: as libmudlet's, should the game take its offer back as it is tapped
        activate(download)
        session.refuse(request("downloadMap", "the button downloads the map once more"), "The game has offered no map to download.")
        val refused = hasText(string(R.string.map_refused, "The game has offered no map to download."))
        waitFor("the refusal shows") { compose.onAllNodes(refused).fetchSemanticsNodes().isNotEmpty() }

        // Loaded: the map is drawn, and says so for a moment; nothing offers the map any more
        activate(download)
        request("downloadMap", "the button downloads the map at last")
        session.send(mapDownload("downloading", cancelable = false))
        val running = hasText(string(R.string.map_download_running, HOST))
        waitFor("the progress shows, with no label nor size known") { compose.onAllNodes(running).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(cancel).assertIsNotEnabled()
        val size = lastRequest("setAppMapSize", readPast = true)
        session.send(mapDownload("loaded"))
        session.send(appMap(size.getInt("w"), size.getInt("h"), scale = size.getDouble("scale")))
        drawnMap()
        val loaded = hasText(string(R.string.map_download_loaded, HOST))
        waitFor("the download says the map loaded") { compose.onAllNodes(loaded).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("no download is offered over a drawn map", compose.onAllNodes(download).fetchSemanticsNodes().isEmpty())
        assertTrue("nor in its middle", compose.onAllNodes(offered).fetchSemanticsNodes().isEmpty())
        checkAccessibility()
        waitFor("that the map loaded goes by itself") { compose.onAllNodes(loaded).fetchSemanticsNodes().isEmpty() }

        // A new UI, as after the app restarted, hears the load from the engine but does not show it, nor offers the map
        // over the loaded one: the map shows it loaded
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        session.close()
        session = fake.engine.nextSession()
        val asked = lastRequest("setAppMapSize", "a new engine instance is asked for the map")
        session.send(mapDownload("loaded"))
        session.send(appMap(asked.getInt("w"), asked.getInt("h"), scale = asked.getDouble("scale")))
        session.refuse(asked, "read again")
        waitFor("the UI read what the new engine said") { compose.onAllNodes(hasText(string(R.string.map_refused, "read again"))).fetchSemanticsNodes().isNotEmpty() }
        drawnMap()
        assertTrue("a new UI does not say the last load", compose.onAllNodes(loaded).fetchSemanticsNodes().isEmpty())
        assertTrue("nor offers the map over the loaded one", compose.onAllNodes(download).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aMapFileIsLoadedAndSavedThroughTheCacheWithItsProgressCancelAndHowItEnded() {
        openUndrawnMap()
        val menu = hasContentDescription(string(R.string.map_file_menu)) and hasClickAction()
        assertTouchTarget(menu)
        activate(menu)
        for (item in listOf(R.string.map_file_load, R.string.map_file_save, R.string.map_file_save_json, R.string.map_file_share)) {
            waitFor("the menu offers ${string(item)}") { compose.onAllNodes(hasText(string(item)) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        }
        checkAccessibility()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
        waitFor("the menu closes") { compose.onAllNodes(hasText(string(R.string.map_file_load))).fetchSemanticsNodes().isEmpty() }

        // Android's picker is its own app, so the picked file comes to the client as the picker would hand it over; its
        // name tries to reach outside the cache, which the engine is never given
        val context = compose.activity
        val files = compose.runOnIdle { EngineClient.front.appMap.files }
        val picked = File(context.filesDir, "picked map.json").apply { writeText("""{"areas": []}""") }
        compose.runOnIdle { files.load(Uri.fromFile(picked)) }
        val load = request("loadMapFile", "a picked file is loaded from the cache")
        val staged = File(load.getString("path"))
        assertEquals(File(MapFileStaging.folder(context.cacheDir), "map.json"), staged)
        assertEquals("""{"areas": []}""", staged.readText())

        // Mudlet's progress, a quarter of the way, and Cancel while it can stop it
        session.send(mapFile("load", "running", label = LABEL, value = 1, maximum = 4, cancelable = true))
        waitFor("the load's progress shows") { compose.onAllNodes(hasText(LABEL)).fetchSemanticsNodes().isNotEmpty() }
        val bar = hasContentDescription(string(R.string.map_file_progress))
        compose.onNode(bar).assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.25f, 0f..1f)))
        compose.onNode(menu).assertIsNotEnabled()
        val cancel = hasText(string(R.string.map_file_cancel)) and hasClickAction()
        assertTouchTarget(cancel)
        checkAccessibility()
        activate(cancel)
        request("cancelMapFile", "Cancel stops the load")
        session.send(mapFile("load", "cancelled"))
        val cancelled = hasText(string(R.string.map_file_load_cancelled))
        waitFor("the load says it was cancelled") { compose.onAllNodes(cancelled).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { assertTrue("TalkBack is told: ${Announcer.current?.text}", Announcer.current!!.text.endsWith(string(R.string.map_file_load_cancelled))) }
        assertFalse("the staged copy goes once the engine is done with it", staged.exists())
        activate(hasContentDescription(string(R.string.map_file_dismiss)))
        waitFor("the end goes once dismissed") { compose.onAllNodes(cancelled).fetchSemanticsNodes().isEmpty() }

        // A failure says Mudlet's words, at once
        compose.runOnIdle { files.load(Uri.fromFile(picked)) }
        request("loadMapFile", "a picked file is loaded again")
        session.send(mapFile("load", "running"))
        waitFor("the load shows before Mudlet's progress starts") { compose.onAllNodes(hasText(string(R.string.map_file_loading))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(cancel).assertIsNotEnabled()
        val reason = "Could not load map from map.json."
        session.send(mapFile("load", "failed", error = reason))
        val failed = hasText(string(R.string.map_file_load_failed, reason))
        waitFor("the load says why it failed") { compose.onAllNodes(failed).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(failed).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        compose.runOnIdle { assertTrue("a failure interrupts TalkBack", Announcer.current!!.assertive) }

        // A refusal ends it with the engine's reason
        compose.runOnIdle { files.load(Uri.fromFile(picked)) }
        session.refuse(request("loadMapFile", "a picked file is loaded once more"), "the map is downloading")
        waitFor("the refusal says why") { compose.onAllNodes(hasText(string(R.string.map_file_load_failed, "the map is downloading"))).fetchSemanticsNodes().isNotEmpty() }

        // A save: the engine writes the cache's file, which then goes where the player chose
        val chosen = File(context.filesDir, "chosen.json").apply { delete() }
        compose.runOnIdle { files.save(Uri.fromFile(chosen), MapFileStaging.Format.JSON) }
        val save = request("saveMapFile", "the map is saved to the cache first")
        val written = File(save.getString("path"))
        assertEquals(File(MapFileStaging.folder(context.cacheDir), "map.json"), written)
        written.writeText("""{"rooms": [1]}""")
        session.send(mapFile("save", "done"))
        val saved = hasText(string(R.string.map_file_saved))
        waitFor("the save says it is done") { compose.onAllNodes(saved).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("""{"rooms": [1]}""", chosen.readText())
        assertFalse("and the cache's copy is gone", written.exists())
        checkAccessibility()
    }

    @Test
    fun aMapFileTheUiLeftRunningEndsAsItComesBackToTheSameEngine() {
        openUndrawnMap()
        val menu = hasContentDescription(string(R.string.map_file_menu)) and hasClickAction()
        val context = compose.activity
        val files = compose.runOnIdle { EngineClient.front.appMap.files }

        // The player leaves the app while the engine saves the map, whose end goes to the connection that went with it
        val chosen = File(context.filesDir, "chosen.json").apply { delete() }
        compose.runOnIdle { files.save(Uri.fromFile(chosen), MapFileStaging.Format.JSON) }
        val written = File(request("saveMapFile", "the map is saved to the cache first").getString("path"))
        written.writeText("""{"rooms": [1]}""")
        compose.onNode(menu).assertIsNotEnabled()
        leaveAndComeBack()
        // Why is in the app's words; that it was not saved is what the player is told
        val notSaved = string(R.string.map_file_save_failed, "")
        waitFor("the save says it was not saved") { compose.onAllNodes(hasText(notSaved, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle {
            val told = Announcer.current
            assertTrue("TalkBack is told: ${told?.text}", told != null && told.text.contains(notSaved) && told.assertive)
        }
        assertFalse("nothing goes where the player chose", chosen.exists())
        assertFalse("and the cache's copy is gone", written.exists())
        waitFor("the menu can be used again") { compose.onAllNodes(menu and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        checkAccessibility()
        activate(hasContentDescription(string(R.string.map_file_dismiss)))

        // A load the UI left: the main console has Mudlet's lines on how it went, so the bar goes, and TalkBack is told
        val picked = File(context.filesDir, "picked map.json").apply { writeText("""{"areas": []}""") }
        compose.runOnIdle { files.load(Uri.fromFile(picked)) }
        val staged = File(request("loadMapFile", "a picked file is loaded from the cache").getString("path"))
        session.send(mapFile("load", "running"))
        val loading = hasText(string(R.string.map_file_loading))
        waitFor("the load shows") { compose.onAllNodes(loading).fetchSemanticsNodes().isNotEmpty() }
        leaveAndComeBack()
        waitFor("the load's bar goes, and the menu can be used again") {
            compose.onAllNodes(loading).fetchSemanticsNodes().isEmpty() && compose.onAllNodes(menu and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        // By name, so that the test also builds where the string is not there, to show it fails there; the game screen
        // also tells TalkBack it waits for the engine as the UI comes back, which is no word of the load
        val loadAway = context.getString(context.resources.getIdentifier("map_file_load_away", "string", context.packageName))
        compose.runOnIdle {
            val told = Announcer.current
            assertTrue("TalkBack is told: ${told?.text}", told != null && told.text.contains(loadAway) && !told.assertive)
        }
        compose.onNode(hasContentDescription(string(R.string.map_file_dismiss))).assertDoesNotExist()
        assertFalse("and the staged copy is gone", staged.exists())
        checkAccessibility()
    }

    // As MainActivity's onStop and onStart detach and attach the UI
    private fun leaveAndComeBack() {
        compose.runOnIdle {
            EngineClient.detach()
            EngineClient.attach()
        }
        session = fake.engine.nextSession()
        lastRequest("setAppMapSize", "the same engine is asked again when the UI comes back")
    }

    @Test
    fun aDownloadThatEndsWhileTheUiIsAwayIsToldAsItComesBackAndARestartedEngineForgetsIt() {
        val download = openUndrawnMap()
        session.send(mapDownload())
        waitFor("the offer shows") { compose.onAllNodes(download).fetchSemanticsNodes().isNotEmpty() }
        activate(download)
        request("downloadMap", "the button downloads the map")
        showDownloadProgress()
        val before = compose.runOnIdle { Announcer.current }

        // The UI went while the map downloaded, and the download failed meanwhile: the same engine, coming back, says
        // so, which the player has not heard, so it is told, at once
        session.close()
        session = fake.engine.nextSession()
        lastRequest("setAppMapSize", "the same engine is asked again when the UI comes back")
        val reason = "Map download encountered an error: Error transferring http://$HOST - server replied: Gone"
        session.send(mapDownload("failed", error = reason))
        val failed = hasText(string(R.string.map_download_failed, reason))
        waitFor("the failure shows as the UI comes back") { compose.onAllNodes(failed).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle {
            val told = Announcer.current
            assertTrue(
                "an end the UI was away for is told: ${told?.text}",
                told != null && told !== before && told.text.endsWith(string(R.string.map_download_failed, reason)),
            )
            assertTrue("and its failure interrupts TalkBack", told!!.assertive)
        }

        // Android restarted the engine: the new one downloaded nothing, nor has its game offered a map yet
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        session.close()
        session = fake.engine.nextSession()
        lastRequest("setAppMapSize", "a restarted engine is asked")
        waitFor("a restarted engine's UI shows neither the last engine's failure nor its offer") {
            compose.onAllNodes(failed).fetchSemanticsNodes().isEmpty() && compose.onAllNodes(download).fetchSemanticsNodes().isEmpty()
        }
        // Its game offers the map: the offer shows, with no end of a download before it
        session.send(mapDownload())
        waitFor("the restarted engine's offer shows") { compose.onAllNodes(download).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("with no end of the last engine's download", compose.onAllNodes(failed).fetchSemanticsNodes().isEmpty())
        checkAccessibility()
    }

    /** Brings the map to the front, with no map drawn yet; returns the button that downloads the map the game offers. */
    private fun openUndrawnMap(): SemanticsMatcher {
        activate(button)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasContentDescription(string(R.string.map_not_drawn))).fetchSemanticsNodes().isNotEmpty() }
        return hasText(string(R.string.map_download, HOST)) and hasClickAction()
    }

    /** Sends a download's progress, [LABEL] a quarter of the way, as Cancel can still stop it, and waits for it to show. */
    private fun showDownloadProgress() {
        session.send(mapDownload("downloading", label = LABEL, value = 1_000_000, maximum = 4_000_000, cancelable = true))
        waitFor("the download's progress shows") { compose.onAllNodes(hasText(LABEL)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Types [text] in the map's search field and sends it as [searchAgain] does; returns the field. */
    private fun search(text: String): SemanticsMatcher {
        val field = hasSetTextAction() and hasText(string(R.string.app_map_search))
        // The map's height before the keyboard takes its share
        val height = bounds(mapShown()).height
        withScreen { compose.onNode(field).performTextInput(text) }
        keyboardUp()
        sendSearch(field, height)
        return field
    }

    /**
     * Sends again what the search [field] holds, from the field as a player comes back to it: a tap, the keyboard,
     * [whileEditing], then its Search key, after which the map has its [height] back.
     */
    private fun searchAgain(field: SemanticsMatcher, height: Float = bounds(mapShown()).height, whileEditing: () -> Unit = {}) {
        withScreen { compose.onNode(field).performSemanticsAction(SemanticsActions.RequestFocus) }
        keyboardUp()
        whileEditing()
        sendSearch(field, height)
    }

    /**
     * Sends what the focused search [field] holds with the keyboard's Search key. The field lets go of the focus, the keyboard
     * goes, and the map has its [height] back, which on a small screen the keyboard took near all of, results and buttons with
     * it; and they stay so, with no keyboard coming back for the field.
     */
    private fun sendSearch(field: SemanticsMatcher, height: Float) {
        withScreen { compose.onNode(field).performImeAction() }
        var since = 0L
        waitFor("the search field lets go of the focus, the keyboard goes and the map is $height high again, for $STEADY_MS ms") {
            val back = compose.onAllNodes(field and isFocused()).fetchSemanticsNodes().isEmpty() && !keyboardShown() && bounds(mapShown()).height == height
            val now = System.currentTimeMillis()
            since = when {
                !back -> 0L
                since == 0L -> now
                else -> since
            }
            back && now - since >= STEADY_MS
        }
    }

    /**
     * Waits for the keyboard a focused field asks for, which comes in its own time: a Search key pressed before it has would
     * hide it before it shows, to show after all. A device with no keyboard on the screen shows none, and the test goes on.
     */
    private fun keyboardUp() {
        try {
            compose.waitUntil(KEYBOARD_MS) { keyboardShown() }
        } catch (_: ComposeTimeoutException) {
        }
    }

    // The results, their head at least, are whole below the map's buttons, which they would hide from touch and TalkBack,
    // and above the map's bottom, past which they would be cut off: the accessibility check sees either only on API 34 and up
    private fun assertResultsFit() {
        assertTrue("the results are whole under the map's buttons, in the map. ${screen()}", resultsFit())
    }

    // The results' head is their close button's: true when they are not shown
    private fun resultsFit(): Boolean {
        val results = compose.onAllNodes(resultsClose()).fetchSemanticsNodes().singleOrNull()?.boundsInRoot ?: return true
        val buttons = bounds(hasContentDescription(string(R.string.map_edit)) and hasClickAction())
        return results.top >= buttons.bottom && results.bottom <= bounds(mapShown()).bottom
    }

    // The offer in the map's middle, its card whole, covers no control but its own: over one it would take its touches and
    // cover it for TalkBack, which the accessibility check sees only on API 34 and up, and then only where the part left
    // uncovered is the smaller. Only controls in the merged tree count: the unmerged one keeps what the map in front clears
    // from TalkBack, such as the input line under it. True with no offer in the middle
    private fun offerCoversNothing(): Boolean {
        val text = compose.onAllNodes(hasText(string(R.string.map_download_offered, HOST)), useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()
        val card = text?.parent ?: return true
        fun inCard(node: SemanticsNode): Boolean = generateSequence(node) { it.parent }.any { it.id == card.id }
        val reachable = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.id }.toSet()
        return compose.onAllNodes(hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()
            .none { it.id in reachable && !inCard(it) && it.boundsInRoot.overlaps(card.boundsInRoot) }
    }

    private fun resultsClose() = hasContentDescription(string(R.string.app_map_results_close)) and hasClickAction()

    private fun mapShown() = hasContentDescription(string(R.string.map_description)) or hasContentDescription(string(R.string.map_not_drawn))

    /** The last [type] the UI sent before it went quiet, read while the test waits on Compose: see [read]. */
    private fun lastRequest(type: String, what: String = "the UI asks for the map", readPast: Boolean = false): JSONObject = read(type, what) { session.receiveLast(type, readPast = readPast) }

    /** The next [type] the UI sends, read while the test waits on Compose: see [read]. */
    private fun request(type: String, what: String): JSONObject = read(type, what) { session.receive(type) }

    /**
     * What [receive] reads of the UI's [type] requests, read as [whileComposing] does. When the UI sends none, the read
     * times out as the socket is quiet; as the UI was composing all that time, the UI did not send it, which the failure
     * says as [what] did not happen, with what the UI sent instead.
     */
    private fun read(type: String, what: String, receive: () -> JSONObject): JSONObject {
        val before = session.received.size
        val start = System.currentTimeMillis()
        try {
            return whileComposing(what, receive)
        } catch (e: AssertionError) {
            val quiet = e.cause?.cause.let { it is IOException && it !is EOFException }
            if (!quiet) throw e
            val sent = session.received.drop(before).map { it.optString("t") }
            throw AssertionError("$what: the UI sent no $type in the ${System.currentTimeMillis() - start} ms it composed, only $sent")
        }
    }

    /** Fails if the UI sends a [type] for a while the test waits on Compose: see [whileComposing]. */
    private fun noRequest(type: String) = whileComposing("the UI sends no $type") { session.assertNoRequest(type, QUIET_MS) }

    /**
     * What [read] reads from the engine's socket, read on another thread while this one waits on Compose; [what] it shows,
     * which a failure says. The test's clock lets the UI compose, and so make a request it owes a change of state, only while
     * the test waits on Compose: a read alone would wait out the socket's timeout for a request the UI could not make yet, or
     * see none that it would.
     */
    private fun <T> whileComposing(what: String, read: () -> T): T {
        val result = CompletableFuture.supplyAsync { read() }
        waitFor("$what: the socket read ends", READ_MS) { result.isDone }
        return try {
            result.get()
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            throw if (cause is AssertionError) AssertionError("$what: ${cause.message}", cause) else cause
        }
    }

    /** Waits for [condition]; a failure says [what] did not happen, and what is on the screen instead: see [screen]. */
    private fun waitFor(what: String, timeoutMs: Long = WAIT_MS, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs, condition)
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("$what: not within $timeoutMs ms. ${screen()}", e)
        }
    }

    /** Runs [action]; a failure of it, such as its accessibility checks', says what is on the screen too: see [screen]. */
    private fun <T> withScreen(action: () -> T): T = try {
        action()
    } catch (e: Throwable) {
        throw AssertionError("${e.message}\n${screen()}", e)
    }

    private fun checkAccessibility() = withScreen {
        assertTrue("the offer covers no other control", offerCoversNothing())
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    /** What is on the screen, for a failure to say: the window and its keyboard, the map's bounds, what has the focus, and every node. */
    private fun screen(): String {
        val view = compose.activity.window.decorView
        val window = compose.runOnUiThread {
            val insets = ViewCompat.getRootWindowInsets(view)
            "window ${view.width}x${view.height}, keyboard shown ${insets?.isVisible(WindowInsetsCompat.Type.ime())}, " +
                "its insets ${insets?.getInsets(WindowInsetsCompat.Type.ime())}"
        }
        val map = runCatching { compose.onAllNodes(mapShown()).fetchSemanticsNodes().map { it.boundsInRoot } }.getOrElse { "$it" }
        // First, as a long tree's end can be cut off: the accessibility check's bounds are these, less what covers them
        val targets = runCatching {
            compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { node ->
                val label = node.config.getOrNull(SemanticsProperties.ContentDescription) ?: node.config.getOrNull(SemanticsProperties.Text)
                "$label at ${node.touchBoundsInRoot}"
            }
        }.getOrElse { "$it" }
        val focused = runCatching { compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().map { it.config } }.getOrElse { "$it" }
        val tree = runCatching { compose.onRoot(useUnmergedTree = true).printToString() }.getOrElse { "$it" }
        return "On the screen: touch targets $targets; $window; the map at $map; focused $focused; the tree:\n$tree"
    }

    private fun keyboardShown(): Boolean {
        val view = compose.activity.window.decorView
        return compose.runOnUiThread { ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
    }

    // Opens the map in front, and returns the size it is asked at, once the engine has drawn it, as [appMap] does
    private fun openMap(withView: Boolean = false, colour: Int = android.graphics.Color.WHITE, rooms: Int? = null): Pair<Double, Double> {
        activate(button)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasContentDescription(string(R.string.map_not_drawn))).fetchSemanticsNodes().isNotEmpty() }
        val size = lastRequest("setAppMapSize")
        val w = size.getInt("w")
        val h = size.getInt("h")
        session.send(appMap(w, h, scale = size.getDouble("scale"), view = if (withView) mapView(w, h) else null, colour = colour, rooms = rooms))
        return w.toDouble() to h.toDouble()
    }

    private class RankedRoom(val id: Int, val name: String, val area: String, val areaId: Int, val steps: Int)

    private fun rankedRooms(request: JSONObject, text: String, found: List<RankedRoom>): JSONObject {
        val list = JSONArray(
            found.map { JSONObject().put("id", it.id).put("name", it.name).put("area", it.area).put("areaId", it.areaId).put("steps", it.steps) },
        )
        return JSONObject().put("t", "rooms").put("text", text).put("rooms", list).put("more", false).put("re", request.get("id"))
    }

    // A result of the search: its room's name over its area, number and, but for -1, how far it is
    private fun result(name: String, area: String, id: Int, steps: Int = -1): SemanticsMatcher {
        val distance = when {
            steps == 0 -> string(R.string.room_here)
            steps > 0 -> compose.activity.resources.getQuantityString(R.plurals.room_steps, steps, steps)
            else -> null
        }
        val place = if (distance == null) string(R.string.app_map_result_place, area, id) else string(R.string.app_map_result_place_steps, area, id, distance)
        return hasText(name) and hasText(place) and hasClickAction()
    }

    private fun walkTo(name: String) = hasContentDescription(string(R.string.app_map_walk_to, name)) and hasClickAction()

    private fun mapDownload(
        state: String = "none",
        offered: Boolean = true,
        host: String = HOST,
        label: String = "",
        value: Int = 0,
        maximum: Int = 0,
        cancelable: Boolean = false,
        error: String = "",
    ): JSONObject = JSONObject().put("t", "mapDownload").put("offered", offered).put("host", host).put("state", state).put("label", label)
        .put("value", value).put("maximum", maximum).put("cancelable", cancelable).put("error", error)

    private fun mapFile(
        op: String,
        state: String,
        label: String = "",
        value: Int = 0,
        maximum: Int = 0,
        cancelable: Boolean = false,
        error: String = "",
    ): JSONObject = JSONObject().put("t", "mapFile").put("op", op).put("state", state).put("label", label).put("value", value)
        .put("maximum", maximum).put("cancelable", cancelable).put("error", error)

    private fun assertNone(size: JSONObject) {
        assertEquals("$size", 0, size.getInt("w"))
        assertEquals("$size", 0, size.getInt("h"))
    }

    // A pixel of the console away from its text, where the map shows behind it
    private fun backgroundPixel(): Color {
        val image = compose.onNode(console).captureToImage().toPixelMap()
        return image[image.width - BACKGROUND_INSET, image.height - BACKGROUND_INSET]
    }

    private fun assertBackground(expected: Color) {
        compose.waitForIdle()
        assertEquals(expected, backgroundPixel())
    }

    private fun drawnMap(): SemanticsMatcher {
        val map = hasContentDescription(string(R.string.map_description))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(map).fetchSemanticsNodes().isNotEmpty() }
        return map
    }

    /** Where the point [x], [y] of a [w] by [h] frame is in the map's node of [bounds]: the frame fits it alike both ways, centred. */
    private fun at(bounds: Rect, w: Double, h: Double, x: Double, y: Double): Offset {
        val scale = min(bounds.width / w, bounds.height / h)
        val left = (bounds.width - w * scale) / 2
        val top = (bounds.height - h * scale) / 2
        return Offset((left + x * scale).toFloat(), (top + y * scale).toFloat())
    }

    /**
     * Where the point [x], [y] of a [w] by [h] frame the engine drew for another size is in the map's node of [bounds]:
     * as the engine will draw the map there, scaled by the shorter sides of the two, centred.
     */
    private fun atRedrawn(bounds: Rect, w: Double, h: Double, x: Double, y: Double): Offset {
        val scale = min(bounds.width, bounds.height) / min(w, h)
        return Offset(((bounds.width - w * scale) / 2 + x * scale).toFloat(), ((bounds.height - h * scale) / 2 + y * scale).toFloat())
    }

    private fun assertPoint(x: Double, y: Double, event: JSONObject) {
        assertEquals("x of $event", x, event.getDouble("x"), POINTS)
        assertEquals("y of $event", y, event.getDouble("y"), POINTS)
    }

    private fun assertTouchTarget(matcher: SemanticsMatcher) {
        val touch = compose.onNode(matcher).fetchSemanticsNode().touchBoundsInRoot
        val min = with(compose.density) { 48.dp.toPx() }
        assertTrue("${touch.width} by ${touch.height}", touch.width >= min - 1 && touch.height >= min - 1)
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun bounds(matcher: SemanticsMatcher): Rect = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on the whole screen. */
    private fun activate(label: SemanticsMatcher) {
        checkAccessibility()
        compose.onNode(label and hasClickAction()).assertIsDisplayed().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)

        const val INSTANCE = "fake-app-map"

        // The host the game offers its map from
        const val HOST = "maps.example.org"

        // Mudlet's progress label of a map download
        const val LABEL = "Downloading map file for use in Game..."

        // A frame's pixels a touch may land from where it was aimed, rounding to the screen's
        const val POINTS = 1.5

        // Pixels in from the console's bottom right corner, clear of the frame's edge, which may round off a pixel
        const val BACKGROUND_INSET = 8

        // Qt's DarkGreen, Mudlet's map's default room colour
        const val DARK_GREEN = 0xFF008000.toInt()

        const val QUIET_MS = 500
        const val WAIT_MS = 10_000L

        // A read of the engine's socket: a receive's 10 s, a frame that comes just before their end, and the quiet that
        // ends a receiveLast
        const val READ_MS = 30_000L

        // How long the keyboard a focused field asks for may take to show
        const val KEYBOARD_MS = 5_000L

        // How long the screen stays as a search leaves it before the test goes on: no keyboard comes back
        const val STEADY_MS = 1_000L

        // How far apart two edges that meet may be found, in pixels
        const val EDGE_PX = 1f

        // The console's lines under the map in front, and how long each is
        const val LINES = 60L
        const val LINE_LENGTH = 40

        // How far in from a room's edge, in its sides, a pixel is taken for the room's or its gap's
        const val ROOM_EDGE = 0.125

        // How far from grey, and from black, the screen's pixels may round
        const val GREY_TOLERANCE = 0.02f

        const val TIMEOUT_MS = 240_000L
    }
}
