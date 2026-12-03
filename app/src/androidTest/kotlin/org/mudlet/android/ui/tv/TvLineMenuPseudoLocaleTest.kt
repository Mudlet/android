package org.mudlet.android.ui.tv

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.ImeAction
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.AppLocaleRule
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG

/**
 * The menu of a line's actions a TV remote's centre opens, in the debug build's pseudo-locales, as PseudoLocaleTest
 * checks the screens: each item's text is whole and within the menu.
 */
@RunWith(Parameterized::class)
class TvLineMenuPseudoLocaleTest(private val locale: String, private val gate: Boolean, private val run: Int) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(RestartedKeyboard()).around(AppLocaleRule(locale)).around(compose)

    private val game = Profile("line menu pseudo ${System.nanoTime()}", "127.0.0.1", 4000, false, "", false)

    // Not the map's search field, which a TV's wide screen shows beside the text
    private val input = hasSetTextAction() and !SemanticsMatcher.keyIsDefined(SemanticsProperties.Password) and
        SemanticsMatcher.expectValue(SemanticsProperties.ImeAction, ImeAction.Send)

    @Before
    fun openTheGame() {
        compose.enableAccessibilityChecksOfWhatShows()
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        val session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(game), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(game) }
        val connect = hasContentDescription(string(R.string.profile_connect_to, game.name)) and hasClickAction()
        waitFor(connect)
        compose.onNode(connect).performSemanticsAction(SemanticsActions.OnClick)
        session.profiles(listOf(game), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        session.line(1, LINE)
        waitFor(hasText(LINE))
    }

    private val delivered = java.util.Collections.synchronizedList(ArrayList<String>())

    private fun state(): String {
        val windowFocus = compose.runOnIdle { compose.activity.hasWindowFocus() }
        val ime = compose.runOnIdle { androidx.core.view.ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) }
        val win = shell("dumpsys window").lines().filter { it.contains("mCurrentFocus") || it.contains("mFocusedApp") || it.contains("mFocusedWindow") }.joinToString(" | ") { it.trim() }
        val im = shell("dumpsys input_method").lines().filter { l -> listOf("mInputShown", "mCurFocusedWindow=", "mCurFocusedWindowSoftInputMode", "mServedView", "mCurId", "isInputViewShown", "mImeWindowVis", "mCurClient").any { l.contains(it) } }.take(12).joinToString(" | ") { it.trim() }
        val view = compose.runOnIdle {
            val decor = compose.activity.window.decorView
            val focused = decor.findFocus()
            "touchMode=${decor.isInTouchMode} decorHasFocus=${decor.hasFocus()} focused=${focused?.javaClass?.simpleName} focusedDescendantFocusability=${(focused as? android.view.ViewGroup)?.descendantFocusability} focusableInTouchMode=${focused?.isFocusableInTouchMode}"
        }
        val touch = shell("dumpsys window").lines().filter { it.contains("TouchMode", ignoreCase = true) }.take(4).joinToString(" | ") { it.trim() }
        return "DIAG[$locale notTouch=$gate run=$run] keys=${org.mudlet.android.ui.diag.DiagKeys.log.takeLast(40)} $view wmTouch=<$touch> windowFocus=$windowFocus ime=$ime delivered=$delivered win=<$win> im=<$im>"
    }

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { fd -> android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() } }

    @Test
    fun eachItemFits() {
        org.mudlet.android.ui.diag.DiagKeys.log.clear()
        compose.runOnUiThread {
            val window = compose.activity.window
            val original = window.callback
            window.callback = object : android.view.Window.Callback by original {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    delivered += "${event.keyCode}/${event.action}"
                    org.mudlet.android.ui.diag.DiagKeys.add("callback:${event.keyCode}/${event.action}")
                    return original.dispatchKeyEvent(event)
                }
            }
            val tree = window.decorView.viewTreeObserver
            tree.addOnTouchModeChangeListener { org.mudlet.android.ui.diag.DiagKeys.add("touchMode:$it") }
            tree.addOnGlobalFocusChangeListener { old, new -> org.mudlet.android.ui.diag.DiagKeys.add("viewFocus:${old?.javaClass?.simpleName}->${new?.javaClass?.simpleName}") }
            tree.addOnWindowFocusChangeListener { org.mudlet.android.ui.diag.DiagKeys.add("windowFocus:$it") }
        }
        compose.runOnUiThread {
            org.mudlet.android.ui.diag.DiagKeys.add("start touch=${compose.activity.window.decorView.isInTouchMode}")
        }
        compose.onNode(input).requestFocus()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(input and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        if (gate) InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.waitForIdle()
        val before = state()
        android.util.Log.i("TvDiag", "before: $before")
        remote(KeyEvent.KEYCODE_DPAD_UP)
        try {
            waitFor(hasText(LINE) and isFocused())
        } catch (e: Throwable) {
            throw AssertionError("$locale: the remote's up did not put the caret on the line. BEFORE: $before AFTER: ${state()}", e)
        }
        val atCaret = state()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        val copy = string(R.string.console_copy_line)
        try {
            waitFor(hasText(copy) and hasClickAction())
        } catch (e: Throwable) {
            throw AssertionError("$locale: CENTRE-LOST AT-CARET: $atCaret AFTER: ${state()}", e)
        }
        // The open menu is a window, and a root, of its own
        val root = isRoot() and hasAnyDescendant(hasText(copy))
        compose.onNode(root).tryPerformAccessibilityChecks()
        val width = compose.onNode(root, useUnmergedTree = true).fetchSemanticsNode().size.width
        val items = compose.onAllNodes(hasAnyAncestor(root) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue("$locale: the menu has no \"$copy\"", items.any { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text == copy })
        for (node in items) {
            val item = node.config[SemanticsProperties.Text].joinToString { it.text }
            val layouts = ArrayList<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val layout = layouts.singleOrNull() ?: throw AssertionError("$locale: no layout for \"$item\"")
            assertFalse("$locale: \"$item\" is cut short", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
            assertFalse("$locale: \"$item\" has more lines than it may show", layout.multiParagraph.didExceedMaxLines)
            assertFalse("$locale: \"$item\" is ${layout.multiParagraph.height} px tall in its ${layout.size} box", layout.multiParagraph.height > layout.size.height + SLACK_PX)
            val bounds = node.boundsInRoot
            assertTrue("$locale: \"$item\" at $bounds is outside its menu's width $width", bounds.left >= -SLACK_PX && bounds.right <= width + SLACK_PX)
        }
        // Closed, as a menu's window left open would take the next test's keys
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(copy)).fetchSemanticsNodes().isEmpty() }
        throw AssertionError("DIAG-OK keys=${org.mudlet.android.ui.diag.DiagKeys.log.takeLast(40)}")
    }

    // As the system injects a remote's key: from the D-pad source
    private fun remote(code: Int) {
        val now = SystemClock.uptimeMillis()
        for ((action, time) in listOf(KeyEvent.ACTION_DOWN to now, KeyEvent.ACTION_UP to now + 50)) {
            InstrumentationRegistry.getInstrumentation()
                .sendKeySync(KeyEvent(now, time, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD))
        }
        compose.waitForIdle()
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    companion object {
        private const val INSTANCE = "fake-line-menu-pseudo"
        private const val LINE = "A line of the game's text."
        private const val WAIT_MS = 10_000L
        private const val TIMEOUT_MS = 240_000L

        // Rounding of the bounds to pixels
        private const val SLACK_PX = 1f

        @JvmStatic
        @Parameterized.Parameters(name = "{0}-n{1}-{2}")
        fun locales() = listOf(arrayOf<Any>("en-XA", false, 1), arrayOf<Any>("ar-XB", false, 2), arrayOf<Any>("en-XA", false, 3), arrayOf<Any>("ar-XB", false, 4), arrayOf<Any>("en-XA", false, 5), arrayOf<Any>("ar-XB", false, 6), arrayOf<Any>("en-XA", false, 7), arrayOf<Any>("ar-XB", false, 8), arrayOf<Any>("en-XA", false, 9), arrayOf<Any>("ar-XB", false, 10), arrayOf<Any>("en-XA", false, 11), arrayOf<Any>("ar-XB", false, 12), arrayOf<Any>("en-XA", false, 13), arrayOf<Any>("ar-XB", false, 14))
    }
}
