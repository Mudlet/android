package org.mudlet.android.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.ui.profiles.rememberLogo

/** A game's logo where one game takes another's place, as in Continue's large card once another game is in front. */
@RunWith(AndroidJUnit4::class)
class GameLogoTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(FakeEngineRule()).around(compose)

    @Test
    fun anotherGameInItsPlaceHasItsOwnLogo() {
        var file by mutableStateOf("achaea.webp")
        var shown: ImageBitmap? = null
        var other: ImageBitmap? = null
        compose.runOnUiThread {
            (compose.activity as ComponentActivity).setContent {
                shown = rememberLogo(file)
                other = rememberLogo("stickmud_480x120.webp")
            }
        }
        compose.waitUntil(WAIT_MS) { shown != null && other != null }
        assertNotSame(other, shown)
        compose.runOnIdle { file = "stickmud_480x120.webp" }
        compose.waitForIdle()
        assertSame(other, shown)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
