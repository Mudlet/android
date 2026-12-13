package org.mudlet.android.ui.game

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mudlet.android.ui.theme.MudletDarkColors
import org.mudlet.android.ui.theme.MudletLightColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The pad over the game's text keeps what is drawn on it readable over any text under it: its ink, for its glyphs, its
 * outlines and its text, against its fill at rest laid over every colour a game can draw, in steps of 17 of 255 for each
 * of red, green and blue, black and white among them, has WCAG's 4.5:1 for text, and so the 3:1 for glyphs and
 * outlines, in the app's light and dark colours and Material's own, which wallpaper colours take the tones of.
 */
class PadOverTextContrastTest {
    @Test
    fun theInkKeepsTextContrastOverTheFillAtRestOnAnyGameColour() {
        for ((name, scheme) in SCHEMES) {
            val colours = PadOverTextColours.of(scheme)
            val fill = colours.fill.copy(alpha = PAD_OVER_TEXT_RESTING_ALPHA)
            var worst = Double.MAX_VALUE
            var worstUnder = Color.Unspecified
            for (r in STEPS) {
                for (g in STEPS) {
                    for (b in STEPS) {
                        val under = Color(r, g, b)
                        val ratio = contrast(colours.ink, fill.compositeOver(under))
                        if (ratio < worst) {
                            worst = ratio
                            worstUnder = under
                        }
                    }
                }
            }
            println("$name: the ink over the fill at rest, at worst over ${hex(worstUnder)}: ${"%.2f".format(worst)}:1")
            assertTrue("$name: ${"%.2f".format(worst)}:1 over ${hex(worstUnder)}, under the 4.5:1 text needs", worst >= TEXT_CONTRAST)
            assertTrue("$name: ${"%.2f".format(worst)}:1 over ${hex(worstUnder)}, under the 3:1 glyphs need", worst >= GLYPH_CONTRAST)
        }
    }

    @Test
    fun opaqueTheInkKeepsTextContrastOnTheFill() {
        for ((name, scheme) in SCHEMES) {
            val colours = PadOverTextColours.of(scheme)
            val ratio = contrast(colours.ink, colours.fill)
            assertTrue("$name: ${"%.2f".format(ratio)}:1 opaque", ratio >= TEXT_CONTRAST)
        }
    }

    private companion object {
        val SCHEMES: List<Pair<String, ColorScheme>> = listOf(
            "the app's light colours" to MudletLightColors,
            "the app's dark colours" to MudletDarkColors,
            "Material's light colours" to lightColorScheme(),
            "Material's dark colours" to darkColorScheme(),
        )
        val STEPS = (0..255 step 17).toList()

        const val TEXT_CONTRAST = 4.5
        const val GLYPH_CONTRAST = 3.0

        // WCAG 2's contrast ratio, from each colour's relative luminance
        fun contrast(a: Color, b: Color): Double {
            val la = luminance(a)
            val lb = luminance(b)
            return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
        }

        fun luminance(c: Color): Double = 0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)

        fun linear(channel: Float): Double = if (channel <= 0.04045f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

        fun hex(c: Color) = "#%02x%02x%02x".format((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt())
    }
}
