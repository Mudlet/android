package org.mudlet.android.ui.game

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.overscanInsets
import org.mudlet.android.ui.profiles.SwitchRow
import org.mudlet.android.ui.settings.AppSettings
import org.mudlet.android.ui.settings.ChoiceButtons
import org.mudlet.android.ui.settings.SettingEntry
import org.mudlet.android.ui.settings.settingsCatalogue
import kotlin.math.roundToInt

/** The movement pad's test tag. */
const val MOVEMENT_PAD_TAG = "movementPad"

/** Whether the device has a keyboard with letters ready to type on, which the movement pad stays away for. */
internal object HardwareKeyboard {
    /** Takes the place of the device's answer when not null: the tests' switch. */
    @VisibleForTesting
    var attachedOverride by mutableStateOf<Boolean?>(null)

    @Composable
    fun attached(): Boolean {
        val configuration = LocalConfiguration.current
        // A slid-in or folded-away keyboard is hidden; one on Bluetooth or USB never is
        val device = configuration.keyboard == Configuration.KEYBOARD_QWERTY && configuration.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES
        return attachedOverride ?: device
    }
}

/**
 * Whether the movement pad shows on a game screen of [screen] pixels, whose game hides input or not ([hiddenInput]):
 * [MovementPadLayout.shown], with the player's setting and what the device has now.
 */
@Composable
internal fun movementPadShown(hiddenInput: Boolean, screen: IntSize): Boolean {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    // Derived, as the keyboard's height changes with each frame of its slide
    val keyboardUp by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return MovementPadLayout.shown(
        enabled = Settings.movementPad.value,
        hiddenInput = hiddenInput,
        hardwareKeyboard = HardwareKeyboard.attached(),
        keyboardUp = keyboardUp,
        widthDp = MovementPadLayout.dp(screen.width, density.density),
        heightDp = MovementPadLayout.dp(screen.height, density.density),
    )
}

/**
 * The movement pad in the player's [design] (docs/architecture.md, "The movement pad's designs"). [onPress] is a walk
 * the pad's way, [onHide] puts the pad away for good, [onFold] folds the Thumb pad into the button the game screen
 * shows for it, and [exits] are the ways out of the player's room the map has, for the Room exits pad. [diagonals] is
 * the game's "Diagonal directions": without them no design has or walks north-east, south-east, south-west or
 * north-west. Each design has the button that picks the design and, for a game, turns the diagonals on and off
 * ([DesignButton]). With a [mover] it is the pad over the game's text ([PadOverText]), with the button that moves it
 * ([MoveButton]) in every design.
 */
@Composable
internal fun MovementPad(
    design: Settings.MovementPadDesign,
    diagonals: PadDiagonals.Choice,
    onPress: (MovementKey) -> Unit,
    onHide: () -> Unit,
    onFold: () -> Unit,
    exits: Set<MovementKey>?,
    modifier: Modifier = Modifier,
    mover: PadMover? = null,
) {
    // One call path either way, so a design keeps what it remembers as the pad goes over the text and back
    PadOverText(modifier, mover) { padModifier ->
        when (design) {
            Settings.MovementPadDesign.CURRENT -> CurrentPad(diagonals, onPress, onHide, padModifier)
            Settings.MovementPadDesign.THUMB -> ThumbPad(diagonals, onPress, onFold, padModifier)
            Settings.MovementPadDesign.SWIPE -> SwipePad(diagonals, onPress, onHide, padModifier)
            Settings.MovementPadDesign.EXITS -> ExitsPad(diagonals, exits, onPress, onHide, padModifier)
        }
    }
}

/** Whether the pad drawn is the one over the game's text, whose keys have no fill of their own. */
private val LocalOverText = staticCompositionLocalOf { false }

/** What moves the pad over the text, for its move button. */
private val LocalPadMover = staticCompositionLocalOf<PadMover?> { null }

/** The ground under the pad over the text's own text, which keeps the text's contrast ([padTextGround]). */
private val LocalPadTextGround = compositionLocalOf { Color.Transparent }

/**
 * The pad, [content] laid out with the modifier it is given: [modifier] itself under the input line, and with a
 * [mover] the pad over the game's text, [content] on a fill that lets the text show through at rest, opaque while a finger is on
 * it, a mouse over it, the keyboard's or the remote's focus in it, or TalkBack on, as the jump to the newest line is
 * ([seeThroughAlpha]). Everything drawn on it is [PadOverTextColours.ink] at full strength, its text on a ground of
 * its own ([PadText]). TalkBack reads it where it reads the pad under the input line.
 */
@Composable
private fun PadOverText(modifier: Modifier, mover: PadMover?, content: @Composable (Modifier) -> Unit) {
    val overText = mover != null
    var touched by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val alpha = seeThroughAlpha(touched || hovered || focused, PAD_OVER_TEXT_RESTING_ALPHA)
    val colours = PadOverTextColours.of(MaterialTheme.colorScheme)
    val shape = MaterialTheme.shapes.large
    val panel = if (!overText) {
        Modifier
    } else {
        Modifier
            .semantics {
                isTraversalGroup = true
                traversalIndex = PAD_OVER_TEXT_TRAVERSAL_INDEX
            }
            .onFocusChanged { focused = it.hasFocus }
            // The Initial pass sees each finger on the way to the key under it, which takes it; nothing is consumed here
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        touched = event.changes.any { it.pressed }
                        when (event.type) {
                            PointerEventType.Enter -> hovered = true
                            PointerEventType.Exit -> hovered = false
                        }
                    }
                }
            }
            .background(colours.fill.copy(alpha = alpha), shape)
            .border(PAD_OVER_TEXT_OUTLINE, colours.ink, shape)
            .padding(PAD_OVER_TEXT_OUTLINE)
    }
    // Under the input line the design takes the modifier, as its row is the whole width
    Box(if (overText) modifier.then(panel) else Modifier) {
        CompositionLocalProvider(
            LocalContentColor provides if (overText) colours.ink else LocalContentColor.current,
            LocalOverText provides overText,
            LocalPadMover provides mover,
            LocalPadTextGround provides if (overText) colours.fill.copy(alpha = padTextGround(alpha)) else Color.Transparent,
        ) {
            content(if (overText) Modifier else modifier)
        }
    }
}

/** The pad over the text's [fill], and its [ink], for its glyphs, text and outlines, in [ColorScheme] terms. */
internal class PadOverTextColours(val fill: Color, val ink: Color) {
    companion object {
        // The scheme's pair for text on its background, far apart in tone in every scheme, so they leave the most
        // contrast over the game's colours
        fun of(scheme: ColorScheme) = PadOverTextColours(scheme.surface, scheme.onSurface)
    }
}

/**
 * The fill's opacity at rest: nine twentieths of the game's text under it comes through, a little more than through
 * the jump to the newest line. Glyphs and outlines keep WCAG's 3:1 over it, the dark colours' least; text, which needs
 * 4.5:1, has a ground of its own under it ([padTextGround]) (PadOverTextContrastTest).
 */
internal const val PAD_OVER_TEXT_RESTING_ALPHA = 0.55f

/**
 * The opacity the fill and the ground under the pad's text make together at rest: at the fill's alone the dark colours'
 * ink would fall under 4.5:1 over white text, and at this it keeps it (PadOverTextContrastTest).
 */
internal const val PAD_OVER_TEXT_TEXT_ALPHA = 0.66f

/**
 * The opacity of the ground under the pad's text, over the pad's fill at [fill]: as much as makes the two together
 * [PAD_OVER_TEXT_TEXT_ALPHA], and none once the fill is as opaque as that.
 */
internal fun padTextGround(fill: Float): Float = if (fill >= PAD_OVER_TEXT_TEXT_ALPHA) 0f else 1f - (1f - PAD_OVER_TEXT_TEXT_ALPHA) / (1f - fill)

// After the input line and the screen's buttons, at 0, and before the script windows, as the pad under the input line
private const val PAD_OVER_TEXT_TRAVERSAL_INDEX = WINDOWS_TRAVERSAL_INDEX / 2

private val PAD_OVER_TEXT_OUTLINE = 1.dp

/**
 * The current pad: a key for each of [MovementPadLayout.rows] at the row's end, where the thumb of the hand that holds
 * the phone is, and at its start the button that puts the pad away ([onHide]) over the one that picks its design. Over
 * the text it keeps to the player's side as the Thumb pad does, with the button that moves it ([MoveButton]).
 */
@Composable
private fun CurrentPad(diagonals: PadDiagonals.Choice, onPress: (MovementKey) -> Unit, onHide: () -> Unit, modifier: Modifier) {
    // Above the two layouts, so an open list of designs stays open as the pad goes over the text and back
    val picking = rememberSaveable { mutableStateOf(false) }
    if (LocalOverText.current) {
        val side = Settings.movementPadSide.value
        SideRow(side, modifier, { KeyGrid(onPress, diagonals) }) {
            Column {
                HideButton(onHide)
                MoveButton()
                DesignButton(diagonals, picking)
            }
        }
    } else {
        Row(modifier.testTag(MOVEMENT_PAD_TAG)) {
            Column(ReadTogether) {
                HideButton(onHide)
                DesignButton(diagonals, picking)
            }
            Spacer(Modifier.weight(1f))
            KeyGrid(onPress, diagonals)
        }
    }
}

/**
 * The Thumb pad: the current pad's keys at the edge of the player's side ([Settings.movementPadSide]), its middle key
 * walking the last way again, and beside them the buttons that fold it ([onFold]), move it to the other side, or over
 * the text anywhere ([MoveButton]), and pick the design.
 */
@Composable
private fun ThumbPad(diagonals: PadDiagonals.Choice, onPress: (MovementKey) -> Unit, onFold: () -> Unit, modifier: Modifier) {
    val side = Settings.movementPadSide.value
    var last by rememberSaveable { mutableStateOf<MovementKey?>(null) }
    val walk = { key: MovementKey ->
        last = key
        onPress(key)
    }
    val keys = @Composable { KeyGrid(walk, diagonals) { AgainKey(diagonals.kept(last), walk) } }
    val buttons = @Composable {
        Column {
            HoverTip(stringResource(R.string.movement_pad_fold)) { IconButton(onFold) { Icon(painterResource(R.drawable.ic_expand_more), it) } }
            if (LocalOverText.current) MoveButton() else SideButton(side)
            DesignButton(diagonals)
        }
    }
    SideRow(side, modifier, keys, buttons)
}

/**
 * The Swipe pad: one strip at the edge of the player's side that a swipe across walks the swipe's way, and a tap lists
 * the ways ([SwipeStrip]); beside it the buttons that put the pad away ([onHide]) and pick the design, and over
 * the text the one that moves it ([MoveButton]).
 */
@Composable
private fun SwipePad(diagonals: PadDiagonals.Choice, onPress: (MovementKey) -> Unit, onHide: () -> Unit, modifier: Modifier) {
    val side = Settings.movementPadSide.value
    var last by rememberSaveable { mutableStateOf<MovementKey?>(null) }
    val strip = @Composable {
        SwipeStrip(diagonals.kept(last), diagonals.on) { key ->
            last = key
            onPress(key)
        }
    }
    val buttons = @Composable {
        Column {
            HideButton(onHide)
            if (LocalOverText.current) MoveButton()
            DesignButton(diagonals)
        }
    }
    SideRow(side, modifier, strip, buttons)
}

/**
 * The Room exits pad: the current pad's keys for [exits], the ways out of the player's room the map has, each where it
 * is on the current pad, at the edge of the player's side; beside them the buttons that put the pad away ([onHide]),
 * pick the design and show all the keys, and over the text the one that moves it ([MoveButton]). While the map
 * does not know the room ([exits] null), or the player asked for them, it has all twelve. Without the diagonals
 * ([diagonals]) it leaves them out of the room's ways, and all is eight; a room the map knows only diagonal ways out of
 * then has all eight, as it has some way out still.
 */
@Composable
private fun ExitsPad(diagonals: PadDiagonals.Choice, exits: Set<MovementKey>?, onPress: (MovementKey) -> Unit, onHide: () -> Unit, modifier: Modifier) {
    val side = Settings.movementPadSide.value
    var all by rememberSaveable { mutableStateOf(false) }
    // Null for a room the map knows only diagonal ways out of, which the pad lacks: it then has all it may, with no button
    val room = exits?.takeUnless { it.isNotEmpty() && it.none(diagonals::has) }
    val shown = if (all) null else room
    val keys = @Composable {
        if (shown?.isEmpty() == true) {
            PadText(stringResource(R.string.movement_exits_none), Modifier.padding(horizontal = 8.dp))
        } else {
            KeyGrid(onPress, diagonals, shown)
        }
    }
    val buttons = @Composable {
        Column {
            HideButton(onHide)
            if (LocalOverText.current) MoveButton()
            DesignButton(diagonals)
            if (room != null) {
                if (all) {
                    HoverTip(stringResource(R.string.movement_exits_room)) { IconButton({ all = false }) { Icon(painterResource(R.drawable.ic_expand_less), it) } }
                } else {
                    HoverTip(stringResource(if (diagonals.on) R.string.movement_exits_all else R.string.movement_exits_all_eight)) { IconButton({ all = true }) { Icon(painterResource(R.drawable.ic_expand_more), it) } }
                }
            }
        }
    }
    SideRow(side, modifier, keys, buttons)
}

/**
 * A pad's [pad] at the edge of [side], left or right whatever the language's direction, with its [buttons] beside it on
 * the inner side. [pad] takes what room the buttons leave, and no more; over the text the row is only as wide as the two.
 */
@Composable
private fun SideRow(
    side: Settings.MovementPadSide,
    modifier: Modifier,
    pad: @Composable () -> Unit,
    buttons: @Composable () -> Unit,
) {
    // Absolute: the children go left to right as given, and to the side's edge, in a language written from the right too
    val left = side == Settings.MovementPadSide.LEFT
    val overText = LocalOverText.current
    Row(
        modifier.testTag(MOVEMENT_PAD_TAG),
        horizontalArrangement = if (left) Arrangement.Absolute.Left else Arrangement.Absolute.Right,
    ) {
        // A weight would stretch the row across the text it is over
        val padBox = if (overText) Modifier else Modifier.weight(1f, fill = false)
        if (left) {
            Box(padBox.then(ReadTogether)) { pad() }
            Box(ReadTogether) { buttons() }
        } else {
            Box(ReadTogether) { buttons() }
            Box(padBox.then(ReadTogether)) { pad() }
        }
    }
}

/**
 * The keys of [MovementPadLayout.rows], west on the left in every language as on a map, [middle] in their middle gap,
 * and only those of [shown] when not null and those [diagonals] has, the others left as gaps so that each key stays
 * where the thumb knows it.
 */
@Composable
private fun KeyGrid(onPress: (MovementKey) -> Unit, diagonals: PadDiagonals.Choice, shown: Set<MovementKey>? = null, middle: (@Composable () -> Unit)? = null) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(ReadTogether) {
            MovementPadLayout.rows.forEachIndexed { r, row ->
                Row {
                    row.forEachIndexed { c, key ->
                        // A gap is a cell too
                        KeyCell {
                            if (key != null) {
                                if (diagonals.has(key) && (shown == null || key in shown)) PadKey(key, onPress)
                            } else if (middle != null && r == MovementPadLayout.MIDDLE_ROW && c == MovementPadLayout.MIDDLE_COLUMN) {
                                middle()
                            }
                        }
                    }
                }
            }
        }
    }
}

// TalkBack reads a pad's buttons together and its keys together, not row by row across the two
private val ReadTogether = Modifier.semantics { isTraversalGroup = true }

/** A key's cell: the button drawn is smaller than its cell, all of which takes its touch. */
@Composable
private fun KeyCell(content: @Composable () -> Unit) {
    Box(Modifier.size(MovementPadLayout.KEY_DP.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun PadKey(key: MovementKey, onPress: (MovementKey) -> Unit) {
    val look = key.look()
    HoverTip(stringResource(look.name)) {
        // Over the text a key's fill would hide the text the pad lets through; its glyph is the key
        val colours = if (LocalOverText.current) {
            IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Transparent, contentColor = LocalContentColor.current)
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
        }
        FilledTonalIconButton({ onPress(key) }, colors = colours) { Icon(painterResource(look.icon), it, Modifier.rotate(look.turn)) }
    }
}

/** The Thumb pad's middle key: it walks [last] again with [onPress], drawn as that way's key; before any walk it does nothing. */
@Composable
private fun AgainKey(last: MovementKey?, onPress: (MovementKey) -> Unit) {
    if (last == null) {
        HoverTip(stringResource(R.string.movement_again_none)) { FilledIconButton({}, enabled = false) { Icon(painterResource(R.drawable.ic_refresh), it) } }
        return
    }
    val look = last.look()
    HoverTip(stringResource(R.string.movement_again, stringResource(look.name))) {
        FilledIconButton({ onPress(last) }) { Icon(painterResource(look.icon), it, Modifier.rotate(look.turn)) }
    }
}

/** Text on the pad, over the text on the ground [padTextGround] makes; [color] for one other than the content colour. */
@Composable
private fun PadText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, textAlign: TextAlign? = null) {
    Text(
        text,
        modifier.background(LocalPadTextGround.current, MaterialTheme.shapes.extraSmall),
        color = color,
        textAlign = textAlign,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/**
 * The button that moves the pad over the text: a drag on it carries the pad anywhere in its area, and a tap, or Enter,
 * lists the moves of [PadMove], a step each way and the four corners, which TalkBack has as its actions too. TalkBack
 * says where a move from the list or the actions left it.
 */
@Composable
private fun MoveButton() {
    val mover = LocalPadMover.current ?: return
    var listing by remember { mutableStateOf(false) }
    val resources = LocalResources.current
    val move = { way: PadMove ->
        val place = mover.move(way)
        Announcer.announce(resources.getString(R.string.movement_pad_moved, percent(place.x), percent(place.y)), assertive = false)
    }
    val actions = PadMove.entries.map { way ->
        CustomAccessibilityAction(stringResource(way.label)) {
            move(way)
            true
        }
    }
    // The button moves with the pad under the finger, so a drag's amount in its own coordinates leaves out how far it
    // moved: the finger is followed in the root's instead
    val placed = remember { PlacedAt() }
    Box {
        HoverTip(stringResource(R.string.movement_pad_move)) {
            IconButton(
                { listing = true },
                Modifier
                    .semantics { customActions = actions }
                    .onPlaced { placed.coordinates = it }
                    // Past the touch slop the drag takes the pointer, and the button's own press is cancelled
                    .pointerInput(mover) {
                        var last: Offset? = null
                        detectDragGestures(
                            onDragStart = { last = placed.inRoot(it) },
                            onDragEnd = mover::drop,
                            onDragCancel = mover::drop,
                        ) { change, _ ->
                            change.consume()
                            val at = placed.inRoot(change.position) ?: return@detectDragGestures
                            last?.let { mover.drag(at.x - it.x, at.y - it.y) }
                            last = at
                        }
                    },
            ) { Icon(painterResource(R.drawable.ic_open_with), it) }
        }
        DropdownMenu(listing, { listing = false }) {
            for (way in PadMove.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(way.label)) },
                    onClick = {
                        listing = false
                        move(way)
                    },
                )
            }
        }
    }
}

private fun percent(share: Float) = (share * 100).roundToInt()

/** Where a node is laid out, as last placed, for a pointer's position in it in the root's coordinates. */
private class PlacedAt {
    var coordinates: LayoutCoordinates? = null

    fun inRoot(local: Offset): Offset? = coordinates?.takeIf { it.isAttached }?.localToRoot(local)
}

/** The button that moves the pad from [side] to the other. */
@Composable
private fun SideButton(side: Settings.MovementPadSide) {
    val toLeft = side == Settings.MovementPadSide.RIGHT
    HoverTip(stringResource(if (toLeft) R.string.movement_pad_to_left else R.string.movement_pad_to_right)) {
        IconButton({ Settings.movementPadSide.set(if (toLeft) Settings.MovementPadSide.LEFT else Settings.MovementPadSide.RIGHT) }) { Icon(painterResource(R.drawable.ic_swap_horiz), it) }
    }
}

/** The button that puts the pad away for good, with [onHide]. */
@Composable
private fun HideButton(onHide: () -> Unit) {
    HoverTip(stringResource(R.string.movement_pad_hide)) { IconButton(onHide) { Icon(painterResource(R.drawable.ic_close), it) } }
}

private val designChoice by lazy {
    settingsCatalogue.filterIsInstance<SettingEntry.Choice<*>>().single { it.setting == Settings.movementPadDesign }
}

/**
 * The button that lists the pad's designs as Settings > Experimental's "Movement pad design" does, marked experimental;
 * a pick changes the setting, which the game screen follows at once. Under them is the game's "Diagonal directions"
 * where [diagonals] can change it, which changes at once too and leaves the list open, and Done closes it; without the
 * switch Cancel does. [open] is whether the list is open.
 */
@Composable
private fun DesignButton(diagonals: PadDiagonals.Choice, open: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) }) {
    var picking by open
    HoverTip(stringResource(designChoice.label)) { IconButton({ picking = true }) { Icon(painterResource(R.drawable.ic_auto_fix_high), it) } }
    if (!picking) return
    AlertDialog(
        onDismissRequest = { picking = false },
        modifier = Modifier.windowInsetsPadding(overscanInsets()),
        confirmButton = {},
        // The switch takes effect as it is flipped, which Cancel would read as undoing
        dismissButton = {
            TextButton({ picking = false }) {
                Text(stringResource(if (diagonals.game != null) R.string.movement_pad_designs_done else R.string.settings_choice_cancel))
            }
        },
        title = {
            Column {
                Text(stringResource(designChoice.label))
                Text(stringResource(R.string.settings_experimental), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        },
        // The designs' lines under them make the list taller than a phone on its side
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChoiceButtons(designChoice, AppSettings, inset = 0.dp) { picking = false }
                val game = diagonals.game ?: return@Column
                val context = LocalContext.current
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SwitchRow(stringResource(R.string.movement_pad_diagonals), diagonals.on, stringResource(R.string.movement_pad_diagonals_hint)) {
                    PadDiagonals.set(context, game, it)
                }
            }
        },
    )
}

/**
 * The Swipe pad's strip: a swipe across it walks the swipe's way with [onWalk] ([MovementPadLayout.swipe]), and a tap,
 * or TalkBack's double tap, lists the twelve ways, up, down, in and out first, which no swipe gives. TalkBack's actions
 * have the twelve ways too, as TalkBack takes swipes for itself. Without [diagonals] the swipes have north, east, south
 * and west, and the list and the actions the eight left. The way walked [last] shows in it.
 */
@Composable
private fun SwipeStrip(last: MovementKey?, diagonals: Boolean, onWalk: (MovementKey) -> Unit) {
    var listing by remember { mutableStateOf(false) }
    val walk by rememberUpdatedState(onWalk)
    val listLabel = stringResource(R.string.movement_swipe_list)
    val ways = MovementPadLayout.listed(diagonals)
    val actions = ways.map { key ->
        CustomAccessibilityAction(stringResource(key.look().name)) {
            walk(key)
            true
        }
    }
    // Over the text an outline marks the strip, as a fill would hide the text the pad lets through
    val overText = LocalOverText.current
    val ink = if (overText) LocalContentColor.current else MaterialTheme.colorScheme.onSecondaryContainer
    val shape = MaterialTheme.shapes.large
    val ground = if (overText) Modifier.border(PAD_OVER_TEXT_OUTLINE, ink, shape) else Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
    Box {
        Box(
            Modifier.width(SWIPE_WIDTH_DP.dp).heightIn(min = SWIPE_HEIGHT_DP.dp)
                .clip(shape)
                .then(ground)
                .pointerInput(diagonals) {
                    val least = SWIPE_LEAST_DP.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var end = down.position
                        var lifted = false
                        while (!lifted) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            end = change.position
                            lifted = !change.pressed
                        }
                        // A gesture taken from the strip, as by a scroll around it, does nothing
                        if (!lifted) return@awaitEachGesture
                        val way = MovementPadLayout.swipe(end.x - down.position.x, end.y - down.position.y, least, diagonals)
                        if (way != null) walk(way) else listing = true
                    }
                }
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick(listLabel) {
                        listing = true
                        true
                    }
                    customActions = actions
                }
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (last != null) {
                    val look = last.look()
                    Icon(painterResource(look.icon), null, Modifier.rotate(look.turn), tint = ink)
                }
                PadText(stringResource(R.string.movement_swipe), color = ink, textAlign = TextAlign.Center)
            }
        }
        DropdownMenu(listing, { listing = false }) {
            for (key in ways) {
                val look = key.look()
                DropdownMenuItem(
                    text = { Text(stringResource(look.name)) },
                    onClick = {
                        listing = false
                        walk(key)
                    },
                    leadingIcon = { Icon(painterResource(look.icon), null, Modifier.rotate(look.turn)) },
                )
            }
        }
    }
}

// The Swipe pad's strip: as wide as the current pad's keys and as tall as two, and the least swipe that walks
private const val SWIPE_WIDTH_DP = 240
private const val SWIPE_HEIGHT_DP = 96
private const val SWIPE_LEAST_DP = 24

/** A key's [icon], turned clockwise by [turn] degrees, and its [name] for TalkBack. */
private class KeyLook(@DrawableRes val icon: Int, val turn: Float, @StringRes val name: Int)

private fun MovementKey.look(): KeyLook = when (this) {
    MovementKey.NORTH -> KeyLook(R.drawable.ic_arrow_upward, 0f, R.string.movement_north)
    MovementKey.NORTHEAST -> KeyLook(R.drawable.ic_arrow_upward, 45f, R.string.movement_northeast)
    MovementKey.EAST -> KeyLook(R.drawable.ic_arrow_upward, 90f, R.string.movement_east)
    MovementKey.SOUTHEAST -> KeyLook(R.drawable.ic_arrow_upward, 135f, R.string.movement_southeast)
    MovementKey.SOUTH -> KeyLook(R.drawable.ic_arrow_upward, 180f, R.string.movement_south)
    MovementKey.SOUTHWEST -> KeyLook(R.drawable.ic_arrow_upward, 225f, R.string.movement_southwest)
    MovementKey.WEST -> KeyLook(R.drawable.ic_arrow_upward, 270f, R.string.movement_west)
    MovementKey.NORTHWEST -> KeyLook(R.drawable.ic_arrow_upward, 315f, R.string.movement_northwest)
    MovementKey.UP -> KeyLook(R.drawable.ic_keyboard_double_arrow_up, 0f, R.string.movement_up)
    MovementKey.DOWN -> KeyLook(R.drawable.ic_keyboard_double_arrow_down, 0f, R.string.movement_down)
    MovementKey.IN -> KeyLook(R.drawable.ic_login, 0f, R.string.movement_in)
    MovementKey.OUT -> KeyLook(R.drawable.ic_logout, 0f, R.string.movement_out)
}
