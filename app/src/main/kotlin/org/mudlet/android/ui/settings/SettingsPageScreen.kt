package org.mudlet.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.RefusedCertificate
import org.mudlet.android.ui.CONSOLE_BACKGROUND
import org.mudlet.android.ui.CONSOLE_FOREGROUND
import org.mudlet.android.ui.CertificateFacts
import org.mudlet.android.ui.ConsoleFonts
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.ListSegment
import org.mudlet.android.ui.LocalInDetailPane
import org.mudlet.android.ui.MudletScaffold
import org.mudlet.android.ui.certificateSwitches
import org.mudlet.android.ui.keyboardOnCentre
import org.mudlet.android.ui.profiles.ProfileLogs
import kotlin.math.roundToInt

internal val MAX_WIDTH = 640.dp

/** A list filling what [padding] leaves, its items no wider than [MAX_WIDTH] and centred; the margins scroll it too. */
@Composable
internal fun ReadingList(padding: PaddingValues, content: LazyListScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        val margin = ((maxWidth - MAX_WIDTH) / 2).coerceAtLeast(0.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = margin, vertical = 8.dp), content = content)
    }
}

/**
 * A [ReadingList] whose items are all composed: Tab goes through every control in it and wraps from the last to the
 * first, which a lazy list's controls out of sight miss.
 */
@Composable
internal fun ReadingColumn(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        val margin = ((maxWidth - MAX_WIDTH) / 2).coerceAtLeast(0.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = margin, vertical = 8.dp), content = content)
    }
}

// How long the row search opened a page at stays tinted
private const val HIGHLIGHT_MS = 1500L

private const val MAX_MARKED_STEPS = 40

/**
 * A settings page: its category's settings for its game, or the app's, in a column no wider than reads well. Each
 * change applies at once. A game's page asks Mudlet for the game's values as it opens, as a script may have changed
 * them, and closes once the game does.
 */
@Composable
fun SettingsPageScreen(page: SettingsPage, onBack: () -> Unit) {
    val owner = page.owner
    if (!owner.available) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    LaunchedEffect(page.game) { page.game?.let { EngineClient.session(it)?.refreshSettings() } }
    var highlight by remember(page) { mutableStateOf(page.highlight) }
    LaunchedEffect(page) {
        delay(HIGHLIGHT_MS)
        highlight = null
    }
    MudletScaffold(
        stringResource(page.category.title),
        onBack = onBack,
        // Beside the hub, the hub says it
        snackbarHost = { if (!LocalInDetailPane.current) SettingsNotices(listOfNotNull(page.game)) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = MAX_WIDTH).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                Text(
                    scopeLine(page),
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                val refused = page.game?.takeIf { page.category == SettingsCategory.SECURITY }?.let { EngineClient.session(it)?.refusedCertificate }
                val letsRefusedThrough = refused?.let(::certificateSwitches).orEmpty()
                if (refused != null) RefusedCertificateFacts(refused)
                val entries = page.entries
                entries.forEachIndexed { i, entry ->
                    val lit = entry.key == highlight
                    val letsThrough = (entry as? SettingEntry.Value)?.setting in letsRefusedThrough
                    val requester = remember { BringIntoViewRequester() }
                    if (lit) LaunchedEffect(Unit) { requester.bringIntoView() }
                    ListSegment(i, entries.size, Modifier.bringIntoViewRequester(requester), selected = lit || letsThrough) {
                        EntryRows(entry, owner, page.game, if (letsThrough) stringResource(R.string.settings_certificate_lets_through) else null)
                    }
                }
                if (page.category == SettingsCategory.LOGGING) page.game?.let { ProfileLogs(it, Modifier.padding(horizontal = 16.dp)) }
                val reset = when (page.category) {
                    SettingsCategory.COLOURS -> Settings.colours to R.string.settings_colours_reset
                    SettingsCategory.MAP -> Settings.mapColours to R.string.settings_map_colours_reset
                    else -> null
                }
                reset?.let { (colours, label) ->
                    TextButton({ owner.resetToMudlets(colours) }, Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
                        Text(stringResource(label))
                    }
                }
            }
        }
    }
}

/** Whose settings a page changes, under its title. */
@Composable
private fun scopeLine(page: SettingsPage): String = when {
    page.game != null -> stringResource(R.string.settings_for_game, page.game)
    page.category.forGame -> stringResource(R.string.settings_for_new_games)
    else -> stringResource(R.string.settings_for_app)
}

// Desktop's "TLS/SSL secure connection" group lists the certificate and its errors above the switches it highlights
@Composable
private fun RefusedCertificateFacts(certificate: RefusedCertificate) {
    ListSegment(0, 1, Modifier.padding(bottom = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.settings_refused_certificate_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.settings_refused_certificate_text), Modifier.padding(top = 4.dp))
            CertificateFacts(certificate)
            if (certificate.others) Text(stringResource(R.string.certificate_only_ignore_all), Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun EntryRows(entry: SettingEntry, owner: SettingsOwner, game: String?, overline: String?) {
    when (entry) {
        is SettingEntry.Action -> game?.let { ActionRow(entry, it) }
        is SettingEntry.Switch -> SwitchRow(entry, owner, overline)
        is SettingEntry.Choice<*> -> ChoiceRows(entry, owner)
        is SettingEntry.Number -> NumberRows(entry, owner)
        is SettingEntry.Pick -> PickRow(entry, owner)
        is SettingEntry.Typed -> TypedRow(entry, owner)
        is SettingEntry.TypedNumber -> TypedNumberRow(entry, owner)
        is SettingEntry.Colour -> ColourRow(entry, owner)
        is SettingEntry.Language -> LanguageRow(entry)
        is SettingEntry.Font -> FontRow(entry)
    }
}

/**
 * A switch the whole row turns, which TalkBack reads as its [overline] (where search found it), label, whether it is
 * experimental, then hint.
 */
@Composable
internal fun SwitchRow(entry: SettingEntry.Switch, owner: SettingsOwner, overline: String? = null) {
    val checked = owner.value(entry.setting)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch) { owner.change(entry.setting, it) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            if (overline != null) Overline(overline)
            Text(stringResource(entry.label), style = MaterialTheme.typography.bodyLarge)
            if (entry.experimental) {
                Text(stringResource(R.string.settings_experimental), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
            entry.hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, onCheckedChange = null)
    }
}

/**
 * An action on [game] the whole row does, with its [SettingEntry.Action.button] word at the end, as desktop Mudlet's
 * label and button. TalkBack reads it as one button: its [overline], label, hint and word.
 */
@Composable
internal fun ActionRow(entry: SettingEntry.Action, game: String, overline: String? = null) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClickLabel = stringResource(entry.button), role = Role.Button) {
                // A field being typed in takes its text first, so that what the action does is not undone by it after.
                // Moved to by keys or the D-pad, the row has the focus already, which it keeps
                if (!focused) focusManager.clearFocus()
                entry.run(game)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            if (overline != null) Overline(overline)
            Text(stringResource(entry.label), style = MaterialTheme.typography.bodyLarge)
            entry.hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(stringResource(entry.button), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun Overline(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ChoiceRows(entry: SettingEntry.Choice<*>, owner: SettingsOwner) {
    Text(stringResource(entry.label), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), style = MaterialTheme.typography.bodyLarge)
    ChoiceButtons(entry, owner, Modifier.padding(bottom = 4.dp))
}

/**
 * One radio button a choice of [entry], in a group, each read with the line under it that says what it is, [inset]
 * from the sides; a pick changes [owner]'s value, then calls [onChosen].
 */
@Composable
internal fun ChoiceButtons(entry: SettingEntry.Choice<*>, owner: SettingsOwner, modifier: Modifier = Modifier, inset: Dp = 16.dp, onChosen: () -> Unit = {}) {
    val chosen = entry.chosen(owner)
    val hints = entry.choiceHints()
    Column(modifier.selectableGroup()) {
        entry.choiceLabels().forEachIndexed { i, label ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(i == chosen, role = Role.RadioButton) {
                        entry.choose(owner, i)
                        onChosen()
                    }
                    .padding(horizontal = inset, vertical = if (hints == null) 0.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(i == chosen, onClick = null)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                    hints?.get(i)?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

/**
 * A field for the text, which changes the setting as it loses the focus, as Done is pressed or as the page closes. A
 * text the entry refuses says why under the field and is not sent.
 */
@Composable
private fun TypedRow(entry: SettingEntry.Typed, owner: SettingsOwner) {
    val value = owner.value(entry.setting)
    // Not sent on each key: the engine's answer to one change could land between two keys and undo the second
    var draft by rememberSaveable(value) { mutableStateOf(value) }
    val refusal = entry.refusal(draft)
    val focusManager = LocalFocusManager.current
    // The value read as it is done with: the focus going and the page closing can both come before a recomposition
    val done by rememberUpdatedState {
        if (refusal == null && draft != owner.value(entry.setting)) owner.change(entry.setting, draft)
    }
    DisposableEffect(Unit) { onDispose { done() } }
    val supporting = refusal ?: entry.hint
    val tv = keyboardOnCentre()
    OutlinedTextField(
        draft,
        { draft = it },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).onFocusChanged { if (!it.isFocused) done() }.then(tv.modifier),
        label = { Text(stringResource(entry.label)) },
        placeholder = entry.placeholder?.let { { Text(stringResource(it)) } },
        suffix = entry.suffix?.let { suffix -> { Text(suffix(owner)) } },
        supportingText = supporting?.let { { Text(stringResource(it)) } },
        isError = refusal != null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        readOnly = tv.readOnly,
    )
}

/**
 * A field for a whole number, as desktop Mudlet's spin box, which changes the setting as it loses the focus, as Done is
 * pressed or as the page closes, once the player has typed in it. One that is not a whole number in the setting's range
 * says so under the field while typed, and is not sent.
 */
@Composable
private fun TypedNumberRow(entry: SettingEntry.TypedNumber, owner: SettingsOwner) {
    val value = owner.value(entry.setting)
    val range = entry.setting.range
    fun parsed(text: String) = text.trim().toIntOrNull()?.takeIf { it in range }

    // Not sent on each key, as TypedRow's text. Until typed in, the field shows the game's value, which "No borders"
    // may set back to what it was before an edit; once typed, it is sent even if the page last read the same, as a
    // script may have changed the game's since. Not saved with the instance: the page's going sends it already
    var draft by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf(false) }
    val text = if (typed) draft else value.toString()
    val refused = parsed(text) == null
    val focusManager = LocalFocusManager.current
    // Reads the draft as it is done with: the focus going and the page closing can both come before a recomposition.
    // A refused one goes back to the game's value, as desktop's spin box does
    val done by rememberUpdatedState {
        if (typed) {
            typed = false
            parsed(draft)?.let { owner.change(entry.setting, it) }
        }
    }
    DisposableEffect(Unit) { onDispose { done() } }
    val tv = keyboardOnCentre()
    OutlinedTextField(
        text,
        {
            draft = it
            typed = true
        },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).onFocusChanged { if (!it.isFocused) done() }.then(tv.modifier),
        label = { Text(stringResource(entry.label)) },
        supportingText = {
            Text(if (refused) stringResource(R.string.settings_whole_number_refused, range.first, range.last) else entry.hint?.let { stringResource(it) }.orEmpty())
        },
        isError = refused,
        singleLine = true,
        // A number keyboard has no minus where the IME heeds Android's signed flag, which Compose cannot set
        keyboardOptions = KeyboardOptions(
            keyboardType = if (range.first < 0) KeyboardType.Phone else KeyboardType.Number,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        readOnly = tv.readOnly,
    )
}

/** The colour's swatch and "#rrggbb" beside its label; a tap opens [ColourDialog]. */
@Composable
private fun ColourRow(entry: SettingEntry.Colour, owner: SettingsOwner) {
    val rgb = owner.value(entry.setting)
    var changing by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.settings_colour_change), role = Role.Button) { changing = true }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(entry.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(Settings.colourName(rgb), Modifier.padding(end = 12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
        Swatch(rgb)
    }
    if (changing) {
        val (other, isBackground) = seenWith(entry.setting)
        ColourDialog(stringResource(entry.label), rgb, entry.setting.mudletDefault, ColourPreview(owner.value(other), isBackground), onDismiss = { changing = false }) {
            changing = false
            owner.change(entry.setting, it)
        }
    }
}

/** The colour [setting]'s is seen with, and whether that is text drawn on it ([setting] being a background) or the background it is drawn on. */
private fun seenWith(setting: Settings.ColourSetting): Pair<Settings.ColourSetting, Boolean> = when (setting) {
    Settings.backgroundColour -> Settings.foregroundColour to true
    Settings.commandBackgroundColour -> Settings.commandForegroundColour to true
    Settings.commandForegroundColour -> Settings.commandBackgroundColour to false
    Settings.mapBackgroundColour -> Settings.mapLinkColour to true
    Settings.playerRoomOuterColour, Settings.playerRoomInnerColour -> Settings.mapBackgroundColour to false
    in Settings.mapColours -> Settings.mapBackgroundColour to false
    else -> Settings.backgroundColour to false
}

/** A choice's label, or the choice itself for one the app has no label for, such as a name a newer Mudlet added. */
@Composable
private fun SettingEntry.Pick.labelOf(choice: String): String = choiceLabel(choice)?.let { stringResource(it) } ?: choice

/** The current choice under the setting's label, and the list to pick another from, which a pick closes. */
@Composable
private fun PickRow(entry: SettingEntry.Pick, owner: SettingsOwner) {
    val chosen = owner.value(entry.setting)
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.settings_choose), role = Role.Button) { picking = true }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(stringResource(entry.label), style = MaterialTheme.typography.bodyLarge)
        Text(entry.labelOf(chosen), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        entry.hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (!picking) return
    // One the list lacks is shown first, so the current choice is always there to see
    val choices = if (chosen in entry.choices) entry.choices else listOf(chosen) + entry.choices
    AlertDialog(
        onDismissRequest = { picking = false },
        confirmButton = {},
        dismissButton = { TextButton({ picking = false }) { Text(stringResource(R.string.settings_choice_cancel)) } },
        title = { Text(stringResource(entry.label)) },
        text = {
            LazyColumn(Modifier.selectableGroup(), rememberLazyListState(choices.indexOf(chosen))) {
                items(choices) { choice ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(choice == chosen, role = Role.RadioButton) {
                                picking = false
                                owner.change(entry.setting, choice)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(choice == chosen, onClick = null)
                        Text(entry.labelOf(choice), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
    )
}

/**
 * A whole number: a slider, with buttons a step either way, its value and any sample at that size. A drag changes it
 * as the finger lifts, so a game's is sent once.
 */
@Composable
private fun NumberRows(entry: SettingEntry.Number, owner: SettingsOwner) {
    val setting = entry.setting
    var dragged by remember { mutableStateOf<Int?>(null) }
    val range = setting.range
    val atMost = entry.heldAtMostBy?.let { owner.value(it) } == true
    val size = if (atMost) range.last else dragged ?: owner.value(setting)
    val step = entry.step
    val label = stringResource(entry.label)
    val value = pluralStringResource(entry.valueText, size, size)
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        entry.hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Clamped: a disabled button still has its click action, which a test or an accessibility service can call
            HoverTip(stringResource(entry.less)) {
                IconButton({ owner.change(setting, ((size - 1) / step * step).coerceIn(range)) }, enabled = !atMost && size > range.first) { Icon(painterResource(R.drawable.ic_remove), it) }
            }
            Slider(
                value = size.toFloat(),
                onValueChange = { dragged = ((it / step).roundToInt() * step).coerceIn(range) },
                onValueChangeFinished = {
                    dragged?.let { owner.change(setting, it) }
                    dragged = null
                },
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = label
                    stateDescription = value
                },
                enabled = !atMost,
                valueRange = range.first.toFloat()..range.last.toFloat(),
                // A mark a step on a short range; a long one's would run together
                steps = if (range.last - range.first <= MAX_MARKED_STEPS) range.last - range.first - 1 else 0,
            )
            HoverTip(stringResource(entry.more)) {
                IconButton({ owner.change(setting, ((size / step + 1) * step).coerceIn(range)) }, enabled = !atMost && size < range.last) { Icon(painterResource(R.drawable.ic_add), it) }
            }
        }
        Text(value, style = MaterialTheme.typography.bodyMedium)
        if (entry.sample) {
            Text(
                stringResource(R.string.settings_text_size_sample),
                Modifier.fillMaxWidth().background(CONSOLE_BACKGROUND).padding(8.dp),
                color = CONSOLE_FOREGROUND,
                style = ConsoleFonts.current.style(size.sp),
            )
        }
    }
}
