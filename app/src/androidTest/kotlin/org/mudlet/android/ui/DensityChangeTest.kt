package org.mudlet.android.ui

import android.Manifest
import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import java.io.FileInputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/**
 * A change of the screen's density, as ChromeOS's display size setting or a window moved to a monitor of another
 * density makes, with a game open: the Activity takes it in place (docs/architecture.md, "Lifecycle"), the screen is
 * measured again at the new density, and the console's columns and rows and the main window's device pixel ratio go to
 * the engine anew. The density is a quarter lower, so the screen has more room in dp, and is set back after.
 */
@RunWith(AndroidJUnit4::class)
class DensityChangeTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var session: FakeEngine.Session
    private val console = hasScrollToIndexAction()
    private lateinit var input: SemanticsMatcher
    private var nextSeq = 1L

    @Before
    fun openTheGameScreen() {
        compose.enableAccessibilityChecksOfWhatShows()
        input = hasSetTextAction() and hasText(string(R.string.input_label))
        session = fake.engine.nextSession()
        // EngineClient lives as long as the process, so an earlier test's lines would still be there
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        line("size")
    }

    @Test
    fun aDensityChangeLaysTheGameScreenOutAgainWithoutRemakingTheActivity() {
        val activity = compose.activity
        val columnsBefore = settledScreenSize().first
        val inputBefore = inputHeightPx()
        val dpi = densityDpi(activity)
        val lower = dpi * 3 / 4
        val lifecycles = Lifecycles()
        activity.application.registerActivityLifecycleCallbacks(lifecycles)
        val override = Regex("Override density: (\\d+)").find(shell("wm density"))?.groupValues?.get(1)
        val sentBefore = session.received.size
        try {
            shell("wm density $lower")
            // A remade Activity may never take the new density itself: the assertion below says why it stopped
            awaitDensity(activity, lower) { lifecycles.seen.isNotEmpty() }
            // A remade Activity is created within moments of the change, before the old one has drawn again
            Thread.sleep(SETTLE_MS)
            assertEquals("Activities made or ended by the density's change", emptyList<String>(), lifecycles.seen.toList())
            assertSame("the Activity the game started in", activity, compose.activity)

            // dp and sp are fewer pixels now: what is laid out in them is measured again
            run {
                val samples = mutableListOf<String>()
                val until = SystemClock.uptimeMillis() + WAIT_MS
                var ok = false
                while (SystemClock.uptimeMillis() < until) {
                    compose.waitForIdle()
                    val node = compose.onNode(input).fetchSemanticsNode()
                    val root = compose.onRoot().fetchSemanticsNode()
                    var dm = 0f
                    instrumentation.runOnMainSync { dm = compose.activity.resources.displayMetrics.density }
                    samples.add("h=${node.size.height} w=${node.size.width} li=${node.layoutInfo.density.density} rootLi=${root.layoutInfo.density.density} root=${root.size} dm=$dm")
                    if (abs(node.size.height - inputBefore * lower / dpi) <= ROUNDING_PX) {
                        ok = true
                        break
                    }
                    Thread.sleep(500)
                }
                assertTrue("DIAG input before=$inputBefore dpi=$dpi lower=$lower samples=${samples.distinct()}", ok)
            }
            val after = settledScreenSize()
            assertTrue("smaller text in pixels, more columns: $columnsBefore, then ${after.first}", after.first > columnsBefore)
            assertConsoleFits(after)
            awaitDevicePixelRatio(lower / DENSITY_DEFAULT, sentBefore)
            compose.onRoot().tryPerformAccessibilityChecks()
        } finally {
            activity.application.unregisterActivityLifecycleCallbacks(lifecycles)
            shell(if (override != null) "wm density $override" else "wm density reset")
            awaitDensity(null, dpi)
        }
    }

    /** Created or destroyed Activities, of any kind, while it is registered. */
    private class Lifecycles : Application.ActivityLifecycleCallbacks {
        val seen = CopyOnWriteArrayList<String>()

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            seen.add("created ${activity.javaClass.simpleName}")
        }

        override fun onActivityDestroyed(activity: Activity) {
            seen.add("destroyed ${activity.javaClass.simpleName}")
        }

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }

    private fun densityDpi(activity: Activity?): Int {
        var dpi = 0
        instrumentation.runOnMainSync { dpi = (activity ?: instrumentation.targetContext.applicationContext).resources.configuration.densityDpi }
        return dpi
    }

    // Not Compose's wait: should the Activity be remade, its window would go mid-frame, and a wait for the next frame,
    // which has no deadline, would wait on it for ever
    private fun awaitDensity(activity: Activity?, dpi: Int, stopIf: () -> Boolean = { false }) {
        val deadline = SystemClock.uptimeMillis() + WAIT_MS
        while (densityDpi(activity) != dpi && !stopIf()) {
            check(SystemClock.uptimeMillis() < deadline) { "waited $WAIT_MS ms for $dpi dpi: ${densityDpi(activity)}" }
            Thread.sleep(POLL_MS)
        }
    }

    private fun inputHeightPx(): Int = compose.onNode(input).fetchSemanticsNode().size.height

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
        // Connecting reads past what the UI sent before openProfile, which can be the size it resends on attaching
        val earlier = session.received.lastOrNull { it.optString("t") == "setScreenSize" }
        if (earlier != null && earlier.getInt("columns") to earlier.getInt("rows") == size) return size
        while (true) {
            val sent = session.receive("setScreenSize")
            if (sent.getInt("columns") to sent.getInt("rows") == size) return size
        }
    }

    /** Whether the engine was told [dpr], among what the UI sent since the [since]th request or in what it sends next. */
    private fun awaitDevicePixelRatio(dpr: Double, since: Int) {
        fun told(sent: JSONObject) = sent.optString("t") == "setMainWindowDevice" && abs(sent.getDouble("dpr") - dpr) < DPR_EPSILON
        if (session.received.drop(since).any(::told)) return
        while (true) {
            if (told(session.receive("setMainWindowDevice"))) return
        }
    }

    /** A line as many characters wide as [size] says fits on one line of the console, and one more does not. */
    private fun assertConsoleFits(size: Pair<Int, Int>) {
        val columns = size.first
        val full = "x".repeat(columns)
        val over = "y".repeat(columns + 1)
        line(full)
        line(over)
        assertEquals("$columns characters on one line", 1, layout(full).lineCount)
        assertEquals("${columns + 1} characters wrap", 2, layout(over).lineCount)
    }

    private fun layout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private fun line(text: String) {
        session.line(nextSeq++, text)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(console).fetchSemanticsNodes().isNotEmpty() && compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    // The shell's output must be read for the command to finish
    private fun shell(command: String) = instrumentation.uiAutomation.executeShellCommand(command).use { pfd ->
        String(FileInputStream(pfd.fileDescriptor).readBytes())
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun activate(label: SemanticsMatcher) {
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(label and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private companion object {
        val GAME = Profile("Density", "127.0.0.1", 4000, false, "", false)

        // Android's dpi for one pixel to the dp
        const val DENSITY_DEFAULT = 160.0
        const val DPR_EPSILON = 0.001

        // The input line's padding and text are each rounded to whole pixels
        const val ROUNDING_PX = 3

        const val WAIT_MS = 10_000L
        const val POLL_MS = 50L

        // Well past the console's own wait before it sends a size
        const val SETTLE_MS = 1_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
