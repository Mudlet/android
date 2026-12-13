package org.mudlet.android.ui.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.mudlet.android.R
import org.mudlet.android.data.PasswordStore
import org.mudlet.android.protocol.Profile
import org.mudlet.android.protocol.ProxySettings
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.MudletScaffold
import org.mudlet.android.ui.game.CloseGameQuestion
import org.mudlet.android.ui.game.ConnectionState
import org.mudlet.android.ui.game.PadDiagonals
import org.mudlet.android.ui.game.closeGame
import org.mudlet.android.ui.game.live
import org.mudlet.android.ui.keyboardOnCentre
import org.mudlet.android.ui.settings.MAX_WIDTH

/**
 * Adds a profile ([name] null) or edits the one named [name], whose name cannot change, as the engine keeps the name a
 * profile was created with. A stored password, the game's or the proxy's, is never shown again: a new one replaces
 * it, and its Forget button removes it. The proxy itself is Mudlet's setting, read and changed only while the game is
 * open, as desktop's profile preferences are; the movement pad's "Diagonal directions" is the app's, kept by the
 * profile's name as it saves ([PadDiagonals]). [onClose] leaves, as Back does, once the engine has saved or deleted the
 * profile. A new profile can start [fromLink], a telnet:// link's, which the editor says to check. A saved one can be
 * opened without connecting, as desktop's Offline, to work on its scripts: [onOpenGame] then shows it. While its game
 * is open, Delete, Export and Copy wait for it to close, which the editor offers, asking first while it is connected,
 * as the game sheet does. Only what connecting needs shows at first; the rest is folded under headings that say what
 * they hold ([FoldedSection]).
 */
@Composable
fun ProfileEditor(name: String?, onClose: () -> Unit, fromLink: Profile? = null, onOpenGame: () -> Unit = {}) {
    val context = LocalContext.current
    val passwords = remember { PasswordStore(context) }
    val existing = remember(name) { name?.let { n -> EngineClient.profiles?.firstOrNull { it.name.equals(n, ignoreCase = true) } } }
    val start = existing ?: fromLink
    var newName by rememberSaveable { mutableStateOf(fromLink?.name.orEmpty()) }
    var host by rememberSaveable { mutableStateOf(start?.host ?: "") }
    var port by rememberSaveable { mutableStateOf(start?.port?.toString() ?: "23") }
    var tls by rememberSaveable { mutableStateOf(start?.tls ?: false) }
    var login by rememberSaveable { mutableStateOf(start?.login ?: "") }
    // Not saveable: the saved state is kept outside the app, and in the clear
    var password by remember { mutableStateOf("") }
    var autoReconnect by rememberSaveable { mutableStateOf(existing?.autoReconnect ?: false) }
    // Null until the player turns the switch here: it shows the stored choice as the pad's switch changes it, and a
    // save writes only one made here, or an added profile's, so it never undoes one made on the pad while the editor
    // stayed open
    var padDiagonalsChosen by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val padDiagonals = padDiagonalsChosen ?: (name == null || PadDiagonals.on(context, name))
    var passwordStored by remember(name) { mutableStateOf(name != null && passwords.has(name)) }
    var error by remember { mutableStateOf<String?>(null) }
    var waiting by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // The open game, by the engine's name for it, whose close waits for the player to confirm it
    var closing by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val snackbars = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val passwordNotStored = stringResource(R.string.profile_password_not_stored)
    val passwordNotForgotten = stringResource(R.string.profile_password_not_forgotten)
    val proxyPasswordNotStored = stringResource(R.string.profile_proxy_password_not_stored)
    val notAttached = stringResource(R.string.profiles_error_not_attached)

    val session = name?.let { EngineClient.session(it) }
    val defaultGames = rememberDefaultGames()
    val gamesProfile = name != null && defaultGames.any { it.name.equals(name, ignoreCase = true) }
    var proxyUse by rememberSaveable { mutableStateOf(false) }
    var proxyHost by rememberSaveable { mutableStateOf("") }
    var proxyPort by rememberSaveable { mutableStateOf("") }
    var proxyUser by rememberSaveable { mutableStateOf("") }
    // Kept over a configuration change, so the answer read again then does not replace what the player typed
    var proxyFilled by rememberSaveable { mutableStateOf(false) }
    // What Mudlet holds, so that saving changes the proxy only when the player did
    var proxyHeld by remember { mutableStateOf<ProxySettings?>(null) }
    var proxyPassword by remember { mutableStateOf("") }
    var proxyPasswordStored by remember(name) { mutableStateOf(name != null && passwords.has(name, PasswordStore.Kind.PROXY)) }
    val proxyAvailable = session?.settingsAvailable == true
    LaunchedEffect(session, proxyAvailable) {
        if (!proxyAvailable || proxyHeld != null) return@LaunchedEffect
        val sent = session?.requestProxy(null) { held, refused ->
            if (held == null) {
                error = refused
                return@requestProxy
            }
            proxyHeld = held
            if (!proxyFilled) {
                proxyUse = held.use
                proxyHost = held.host
                proxyPort = if (held.port == 0) "" else held.port.toString()
                proxyUser = held.user
                proxyFilled = true
            }
        } == true
        if (!sent) error = notAttached
    }
    val proxyShown = proxyAvailable && proxyHeld != null
    val proxyPortNumber = ProxySettings.portOf(proxyPort)
    val proxy = ProxySettings.of(proxyUse, proxyHost, proxyPort, proxyUser)

    val portNumber = port.toIntOrNull()?.takeIf { it in 1..65535 }
    val profileName = name ?: newName.trim()
    val canSave = !waiting && profileName.isNotEmpty() && host.isNotBlank() && portNumber != null && (!proxyShown || proxy != null)
    val edited = portNumber?.let { Profile(profileName, host.trim(), it, tls, login.trim(), autoReconnect) }

    // Each is stored before either is given, as the engine takes a profile's two passwords together
    fun storePasswords(saved: String, then: () -> Unit) {
        waiting = false
        when {
            password.isNotEmpty() && !passwords.set(saved, password) -> error = passwordNotStored

            proxyPassword.isNotEmpty() && !passwords.set(saved, proxyPassword, PasswordStore.Kind.PROXY) -> error = proxyPasswordNotStored

            else -> {
                if (password.isNotEmpty() || proxyPassword.isNotEmpty()) {
                    EngineClient.givePassword(saved, password.ifEmpty { passwords.get(saved) })
                }
                then()
            }
        }
    }

    // Or a new profile of this name would log in with them
    fun forgetPasswordsAndLeave(deleted: String) {
        if (!passwords.forget(deleted) || !passwords.forget(deleted, PasswordStore.Kind.PROXY)) {
            error = passwordNotForgotten
        } else {
            DeletedProfile.name = deleted
            onClose()
        }
    }

    // As desktop's Remove: a profile with nothing to lose goes at once, which the engine alone can tell, and one with
    // more asks first. Only a game's, as the list then says the game stays offered; never one with a password stored
    fun delete(profile: String) {
        if (!gamesProfile || passwordStored || proxyPasswordStored) {
            confirmDelete = true
            return
        }
        error = null
        waiting = true
        EngineClient.deleteProfileIfUnused(profile) { refused, deleted ->
            waiting = false
            when {
                refused != null -> error = refused
                deleted -> forgetPasswordsAndLeave(profile)
                else -> confirmDelete = true
            }
        }
    }

    fun save(then: () -> Unit) {
        error = null
        waiting = true
        val profile = edited!!
        val changedProxy = proxy?.takeIf { proxyShown && it != proxyHeld }
        // The engine saves over a profile of the name, ignoring case, though the editor was a new profile's
        val added = EngineClient.profiles?.none { it.name.equals(profile.name, ignoreCase = true) } == true
        EngineClient.saveProfile(profile) { refused ->
            // An added profile's is written whatever it is, so one left by a profile of its name is not taken for it
            if (refused == null && (padDiagonalsChosen != null || added)) PadDiagonals.set(context, profile.name, padDiagonals)
            when {
                refused != null -> {
                    waiting = false
                    error = refused
                }

                changedProxy == null -> storePasswords(profile.name, then)

                else -> {
                    val sent = session?.requestProxy(changedProxy) { held, proxyRefused ->
                        if (held == null) {
                            waiting = false
                            error = proxyRefused
                        } else {
                            proxyHeld = held
                            storePasswords(profile.name, then)
                        }
                    } == true
                    if (!sent) {
                        waiting = false
                        error = notAttached
                    }
                }
            }
        }
    }

    fun closeTheGame(game: String) {
        waiting = true
        closeGame(game, scope, snackbars, resources) { waiting = false }
    }

    fun openOffline(name: String) {
        error = null
        // One open already only comes to the front, as it is, connected or not
        if (EngineClient.session(name) != null) {
            if (EngineClient.setFront(name)) onOpenGame() else error = notAttached
            return
        }
        waiting = true
        EngineClient.openProfileOffline(name, passwords.get(name)) { refused ->
            waiting = false
            if (refused == null) onOpenGame() else error = refused
        }
    }

    var loginOpen by rememberSaveable { mutableStateOf(!fromLink?.login.isNullOrEmpty()) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var manageOpen by rememberSaveable { mutableStateOf(false) }
    val proxySummary = ProxySummary.of(shown = proxyShown, use = proxyUse, valid = proxy != null, passwordStored = proxyPasswordStored)
    // Save waits for the proxy to be put right, so its fields are not left folded away
    LaunchedEffect(proxySummary == ProxySummary.NEEDS_FIX) {
        if (proxySummary == ProxySummary.NEEDS_FIX) advancedOpen = true
    }

    MudletScaffold(name ?: stringResource(R.string.profile_new_title), onBack = onClose, snackbarHost = { SnackbarHost(snackbars) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState())
                .wrapContentWidth().widthIn(max = MAX_WIDTH).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (fromLink != null) {
                Text(stringResource(R.string.game_link_check), style = MaterialTheme.typography.bodyMedium)
            }
            if (name == null) {
                val nameKeys = keyboardOnCentre()
                OutlinedTextField(
                    newName,
                    { newName = it },
                    Modifier.fillMaxWidth().then(nameKeys.modifier),
                    label = { Text(stringResource(R.string.profile_name)) },
                    singleLine = true,
                    readOnly = nameKeys.readOnly,
                )
            }
            val hostKeys = keyboardOnCentre()
            OutlinedTextField(
                host,
                { host = it },
                Modifier.fillMaxWidth().then(hostKeys.modifier),
                label = { Text(stringResource(R.string.profile_host)) },
                singleLine = true,
                supportingText = { Text(stringResource(R.string.profile_host_help)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                readOnly = hostKeys.readOnly,
            )
            val portKeys = keyboardOnCentre()
            OutlinedTextField(
                port,
                { port = it },
                Modifier.fillMaxWidth().then(portKeys.modifier),
                label = { Text(stringResource(R.string.profile_port)) },
                singleLine = true,
                isError = portNumber == null,
                supportingText = if (portNumber == null) ({ Text(stringResource(R.string.profile_port_invalid)) }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                readOnly = portKeys.readOnly,
            )
            SwitchRow(stringResource(R.string.profile_tls), tls) { tls = it }

            val loginSummary = when (val summary = LoginSummary.of(login, passwordStored || password.isNotEmpty())) {
                LoginSummary.NotSet -> stringResource(R.string.profile_login_not_set)
                LoginSummary.PasswordOnly -> stringResource(R.string.profile_login_password_only)
                is LoginSummary.As -> stringResource(if (summary.password) R.string.profile_login_as_password else R.string.profile_login_as, summary.login)
            }
            FoldedSection(stringResource(R.string.profile_login_section), loginSummary, loginOpen, { loginOpen = !loginOpen }) {
                val loginKeys = keyboardOnCentre()
                OutlinedTextField(
                    login,
                    { login = it },
                    Modifier.fillMaxWidth().then(loginKeys.modifier),
                    label = { Text(stringResource(R.string.profile_login)) },
                    singleLine = true,
                    readOnly = loginKeys.readOnly,
                )
                val passwordKeys = keyboardOnCentre()
                OutlinedTextField(
                    password,
                    { password = it },
                    // PasswordVisualTransformation marks it too; said here as well, as TalkBack must not read it out
                    Modifier.fillMaxWidth().semantics { password() }.then(passwordKeys.modifier),
                    label = { Text(stringResource(R.string.profile_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = if (passwordStored || !tls) {
                        {
                            Column {
                                if (passwordStored) Text(stringResource(R.string.profile_password_stored))
                                if (!tls) Text(stringResource(R.string.profile_password_unencrypted))
                            }
                        }
                    } else {
                        null
                    },
                    readOnly = passwordKeys.readOnly,
                )
                if (passwordStored && name != null) {
                    TextButton({
                        if (passwords.forget(name)) {
                            passwordStored = false
                            EngineClient.givePassword(name, null)
                        } else {
                            error = passwordNotForgotten
                        }
                    }) { Text(stringResource(R.string.profile_password_forget)) }
                }
            }

            val reconnectSummary = stringResource(if (autoReconnect) R.string.profile_advanced_reconnect_on else R.string.profile_advanced_reconnect_off)
            val proxyLine = when (proxySummary) {
                ProxySummary.OFF -> R.string.profile_advanced_proxy_off
                ProxySummary.ON -> R.string.profile_advanced_proxy_on
                ProxySummary.NEEDS_FIX -> R.string.profile_advanced_proxy_fix
                ProxySummary.PASSWORD_STORED -> R.string.profile_advanced_proxy_password
                ProxySummary.UNKNOWN -> null
            }
            val advancedSummary = proxyLine?.let { stringResource(R.string.profile_advanced_summary, reconnectSummary, stringResource(it)) } ?: reconnectSummary
            FoldedSection(stringResource(R.string.profile_advanced_section), advancedSummary, advancedOpen, { advancedOpen = !advancedOpen }) {
                SwitchRow(stringResource(R.string.profile_auto_reconnect), autoReconnect) { autoReconnect = it }
                SwitchRow(stringResource(R.string.profile_pad_diagonals), padDiagonals) { padDiagonalsChosen = it }
                Text(
                    stringResource(R.string.profile_proxy_title),
                    Modifier.padding(top = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                )
                if (proxyShown) {
                    SwitchRow(stringResource(R.string.profile_proxy_use), proxyUse) { proxyUse = it }
                    val hostMissing = proxyUse && proxyHost.isBlank()
                    val proxyHostKeys = keyboardOnCentre()
                    OutlinedTextField(
                        proxyHost,
                        { proxyHost = it },
                        Modifier.fillMaxWidth().then(proxyHostKeys.modifier),
                        label = { Text(stringResource(R.string.profile_proxy_host)) },
                        singleLine = true,
                        isError = hostMissing,
                        supportingText = if (hostMissing) ({ Text(stringResource(R.string.profile_proxy_host_needed)) }) else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        readOnly = proxyHostKeys.readOnly,
                    )
                    val portWrong = proxyPortNumber == null || (proxyUse && proxyPortNumber == 0)
                    val proxyPortKeys = keyboardOnCentre()
                    OutlinedTextField(
                        proxyPort,
                        { proxyPort = it },
                        Modifier.fillMaxWidth().then(proxyPortKeys.modifier),
                        label = { Text(stringResource(R.string.profile_proxy_port)) },
                        singleLine = true,
                        isError = portWrong,
                        supportingText = if (portWrong) ({ Text(stringResource(R.string.profile_port_invalid)) }) else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        readOnly = proxyPortKeys.readOnly,
                    )
                    val proxyUserKeys = keyboardOnCentre()
                    OutlinedTextField(
                        proxyUser,
                        { proxyUser = it },
                        Modifier.fillMaxWidth().then(proxyUserKeys.modifier),
                        label = { Text(stringResource(R.string.profile_proxy_user)) },
                        singleLine = true,
                        readOnly = proxyUserKeys.readOnly,
                    )
                    val proxyPasswordKeys = keyboardOnCentre()
                    OutlinedTextField(
                        proxyPassword,
                        { proxyPassword = it },
                        // As the game's password field
                        Modifier.fillMaxWidth().semantics { password() }.then(proxyPasswordKeys.modifier),
                        label = { Text(stringResource(R.string.profile_proxy_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        supportingText = if (proxyPasswordStored) ({ Text(stringResource(R.string.profile_password_stored)) }) else null,
                        readOnly = proxyPasswordKeys.readOnly,
                    )
                } else {
                    Text(stringResource(R.string.profile_proxy_while_open), style = MaterialTheme.typography.bodyMedium)
                }
                if (proxyPasswordStored && name != null) {
                    TextButton({
                        if (passwords.forget(name, PasswordStore.Kind.PROXY)) {
                            proxyPasswordStored = false
                            EngineClient.givePassword(name, passwords.get(name))
                        } else {
                            error = passwordNotForgotten
                        }
                    }) { Text(stringResource(R.string.profile_proxy_password_forget)) }
                }
            }

            error?.let {
                Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
            }
            Button({ save(onClose) }, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = canSave) { Text(stringResource(R.string.profile_save)) }

            if (name != null) {
                Spacer(Modifier.height(8.dp))
                FoldedSection(stringResource(R.string.profile_manage_section), stringResource(R.string.profile_manage_summary), manageOpen, { manageOpen = !manageOpen }) {
                    // As desktop's Remove, the engine refuses to delete a profile in use; nor are Export and Copy whole
                    // until the game has closed and saved
                    val open = session != null
                    if (session != null) {
                        Text(stringResource(R.string.profile_open_close_first, name), style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(
                            { if (ConnectionState.of(session).live) closing = session.name else closeTheGame(session.name) },
                            enabled = !waiting,
                        ) { Text(stringResource(R.string.profile_close_game)) }
                    }
                    // What is typed is saved first, as desktop's dialog keeps each change, or leaving would lose it
                    val unsaved = edited != existing || padDiagonals != PadDiagonals.on(context, name) || password.isNotEmpty() || proxyPassword.isNotEmpty() || (proxyShown && proxy != proxyHeld)
                    OutlinedButton(
                        { if (unsaved) save { openOffline(name) } else openOffline(name) },
                        enabled = !waiting && (!unsaved || canSave),
                    ) { Text(stringResource(R.string.profile_open_offline)) }
                    ProfileExport(name, open)
                    ProfileCopy(name, open, passwordStored)
                    ProfileLogs(name)
                    HorizontalDivider(Modifier.padding(top = 16.dp))
                    OutlinedButton(
                        { delete(name) },
                        Modifier.padding(top = 8.dp),
                        enabled = !waiting && !open,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.profile_delete)) }
                }
            }
        }
    }

    closing?.let { game ->
        CloseGameQuestion(
            game,
            onClose = {
                closing = null
                closeTheGame(game)
            },
            onDismiss = { closing = null },
        )
    }

    if (confirmDelete && name != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.profile_delete_title, name)) },
            text = { Text(stringResource(R.string.profile_delete_text)) },
            confirmButton = {
                TextButton({
                    confirmDelete = false
                    error = null
                    waiting = true
                    EngineClient.deleteProfile(name) { refused ->
                        waiting = false
                        if (refused != null) error = refused else forgetPasswordsAndLeave(name)
                    }
                }) { Text(stringResource(R.string.profile_delete)) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.profile_delete_cancel)) } },
        )
    }
}

/**
 * A heading that folds away what it holds ([content]), with a line, [summary], that says what that is while it is
 * folded. TalkBack reads it as one heading button with its state, as the Variables screen reads a table's row.
 */
@Composable
private fun FoldedSection(title: String, summary: String, open: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    val state = stringResource(if (open) R.string.profile_section_expanded else R.string.profile_section_collapsed)
    val action = stringResource(if (open) R.string.profile_section_hide else R.string.profile_section_show)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(onClickLabel = action, role = Role.Button, onClick = onToggle)
            .semantics {
                heading()
                stateDescription = state
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!open) {
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // A triangle, not a chevron, as it means the same either way round in a right-to-left layout
        Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null, Modifier.size(24.dp).rotate(if (open) 180f else 0f))
    }
    if (open) content()
}

// One control with its label and any [hint] under it, so TalkBack reads them with the switch and a tap on the
// words toggles it
@Composable
internal fun SwitchRow(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().minimumInteractiveComponentSize().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = if (hint == null) 0.dp else 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, null)
    }
}
