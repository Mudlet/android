package org.mudlet.android.ui.settings

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.mudlet.android.R
import org.mudlet.android.data.FontStore
import org.mudlet.android.data.Settings
import org.mudlet.android.ui.CONSOLE_BACKGROUND
import org.mudlet.android.ui.CONSOLE_FOREGROUND
import org.mudlet.android.ui.ConsoleFont
import org.mudlet.android.ui.ConsoleFonts
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.overscanInsets

/**
 * The font of the game's text under the row's label, and the list to pick another from, each shown in itself: the
 * device's, Mudlet's two and those the player added, which the list adds and removes. As on the desktop, one that is
 * not monospaced can be picked, and says what it does to maps and tables.
 */
@Composable
internal fun FontRow(entry: SettingEntry.Font) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val font = ConsoleFonts.current
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.settings_choose), role = Role.Button) { picking = true }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(stringResource(entry.label), style = MaterialTheme.typography.bodyLarge)
        Text(font.label(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        if (ConsoleFonts.lost) Warning(stringResource(R.string.settings_font_lost))
        if (!font.monospaced) Warning(stringResource(R.string.settings_font_not_monospaced))
        entry.hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (picking) {
        FontList(stringResource(entry.label)) {
            picking = false
            ConsoleFonts.outcomeTold()
        }
    }
}

@Composable
private fun FontList(title: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ConsoleFonts.add(context, uri)
    }
    val choices = ConsoleFonts.choices()
    val chosen = ConsoleFonts.current.id
    val outcome = ConsoleFonts.outcome
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.windowInsetsPadding(overscanInsets()),
        confirmButton = {
            TextButton(
                {
                    try {
                        // The types file apps give fonts are many, and often none: the file itself is checked
                        launcher.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, R.string.settings_font_no_picker, Toast.LENGTH_LONG).show()
                    }
                },
                enabled = outcome != ConsoleFonts.Outcome.Adding,
            ) { Text(stringResource(R.string.settings_font_add)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.settings_font_close)) } },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                outcome?.let {
                    val refused = it is ConsoleFonts.Outcome.Refused
                    Text(
                        it.text(),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (refused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
                LazyColumn(Modifier.weight(1f, fill = false).selectableGroup(), rememberLazyListState(choices.indexOf(chosen).coerceAtLeast(0))) {
                    items(choices, key = { it }) { id ->
                        FontChoice(id, id == chosen) {
                            Settings.consoleFont.set(id)
                            onClose()
                        }
                    }
                }
            }
        },
    )
}

/** The font [id] in the list, in itself with a line as a game sends, and for one the player added, a button to remove it. */
@Composable
private fun FontChoice(id: String, chosen: Boolean, onChoose: () -> Unit) {
    val font = ConsoleFonts.find(id)
    val label = font?.label() ?: stringResource(R.string.settings_font_broken)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).selectable(chosen, enabled = font != null, role = Role.RadioButton, onClick = onChoose).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(chosen, onClick = null, enabled = font != null)
            Column(Modifier.padding(start = 16.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge.let { if (font == null) it else it.merge(font.style(it.fontSize)) })
                if (font == null) return@Column
                if (!font.monospaced) Warning(stringResource(R.string.settings_font_not_monospaced))
                // The same line for each, which says nothing of a font but by its look
                Text(
                    stringResource(R.string.settings_text_size_sample),
                    Modifier.padding(top = 4.dp).fillMaxWidth().background(CONSOLE_BACKGROUND).padding(8.dp).clearAndSetSemantics {},
                    color = CONSOLE_FOREGROUND,
                    style = font.style(Settings.textSize.value.sp),
                )
            }
        }
        if (id.startsWith(ConsoleFonts.ADDED)) {
            HoverTip(stringResource(R.string.settings_font_remove, label)) {
                IconButton({ ConsoleFonts.remove(id) }) { Icon(painterResource(R.drawable.ic_delete), it) }
            }
        }
    }
}

@Composable
private fun Warning(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

@Composable
private fun ConsoleFont.label(): String = nameOf(name, device = id == Settings.DEVICE_FONT)

@Composable
private fun nameOf(name: String?, device: Boolean = false): String = name ?: stringResource(if (device) R.string.settings_font_device else R.string.settings_font_unnamed)

@Composable
private fun ConsoleFonts.Outcome.text(): String = when (this) {
    ConsoleFonts.Outcome.Adding -> stringResource(R.string.settings_font_adding)

    is ConsoleFonts.Outcome.Added -> stringResource(R.string.settings_font_added, nameOf(name))

    is ConsoleFonts.Outcome.Removed -> stringResource(R.string.settings_font_removed, nameOf(name))

    is ConsoleFonts.Outcome.Refused -> when (why) {
        FontStore.Refusal.NOT_A_FONT -> stringResource(R.string.settings_font_not_a_font)
        FontStore.Refusal.DAMAGED -> stringResource(R.string.settings_font_damaged)
        FontStore.Refusal.TOO_LARGE -> stringResource(R.string.settings_font_too_large, FontStore.MAX_BYTES / (1024 * 1024))
        FontStore.Refusal.NOT_COPIED -> stringResource(R.string.settings_font_not_copied)
    }
}
