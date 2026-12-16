package org.mudlet.android.ui.game

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mudlet.android.ui.theme.MudletDarkColors
import org.mudlet.android.ui.theme.MudletLightColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The pad over the game's text keeps what is drawn on it readable over any text under it, while at rest it lets more
 * than two fifths of that text through: its ink, against its fill at rest laid over every colour a game can draw, in
 * steps of 17 of 255 for each of red, green and blue, black and white among them, has WCAG's 3:1 for its glyphs and
 * outlines, and against the ground under its text laid over that the 4.5:1 for text, in the app's light and dark
 * colours and Material's own, which wallpaper colours take the tones of.
 */
class PadOverTextContrastTest {
    @Test
    fun atRestMoreThanTwoFifthsOfTheTextComesThrough() {
        assertTrue("at rest $PAD_OVER_TEXT_RESTING_ALPHA of the fill hides the text", 1f - PAD_OVER_TEXT_RESTING_ALPHA > SEEN_THROUGH)
    }

    @Test
    fun theInkKeepsGlyphContrastOverTheFillAtRestOnAnyGameColour() {
        for ((name, scheme) in SCHEMES) {
            val colours = PadOverTextColours.of(scheme)
            val fill = colours.fill.copy(alpha = PAD_OVER_TEXT_RESTING_ALPHA)
            val (worstUnder, worst) = worst(colours.ink) { fill.compositeOver(it) }
            println("$name: the glyphs over the fill at rest, at worst over ${hex(worstUnder)}: ${"%.2f".format(worst)}:1")
            assertTrue("$name: ${"%.2f".format(worst)}:1 over ${hex(worstUnder)}, under the 3:1 glyphs and outlines need", worst >= GLYPH_CONTRAST)
        }
    }

    @Test
    fun theInkKeepsTextContrastOverTheTextsGroundAtRestOnAnyGameColour() {
        for ((name, scheme) in SCHEMES) {
            val colours = PadOverTextColours.of(scheme)
            val fill = colours.fill.copy(alpha = PAD_OVER_TEXT_RESTING_ALPHA)
            val ground = colours.fill.copy(alpha = padTextGround(PAD_OVER_TEXT_RESTING_ALPHA))
            val (worstUnder, worst) = worst(colours.ink) { ground.compositeOver(fill.compositeOver(it)) }
            println("$name: the text over its ground at rest, at worst over ${hex(worstUnder)}: ${"%.2f".format(worst)}:1")
            assertTrue("$name: ${"%.2f".format(worst)}:1 over ${hex(worstUnder)}, under the 4.5:1 text needs", worst >= TEXT_CONTRAST)
        }
    }

    @Test
    fun theTextsGroundGoesAsTheFillTurnsOpaque() {
        assertEquals(0f, padTextGround(1f))
        assertEquals(0f, padTextGround(PAD_OVER_TEXT_TEXT_ALPHA))
        // The two together are as opaque as the text needs, all the way from the fill at rest
        for (fill in listOf(PAD_OVER_TEXT_RESTING_ALPHA, (PAD_OVER_TEXT_RESTING_ALPHA + PAD_OVER_TEXT_TEXT_ALPHA) / 2)) {
            val together = 1f - (1f - fill) * (1f - padTextGround(fill))
            assertEquals("over a fill of $fill", PAD_OVER_TEXT_TEXT_ALPHA, together, 1e-5f)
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
        val UNDER = STEPS.flatMap { r -> STEPS.flatMap { g -> STEPS.map { b -> Color(r, g, b) } } }

        const val TEXT_CONTRAST = 4.5
        const val GLYPH_CONTRAST = 3.0
        const val SEEN_THROUGH = 0.4f

        // The game's colour under the pad that leaves [ink] the least contrast against what [over] makes of it, and that contrast
        fun worst(ink: Color, over: (Color) -> Color): Pair<Color, Double> = UNDER.map { it to contrast(ink, over(it)) }.minBy { it.second }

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
