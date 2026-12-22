package org.mudlet.android.ui

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.FontStore
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.protocol.RUN_BOLD
import org.mudlet.android.protocol.RUN_ITALIC
import org.mudlet.android.protocol.RUN_UNDERLINE
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.random.Random

/**
 * The font of the game's text, picked in the settings against a fake engine: the console draws in it at once and the
 * game is told the columns that fit in it; bold, italic and what a font lacks keep to its columns; a file the player
 * picks is added or refused in words; and a font that is gone gives way to the device's own, which is said.
 */
@RunWith(AndroidJUnit4::class)
class ConsoleFontTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session
    private val console = hasScrollToIndexAction()
    private var nextSeq = 1L
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scratch get() = File(instrumentation.targetContext.cacheDir, "font-test").apply { mkdirs() }
    private val stored get() = File(instrumentation.targetContext.filesDir, FontStore.FOLDER)

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        noFontsAdded()
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
    }

    // The setting and the fonts are stored, so they would outlast the test
    @After
    fun noFontsAdded() {
        compose.runOnIdle {
            ConsoleFonts.choices().filter { it.startsWith(ConsoleFonts.ADDED) }.forEach(ConsoleFonts::remove)
            Settings.consoleFont.reset()
            ConsoleFonts.outcomeTold()
        }
        scratch.deleteRecursively()
    }

    @Test
    fun aFontPickedDrawsTheConsoleAtOnceAndTellsTheGameTheColumnsThatFitInIt() {
        openTheGameScreen()
        val device = settledScreenSize()
        assertConsoleFits(device)
        // The device's own monospace, as before there was a choice
        assertEquals(ConsoleFonts.DEVICE.family, layout("size").layoutInput.style.fontFamily)

        openTheFontList()
        checkAccessibility(isDialog())
        pick(UBUNTU)
        assertEquals(ConsoleFonts.UBUNTU, compose.runOnIdle { Settings.consoleFont.value })
        compose.onNode(fontRow(UBUNTU)).assertIsDisplayed()
        backToTheGame()

        val ubuntu = settledScreenSize()
        assertNotEquals("the console's font", ConsoleFonts.DEVICE.family, layout("size").layoutInput.style.fontFamily)
        // Half as wide as high, where the device's is three fifths
        assertTrue("narrower text, more columns: $device, then $ubuntu", ubuntu.first > device.first * 1.1)
        assertConsoleFits(ubuntu)

        openTheFontList()
        pick(string(R.string.settings_font_device))
        backToTheGame()
        assertEquals("the device's font again", device, settledScreenSize())
    }

    @Test
    fun boldItalicAndWhatAFontLacksKeepToItsColumnsAsTheyDoInTheDevices() {
        add(font("UbuntuMono-R.ttf"))
        val added = compose.runOnIdle { Settings.consoleFont.value }
        openTheGameScreen()
        // How far from the plain text's width each style is, as a share of it
        fun strays(id: String): Map<String, Float> {
            compose.runOnIdle { Settings.consoleFont.set(id) }
            val plain = width("plain $id")
            return listOf(RUN_BOLD to "bold", RUN_ITALIC to "italic", (RUN_BOLD or RUN_ITALIC) to "both").associate { (style, name) ->
                val text = "$name $id"
                session.line(nextSeq++, text, listOf(listOf(0, text.length, -1, -1, style, 0)))
                waitFor(hasText(text))
                name to abs(width(text, shown = true) / plain - 1)
            }
        }
        // Mudlet's have faces of their own for each. An added font's are made from its plain one, as the device's are,
        // whose slanted letters Android does not round to whole pixels on a screen of few, as it does upright ones
        for (id in listOf(ConsoleFonts.VERA, ConsoleFonts.UBUNTU)) for ((style, by) in strays(id)) assertTrue("$style in $id is off by $by", by < 0.005f)
        val devices = strays(Settings.DEVICE_FONT)
        for ((style, by) in strays(added)) assertTrue("$style in a font added is off by $by, in the device's by ${devices[style]}", by <= devices.getValue(style) + 0.01f)

        // A game's box and narrow Cyrillic letters in Vera, which has neither: as many columns as in the device's font,
        // not the letters' own widths, as in the sans serif Android would give them by itself
        val box = "\u250C" + "\u2500".repeat(20) + "\u2510"
        val cyrillic = "\u0456".repeat(20)
        compose.runOnIdle { Settings.consoleFont.reset() }
        val device = width("plain again")
        val cyrillicInDevice = width(cyrillic) / device
        val inDevice = width(box) / device
        compose.runOnIdle { Settings.consoleFont.set(ConsoleFonts.VERA) }
        val vera = width("plain in Vera")
        assertNear("a box in columns of Vera, as in the device's font", inDevice, width(box, shown = true) / vera, 0.02f)
        assertNear("Cyrillic in columns of Vera, as in the device's font", cyrillicInDevice, width(cyrillic, shown = true) / vera, 0.02f)
        // Ubuntu Mono has its own
        compose.runOnIdle { Settings.consoleFont.set(ConsoleFonts.UBUNTU) }
        assertNear("a box in Ubuntu Mono", width("plain Ubuntu"), width(box, shown = true), 0.1f)
    }

    @Test
    fun aFontFileIsAddedChosenAndRemoved() {
        openTheFontList()
        pickFile(font("VeraMono.ttf"))
        waitFor(hasText(string(R.string.settings_font_added, VERA)))
        val id = compose.runOnIdle { Settings.consoleFont.value }
        assertTrue(id, id.startsWith(ConsoleFonts.ADDED))
        assertEquals("the copy", 1, stored.listFiles()?.size)
        val remove = hasContentDescription(string(R.string.settings_font_remove, VERA)) and hasClickAction()
        scrollListTo(remove)
        checkAccessibility(isDialog())

        compose.onNode(remove).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(hasText(string(R.string.settings_font_removed, VERA)))
        assertEquals("the device's own, as the one chosen is gone", Settings.DEVICE_FONT, compose.runOnIdle { Settings.consoleFont.value })
        assertEquals("nothing left of it", 0, stored.listFiles()?.size)
        assertFalse(compose.runOnIdle { ConsoleFonts.lost })
    }

    @Test
    fun aFontPickedWhileAnotherIsCopiedStays() {
        compose.runOnIdle {
            ConsoleFonts.add(instrumentation.targetContext, Uri.fromFile(font("VeraMono.ttf")))
            Settings.consoleFont.set(ConsoleFonts.UBUNTU)
        }
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { ConsoleFonts.outcome } == ConsoleFonts.Outcome.Added(VERA) }
        assertEquals(ConsoleFonts.UBUNTU, compose.runOnIdle { Settings.consoleFont.value })
    }

    @Test
    fun theNextProfileStartsWithTheSizesOfAFontAsWideAsTheLast() {
        // Added, the very font the app has too
        add(font("UbuntuMono-R.ttf"))
        openTheGameScreen()
        // What the main window's size in Mudlet's pixels is worked out from
        session.mainArea(800, 600, 100, 40, 0, 0, 800, 600)
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.windows.state.charWidth } != null }
        val size = settledScreenSize()
        compose.runOnIdle { Settings.consoleFont.set(ConsoleFonts.UBUNTU) }
        assertEquals(size, settledScreenSize())

        val read = session.controlReceived.size
        compose.runOnIdle { EngineClient.openProfile("Another", null) {} }
        session.receive("openProfile")
        val before = session.controlReceived.drop(read).associateBy { it.optString("t") }
        assertTrue("sent before the profile opens: ${before.keys}", before.keys.containsAll(listOf("setScreenSize", "setMainWindowSize", "setMainWindowDevice")))
        assertEquals(size, before.getValue("setScreenSize").let { it.getInt("columns") to it.getInt("rows") })
    }

    @Test
    fun aFileThatIsNoSoundFontIsRefusedInWordsAndChangesNothing() {
        openTheFontList()
        val vera = font("VeraMono.ttf").readBytes()
        val endless = File(scratch, "endless.ttf")
        // Sparse: only its length is on the disk
        RandomAccessFile(endless, "rw").use {
            it.write(vera)
            it.setLength(FontStore.MAX_BYTES + 1)
        }
        for ((file, why) in listOf(
            file("notes.ttf", "You see a brass lantern here.".toByteArray()) to string(R.string.settings_font_not_a_font),
            file("short.ttf", vera.copyOf(vera.size / 2)) to string(R.string.settings_font_damaged),
            file("empty.otf", ByteArray(0)) to string(R.string.settings_font_not_a_font),
            endless to string(R.string.settings_font_too_large, FontStore.MAX_BYTES / (1024 * 1024)),
            File(scratch, "gone.ttf") to string(R.string.settings_font_not_copied),
        )) {
            pickFile(file)
            waitFor(hasText(why))
            assertEquals(why, Settings.DEVICE_FONT, compose.runOnIdle { Settings.consoleFont.value })
            assertEquals("$why: something of it is left", 0, stored.listFiles().orEmpty().size)
        }
        checkAccessibility(isDialog())
    }

    @Test
    fun aFontDamagedInsideIsRefusedOrDrawnButNeverEndsTheApp() {
        val vera = font("VeraMono.ttf").readBytes()
        val random = Random(1)
        openTheGameScreen()
        repeat(DAMAGED) { i ->
            val damaged = vera.copyOf()
            // Past the list of tables, which is checked by itself
            repeat(1 + random.nextInt(400)) { damaged[random.nextInt(TABLES_END, damaged.size)] = random.nextInt().toByte() }
            add(file("damaged$i.ttf", damaged))
            // Drawn in whatever was taken of it
            line("damaged $i")
            compose.waitForIdle()
        }
    }

    @Test
    fun aFontThatIsGoneGivesWayToTheDevicesOwnWhichIsSaid() = assertGivesWay { it.delete() }

    @Test
    fun aFontDamagedSinceItWasAddedGivesWayToo() = assertGivesWay { it.writeBytes(it.readBytes().copyOf(1000)) }

    private fun assertGivesWay(damage: (File) -> Unit) {
        add(font("UbuntuMono-R.ttf"))
        val id = compose.runOnIdle { Settings.consoleFont.value }
        assertTrue(id, id.startsWith(ConsoleFonts.ADDED))
        damage(stored.listFiles()!!.single())
        // As the app starts again, or a restore brought the setting alone
        compose.runOnIdle { ConsoleFonts.forgetOpened() }
        openTheFontList(rowSays = string(R.string.settings_font_lost))
        checkAccessibility(isDialog())
        compose.onNode(hasText(string(R.string.settings_font_close)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        backToTheProfiles()

        openTheGameScreen()
        waitFor(hasText(string(R.string.settings_font_lost)))
        assertEquals("the console's font", ConsoleFonts.DEVICE.family, layout("size").layoutInput.style.fontFamily)
        // The screen left while it says so, which the player may not have read: it is said again
        openTheFontList(rowSays = string(R.string.settings_font_lost))
        compose.onNode(hasText(string(R.string.settings_font_close)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        backToTheGame()
        waitFor(hasText(string(R.string.settings_font_lost)))
        // A newer message takes its place, and it comes back after that one
        val newer = hasText(string(R.string.send_error, "not connected"))
        // Shown only as the answer to something just sent
        compose.runOnIdle { assertTrue(EngineClient.front.sendCommand("north")) }
        session.receive("send")
        session.status("sendError", "not connected")
        waitFor(newer)
        assertEquals("the choice, until its loss was read", id, compose.runOnIdle { Settings.consoleFont.value })
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        waitFor(hasText(string(R.string.settings_font_lost)))
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { Settings.consoleFont.value } == Settings.DEVICE_FONT }
    }

    @Test
    fun aFontOfManyWidthsSaysSoAndItsColumnsWrappingLinksAndSelectionWork() {
        openTheFontList()
        // On every Android, and not monospaced
        pickFile(File(ROBOTO))
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { ConsoleFonts.outcome } is ConsoleFonts.Outcome.Added }
        val warning = hasText(string(R.string.settings_font_not_monospaced), substring = true)
        scrollListTo(warning and hasAnyAncestor(isDialog()))
        checkAccessibility(isDialog())
        compose.onNode(hasText(string(R.string.settings_font_close)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(warning and hasClickAction())
        backToTheProfiles()

        openTheGameScreen()
        // An average character's columns
        val columns = settledScreenSize().first
        val shown = layout("size").layoutInput
        val room = shown.constraints.maxWidth
        val paint = Paint(Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.createFromFile(ROBOTO)
            textSize = with(shown.density) { shown.style.fontSize.toPx() }
        }
        assertNear("columns of an average character in $room px", room / (paint.measureText(AVERAGE_SAMPLE) / AVERAGE_SAMPLE.length), columns + 0.5f, 1f)
        // A line past them wraps, whole
        val long = "wide words ".repeat(columns)
        line(long)
        val wrapped = layout(long)
        assertTrue(wrapped.lineCount > 1)
        for (row in 0 until wrapped.lineCount) assertTrue("row $row", wrapped.getLineRight(row) <= room + 1f)

        // A tap in the middle of a link's last letter follows it, one just past it does not
        val text = "iiii WWWW iiii"
        session.line(nextSeq++, text, listOf(listOf(0, 5, -1, -1, 0, 0), listOf(5, 4, -1, -1, RUN_UNDERLINE, LINK)))
        waitFor(hasText(text))
        val row = layout(text)
        compose.onNodeWithText(text).performTouchInput { click(row.getBoundingBox(8).center) }
        assertEquals(LINK, session.receive("followLink").getInt("link"))
        compose.onNodeWithText(text).performTouchInput { click(row.getBoundingBox(10).center) }
        session.assertNoRequest("followLink", 1_000)
        compose.onNodeWithText(text).performTouchInput { longClick(row.getBoundingBox(12).center) }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().single().config.getOrNull(SemanticsProperties.Selected) == true }
    }

    // Adds [file] as its list does, whatever comes of it
    private fun add(file: File) {
        compose.runOnIdle {
            ConsoleFonts.outcomeTold()
            ConsoleFonts.add(instrumentation.targetContext, Uri.fromFile(file))
        }
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { ConsoleFonts.outcome.let { it != null && it != ConsoleFonts.Outcome.Adding } } }
    }

    /** Picks [file] through the list's button, with this in place of Android's file picker. */
    private fun pickFile(file: File) {
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_OPEN_DOCUMENT) return null
                return Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            compose.onNode(hasText(string(R.string.settings_font_add)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(WAIT_MS) { compose.runOnIdle { ConsoleFonts.outcome.let { it != null && it != ConsoleFonts.Outcome.Adding } } }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    // A font of the app's own, as a file of the player's
    private fun font(name: String) = file(name, instrumentation.targetContext.assets.open("fonts/$name").use { it.readBytes() })

    private fun file(name: String, bytes: ByteArray) = File(scratch, name).apply { writeBytes(bytes) }

    private fun fontRow(value: String) = hasText(string(R.string.settings_font)) and hasText(value) and hasClickAction()

    /** Opens the Appearance page, from the game screen's menu or the profile list, and its list of fonts; the row says [rowSays]. */
    private fun openTheFontList(rowSays: String? = null) {
        if (compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty()) {
            compose.pickFromGameMenu(string(R.string.settings_title))
        } else {
            activate(hasContentDescription(string(R.string.settings_title)))
        }
        val page = hasText(string(R.string.settings_appearance)) and hasClickAction()
        compose.scrollSettingsHubTo(page)
        activate(page)
        val row = hasText(string(R.string.settings_font)) and hasClickAction()
        waitFor(row)
        compose.onNode(row).performScrollTo()
        if (rowSays != null) compose.onNode(row and hasText(rowSays)).assertIsDisplayed()
        activate(row)
        waitFor(hasText(string(R.string.settings_font_add)))
    }

    private fun scrollListTo(node: SemanticsMatcher) {
        waitFor(hasScrollToNodeAction() and hasAnyAncestor(isDialog()))
        compose.onNode(hasScrollToNodeAction() and hasAnyAncestor(isDialog())).performScrollToNode(node)
        compose.waitForIdle()
    }

    private fun pick(name: String) {
        val choice = hasText(name) and hasClickAction() and hasAnyAncestor(isDialog())
        scrollListTo(choice)
        compose.onNode(choice).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
    }

    private fun backToTheGame() {
        // The page, then the settings
        activate(hasContentDescription(string(R.string.navigate_back)))
        activate(hasContentDescription(string(R.string.navigate_back)))
        waitFor(hasTestTag(GAME_TITLE_TAG))
    }

    private fun backToTheProfiles() {
        activate(hasContentDescription(string(R.string.navigate_back)))
        activate(hasContentDescription(string(R.string.navigate_back)))
        waitFor(hasContentDescription(string(R.string.settings_title)))
    }

    private fun openTheGameScreen() {
        session.profiles(listOf(GAME))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        line("size")
    }

    private fun line(text: String) {
        session.line(nextSeq++, text)
        waitFor(hasText(text))
    }

    // The width of a character of the line [text] in the console, which it is sent to unless [shown] there already
    private fun width(text: String, shown: Boolean = false): Float {
        if (!shown || compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty()) line(text)
        compose.waitForIdle()
        return layout(text).getLineRight(0) / text.length
    }

    /** The screen size once it has held for a second, which the engine has been sent. */
    private fun settledScreenSize(): Pair<Int, Int> {
        var last: Pair<Int, Int>? = null
        var since = SystemClock.elapsedRealtime()
        compose.waitUntil(WAIT_MS) {
            val now = compose.runOnIdle { EngineClient.screenSize }
            if (now != last) {
                last = now
                since = SystemClock.elapsedRealtime()
            }
            now != null && SystemClock.elapsedRealtime() - since >= SETTLE_MS
        }
        val size = last!!
        val sent: (JSONObject) -> Boolean = { it.getInt("columns") to it.getInt("rows") == size }
        val earlier = session.received.lastOrNull { it.optString("t") == "setScreenSize" }
        if (earlier != null && sent(earlier)) return size
        while (true) if (sent(session.receive("setScreenSize"))) return size
    }

    /** A line as many characters wide as [size] says fits on one line of the console, and one more does not. */
    private fun assertConsoleFits(size: Pair<Int, Int>) {
        val full = "x".repeat(size.first)
        val over = "y".repeat(size.first + 1)
        line(full)
        line(over)
        assertEquals("${full.length} characters on one line", 1, layout(full).lineCount)
        assertEquals("${over.length} characters wrap", 2, layout(over).lineCount)
        session.clear()
        line("size")
    }

    private fun layout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private fun assertNear(what: String, expected: Float, actual: Float, within: Float) = assertTrue("$what: $actual, not $expected", abs(actual - expected) <= within)

    private fun checkAccessibility(window: SemanticsMatcher) {
        compose.onNode(isRoot() and hasAnyDescendant(window)).tryPerformAccessibilityChecks()
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on its window. */
    private fun activate(label: SemanticsMatcher) {
        val node = label and hasClickAction()
        waitFor(node)
        checkAccessibility(node)
        compose.onNode(node).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private companion object {
        val GAME = Profile("Fonts", "127.0.0.1", 4000, false, "", false)

        const val UBUNTU = "Ubuntu Mono"
        const val VERA = "Bitstream Vera Sans Mono"
        const val ROBOTO = "/system/fonts/Roboto-Regular.ttf"
        const val LINK = 7
        const val DAMAGED = 25

        // Where the list of the tables of VeraMono.ttf ends
        const val TABLES_END = 12 + 16 * 20
        const val WAIT_MS = 10_000L

        // Well past the console's own wait before it sends a size
        const val SETTLE_MS = 1_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
