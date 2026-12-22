package org.mudlet.android.ui

import android.Manifest
import android.content.res.Configuration
import android.os.Build
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import java.io.FileInputStream

/**
 * Screenshots of the start screen, light and dark, against a fake engine: a newcomer's first screen; a player's with five
 * games, one of them open, and the page Mudlet's games have to themselves; and the same player's on a tablet. Saved as
 * start-<scene>-<light|dark>.png, as ScreenshotTest's are, and like those only from API 31, which the app's own night
 * mode needs.
 */
@RunWith(AndroidJUnit4::class)
class StartScreenScreenshotTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val t = StartScreenHarness(compose)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(StartScreenHarness.TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(NightMode())
        .around(compose)

    @Test
    fun light() = takeScreenshots("light")

    @Test
    fun dark() = takeScreenshots("dark")

    private fun takeScreenshots(mode: String) {
        if (Build.VERSION.SDK_INT < 31) return
        fun save(scene: String) = saveScreenshot(compose, "start-$scene-$mode")
        val engine = fake.engine.nextSession()
        onAScreen(PHONE, PHONE_DPI) {
            t.listed(engine)
            t.waitFor(hasText(t.string(R.string.start_welcome_title)))
            save("new")

            engine.profiles(PLAYERS)
            compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.profiles == PLAYERS }
            fake.engine.openAlongside(OPEN)
            engine.openProfiles()
            compose.waitUntil(StartScreenHarness.WAIT_MS) { EngineClient.sessions.size == 1 }
            engine.forProfile(OPEN).status("connection", "connected")
            t.waitFor(t.openGame(OPEN, t.string(R.string.connection_connected)))
            save("player")

            compose.findAGame()
            t.waitFor(hasSetTextAction())
            save("find")
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            t.waitFor(t.openGame(OPEN, t.string(R.string.connection_connected)))
        }
        onAScreen(TABLET, TABLET_DPI) { save("tablet") }
    }

    /** [block] with the emulator's screen [size] at [dpi], which the Activity takes in place each way. */
    private fun onAScreen(size: String, dpi: Int, block: () -> Unit) {
        val before = Configuration(compose.activity.resources.configuration)
        try {
            shell("wm size $size")
            shell("wm density $dpi")
            awaitActivity("the screen at $dpi dpi") { it.densityDpi == dpi }
            block()
        } finally {
            shell("wm density reset")
            shell("wm size reset")
            awaitActivity("the screen as it was") { it.densityDpi == before.densityDpi && it.screenWidthDp == before.screenWidthDp }
        }
    }

    // The shell's output must be read for the command to finish
    private fun shell(command: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).readBytes() }

    // waitForIdle does not wait for a configuration change Android has yet to deliver
    private fun awaitActivity(what: String, changed: (Configuration) -> Boolean) {
        compose.waitUntil(what, StartScreenHarness.WAIT_MS) { changed(compose.activity.resources.configuration) }
        compose.waitForIdle()
    }

    companion object {
        // Two of Mudlet's games, for their pictures, and three made up; none at a real game's address
        private const val OPEN = "Dragon's Rest"
        private val PLAYERS = listOf(OPEN, "StickMUD", "Moonfall", "Achaea", "Old Harbour").map { Profile(it, "mud.example.org", 4000, false, "", false) }

        private const val PHONE = "1080x2160"
        private const val PHONE_DPI = 420
        private const val TABLET = "2560x1600"
        private const val TABLET_DPI = 320
    }
}
