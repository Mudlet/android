package org.mudlet.android.ui

import android.content.res.Configuration
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import org.mudlet.android.R
import kotlin.math.abs

/**
 * The console as the screen shows it with the jump-to-newest button over it, [button] its bounds in [image], and
 * [spot] the colour near the button's end, clear of its label's plate and its outline.
 */
internal class JumpShot(val image: PixelMap, val button: Rect, val spot: Color)

/**
 * The console once the engine has made its background [background] (`#rrggbb`), read from the screen until the console
 * shows that background and two reads in a row agree at the button's [JumpShot.spot], as a ripple or a fade may still
 * be moving.
 */
internal fun AndroidComposeTestRule<*, *>.jumpOver(session: FakeEngine.Session, console: SemanticsMatcher, jump: SemanticsMatcher, background: String): JumpShot {
    session.status("consoleColors", "#c0c0c0 $background")
    val shown = Color(android.graphics.Color.parseColor(background))
    val inset = with(density) { JUMP_SPOT_INSET.toPx() }
    val rtl = activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    var last: JumpShot? = null
    var settled: JumpShot? = null
    try {
        waitUntil(JUMP_WAIT_MS) {
            val area = onNode(console).fetchSemanticsNode().boundsInRoot
            val button = onNode(jump).fetchSemanticsNode().boundsInRoot.translate(-area.left, -area.top)
            val image = onNode(console).captureToImage().toPixelMap()
            val x = if (rtl) button.left + inset else button.right - inset
            val shot = JumpShot(image, button, image[x.toInt(), button.center.y.toInt()])
            // The console's corner beside and below the button, where nothing is drawn on its background
            val ready = image[image.width - 2, image.height - 2] == shown && shot.spot == last?.spot
            last = shot
            if (ready) settled = shot
            ready
        }
    } catch (e: ComposeTimeoutException) {
        val corner = last?.image?.let { it[it.width - 2, it.height - 2] }
        throw AssertionError("the console over $background did not settle: its corner $corner, the button's spot ${last?.spot}", e)
    }
    return checkNotNull(settled)
}

/** The bounds of the button's label once [jumpLabel] shows, its line of text alone, in the [console]'s own coordinates, as [JumpShot.image]'s. */
internal fun AndroidComposeTestRule<*, *>.jumpLabelBounds(console: SemanticsMatcher): Rect {
    val area = onNode(console).fetchSemanticsNode().boundsInRoot
    return onNode(hasText(jumpLabel()), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.translate(-area.left, -area.top)
}

/** Whether the activity is in the dark theme, as MudletTheme takes it from the system. */
internal val AndroidComposeTestRule<*, *>.darkTheme: Boolean
    get() = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/** The button's label once [JUMP_NEW] lines have come while the player is scrolled back. */
internal fun AndroidComposeTestRule<*, *>.jumpLabel(): String = activity.resources.getQuantityString(R.plurals.console_jump_new_lines, JUMP_NEW, JUMP_NEW)

/**
 * Fills the [console] past any emulator screen, scrolls it to the first line, as TalkBack's scroll action does, and has
 * [JUMP_NEW] lines come: the button they bring.
 */
internal fun AndroidComposeTestRule<*, *>.scrollBackForJump(session: FakeEngine.Session, console: SemanticsMatcher): SemanticsMatcher {
    for (n in 1..JUMP_MANY) session.line(n.toLong(), "line $n")
    waitUntil(JUMP_WAIT_MS) { onAllNodes(hasText("line $JUMP_MANY")).fetchSemanticsNodes().isNotEmpty() }
    onNode(console).performScrollToIndex(0)
    waitUntil(JUMP_WAIT_MS) { onAllNodes(hasText("line 1")).fetchSemanticsNodes().isNotEmpty() }
    for (n in JUMP_MANY + 1..JUMP_MANY + JUMP_NEW) session.line(n.toLong(), "line $n")
    val jump = hasText(jumpLabel()) and hasClickAction()
    waitUntil(JUMP_WAIT_MS) { onAllNodes(jump).fetchSemanticsNodes().isNotEmpty() }
    return jump
}

/** The largest difference between [a] and [b] in any of red, green and blue, from 0 to 1. */
internal fun colourDistance(a: Color, b: Color): Float = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

/** Two reads of an opaque fill over black and over white differ by at most this: a rounding, no more. */
internal const val JUMP_OPAQUE = 2f / 255

private const val JUMP_MANY = 200
private const val JUMP_NEW = 3

/** The line the console shows last once the button's lines have come. */
internal const val JUMP_LAST = JUMP_MANY + JUMP_NEW

private val JUMP_SPOT_INSET = 8.dp
private const val JUMP_WAIT_MS = 10_000L
