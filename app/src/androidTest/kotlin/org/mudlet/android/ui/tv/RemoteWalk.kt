package org.mudlet.android.ui.tv

import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.View
import android.view.Window
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource
import org.mudlet.android.ui.MainActivity
import java.util.concurrent.atomic.AtomicInteger

/**
 * A remote's walk through the app by [remote], for the TV tests: where its keys took the focus, and whether the
 * on-screen keyboard shows. [path] holds each key and where the focus went, for a failure's message.
 */
internal class RemoteWalk(private val compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, private val remote: UinputRemote) {
    val path = StringBuilder()

    // How many keys the activity has had released, for pressToTheApp()
    private val released = AtomicInteger()

    /** Toward the end of a line: the right, or the left in a right-to-left language. */
    val across by lazy { if (compose.activity.window.decorView.layoutDirection == View.LAYOUT_DIRECTION_RTL) LEFT else RIGHT }

    /** Counts the keys the activity has, for [pressToTheApp]; called once the activity is up. */
    fun countKeys() = compose.runOnUiThread {
        val window = compose.activity.window
        val app = window.callback
        window.callback = object : Window.Callback by app {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean = app.dispatchKeyEvent(event).also { if (event.action == KeyEvent.ACTION_UP) released.incrementAndGet() }
        }
    }

    /**
     * Presses [keys] in turn, each until the focus is on [target] or stays where it was, as a key that moves nothing
     * does: one a keyboard has taken, or at the edge of what that key reaches.
     */
    fun walkTo(what: String, target: SemanticsMatcher, vararg keys: Int) {
        for (key in keys) {
            repeat(MAX_STEPS) {
                if (focusedNow(target)) return
                if (!step(key)) return@repeat
            }
            if (focusedNow(target)) return
        }
        if (!focusedNow(target)) throw AssertionError("the remote did not reach $what; the focus is on ${focus()}, keyboard shows: ${keyboardShows()}")
    }

    /** Presses [key], and whether the focus went anywhere. */
    fun step(key: Int): Boolean {
        val before = focus()
        press(key)
        return awaitFocusFrom(before)
    }

    /**
     * Looks for [target] as a player who does not know where it is: from the top of the screen straight down, then again
     * along each row to its ends on the way.
     */
    fun find(what: String, target: SemanticsMatcher) {
        fun along(key: Int, steps: Int = MAX_STEPS): Boolean {
            repeat(steps) { if (focusedNow(target) || !step(key)) return focusedNow(target) }
            return focusedNow(target)
        }
        if (along(UP) || along(DOWN, MAX_ROWS) || along(UP)) return
        for (row in 1..MAX_ROWS) {
            if (along(LEFT) || along(RIGHT) || along(DOWN, steps = 1)) return
        }
        throw AssertionError("the remote did not find $what; the focus is on ${focus()}; its keys:\n$path")
    }

    // The keys come through the system, so after press() returns
    private fun awaitFocusFrom(before: String): Boolean = try {
        compose.waitUntil(MOVE_MS) { focus() != before }
        true
    } catch (_: ComposeTimeoutException) {
        false
    } finally {
        path.append("  -> ${focus()}${if (keyboardShows()) ", keyboard" else ""}\n")
    }

    fun press(key: Int) {
        // A key sent before the window has the input focus, as while it opens, goes nowhere; a menu's popup takes it
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { compose.activity.hasWindowFocus() } || compose.onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty() }
        path.append(KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_")).append('\n')
        remote.press(key)
    }

    /**
     * As [press], then waits for the activity to have the key, for a read of the fake engine's socket to follow: that read
     * blocks the test thread, and what the key starts, such as an item page's request for its fields, then waited for it
     * to give up.
     */
    fun pressToTheApp(key: Int) {
        val before = released.get()
        press(key)
        compose.waitUntil(WAIT_MS) { released.get() > before }
    }

    fun awaitKeyboard(what: String, shows: Boolean) = try {
        compose.waitUntil(WAIT_MS) { keyboardShows() == shows }
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("waited for $what: the on-screen keyboard ${if (shows) "did not come up" else "stayed up"}; the focus is on ${focus()}", e)
    }

    fun keyboardShows(): Boolean = compose.runOnIdle {
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }

    fun focusedNow(matcher: SemanticsMatcher) = compose.onAllNodes(matcher and isFocused()).fetchSemanticsNodes().isNotEmpty()

    fun focus(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.describe() }.ifEmpty { "nothing" }

    private fun SemanticsNode.describe(): String {
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text }
        val edited = config.getOrNull(SemanticsProperties.EditableText)?.text
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
        val said = listOfNotNull(text, edited?.let { "\"$it\"" }, description).joinToString(" ").take(DESCRIBED)
        return "[$said at ${boundsInWindow.left.toInt()},${boundsInWindow.top.toInt()}]"
    }

    companion object {
        const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
        const val UP = KeyEvent.KEYCODE_DPAD_UP
        const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
        const val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT
        const val CENTRE = KeyEvent.KEYCODE_DPAD_CENTER
        const val BACK = KeyEvent.KEYCODE_BACK
        const val WAIT_MS = 10_000L
        private const val MAX_STEPS = 25
        private const val MAX_ROWS = 8
        private const val DESCRIBED = 60
        private const val MOVE_MS = 2_000L
    }
}

/**
 * The on-screen keyboard shown while a hardware keyboard is there: the emulator has one, with which Android shows no
 * on-screen keyboard unless told to, and a TV has none.
 */
internal class OnScreenKeyboard : ExternalResource() {
    private var was: String? = null

    override fun before() {
        was = shell("settings get secure $SHOW_WITH_HARD_KEYBOARD").trim()
        shell("settings put secure $SHOW_WITH_HARD_KEYBOARD 1")
    }

    override fun after() {
        val was = was?.takeUnless { it == "null" || it.isEmpty() }
        shell(if (was == null) "settings delete secure $SHOW_WITH_HARD_KEYBOARD" else "settings put secure $SHOW_WITH_HARD_KEYBOARD $was")
    }

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() } }

    private companion object {
        const val SHOW_WITH_HARD_KEYBOARD = "show_ime_with_hard_keyboard"
    }
}
