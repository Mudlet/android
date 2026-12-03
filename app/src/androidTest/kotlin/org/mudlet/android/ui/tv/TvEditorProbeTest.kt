package org.mudlet.android.ui.tv

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.data.Settings
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.ScriptDesignHarness
import org.mudlet.android.ui.ScriptEditorDesignRule

/** Not for merge: where a remote's D-pad takes the focus in each design of the script editor. */
@RunWith(Parameterized::class)
class TvEditorProbeTest(private val design: Settings.ScriptEditorDesign) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val t = ScriptDesignHarness(compose, fake)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(ScriptDesignHarness.TIMEOUT_MS)).around(fake)
        .around(ScriptEditorDesignRule(design)).around(RestartedKeyboard()).around(compose)

    private var showWithHardKeyboard: String? = null
    private val log = StringBuilder()

    private val remoteDevice: Int by lazy {
        InputDevice.getDeviceIds().first { id -> InputDevice.getDevice(id)?.let { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_DPAD) } == true }
    }

    @Before
    fun open() {
        showWithHardKeyboard = shell("settings get secure show_ime_with_hard_keyboard").trim()
        shell("settings put secure show_ime_with_hard_keyboard 1")
        t.openGame()
        t.openLibrary()
    }

    @After
    fun restore() {
        val was = showWithHardKeyboard?.takeUnless { it == "null" || it.isEmpty() }
        shell(if (was == null) "settings delete secure show_ime_with_hard_keyboard" else "settings put secure show_ime_with_hard_keyboard $was")
    }

    @Test
    fun probe() {
        log.append("PROBE[$design] start focus=${focus()}\n")
        var opened = false
        for (i in 1..20) {
            if (focusedNow(t.row("Greet"))) {
                remote(KeyEvent.KEYCODE_DPAD_CENTER, "centre-on-Greet")
                try {
                    t.answerOpen()
                    opened = true
                } catch (e: Throwable) {
                    log.append("  open failed: $e\n")
                }
                break
            }
            remote(KeyEvent.KEYCODE_DPAD_DOWN, "down$i")
        }
        if (!opened) {
            log.append("  not opened by remote; opening by click\n")
            t.activate(t.row("Greet"))
            t.answerOpen()
        }
        SystemClock.sleep(1_000)
        compose.waitForIdle()
        log.append("  opened; focus=${focus()}\n")
        for (i in 1..30) remote(KeyEvent.KEYCODE_DPAD_DOWN, "page-down$i")
        for (i in 1..8) remote(KeyEvent.KEYCODE_DPAD_UP, "page-up$i")
        for (i in 1..6) remote(KeyEvent.KEYCODE_DPAD_RIGHT, "page-right$i")
        for (i in 1..6) remote(KeyEvent.KEYCODE_DPAD_LEFT, "page-left$i")
        remote(KeyEvent.KEYCODE_BACK, "back")
        remote(KeyEvent.KEYCODE_BACK, "back2")
        throw AssertionError(log.toString())
    }

    private fun remote(code: Int, label: String) {
        try {
            compose.waitUntil(5_000) { compose.runOnIdle { compose.activity.hasWindowFocus() } || compose.onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty() }
        } catch (_: Throwable) {
            log.append("  ($label: no window focus)\n")
        }
        val now = SystemClock.uptimeMillis()
        for ((action, time) in listOf(KeyEvent.ACTION_DOWN to now, KeyEvent.ACTION_UP to now + 50)) {
            InstrumentationRegistry.getInstrumentation().sendKeySync(KeyEvent(now, time, action, code, 0, 0, remoteDevice, 0, 0, InputDevice.SOURCE_DPAD))
        }
        compose.waitForIdle()
        log.append("  $label -> ${focus()} kb=${keyboardShows()}\n")
    }

    private fun keyboardShows(): Boolean = compose.runOnIdle {
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }

    private fun focusedNow(matcher: SemanticsMatcher) = compose.onAllNodes(matcher and isFocused()).fetchSemanticsNodes().isNotEmpty()

    private fun focus(): String = try {
        compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().joinToString { it.describe() }.ifEmpty { "nothing" }
    } catch (e: Throwable) {
        "?($e)"
    }

    private fun SemanticsNode.describe(): String {
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text }?.take(40)
        val edited = config.getOrNull(SemanticsProperties.EditableText)?.text?.take(30)
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")?.take(40)
        val tag = config.getOrNull(SemanticsProperties.TestTag)
        val b = boundsInWindow
        return "[t=$text e=$edited d=$description tag=$tag @${b.left.toInt()},${b.top.toInt()}]"
    }

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() } }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun designs() = Settings.ScriptEditorDesign.entries.toList()
    }
}
