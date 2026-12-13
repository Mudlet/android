package org.mudlet.android.ui.game

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import org.mudlet.android.ui.theme.MudletMotion

/**
 * The opacity of the fill of a control drawn over the game's text: [resting] while the player is not at it, so the text
 * shows through, and opaque while [engaged] (pressed, under a mouse, with the keyboard's or the remote's focus) or
 * while TalkBack is on.
 */
@Composable
internal fun seeThroughAlpha(engaged: Boolean, resting: Float): Float {
    // Compose has no state for TalkBack's own focus, so the control is opaque all the while TalkBack is on
    val opaque = engaged || Announcer.touchExploration
    // A spring, which "Remove animations" (the animator duration scale) ends at once, as Compose scales every animation
    val alpha by animateFloatAsState(if (opaque) 1f else resting, MudletMotion.effects())
    return alpha
}
