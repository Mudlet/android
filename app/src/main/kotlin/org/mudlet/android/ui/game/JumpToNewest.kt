package org.mudlet.android.ui.game

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import org.mudlet.android.R
import org.mudlet.android.ui.theme.MudletMotion

/**
 * The button back to the newest line, over the game's text while the player is scrolled back, with the count of
 * [newLines] that came since. At rest its fill lets the text under it show through; pressed, under a mouse, with the
 * keyboard's or the remote's focus, or while TalkBack is on, it is opaque. Its outline and label keep their full colour
 * either way, the label inside a halo of the fill's own colour, so the game's text never touches its letters.
 */
@Composable
internal fun JumpToNewest(newLines: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    // Compose has no state for TalkBack's own focus, so the button is opaque all the while TalkBack is on
    val opaque = pressed || hovered || focused || Announcer.touchExploration
    // A spring, which "Remove animations" (the animator duration scale) ends at once, as Compose scales every animation
    val alpha by animateFloatAsState(if (opaque) 1f else JUMP_RESTING_ALPHA, MudletMotion.effects())
    val fill = MaterialTheme.colorScheme.primaryContainer
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val shape = FloatingActionButtonDefaults.extendedFabShape
    ExtendedFloatingActionButton(
        onClick,
        modifier.border(JUMP_OUTLINE, ink, shape),
        shape = shape,
        containerColor = fill.copy(alpha = alpha),
        contentColor = ink,
        // A shadow would show through the fill as a smudge; the outline marks the edge instead
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
        interactionSource = interactions,
    ) {
        Icon(painterResource(R.drawable.ic_arrow_downward), contentDescription = null)
        Spacer(Modifier.width(8.dp))
        val label = if (newLines > 0) pluralStringResource(R.plurals.console_jump_new_lines, newLines, newLines) else stringResource(R.string.console_jump_to_bottom)
        val halo = with(LocalDensity.current) { JUMP_HALO.toPx() }
        Box {
            Text(label, Modifier.clearAndSetSemantics {}, color = fill, style = LocalTextStyle.current.copy(drawStyle = Stroke(halo, join = StrokeJoin.Round)))
            Text(label)
        }
    }
}

// The fill's opacity at rest: four tenths of the game's text under it comes through, enough to read it by, and the
// button stays plain to see. The label's halo, not the fill, keeps the label readable over that text
private const val JUMP_RESTING_ALPHA = 0.6f

private val JUMP_OUTLINE = 1.dp

// The stroke is centred on each letter's edge, so half of it lies outside the letter
private val JUMP_HALO = 4.dp
