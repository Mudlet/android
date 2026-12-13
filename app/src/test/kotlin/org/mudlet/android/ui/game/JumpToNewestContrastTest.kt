package org.mudlet.android.ui.game

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mudlet.android.ui.CONSOLE_BACKGROUND
import org.mudlet.android.ui.CONSOLE_FOREGROUND
import org.mudlet.android.ui.ansiColor
import org.mudlet.android.ui.theme.MudletDarkColors
import org.mudlet.android.ui.theme.MudletLightColors
import kotlin.math.sqrt

/**
 * The jump-to-newest button's label against the plate it sits on, at the plate's opacity laid over the colours the
 * console draws most: each of the 256 ANSI colours, the console's own two, black and white. At least WCAG's 4.5:1 for
 * normal text, in Mudlet's light and dark themes; and the plate's corners keep the label's line on it at any text size.
 */
class JumpToNewestContrastTest {
    @Test
    fun theLabelReadsOverAnyGameTextInTheDarkTheme() = assertReadable("dark", MudletDarkColors)

    @Test
    fun theLabelReadsOverAnyGameTextInTheLightTheme() = assertReadable("light", MudletLightColors)

    @Test
    fun thePlatesCornersLeaveTheLabelsLineOnIt() {
        // The line's corner is the padding in from the plate's, on the diagonal of the corner's circle
        val inset = JUMP_PLATE_CORNER.value * (1 - 1 / sqrt(2f))
        assertTrue("a ${JUMP_PLATE_CORNER.value} dp corner curves in $inset dp, past the ${JUMP_PLATE_PADDING.value} dp padding", inset <= JUMP_PLATE_PADDING.value)
    }

    private fun assertReadable(theme: String, scheme: ColorScheme) {
        val plate = scheme.primaryContainer.copy(alpha = JUMP_PLATE_ALPHA)
        val (worst, ratio) = under.map { it to contrast(scheme.onPrimaryContainer, plate.compositeOver(it)) }.minBy { it.second }
        assertTrue("$theme: the label's contrast over $worst is $ratio:1", ratio >= WCAG_TEXT)
    }

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private companion object {
        val under = (0..255).map(::ansiColor) + listOf(CONSOLE_FOREGROUND, CONSOLE_BACKGROUND, Color.Black, Color.White)

        // WCAG's least contrast for normal text
        const val WCAG_TEXT = 4.5f
    }
}
