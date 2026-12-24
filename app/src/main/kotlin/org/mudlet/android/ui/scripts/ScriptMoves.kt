package org.mudlet.android.ui.scripts

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.mudlet.android.R
import org.mudlet.android.protocol.ScriptItemNode
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.ScriptItemsClient

/**
 * Where the item [key] can be moved: into another folder ([targets]), or a step up or down among the items where it is.
 * With [alike] it steps over items of its own sort only, a folder over folders, for a screen that lists the two apart.
 */
@Stable
internal class ItemMoves(private val scripts: ScriptItemsClient, private val key: ScriptItemKey, private val alike: Boolean) {
    // Without a folder deleted with its Undo offered, still listed while the library beside a page is open: what moved in would go with it
    val listed: List<ScriptItemNode> get() = scripts.lists[key.kind].orEmpty().withoutHidden(key.kind, scripts.deleting)

    /** The item as listed; null until it is. */
    val item: ScriptItemNode? get() = listed.firstOrNull { it.id == key.id }

    val targets: List<ScriptItemNode?> get() = listed.let { all -> all.firstOrNull { it.id == key.id }?.let { all.moveTargets(key.kind, it) }.orEmpty() }

    /** What keeps the item from being moved everywhere; null for nothing. */
    val stays: Stays? get() = listed.let { all -> all.firstOrNull { it.id == key.id }?.let(all::stays) }

    /** The package whose own folder this is, which an uninstall finds at the top level only; null for any other item. */
    val packageMoved: String? get() = listed.let { all -> all.firstOrNull { it.id == key.id }?.takeIf(all::isPackageFolder)?.packageName }

    /** Whether it is in a module, where the order is kept only while the module is synced. */
    val inModule: Boolean get() = listed.let { all -> all.firstOrNull { it.id == key.id }?.let(all::inModule) == true }

    /** Whether the sheet of the folders it can go in is open ([MoveItemSheet]). */
    var choosing by mutableStateOf(false)

    fun canStep(up: Boolean): Boolean = scripts.canStep(key, up, alike)

    fun step(up: Boolean) {
        scripts.step(key, up, alike)
    }

    /** Asks for the items again: a script may have changed them since, and a step counts places. */
    fun refresh() {
        scripts.ask(key.kind)
    }

    fun moveTo(parent: Int) {
        scripts.move(key, parent)
    }
}

/** The [ItemMoves] of [key], [alike] as it says. */
@Composable
internal fun rememberItemMoves(scripts: ScriptItemsClient, key: ScriptItemKey, alike: Boolean = false): ItemMoves = remember(scripts, key, alike) { ItemMoves(scripts, key, alike) }

/** A menu's entries that move an item, each off where [moves] has nowhere for it, with why it stays where something keeps it. */
@Composable
internal fun MoveMenuItems(moves: ItemMoves, onPicked: () -> Unit) {
    // A menu has its entries only while it is open, so this is as it opens
    LaunchedEffect(moves) { moves.refresh() }
    val stays = moves.stays
    if (stays != Stays.MODULE) {
        MoveMenuItem(stringResource(R.string.scripts_move_to), R.drawable.ic_drive_file_move, moves.targets.isNotEmpty()) {
            onPicked()
            moves.choosing = true
        }
        MoveMenuItem(stringResource(R.string.scripts_move_up), R.drawable.ic_arrow_upward, moves.canStep(up = true)) {
            onPicked()
            moves.step(up = true)
        }
        MoveMenuItem(stringResource(R.string.scripts_move_down), R.drawable.ic_arrow_downward, moves.canStep(up = false)) {
            onPicked()
            moves.step(up = false)
        }
    }
    val note = when {
        stays == Stays.MODULE -> R.string.scripts_move_module
        stays == Stays.INSIDE_ITEM -> R.string.scripts_move_inside_item
        moves.inModule -> R.string.scripts_move_in_module
        else -> null
    }
    if (note != null) {
        Text(
            stringResource(note),
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun MoveMenuItem(text: String, @DrawableRes icon: Int, enabled: Boolean, onClick: () -> Unit) {
    DropdownMenuItem({ Text(text) }, onClick, leadingIcon = { Icon(painterResource(icon), contentDescription = null) }, enabled = enabled)
}

/** An item's page's button, for the item named [name], that opens the menu of [MoveMenuItems]; none until the item is listed. */
@Composable
internal fun MoveButton(moves: ItemMoves, name: String) {
    if (moves.item == null) return
    var menu by remember { mutableStateOf(false) }
    Box {
        HoverTip(stringResource(R.string.scripts_move, name)) { IconButton({ menu = true }) { Icon(painterResource(R.drawable.ic_drive_file_move), it) } }
        DropdownMenu(menu, { menu = false }) { MoveMenuItems(moves) { menu = false } }
    }
}

/** On an item's page, why it has no move, for the folder a module's items came in; nothing for any other. */
@Composable
internal fun ModuleFolderNote(moves: ItemMoves, modifier: Modifier) {
    if (moves.stays != Stays.MODULE) return
    Text(stringResource(R.string.scripts_move_module), modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** The sheet that moves the item named [name] to another folder, while [moves] is choosing one. */
@Composable
internal fun MoveItemSheet(moves: ItemMoves, name: String) {
    if (!moves.choosing) return
    val targets = moves.targets
    if (targets.isEmpty()) return
    val note = when (val packageName = moves.packageMoved) {
        null -> if (moves.inModule) stringResource(R.string.scripts_move_out_of_module) else null
        else -> stringResource(R.string.scripts_move_package, packageName)
    }
    MoveSheet(name, moves.listed, targets, note, onDismiss = { moves.choosing = false }) { parent ->
        moves.choosing = false
        moves.moveTo(parent)
    }
}

/** The menu a long press on the row of the item named [name] opens while [open], where it is in the row, and the sheet of folders it opens. */
@Composable
internal fun MoveMenu(moves: ItemMoves, open: Boolean, name: String, onClose: () -> Unit) {
    // The menu opens at what holds it, which without the box would be the row's start, away from the other menus
    Box { DropdownMenu(open, onClose) { MoveMenuItems(moves, onClose) } }
    MoveItemSheet(moves, name)
}

/**
 * A library row that a tap opens, through [onClick], and a long press opens the menu of, through [onMenu]; TalkBack has each move the item has as an action of its own. A row with no [moves], as a search's result,
 * is only opened.
 */
@Composable
internal fun Modifier.opensAndMoves(moves: ItemMoves?, onClickLabel: String, onMenu: () -> Unit, onClick: () -> Unit): Modifier {
    if (moves == null) return clickable(onClickLabel = onClickLabel, onClick = onClick)
    val moveTo = stringResource(R.string.scripts_move_to)
    val moveUp = stringResource(R.string.scripts_move_up)
    val moveDown = stringResource(R.string.scripts_move_down)
    val actions = buildList {
        if (moves.targets.isNotEmpty()) add(moveAction(moveTo) { moves.choosing = true })
        if (moves.canStep(up = true)) add(moveAction(moveUp) { moves.step(up = true) })
        if (moves.canStep(up = false)) add(moveAction(moveDown) { moves.step(up = false) })
    }
    return combinedClickable(onClickLabel = onClickLabel, onLongClickLabel = stringResource(R.string.scripts_open_menu), onLongClick = onMenu, onClick = onClick)
        .semantics { customActions = actions }
}

private fun moveAction(label: String, move: () -> Unit) = CustomAccessibilityAction(label) {
    move()
    true
}
