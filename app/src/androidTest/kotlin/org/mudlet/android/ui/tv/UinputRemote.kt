package org.mudlet.android.ui.tv

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource
import java.io.OutputStream

/**
 * A remote's D-pad as a real input device, made with the shell's `uinput` for each test: CI's TV emulator has none,
 * and a text field moves the focus on a D-pad's arrows only from a device that has one and is not virtual, as an
 * injected key's usual device is. Its keys come through the system as a remote's do, so [press] returns before the app
 * has them.
 */
internal class UinputRemote : ExternalResource() {
    private lateinit var output: ParcelFileDescriptor
    private lateinit var input: OutputStream
    var deviceId = -1
        private set

    override fun before() {
        val (stdout, stdin) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("uinput -")
        output = stdout
        input = ParcelFileDescriptor.AutoCloseOutputStream(stdin)
        val keys = (LINUX_KEYS.values).joinToString(",")
        send("""{"id":1,"command":"register","name":"$NAME","vid":$VENDOR,"pid":$PRODUCT,"bus":"bluetooth","configuration":[{"type":"UI_SET_EVBIT","data":[$EV_KEY]},{"type":"UI_SET_KEYBIT","data":[$keys]}]}""")
        val until = SystemClock.uptimeMillis() + REGISTER_MS
        while (deviceId < 0 && SystemClock.uptimeMillis() < until) {
            deviceId = InputDevice.getDeviceIds().firstOrNull { InputDevice.getDevice(it)?.name == NAME } ?: -1
            if (deviceId < 0) SystemClock.sleep(POLL_MS)
        }
        check(deviceId >= 0) { "the shell's uinput made no remote in $REGISTER_MS ms" }
    }

    override fun after() {
        // Closing its input unregisters the device; one left would be a D-pad for the tests after this one
        runCatching { input.close() }
        runCatching { output.close() }
        val until = SystemClock.uptimeMillis() + REGISTER_MS
        while (InputDevice.getDevice(deviceId) != null && SystemClock.uptimeMillis() < until) SystemClock.sleep(POLL_MS)
        check(InputDevice.getDevice(deviceId) == null) { "the remote was still there $REGISTER_MS ms after the shell's uinput was closed" }
    }

    /** Presses and releases [keyCode], an Android key code of [LINUX_KEYS]. */
    fun press(keyCode: Int) {
        val key = LINUX_KEYS.getValue(keyCode)
        send("""{"id":1,"command":"inject","events":[$EV_KEY,$key,1,$EV_SYN,$SYN_REPORT,0]}""")
        SystemClock.sleep(HOLD_MS)
        send("""{"id":1,"command":"inject","events":[$EV_KEY,$key,0,$EV_SYN,$SYN_REPORT,0]}""")
    }

    private fun send(json: String) {
        input.write(json.toByteArray())
        input.flush()
    }

    private companion object {
        const val NAME = "Mudlet test remote"

        // Matching no key layout of the system's, so that Generic.kl maps the keys
        const val VENDOR = 0x18d1
        const val PRODUCT = 0x7e57
        const val EV_SYN = 0
        const val EV_KEY = 1
        const val SYN_REPORT = 0
        const val REGISTER_MS = 10_000L
        const val POLL_MS = 50L
        const val HOLD_MS = 50L

        // Android's key codes, and the Linux ones Generic.kl maps to them: a remote's D-pad, centre and Back
        val LINUX_KEYS = mapOf(
            android.view.KeyEvent.KEYCODE_DPAD_UP to 103,
            android.view.KeyEvent.KEYCODE_DPAD_DOWN to 108,
            android.view.KeyEvent.KEYCODE_DPAD_LEFT to 105,
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT to 106,
            android.view.KeyEvent.KEYCODE_DPAD_CENTER to 353,
            android.view.KeyEvent.KEYCODE_BACK to 158,
        )
    }
}
