package org.mudlet.android.ui.tv

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/**
 * Gboard, the TV emulator's keyboard, stopped before the Activity starts, so the system starts it afresh. Once an
 * earlier test's text field has brought it up, it can go on taking the remote's keys before a later window sees them,
 * as Android hands a window's keys to the keyboard first, and the D-pad moves nothing, in later test runs too.
 */
internal class RestartedKeyboard : ExternalResource() {
    override fun before() {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("am force-stop $GBOARD")
        // The command has finished once its output closes
        ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
    }

    private companion object {
        const val GBOARD = "com.google.android.inputmethod.latin"
    }
}
