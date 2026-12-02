package org.mudlet.android.ui.tv

import android.content.ComponentName
import android.inputmethodservice.InputMethodService
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/**
 * A keyboard that takes every D-pad key that comes down while it is bound, shown or not, as the TV emulator's Gboard
 * does now and then, so a test can count on what Gboard does only some of the time.
 */
class GreedyKeyboard : InputMethodService() {
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyCode in DPAD || super.onKeyDown(keyCode, event)

    private companion object {
        val DPAD = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
    }
}

/** [GreedyKeyboard] the system's keyboard while the Activity runs, and the default one again after. */
internal class GreedyKeyboardRule : ExternalResource() {
    val id: String = ComponentName(InstrumentationRegistry.getInstrumentation().context, GreedyKeyboard::class.java).flattenToShortString()

    override fun before() {
        shell("ime enable $id")
        shell("ime set $id")
        val until = SystemClock.uptimeMillis() + WAIT_MS
        while (current() != id) {
            check(SystemClock.uptimeMillis() < until) { "$id did not become the keyboard: it is ${current()}" }
            SystemClock.sleep(POLL_MS)
        }
    }

    override fun after() {
        shell("ime reset")
        shell("ime disable $id")
    }

    // The keyboard bound to the focused window, as dumpsys input_method names it
    fun bound(): Boolean = shell("dumpsys input_method").lineSequence().any { it.trim().startsWith("mCurId=$id") }

    private fun current() = shell("settings get secure default_input_method").trim()

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        .let { fd -> ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() } }

    private companion object {
        const val WAIT_MS = 10_000L
        const val POLL_MS = 100L
    }
}
