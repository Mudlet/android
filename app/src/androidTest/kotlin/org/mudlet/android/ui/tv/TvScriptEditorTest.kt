package org.mudlet.android.ui.tv

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.data.Settings.ScriptEditorDesign
import org.mudlet.android.ui.AppLocaleRule
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.ScriptDesignHarness
import org.mudlet.android.ui.ScriptEditorDesignRule
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator, each design of the script editor by a remote alone, in the debug build's pseudo-locales:
 * the D-pad walks the library to an item and its centre opens it; the D-pad walks to its Lua with no on-screen keyboard
 * coming up on the fields it passes; the centre brings the keyboard up to type with, and Back puts it away; the D-pad
 * goes on to the design's Apply, or One page's Done, whose centre saves the item; and Back goes back to the game. What
 * shows on the way passes the accessibility checks, and its text fits.
 */
@RunWith(Parameterized::class)
class TvScriptEditorTest(private val design: ScriptEditorDesign, private val locale: String, @Suppress("unused") private val n: Int) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val remote = UinputRemote()
    private val t = ScriptDesignHarness(compose, fake)

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(ScriptDesignHarness.TIMEOUT_MS)).around(fake).around(ScriptEditorDesignRule(design))
        .around(RestartedKeyboard()).around(AppLocaleRule(locale)).around(remote).around(compose)

    private var showWithHardKeyboard: String? = null

    // Each key and where the focus went, for a failure's message
    private val path = StringBuilder()

    // Toward the item beside the library, which a TV's width shows; on the left in a right-to-left language
    private val across by lazy { if (compose.activity.window.decorView.layoutDirection == View.LAYOUT_DIRECTION_RTL) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT }

    private val keyLog = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val samples = java.util.Collections.synchronizedList(mutableListOf<String>())

    @Before
    fun openTheLibrary() {
        compose.runOnUiThread {
            val w = compose.activity.window
            val original = w.callback
            w.callback = object : android.view.Window.Callback by original {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    val r = original.dispatchKeyEvent(event)
                    keyLog.add("${KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")} a=${event.action} rep=${event.repeatCount} at=${event.eventTime} now=${SystemClock.uptimeMillis()} handled=$r")
                    return r
                }
            }
        }
        compose.runOnUiThread {
            var last = ""
            val activity = compose.activity
            val root = activity.window.decorView
            fun focusedText(n: SemanticsNode): String? {
                fun words(m: SemanticsNode): String = listOfNotNull(m.config.getOrNull(SemanticsProperties.Text)?.joinToString(), m.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()).joinToString("/") + m.children.joinToString("") { words(it) }
                if (n.config.getOrNull(SemanticsProperties.Focused) == true) return words(n).take(40) + "@" + n.boundsInRoot.top.toInt()
                for (c in n.children) focusedText(c)?.let { return it }
                return null
            }
            fun composeView(v: View): androidx.compose.ui.node.RootForTest? = (v as? androidx.compose.ui.node.RootForTest) ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { composeView(g.getChildAt(it)) } }
            val cv = composeView(root)
            val callback = object : android.view.Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (activity.isDestroyed) return
                    val f = runCatching { cv?.semanticsOwner?.unmergedRootSemanticsNode?.let { focusedText(it) } ?: "none" }.getOrElse { "err" }
                    val v = activity.currentFocus?.javaClass?.simpleName ?: "none"
                    val now = "c=$f v=$v fr=${runCatching { t.session.received.size }.getOrDefault(-1)} k=${keyLog.size}"
                    if (now != last) samples.add("${SystemClock.uptimeMillis()} $now")
                    last = now
                    if (samples.size < 2_000) android.view.Choreographer.getInstance().postFrameCallback(this)
                }
            }
            android.view.Choreographer.getInstance().postFrameCallback(callback)
        }
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        // The emulator has a hardware keyboard, with which Android shows no on-screen one unless told to; a TV has none
        showWithHardKeyboard = shell("settings get secure $SHOW_WITH_HARD_KEYBOARD").trim()
        shell("settings put secure $SHOW_WITH_HARD_KEYBOARD 1")
        compose.enableAccessibilityChecksOfWhatShows()
        t.openGame()
        // Not openLibrary(), which waits for Greet to show: in en-XA the kinds' chips, one to a line in the library's
        // pane, put it below the screen until the remote goes down to it
        t.activate(hasContentDescription(t.string(R.string.scripts_open, t.game.name)))
        t.answerLists()
    }

    @After
    fun restoreTheSetting() {
        val was = showWithHardKeyboard?.takeUnless { it == "null" || it.isEmpty() }
        shell(if (was == null) "settings delete secure $SHOW_WITH_HARD_KEYBOARD" else "settings put secure $SHOW_WITH_HARD_KEYBOARD $was")
    }

    @Test
    fun theRemoteOpensAnItemEditsItsLuaSavesItAndGoesBack() = traced {
        walkTo("Greet in the library", t.row("Greet"), DOWN)
        t.assertTextFits(locale, "$design, the library, by the remote")
        val before = keyLog.size
        val pressedAt = SystemClock.uptimeMillis()
        press(CENTRE)
        val opened = try {
            t.answerOpen()
        } catch (e: Throwable) {
            val unfolded = compose.onAllNodes(hasContentDescription(t.string(R.string.onepage_fold, "Greet"))).fetchSemanticsNodes().size
            val got = t.session.received.takeLast(12).joinToString { it.optString("t") + (if (it.has("item")) ":" + it.opt("item") else "") }
            val tree = runCatching { compose.onNode(t.library).printToString(maxDepth = 40) }.getOrElse { "tree: $it" }
            throw AssertionError("PROBE open: samples:\n${samples.takeLast(40).joinToString("\n")}\n tree:\n$tree\n pressed at $pressedAt now=${SystemClock.uptimeMillis()} focus=${focus()} unfolded=$unfolded keys=${keyLog.drop(before)} received=[$got]", e)
        }
        assertEquals(3, opened.getInt("item"))

        if (design == ScriptEditorDesign.RECIPES) {
            val then = hasText(t.string(R.string.recipes_then)) and hasClickAction() and hasAnyAncestor(t.page)
            t.waitFor(then)
            walkTo("the Then card", then, across, DOWN, UP)
            t.assertTextFits(locale, "$design, the item's overview, by the remote")
            press(CENTRE)
            t.waitFor(t.editor)
        }
        if (design == ScriptEditorDesign.ONE_PAGE) walkTo("the Lua", t.editor, DOWN, UP) else walkTo("the Lua", t.editor, across, DOWN, UP)
        // Long enough for a keyboard the focus brought up to show
        SystemClock.sleep(KEYBOARD_SHOWS_MS)
        assertTrue("the Lua's focus brought up the on-screen keyboard", !keyboardShows())
        t.assertTextFits(locale, "$design, the item, its Lua focused by the remote")

        press(CENTRE)
        awaitKeyboard("the remote's centre on the Lua to bring it up", shows = true)
        compose.onNode(t.editor and isFocused()).performTextInput(TYPED)
        t.waitFor(t.editor and hasText(TYPED, substring = true))
        press(BACK)
        awaitKeyboard("Back to put it away", shows = false)
        assertTrue("Back from the keyboard took the focus off the Lua, to ${focus()}", focusedNow(t.editor))
        // TalkBack's double tap is the field's click, not the centre
        compose.onNode(t.editor and isFocused()).performSemanticsAction(SemanticsActions.OnClick)
        awaitKeyboard("TalkBack's click on the Lua to bring it up", shows = true)
        press(BACK)
        awaitKeyboard("Back to put it away again", shows = false)

        when (design) {
            // Down from the Lua comes to one of the item's buttons, which one by how they wrap, and Done ends their row
            ScriptEditorDesign.ONE_PAGE -> {
                val buttons = listOf(t.string(R.string.scripts_delete, "Greet"), t.string(R.string.scripts_move, "Greet"), t.string(R.string.scripts_discard), t.string(R.string.onepage_done))
                walkTo("the item's buttons", buttons.map { hasText(it) }.reduce { a, b -> a or b } and hasClickAction(), DOWN)
                walkTo("Done", hasText(t.string(R.string.onepage_done)) and hasClickAction(), across)
            }

            // Back goes to the overview: the Lua's keys stand where a step's Overview button is while the remote is on either
            ScriptEditorDesign.RECIPES -> {
                press(BACK)
                t.waitFor(t.apply)
                walkTo("Apply", t.apply, DOWN, across, UP)
            }

            // In the item's title bar
            ScriptEditorDesign.WORKBENCH -> walkTo("Apply", t.apply, UP, across)

            ScriptEditorDesign.CURRENT -> walkTo("Apply", t.apply, DOWN, across)
        }
        t.assertTextFits(locale, "$design, the item changed, by the remote")
        press(CENTRE)
        val edit = t.received("editScriptItem")
        assertTrue("the remote saved the Lua without what was typed: $edit", edit.getJSONObject("fields").getString("script").contains(TYPED))
        t.saved("trigger", 3, 0, "Greet", edit)

        val game = hasTestTag(GAME_TITLE_TAG)
        repeat(BACKS_TO_GAME) { if (compose.onAllNodes(game).fetchSemanticsNodes().isEmpty()) press(BACK) }
        t.waitFor(game)
    }

    /** Runs [test], and on a failure gives the remote's keys and where the focus went. */
    private fun traced(test: () -> Unit) {
        try {
            test()
        } catch (e: Throwable) {
            throw AssertionError("$design, $locale: ${e.message}\nThe remote's keys:\n$path", e)
        }
    }

    /**
     * Presses [keys] in turn, each until the focus is on [target] or stays where it was, as a key that moves nothing
     * does: one a keyboard has taken, or at the edge of what that key reaches.
     */
    private fun walkTo(what: String, target: SemanticsMatcher, vararg keys: Int) {
        for (key in keys) {
            repeat(MAX_STEPS) {
                if (focusedNow(target)) return
                val before = focus()
                press(key)
                if (!awaitFocusFrom(before)) return@repeat
            }
            if (focusedNow(target)) return
        }
        if (!focusedNow(target)) throw AssertionError("the remote did not reach $what; the focus is on ${focus()}, keyboard shows: ${keyboardShows()}")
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

    private fun press(key: Int) {
        // A key sent before the window has the input focus, as while it opens, goes nowhere; a menu's popup takes it
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { compose.activity.hasWindowFocus() } || compose.onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty() }
        path.append(KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_")).append('\n')
        remote.press(key)
    }

    private fun awaitKeyboard(what: String, shows: Boolean) = try {
        compose.waitUntil(WAIT_MS) { keyboardShows() == shows }
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("waited for $what: the on-screen keyboard ${if (shows) "did not come up" else "stayed up"}; the focus is on ${focus()}", e)
    }

    private fun keyboardShows(): Boolean = compose.runOnIdle {
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }

    private fun focusedNow(matcher: SemanticsMatcher) = compose.onAllNodes(matcher and isFocused()).fetchSemanticsNodes().isNotEmpty()

    private fun focus(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.describe() }.ifEmpty { "nothing" }

    private fun SemanticsNode.describe(): String {
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text }
        val edited = config.getOrNull(SemanticsProperties.EditableText)?.text
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
        val said = listOfNotNull(text, edited?.let { "\"$it\"" }, description).joinToString(" ").take(DESCRIBED)
        return "[$said at ${boundsInWindow.left.toInt()},${boundsInWindow.top.toInt()}]"
    }

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() } }

    companion object {
        private const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
        private const val UP = KeyEvent.KEYCODE_DPAD_UP
        private const val CENTRE = KeyEvent.KEYCODE_DPAD_CENTER
        private const val BACK = KeyEvent.KEYCODE_BACK
        private const val SHOW_WITH_HARD_KEYBOARD = "show_ime_with_hard_keyboard"
        private const val TYPED = "--tv"
        private const val MAX_STEPS = 25
        private const val BACKS_TO_GAME = 4
        private const val DESCRIBED = 60
        private const val WAIT_MS = 10_000L
        private const val MOVE_MS = 2_000L
        private const val KEYBOARD_SHOWS_MS = 2_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0},{1},{2}")
        fun cases() = (1..5).flatMap { n -> listOf(ScriptEditorDesign.WORKBENCH, ScriptEditorDesign.ONE_PAGE).flatMap { design -> listOf("en-XA", "ar-XB").map { arrayOf<Any>(design, it, n) } } }
    }
}
