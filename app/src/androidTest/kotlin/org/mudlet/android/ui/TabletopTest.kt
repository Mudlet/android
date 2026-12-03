package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.rule.GrantPermissionRule
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowMetricsCalculator
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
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
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.HardwareKeyboard
import org.mudlet.android.ui.game.MOVEMENT_PAD_TAG
import androidx.window.testing.layout.FoldingFeature as testFold

/**
 * The game screen on a foldable, against a fake engine, with the fold given by androidx.window's test publisher: half
 * open as a laptop is, the game's text ends above the fold and the input line and the movement pad are below it, read
 * by TalkBack in the same order as on a flat screen; flat, half open as a book is, or with the fold too low for the input
 * line and the pad, the screen is laid out as on any other.
 */
@RunWith(AndroidJUnit4::class)
class TabletopTest : TabletopTestBase(null) {
    @Test
    fun halfOpenAsALaptopTheTextIsAboveTheFoldAndTheInputLineAndThePadBelowIt() {
        val flat = readOrder()
        assertTextAboveAndInputBelow(laptopFold())
        assertReadAs(flat)
    }

    @Test
    fun flatTheScreenIsAsOnAnyOther() = assertLaidOutAsWithNoFold { fold(FoldingFeature.State.FLAT, FoldingFeature.Orientation.HORIZONTAL) }

    @Test
    fun halfOpenAsABookTheScreenIsAsOnAnyOther() = assertLaidOutAsWithNoFold { fold(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.VERTICAL) }

    @Test
    fun aFoldTooLowForTheInputLineAndThePadLeavesTheScreenAsOnAnyOther() {
        val low = bounds(pad).bottom.toInt() - 1
        assertLaidOutAsWithNoFold { fold(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL, center = low) }
    }
}

/** [TabletopTest]'s fold in the debug build's pseudo-locales, as PseudoLocaleTest checks the screens. */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class TabletopPseudoLocaleTest(locale: String) : TabletopTestBase(locale) {
    @Test
    fun halfOpenAsALaptopTheTextIsAboveTheFoldAndTheInputLineAndThePadBelowIt() {
        val flat = readOrder()
        assertTextAboveAndInputBelow(laptopFold())
        compose.onRoot().tryPerformAccessibilityChecks()
        assertReadAs(flat)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}

/** The game screen with the movement pad and a line of text, and a fold given to it, in [locale], or the device's language when null. */
abstract class TabletopTestBase(locale: String?) {
    private val fake = FakeEngineRule()
    private val publisher = WindowLayoutInfoPublisherRule()
    protected val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(if (locale != null && Build.VERSION.SDK_INT >= 33) AppLocaleRule(locale) else RuleChain.emptyRuleChain())
        .around(publisher)
        .around(compose)

    private lateinit var session: FakeEngine.Session

    protected val pad = hasTestTag(MOVEMENT_PAD_TAG)
    private val console = hasScrollToIndexAction()
    private val input = hasSetTextAction()

    @Before
    fun openTheGameScreen() {
        compose.enableAccessibilityChecksOfWhatShows()
        compose.runOnIdle {
            HardwareKeyboard.attachedOverride = false
            // The fake engine's rule turns the pad off for the tests that are not about it
            Settings.movementPad.reset()
            Settings.movementPadDesign.set(Settings.MovementPadDesign.CURRENT)
        }
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        session.line(1, CONSOLE_LINE)
        waitFor(hasText(CONSOLE_LINE))
        waitFor(pad)
    }

    // FakeEngineRule puts the settings back
    @After
    fun reset() = compose.runOnIdle { HardwareKeyboard.attachedOverride = null }

    /** A fold across the window, at its middle unless [center] says where, in the window's pixels. */
    protected fun fold(state: FoldingFeature.State, orientation: FoldingFeature.Orientation, center: Int = -1): Rect {
        val fold = compose.runOnUiThread {
            testFold(compose.activity, center = center, state = state, orientation = orientation).also {
                publisher.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(it)))
            }
        }
        compose.waitForIdle()
        return fold.bounds.let { Rect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
    }

    /**
     * Half open as a laptop is, across the window's middle, or a key's height above the input line where that is
     * higher: on CI's small emulators en-XA's longer label makes the input line too tall for it and the pad to fit below
     * the middle, and the screen is then laid out as with no fold.
     */
    protected fun laptopFold(): Rect {
        val roomUnder = with(compose.density) { 48.dp.toPx() }
        val middle = compose.runOnUiThread { WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(compose.activity).bounds.height() / 2 }
        val center = minOf(middle, (bounds(input).top - roomUnder).toInt())
        return fold(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL, center)
    }

    protected fun assertTextAboveAndInputBelow(fold: Rect) {
        // Measured once laid out, so the split can come a frame or two after the fold
        runCatching { compose.waitUntil(WAIT_MS) { bounds(console).bottom <= fold.top + ROUNDING } }
        val text = bounds(console)
        val line = bounds(input)
        val pad = bounds(pad)
        assertTrue("the game's text $text ends above the fold $fold", text.bottom <= fold.top + ROUNDING)
        assertTrue("the input line $line starts below the fold $fold", line.top >= fold.bottom - ROUNDING)
        assertTrue("the movement pad $pad is below the input line $line", pad.top >= line.bottom - ROUNDING)
    }

    protected fun assertLaidOutAsWithNoFold(folded: () -> Rect) {
        val text = bounds(console)
        val line = bounds(input)
        val fold = folded()
        assertEquals("the game's text, with the fold $fold", text, bounds(console))
        assertEquals("the input line, with the fold $fold", line, bounds(input))
    }

    /** Of what [reads] lists, the names in the order TalkBack reads them now: before a fold, as on a flat screen. */
    protected fun readOrder(): List<String> {
        val reading = TalkBackReading(compose)
        val places = reads().map { (name, matcher) ->
            val target = compose.onNode(matcher).fetchSemanticsNode().id
            // As TalkBackReading.assertInOrder places it: its own node, or for one TalkBack does not stop at, a related one
            name to reading.order.indexOfFirst { it == target || target in reading.nodes.getValue(it).ancestorIds() || it in reading.nodes.getValue(target).ancestorIds() }
        }
        assertTrue("each is read: $places; TalkBack reads ${reading.read}", places.all { it.second >= 0 })
        return places.sortedBy { it.second }.map { it.first }
    }

    /** What [reads] lists is read in the order of [flat], each in its own place, and every control is read. */
    protected fun assertReadAs(flat: List<String>) {
        val matchers = reads().toMap()
        val reading = TalkBackReading(compose)
        reading.assertInOrder(flat.map { it to matchers.getValue(it) })
        reading.assertEveryControlRead()
    }

    private fun reads(): List<Pair<String, SemanticsMatcher>> {
        fun key(@StringRes name: Int) = string(name) to (hasContentDescription(string(name)) and hasClickAction())
        return listOf(
            "the console" to hasText(CONSOLE_LINE),
            "the input line" to input,
            "its History button" to (hasContentDescription(string(R.string.history_open)) and hasClickAction()),
            "its Send button" to (hasContentDescription(string(R.string.input_send)) and hasClickAction()),
            key(R.string.movement_pad_hide),
            key(R.string.settings_movement_pad_design),
            key(R.string.movement_north),
            key(R.string.movement_south),
        )
    }

    protected fun bounds(matcher: SemanticsMatcher) = compose.onNode(matcher).fetchSemanticsNode().boundsInWindow

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    companion object {
        val GAME = Profile("Fold", "127.0.0.1", 4000, false, "", false)
        const val CONSOLE_LINE = "The table is set for a game."

        // Heights given in dp come back as whole pixels
        const val ROUNDING = 1.5f

        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
