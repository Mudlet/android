package org.mudlet.android.ui

import android.app.UiModeManager
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File

private const val SETTLE_MS = 750L

/**
 * The whole screen, system bars included, once the app has drawn what it last composed, saved in the app's files as
 * screenshots/[name].png, which native/tests/android_instrumented.py copies into its output.
 */
internal fun saveScreenshot(compose: ComposeTestRule, name: String) {
    compose.waitForIdle()
    Thread.sleep(SETTLE_MS)
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val shot = instrumentation.uiAutomation.takeScreenshot() ?: throw AssertionError("no screenshot of $name")
    val dir = File(instrumentation.targetContext.filesDir, "screenshots").apply { mkdirs() }
    File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

/**
 * The app's own night mode for a test whose name says dark, set before the activity starts: changing it later would
 * recreate the activity, which attaches to the engine anew. Each test ends following the system again.
 */
internal class NightMode : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            if (Build.VERSION.SDK_INT < 31) return base.evaluate()
            val modes = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(UiModeManager::class.java)
            val dark = description.methodName.contains("dark", ignoreCase = true)
            modes.setApplicationNightMode(if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
            try {
                base.evaluate()
            } finally {
                modes.setApplicationNightMode(UiModeManager.MODE_NIGHT_AUTO)
            }
        }
    }
}
