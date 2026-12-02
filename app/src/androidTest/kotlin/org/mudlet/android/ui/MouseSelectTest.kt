package org.mudlet.android.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.GAME_TITLE_TAG

/**
 * The game's text with a mouse and keys against a fake engine, as on the desktop: a left drag selects the lines it
 * crosses and a click without a drag selects nothing; Ctrl+C copies the console's selection and ends it, from the lines
 * with the caret on them or from the input line, ahead of text selected there, which Ctrl+C copies when the console has
 * no selection.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MouseSelectTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session
    private val game = Profile("mouse select ${System.nanoTime()}", "127.0.0.1", 4000, false, "", false)

    @Before
    fun openTheGame() {
        compose.enableAccessibilityChecksOfWhatShows()
        // A new engine instance for each test, so no line of an earlier test is kept
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        session = fake.engine.nextSession()
        session.clear()
        LINES.forEachIndexed { i, line -> session.line(i + 1L, line) }
        session.synced(LINES.size.toLong())
        session.profiles(listOf(game), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(game) }
        activate(hasContentDescription(string(R.string.profile_connect_to, game.name)))
        session.profiles(listOf(game), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        waitFor(line(3))
        // The clipboard outlives a test, and another test's copy could pass for this one's
        compose.runOnUiThread { compose.activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", "")) }
    }

    // EngineClient lives as long as the process, and with it a game's settings
    @After
    fun forgetTheGamesSettings() = compose.runOnIdle { EngineClient.sessions.forEach { it.settings.clear() } }

    @Test
    fun aLeftDragSelectsTheLinesItCrosses() {
        drag(from = 0, to = 2)
        compose.waitUntil(WAIT_MS) { selected(2) }
        for (i in 0..2) compose.onNode(line(i)).assertIsSelected()
        compose.onNode(line(3)).assert(notSelected)
        checkAccessibility()
    }

    @Test
    fun aClickWithoutADragSelectsNothing() {
        compose.onNode(line(1)).performMouseInput { click(center) }
        compose.waitForIdle()
        for (i in LINES.indices) assertFalse("line $i", selected(i))
    }

    @Test
    fun ctrlCInTheInputLineCopiesTheConsolesSelectionAheadOfTheLinesAndEndsIt() {
        select(1)
        typeAndSelect("north")
        compose.onNode(input).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        compose.waitUntil(WAIT_MS) { clipboard() == LINES[1] }
        compose.waitUntil(WAIT_MS) { !selected(1) }
    }

    @Test
    fun ctrlCInTheInputLineWithNoSelectionInTheConsoleCopiesTheLinesText() {
        typeAndSelect("north")
        compose.onNode(input).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        compose.waitUntil(WAIT_MS) { clipboard() == "north" }
    }

    @Test
    fun ctrlCWithTheCaretOnTheLinesCopiesTheSelection() {
        compose.runOnIdle { EngineClient.front.settings[Settings.caretKey.key] = "f6" }
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.setting(Settings.caretKey) } == Settings.CaretKey.F6 }
        select(1)
        compose.onNode(input).requestFocus().performKeyInput { pressKey(Key.F6) }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText(LINES[3], substring = true) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(isFocused()).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        compose.waitUntil(WAIT_MS) { clipboard() == LINES[1] }
        compose.waitUntil(WAIT_MS) { !selected(1) }
    }

    // A long press, as a touch selects, so the keys are tried apart from the mouse's drag
    private fun select(i: Int) {
        compose.onNode(line(i)).performTouchInput { longClick(center) }
        compose.waitUntil(WAIT_MS) { selected(i) }
    }

    private fun typeAndSelect(text: String) {
        compose.onNode(input).requestFocus().performTextReplacement(text)
        compose.onNode(input).performTextInputSelection(TextRange(0, text.length))
    }

    // From the middle of line [from] to the middle of line [to], in steps quicker than a long press
    private fun drag(from: Int, to: Int) {
        val start = compose.onNode(line(from)).fetchSemanticsNode().boundsInRoot
        val end = compose.onNode(line(to)).fetchSemanticsNode().boundsInRoot
        compose.onNode(line(from)).performMouseInput {
            moveTo(center)
            press()
            val by = end.center.y - start.center.y
            repeat(DRAG_STEPS) { moveBy(Offset(0f, by / DRAG_STEPS)) }
            release()
        }
    }

    private fun line(i: Int) = hasText(LINES[i], substring = true) and SemanticsMatcher("a line") { it.config.getOrNull(SemanticsActions.CustomActions) != null }

    private val notSelected = SemanticsMatcher("not selected") { it.config.getOrNull(SemanticsProperties.Selected) != true }

    private val input = hasSetTextAction() and !SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)

    private fun selected(i: Int) = compose.onAllNodes(line(i)).fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.Selected) == true

    private fun clipboard(): String? {
        var text: String? = null
        compose.runOnUiThread {
            text = compose.activity.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        }
        return text
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun checkAccessibility() {
        val roots = compose.onAllNodes(isRoot())
        for (i in roots.fetchSemanticsNodes().indices) roots[i].tryPerformAccessibilityChecks()
    }

    /** Activates the control TalkBack reads as [label], through its accessibility action, after the checks. */
    private fun activate(label: SemanticsMatcher) {
        val node = label and hasClickAction()
        waitFor(node)
        checkAccessibility()
        compose.onNode(node).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        const val INSTANCE = "fake-mouse-select"
        val LINES = listOf("You hit the rat.", "The rat bites you.", "The rat dies.", "You get a coin.")
        const val WAIT_MS = 10_000L
        const val DRAG_STEPS = 10

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
