package org.mudlet.android.ui.game

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.mudlet.android.R
import org.mudlet.android.ui.theme.MudletMotion

/**
 * The button back to the newest line, over the game's text while the player is scrolled back, with the count of
 * [newLines] that came since. At rest its fill lets the text under it show through round a plate of the fill's own
 * colour, opaque, that the icon and label sit on; pressed, under a mouse, with the keyboard's or the remote's focus, or
 * while TalkBack is on, all of it is opaque. Its outline and label keep their full colour either way, and the plate keeps
 * the label at the theme's own contrast, whatever game text is under it.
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
        Row(Modifier.background(fill.copy(alpha = JUMP_PLATE_ALPHA), RoundedCornerShape(JUMP_PLATE_CORNER)).padding(JUMP_PLATE_PADDING), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_arrow_downward), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (newLines > 0) pluralStringResource(R.plurals.console_jump_new_lines, newLines, newLines) else stringResource(R.string.console_jump_to_bottom))
        }
    }
}

// The fill's opacity at rest round the label's plate: four tenths of the game's text under it comes through, enough to
// read it by, and the button stays plain to see. The plate, not this, keeps the label readable over that text
private const val JUMP_RESTING_ALPHA = 0.6f

// The plate's opacity, a constant though it is whole so that JumpToNewestContrastTest checks the label's contrast through
// it: any less, and the game's text under it lowers that contrast
internal const val JUMP_PLATE_ALPHA = 1f

private val JUMP_OUTLINE = 1.dp

// Room round the icon and label inside the plate; the button's own padding round its content leaves the see-through rim
// round the plate
internal val JUMP_PLATE_PADDING = 6.dp

// A pill's ends at the default text size; at much larger ones a full half-height radius would cut into the label's corners,
// which stay on the plate while the corner curves in by no more than the padding, r(1 - 1/sqrt 2)
internal val JUMP_PLATE_CORNER = 18.dp
