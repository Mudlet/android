package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextRange
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.LayoutMode
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.GAME_TITLE_TAG

/**
 * Esc and Tab from a hardware keyboard, sent through the window as a keyboard sends them. Esc goes back as Back does
 * (docs/architecture.md, "Hardware keyboard"): from the editor and Settings to the profiles, and on the game screen
 * it closes the map in front first, but never leaves the game: there it does what desktop's command line does, the
 * line taking the focus with its text selected whole, or, on the masked field, emptying it and then closing it. Back
 * itself still leaves the game. A focused field of a script's has Esc first, as on the desktop: a command line selects
 * its own text, a text box leaves it be. The console's search bar closes on Esc while it has the focus, and only then.
 * The game's title tells TalkBack when Tab gives it the focus.
 */
@RunWith(AndroidJUnit4::class)
class EscapeKeyTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var session: FakeEngine.Session

    private val password = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
    private val input = hasSetTextAction() and !password
    private val title = hasTestTag(GAME_TITLE_TAG)
    private lateinit var profiles: SemanticsMatcher

    @Before
    fun listTheGame() {
        compose.enableAccessibilityChecksOfWhatShows()
        profiles = hasText(string(R.string.profiles_title))
        session = fake.engine.nextSession()
        // EngineClient lives as long as the process, so an earlier test's lines would still be there
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
    }

    @Test
    fun escOnTheGameSelectsTheLineAndBackStillLeaves() {
        openTheGame()
        compose.onNode(input).performTextInput("north")
        // Off the line by the keyboard: a button takes no focus asked for in touch mode
        key(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
        compose.onNode(input).assert(SemanticsMatcher.expectValue(SemanticsProperties.Focused, false))

        key(KeyEvent.KEYCODE_ESCAPE)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(input and SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(input).assertIsFocused().assert(editableText("north"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, 5)))
        shows(title)
        compose.onRoot().tryPerformAccessibilityChecks()

        key(KeyEvent.KEYCODE_ESCAPE)
        shows(title)
        assertTrue("Esc left the game", compose.onAllNodes(profiles).fetchSemanticsNodes().isEmpty())
        // The system's Back as the app gets it, which a soft keyboard on the screen would take first as a key
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(profiles).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun escClosesTheMapInFrontBeforeItReachesTheLine() {
        openTheGame()
        compose.onNode(input).performTextInput("north")
        val map = hasContentDescription(string(R.string.app_map_show)) and isToggleable()
        activate(map)
        shows(map and isOn())

        key(KeyEvent.KEYCODE_ESCAPE)
        shows(map and isOff())
        shows(title)
        // The line's Esc would have selected it whole
        compose.onNode(input).assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(5)))
    }

    @Test
    fun escEmptiesTheMaskedFieldAndThenClosesIt() {
        openTheGame()
        session.hiddenInput(true)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(password).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(password).performTextInput("hunter2")

        key(KeyEvent.KEYCODE_ESCAPE)
        compose.onNode(password).assert(editableText(""))
        compose.onRoot().tryPerformAccessibilityChecks()
        key(KeyEvent.KEYCODE_ESCAPE)
        session.receive("dismissHidden")
        shows(title)
    }

    @Test
    fun escSelectsAScriptsCommandLineAndLeavesATextBoxBe() = withScriptWindows { windowLine, textBox ->
        // As desktop's TCommandLine: its own text selected whole, the focus kept
        compose.onNode(windowLine).performTextInput("say hi")
        hideTheSoftKeyboard()
        key(KeyEvent.KEYCODE_ESCAPE)
        compose.onNode(windowLine).assertIsFocused().assert(editableText("say hi"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, 6)))
        compose.onNode(mainLine()).assert(SemanticsMatcher.expectValue(SemanticsProperties.Focused, false))

        // As desktop's QPlainTextEdit, which leaves Esc be: not the input line's either
        compose.onNode(textBox).requestFocus()
        hideTheSoftKeyboard()
        key(KeyEvent.KEYCODE_ESCAPE)
        compose.onNode(textBox).assertIsFocused().assert(editableText("first"))
        compose.onNode(mainLine()).assert(SemanticsMatcher.expectValue(SemanticsProperties.Focused, false))
        shows(title)
    }

    @Test
    fun aScriptsCommandLineKeepsItsSelectionThroughTheKeyboardsNextEdit() = withScriptWindows { windowLine, _ ->
        compose.onNode(windowLine).performTextInput("say hi")
        compose.runOnUiThread {
            val connection = checkNotNull(compose.activity.window.decorView.findFocus()?.onCreateInputConnection(EditorInfo())) { "The line has no input connection" }
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                compose.activity.dispatchKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_ESCAPE, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD))
            }
            // Before the line composes again, as a keyboard following the caret marks the word at it
            connection.setComposingRegion(4, 6)
        }
        compose.onNode(windowLine).assertIsFocused().assert(editableText("say hi"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, 6)))
    }

    @Test
    fun escClosesTheSearchBarOnlyFromItAndBackStillLeaves() {
        openTheGame()
        val find = hasSetTextAction() and hasText(string(R.string.console_search_field))
        compose.onNode(mainLine()).performTextInput("north")
        key(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        shows(find and SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
        compose.onRoot().tryPerformAccessibilityChecks()
        key(KeyEvent.KEYCODE_ESCAPE)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(find).fetchSemanticsNodes().isEmpty() }
        // On to the line, where keys type, but not the line's Esc, which would select it whole
        shows(mainLine() and SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
        compose.onNode(mainLine()).assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(5)))
        shows(title)

        // Esc from the input line is the line's, as the find bar's on the desktop is the bar's alone
        key(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        shows(find and SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
        compose.onNode(mainLine()).requestFocus()
        hideTheSoftKeyboard()
        key(KeyEvent.KEYCODE_ESCAPE)
        compose.onNode(mainLine()).assertIsFocused()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, 5)))
        shows(find)

        // Back goes back as before, from the bar too
        compose.onNode(find).requestFocus()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(profiles).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun escGoesBackFromTheEditorAndSettings() {
        activate(hasContentDescription(string(R.string.profile_edit, GAME.name)))
        shows(hasText(string(R.string.profile_host)))
        key(KeyEvent.KEYCODE_ESCAPE)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(string(R.string.profile_host))).fetchSemanticsNodes().isEmpty() }
        shows(profiles)

        activate(hasContentDescription(string(R.string.settings_title)))
        shows(hasText(string(R.string.settings_title)))
        key(KeyEvent.KEYCODE_ESCAPE)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(string(R.string.settings_title))).fetchSemanticsNodes().isEmpty() }
        shows(profiles)
    }

    @Test
    fun theTitleTellsWhenTabGivesItTheFocus() {
        openTheGame()
        // The first Tab, with nothing focused, goes to the first in the bar; a button takes no focus asked for in
        // touch mode, which the keyboard's first key ends
        key(KeyEvent.KEYCODE_TAB)
        compose.onNode(hasContentDescription(string(R.string.navigate_back)) and hasClickAction()).assertIsFocused()
        key(KeyEvent.KEYCODE_TAB)
        compose.onNode(title).assertIsFocused()
        compose.onRoot().tryPerformAccessibilityChecks()
        key(KeyEvent.KEYCODE_TAB)
        compose.onNode(title).assert(SemanticsMatcher.expectValue(SemanticsProperties.Focused, false))
    }

    private fun openTheGame() {
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        shows(title)
    }

    private fun mainLine() = input and hasText(string(R.string.input_label))

    // A console "chat" with its command line, and a text box "notes" holding "first"
    private fun withScriptWindows(test: (windowLine: SemanticsMatcher, textBox: SemanticsMatcher) -> Unit) {
        openTheGame()
        compose.runOnIdle { ScriptWindowsClient.layoutMode = LayoutMode.FITTED }
        try {
            session.mainArea(800, 600, 100, 40, 0, 0, 800, 600)
            val console = FakeEngine.window("chat", x = 0, y = 300, w = 800, h = 300)
            val commandLine = FakeEngine.window("chat", kind = "commandLine", w = 0, h = 0, parent = "chat", parentKind = "miniConsole")
            val box = FakeEngine.window("notes", kind = "textBox", x = 0, y = 0, w = 400, h = 300)
            session.windows(listOf(console, commandLine, box), full = true)
            session.textBox("notes", text = "first", placeholder = "Write here")
            val windowLine = hasSetTextAction() and hasText(string(R.string.window_command_line, "chat"))
            val textBox = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText) and
                (hasContentDescription("Write here") or hasAnyDescendant(hasContentDescription("Write here")))
            shows(windowLine)
            shows(textBox and editableText("first"))
            test(windowLine, textBox)
        } finally {
            session.windows(emptyList(), full = true)
            compose.runOnIdle { ScriptWindowsClient.layoutMode = LayoutMode.AUTO }
        }
    }

    // As with a hardware keyboard, which keeps the soft one away: API 28's keyboard, while it shows and marks the word at
    // the caret, keeps Esc to itself, as a keyboard showing takes Back first
    private fun hideTheSoftKeyboard() {
        val window = compose.activity.window
        val hide = { compose.runOnUiThread { WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime()) } }
        val shown = { compose.runOnUiThread<Boolean> { ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true } }
        // A field just focused asks for the keyboard once its input session starts, which can overtake a hide sent
        // before then: hidden again each time it shows, until it has stayed away a while
        compose.waitForIdle()
        hide()
        var awaySince = SystemClock.uptimeMillis()
        compose.waitUntil(WAIT_MS) {
            if (shown()) {
                hide()
                awaySince = SystemClock.uptimeMillis()
            }
            SystemClock.uptimeMillis() - awaySince > KEYBOARD_AWAY_MS
        }
        compose.waitForIdle()
    }

    // Through the window, as a keyboard's key comes, not to a Compose node: Esc is taken before the views
    private fun key(code: Int, meta: Int = 0) {
        val down = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val event = KeyEvent(down, SystemClock.uptimeMillis(), action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
            instrumentation.sendKeySync(event)
        }
        compose.waitForIdle()
    }

    private fun shows(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    // As plain text: the field's EditableText can carry spans, so comparing AnnotatedStrings fails on equal text
    private fun editableText(text: String) = SemanticsMatcher("EditableText = '$text'") {
        it.config.getOrNull(SemanticsProperties.EditableText)?.text == text
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun activate(label: SemanticsMatcher) {
        shows(label and hasClickAction())
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private companion object {
        val GAME = Profile("Escape", "127.0.0.1", 4000, false, "", false)

        const val WAIT_MS = 10_000L

        const val KEYBOARD_AWAY_MS = 500L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
