package org.mudlet.android.ui.tv

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngine
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.scripts.LUA_EDITOR_TAG
import org.mudlet.android.ui.scripts.SCRIPT_ITEM_TAG
import org.mudlet.android.ui.scripts.SCRIPT_LIBRARY_TAG
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator, a remote's D-pad alone in the script editor: it walks the library to an item and opens
 * it, and walks the item's page, its fields and its Lua, down to the button that goes to the game, with no on-screen
 * keyboard coming up as it passes a field; its centre on the Lua brings the keyboard up, Back puts it away, and the
 * D-pad goes on from there.
 */
@RunWith(AndroidJUnit4::class)
class TvScriptEditorTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(RestartedKeyboard()).around(compose)

    private lateinit var session: FakeEngine.Session
    private var showWithHardKeyboard: String? = null
    private val game = Profile("scripts ${System.nanoTime()}", "127.0.0.1", 4000, false, "", false)

    private val library = hasTestTag(SCRIPT_LIBRARY_TAG)
    private val page = hasTestTag(SCRIPT_ITEM_TAG)
    private val editor = hasTestTag(LUA_EDITOR_TAG)
    private val toGame by lazy { hasContentDescription(string(R.string.scripts_back_to_game)) and hasClickAction() }

    /**
     * A key from a D-pad the system has, as a remote's comes: the text fields move the focus on a D-pad's arrows only
     * from a device that has one and is not virtual, as an injected key's usual device is.
     */
    private val remoteDevice: Int by lazy {
        val device = InputDevice.getDeviceIds().firstOrNull { id ->
            InputDevice.getDevice(id)?.let { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_DPAD) } == true
        }
        assertNotNull("the emulator has no D-pad to send the remote's keys from", device)
        device!!
    }

    @Before
    fun openTheLibrary() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        // The emulator has a hardware keyboard, with which Android shows no on-screen one unless told to; a TV has none
        showWithHardKeyboard = shell("settings get secure $SHOW_WITH_HARD_KEYBOARD").trim()
        shell("settings put secure $SHOW_WITH_HARD_KEYBOARD 1")
        compose.enableAccessibilityChecksOfWhatShows()
        // A new engine instance for each test, so no item of an earlier test is kept
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(game), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(game) }
        click(hasContentDescription(string(R.string.profile_connect_to, game.name)))
        session.profiles(listOf(game), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        click(hasContentDescription(string(R.string.scripts_open, game.name)))
        val asked = (1..6).map { received("scriptItems") }
        for (request in asked) {
            val kind = request.getString("kind")
            items(kind, if (kind == "trigger") listOf(node(1, 0, "Combat", folder = true), node(3, 0, "Greet")) else emptyList(), request)
        }
        waitFor(row("Greet"))
    }

    @After
    fun restoreTheSetting() {
        val was = showWithHardKeyboard?.takeUnless { it == "null" || it.isEmpty() }
        shell(if (was == null) "settings delete secure $SHOW_WITH_HARD_KEYBOARD" else "settings put secure $SHOW_WITH_HARD_KEYBOARD $was")
    }

    @Test
    fun theRemoteWalksToAnItemAndDownItsPageWithNoKeyboard() {
        openGreetByRemote()
        walkDownTo("the Lua", editor)
        // Long enough for a keyboard the focus brought up to show
        SystemClock.sleep(KEYBOARD_SHOWS_MS)
        assertFalse("the Lua's focus brought up the on-screen keyboard", keyboardShows())
        compose.onRoot().tryPerformAccessibilityChecks()
        walkDownTo("the button to the game", toGame)
    }

    @Test
    fun theRemotesCentreOnTheLuaBringsUpTheKeyboardAndBackPutsItAway() {
        openGreetByRemote()
        walkDownTo("the Lua", editor)
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        try {
            compose.waitUntil(WAIT_MS) { keyboardShows() }
        } catch (e: Throwable) {
            throw AssertionError("the remote's centre on the Lua did not bring up the on-screen keyboard", e)
        }
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(WAIT_MS) { !keyboardShows() }
        assertTrue("Back from the keyboard took the focus off the Lua, to ${focus()}", focusedNow(editor))
        walkDownTo("the button to the game", toGame)
    }

    private fun openGreetByRemote() {
        walkDownTo("Greet in the library", row("Greet"))
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        val open = received("scriptItem")
        assertEquals(3, open.getInt("item"))
        session.send(JSONObject().put("t", "scriptItem").put("kind", "trigger").put("fields", trigger(3, 0, "Greet")).put("re", open.get("id")))
        waitFor(hasText("Greet") and hasSetTextAction() and hasAnyAncestor(page))
    }

    // Each step down must move the focus: one that stays, as when a keyboard has taken the D-pad, fails at once
    private fun walkDownTo(what: String, target: SemanticsMatcher) {
        repeat(MAX_STEPS) {
            if (focusedNow(target)) return
            val before = focus()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            val after = focus()
            if (after == before) throw AssertionError("the remote's down, on the way to $what, did not move the focus from $before (keyboard shows: ${keyboardShows()})")
        }
        assertTrue("the remote's down did not reach $what in $MAX_STEPS steps: the focus is on ${focus()}", focusedNow(target))
    }

    private fun remote(code: Int) {
        // A key injected before the window has the input focus, as while it opens, goes nowhere; a menu's popup takes it
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { compose.activity.hasWindowFocus() } || compose.onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty() }
        val now = SystemClock.uptimeMillis()
        for ((action, time) in listOf(KeyEvent.ACTION_DOWN to now, KeyEvent.ACTION_UP to now + 50)) {
            InstrumentationRegistry.getInstrumentation().sendKeySync(KeyEvent(now, time, action, code, 0, 0, remoteDevice, 0, 0, InputDevice.SOURCE_DPAD))
        }
        compose.waitForIdle()
    }

    private fun keyboardShows(): Boolean = compose.runOnIdle {
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }

    private fun focusedNow(matcher: SemanticsMatcher) = compose.onAllNodes(matcher and isFocused()).fetchSemanticsNodes().isNotEmpty()

    // What has the focus, for a failure's message and to see that a key moved it
    private fun focus(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.describe() }.ifEmpty { "nothing" }

    private fun SemanticsNode.describe(): String {
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text }
        val edited = config.getOrNull(SemanticsProperties.EditableText)?.text
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
        return "[text=$text edited=$edited description=$description at $boundsInWindow]"
    }

    private fun click(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun received(type: String): JSONObject {
        compose.waitForIdle()
        return session.receive(type)
    }

    private fun node(id: Int, parent: Int, name: String, folder: Boolean = false): JSONObject = JSONObject()
        .put("id", id).put("parent", parent).put("name", name).put("folder", folder).put("enabled", true).put("active", true)
        .put("package", "").put("error", "").put("summary", "")

    private fun trigger(id: Int, parent: Int, name: String): JSONObject = node(id, parent, name)
        .put("script", "send(\"wave\")").put("patterns", JSONArray().put(JSONObject().put("text", "You wave").put("type", "substring")))
        .put("command", "").put("lineDelta", -1).put("matchAll", false).put("filter", false).put("fireLength", 0).put("sound", false)
        .put("soundFile", "").put("highlight", false).put("highlightFg", "").put("highlightBg", "")

    private fun items(kind: String, items: List<JSONObject>, request: JSONObject) = session.send(JSONObject().put("t", "scriptItems").put("kind", kind).put("items", JSONArray(items)).put("re", request.get("id")))

    /** A library row: the item's name, which opens it. */
    private fun row(name: String) = hasText(name) and hasClickAction() and hasAnyAncestor(library)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() } }

    private companion object {
        const val INSTANCE = "fake-tv-scripts"
        const val SHOW_WITH_HARD_KEYBOARD = "show_ime_with_hard_keyboard"
        const val MAX_STEPS = 30
        const val WAIT_MS = 10_000L
        const val KEYBOARD_SHOWS_MS = 2_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
