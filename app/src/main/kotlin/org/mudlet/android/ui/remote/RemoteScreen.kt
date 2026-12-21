package org.mudlet.android.ui.remote

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.RemotePairing
import org.mudlet.android.protocol.RemoteRefusal
import org.mudlet.android.ui.ConsoleColors
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.MudletScaffold
import org.mudlet.android.ui.ProfileSession
import org.mudlet.android.ui.game.ConnectionState
import org.mudlet.android.ui.game.Console
import org.mudlet.android.ui.game.InputLine
import org.mudlet.android.ui.game.canDisconnect
import org.mudlet.android.ui.game.text
import org.mudlet.android.ui.game.trouble
import org.mudlet.android.ui.keyboardOnCentre

/**
 * Playing through Mudlet on the player's PC ([RemotePlay]): until the phone is paired, or while a shared pairing link
 * waits for an answer, the pairing; then the game on the PC, its text and the input line, connected while the screen
 * is started, which the PC keeps going while it is not. [onBack] also drops a shared link not paired with.
 */
@Composable
fun RemoteScreen(onBack: () -> Unit) {
    val pairing = RemotePlay.pairing
    val offered = RemotePlay.offered
    var forgetAsked by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val pairingShown = pairing == null || offered != null
    LaunchedEffect(Unit) { RemotePlay.readAgain() }
    // Back from a shared link's question leaves, as the title bar's does, rather than showing the game under it
    BackHandler(enabled = offered != null, onBack = onBack)
    MudletScaffold(
        stringResource(R.string.remote_title),
        onBack = onBack,
        actions = {
            if (!pairingShown) {
                HoverTip(stringResource(R.string.remote_forget)) { IconButton({ forgetAsked = true }) { Icon(painterResource(R.drawable.ic_delete), it) } }
            }
        },
    ) { padding ->
        if (pairingShown) {
            Pairing(offered, replaces = pairing != null, Modifier.padding(padding).fillMaxSize())
        } else {
            LifecycleStartEffect(Unit) {
                RemotePlay.start()
                onStopOrDispose { RemotePlay.stop() }
            }
            RemotePlay.session?.let { RemoteGame(it, Modifier.padding(padding).fillMaxSize().imePadding()) }
        }
    }
    if (forgetAsked) {
        AlertDialog(
            onDismissRequest = { forgetAsked = false },
            title = { Text(stringResource(R.string.remote_forget_title)) },
            text = { Text(stringResource(R.string.remote_forget_text)) },
            confirmButton = {
                TextButton({
                    forgetAsked = false
                    if (!RemotePlay.forget()) Toast.makeText(context, R.string.remote_forget_failed, Toast.LENGTH_LONG).show()
                }) { Text(stringResource(R.string.remote_forget_confirm)) }
            },
            dismissButton = { TextButton({ forgetAsked = false }) { Text(stringResource(R.string.remote_forget_cancel)) } },
        )
    }
}

@Composable
private fun Pairing(offered: String?, replaces: Boolean, modifier: Modifier) {
    // Not saveable: the link holds the pairing's secret, and saved state leaves the process
    var link by remember(offered) { mutableStateOf(offered.orEmpty()) }
    var problem by remember { mutableStateOf<Int?>(null) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(if (offered != null) R.string.remote_pair_offered else R.string.remote_pair_intro))
        if (replaces) Text(stringResource(R.string.remote_pair_replaces))
        val keys = keyboardOnCentre()
        OutlinedTextField(
            link,
            {
                link = it
                problem = null
            },
            Modifier.fillMaxWidth().then(keys.modifier),
            readOnly = keys.readOnly,
            label = { Text(stringResource(R.string.remote_pair_link)) },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            isError = problem != null,
            supportingText = problem?.let { { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } },
            maxLines = 4,
        )
        Button(
            {
                val paired = RemotePairing.parse(link)
                problem = when {
                    paired == null -> R.string.remote_pair_invalid
                    !RemotePlay.pair(paired) -> R.string.remote_pair_not_stored
                    else -> null
                }
            },
            enabled = link.isNotBlank(),
        ) { Text(stringResource(R.string.remote_pair)) }
    }
}

@Composable
private fun RemoteGame(session: ProfileSession, modifier: Modifier) {
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val notSent = session.sendError?.let { stringResource(R.string.send_error, it) }
    LaunchedEffect(notSent) {
        if (notSent == null) return@LaunchedEffect
        session.sendErrorShown()
        Toast.makeText(context, notSent, Toast.LENGTH_LONG).show()
    }
    Column(modifier) {
        ChannelStatus(session)
        Console(
            session.lines,
            session.tail,
            session.linesAdded,
            textSizeSp = Settings.textSize.value,
            colors = ConsoleColors.of(session.status["consoleColors"]),
            onTextSize = Settings.textSize::set,
            // Mudlet on the PC wraps its lines at its own width
            onScreenSize = { _, _ -> },
            onToCommandLine = { picked = it },
            Modifier.weight(1f).fillMaxWidth(),
        )
        InputLine(
            hiddenInput = session.hiddenInput,
            history = session.history,
            commandLine = session.commandLine,
            onCommandLineShown = session::commandLineShown,
            onSend = session::sendCommand,
            onSendHidden = session::sendHidden,
            onDismissHidden = session::dismissHidden,
            // Mudlet on the PC completes no commands for a phone
            onComplete = { _, _ -> false },
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
            picked = picked,
            onPickedShown = { picked = null },
            clearAfterSend = session.setting(Settings.clearInputAfterSend),
        )
    }
}

/** How the channel to the PC stands, and once it is open, how the game's own connection there does. */
@Composable
private fun ChannelStatus(session: ProfileSession) {
    val refusal = RemotePlay.refusal.takeIf { !session.attached }
    val game = ConnectionState.of(session.attached, session.status["connection"], dropped = session.dropped, unreachable = session.unreachable)
    // Mudlet there says "<name> loaded" of the profile in front and "<name> closed" once it closes. Before one opens it
    // says nothing, which means so only once all it had to say on the attach has come, after the lines missed
    val profile = session.status["profile"]
    val profileOpen = session.attached && profile?.endsWith(" loaded") == true
    val noProfile = session.attached && if (profile == null) session.caughtUp else !profileOpen
    val colors = MaterialTheme.colorScheme
    val trouble = refusal != null || game.trouble
    Surface(
        color = if (trouble) colors.errorContainer else colors.surfaceContainer,
        contentColor = if (trouble) colors.onErrorContainer else colors.onSurface,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val channel = when {
                    refusal != null -> refusal.message()
                    !session.attached -> R.string.remote_connecting
                    RemotePlay.sameNetwork -> R.string.remote_connected_same_network
                    else -> R.string.remote_connected_internet
                }
                Text(stringResource(channel), style = MaterialTheme.typography.bodyMedium)
                val state = when {
                    noProfile -> stringResource(R.string.remote_no_profile)
                    profileOpen -> stringResource(R.string.remote_game_state, game.text())
                    else -> null
                }
                if (state != null) Text(state, style = MaterialTheme.typography.bodyMedium)
            }
            val button = when {
                // Through each try too, so that the focus of TalkBack or of a TV's remote stays on it
                !session.attached && RemotePlay.failed -> R.string.remote_try_again to { RemotePlay.retry() }

                !profileOpen -> null

                game.canDisconnect -> R.string.remote_game_disconnect to { session.disconnect() }

                else -> R.string.remote_game_connect to { session.reconnect() }
            }
            if (button != null) {
                TextButton({ button.second() }) { Text(stringResource(button.first), color = if (trouble) colors.onErrorContainer else colors.primary) }
            }
        }
    }
}

@StringRes
private fun RemoteRefusal.message(): Int = when (this) {
    RemoteRefusal.INTRODUCER_UNREACHABLE -> R.string.remote_refused_introducer
    RemoteRefusal.PC_OFFLINE -> R.string.remote_refused_offline
    RemoteRefusal.NOT_PAIRED -> R.string.remote_refused_not_paired
    RemoteRefusal.WRONG_PC -> R.string.remote_refused_wrong_pc
    RemoteRefusal.NO_PATH -> R.string.remote_refused_no_path
    RemoteRefusal.OTHER_VERSION -> R.string.remote_refused_version
    RemoteRefusal.ENDED -> R.string.remote_refused_ended
    RemoteRefusal.FAILED -> R.string.remote_refused_failed
}
