package org.mudlet.android.ui.tv

import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.Window
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.input.ImeAction
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.KeyBinding
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngine
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator, a remote's D-pad alone: it walks the profile list to a game and opens it; on the game
 * screen its up from the input line puts the caret on the last line, as the caret key does, and moves it a line at a
 * time, its centre opens the line's actions, and its down past the last line, or Back, goes back to the input line. A
 * remote's up runs no key binding; a keyboard's does, as on the desktop.
 */
@RunWith(AndroidJUnit4::class)
class TvRemoteTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(object : org.junit.rules.ExternalResource() {
        override fun before() {
            val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("am force-stop com.google.android.inputmethod.latin")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
        }
    }).around(compose)

    private lateinit var session: FakeEngine.Session
    private var nextSeq = 1L

    private val password = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)

    // Not the map's search field, which a TV's wide screen shows beside the text
    private val input = hasSetTextAction() and !password and SemanticsMatcher.expectValue(SemanticsProperties.ImeAction, ImeAction.Send)

    @Before
    fun showTheProfiles() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        compose.enableAccessibilityChecksOfWhatShows()
        // A new engine instance for each test: EngineClient lives as long as the process, and would keep an earlier
        // test's game and lines for the engine it last attached to
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
    }

    @Test
    fun theRemoteWalksToAGameAndOpensIt() {
        val connect = hasContentDescription(string(R.string.profile_connect_to, GAME.name))
        waitFor(connect)
        compose.onRoot().tryPerformAccessibilityChecks()
        repeat(6) { if (!focusedNow(connect)) remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertTrue("the remote's down did not reach the game's Connect: the focus is on ${focus()}", focusedNow(connect))
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
    }

    @Test
    fun aRemotesUpReadsTheLinesAndItsCentreOpensALinesActions() {
        openTheGame()
        for (text in listOf("The first line.", "The second line.", "The third line.")) line(text)
        compose.onNode(input).requestFocus()
        waitForInput()

        remote(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("The third line.")
        compose.onRoot().tryPerformAccessibilityChecks()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("The second line.")

        // Its actions, those TalkBack offers on the line, in a menu the remote walks
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        val copy = string(R.string.console_copy_line)
        waitFor(hasText(copy) and hasClickAction())
        compose.onNode(isRoot() and hasAnyDescendant(hasText(copy))).tryPerformAccessibilityChecks()
        repeat(4) { if (!focusedNow(hasText(copy))) remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertTrue("the remote did not reach \"$copy\": the focus is on ${focus()}", focusedNow(hasText(copy)))
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(copy)).fetchSemanticsNodes().isEmpty() }
        assertEquals("The second line.", compose.runOnIdle { clipboard().primaryClip?.getItemAt(0)?.text?.toString() })
        waitForFocus("The second line.")

        // Back closes the menu and leaves the caret where it was
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText(copy))
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(copy)).fetchSemanticsNodes().isEmpty() }
        waitForFocus("The second line.")

        // Down past the last line goes back to the input line, and so does Back
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("The third line.")
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForInput()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("The third line.")
        remote(KeyEvent.KEYCODE_BACK)
        waitForInput()
    }

    @Test
    fun aRemotesUpRunsNoKeyBindingAndAKeyboardsDoes() {
        openTheGame()
        val up = KeyBinding(QT_KEY_UP, 0)
        session.send(JSONObject().put("t", "keyBindings").put("keys", JSONArray().put(JSONObject().put("key", up.key).put("modifiers", up.modifiers))))
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.windows.keyBindings } == setOf(up) }
        line("A line.")
        compose.onNode(input).requestFocus()
        waitForInput()

        remote(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("A line.")
        session.assertNoRequest("pressKey", 500)
        remote(KeyEvent.KEYCODE_BACK)
        waitForInput()

        key(KeyEvent.KEYCODE_DPAD_UP, InputDevice.SOURCE_KEYBOARD)
        val bound = session.receive("pressKey")
        assertEquals(listOf(up.key, up.modifiers), listOf(bound.getInt("key"), bound.getInt("modifiers")))
        waitForInput()
    }

    private fun openTheGame() {
        compose.onNode(hasContentDescription(string(R.string.profile_connect_to, GAME.name)) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
    }

    private fun remote(code: Int) = key(code, InputDevice.SOURCE_DPAD)

    // As the system injects it: a remote's from the D-pad source, a keyboard's from the keyboard's
    private fun key(code: Int, source: Int) {
        keys
        // A key injected before the window has the input focus, as while it opens, goes nowhere
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { compose.activity.hasWindowFocus() } || compose.onAllNodes(androidx.compose.ui.test.isPopup()).fetchSemanticsNodes().isNotEmpty() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val now = SystemClock.uptimeMillis()
        for ((action, time) in listOf(KeyEvent.ACTION_DOWN to now, KeyEvent.ACTION_UP to now + 50)) {
            instrumentation.sendKeySync(KeyEvent(now, time, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, source))
        }
        compose.waitForIdle()
    }

    private fun line(text: String) {
        session.line(nextSeq++, text)
        waitFor(hasText(text))
    }

    private fun clipboard() = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun focusedNow(matcher: SemanticsMatcher) = compose.onAllNodes(matcher and isFocused()).fetchSemanticsNodes().isNotEmpty()

    // What has the focus, for a failure's message
    private fun focus(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.describe() }.ifEmpty { "nothing" } +
        compose.runOnIdle {
            val activity = compose.activity
            val ime = ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())
            " (window focus ${activity.hasWindowFocus()}, touch mode ${activity.window.decorView.isInTouchMode}, keyboard shown $ime, " +
                "view focus ${activity.currentFocus?.javaClass?.simpleName}; of the keys sent, ${keys.reached} reached the window and it took ${keys.taken})"
        }

    // Counts what the Activity's window does with the keys sent, for a failure's message
    private class KeyCount(private val inner: Window.Callback) : Window.Callback by inner {
        var reached = 0
        var taken = 0

        override fun dispatchKeyEvent(event: KeyEvent): Boolean = inner.dispatchKeyEvent(event).also {
            if (event.action == KeyEvent.ACTION_DOWN) {
                reached++
                if (it) taken++
            }
        }
    }

    private val keys by lazy { compose.runOnIdle { KeyCount(compose.activity.window.callback).also { compose.activity.window.callback = it } } }

    private fun SemanticsNode.describe(): String {
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text }
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
        return "[text=$text description=$description at $boundsInWindow]"
    }

    private fun waitForFocus(text: String) = try {
        compose.waitUntil(WAIT_MS) { focusedNow(hasText(text)) }
    } catch (e: Throwable) {
        throw AssertionError("\"$text\" did not take the focus, which is on ${focus()}", e)
    }

    private fun waitForInput() = try {
        compose.waitUntil(WAIT_MS) { focusedNow(input) }
    } catch (e: Throwable) {
        throw AssertionError("the input line did not take the focus, which is on ${focus()}", e)
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)
        const val WAIT_MS = 10_000L
        const val INSTANCE = "fake-tv-remote"

        // Qt's Key_Up, as key bindings name it
        const val QT_KEY_UP = 0x01000013

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
