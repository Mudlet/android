package org.mudlet.android.ui.profiles

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.mudlet.android.R
import org.mudlet.android.data.PasswordStore
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.Feature
import org.mudlet.android.ui.FeatureCallouts
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.ListSegment
import org.mudlet.android.ui.MudletScaffold
import org.mudlet.android.ui.ProfileSession
import org.mudlet.android.ui.SectionHeader
import org.mudlet.android.ui.game.CloseGameQuestion
import org.mudlet.android.ui.game.ConnectionIcon
import org.mudlet.android.ui.game.ConnectionState
import org.mudlet.android.ui.game.GameBadges
import org.mudlet.android.ui.game.closeGame
import org.mudlet.android.ui.game.gameDescription
import org.mudlet.android.ui.game.live
import org.mudlet.android.ui.game.text
import org.mudlet.android.update.PtbUpdates

/**
 * The start screen: the games open, if any, each with a close button that asks first while the game is connected, as
 * the game sheet's does; then the engine's profiles, the last used first, each with Connect and Edit, and Add; below
 * them the games Mudlet offers that the player has no profile for, as its connection dialog does ([DefaultGames]).
 * Connect opens the profile with its stored password and goes to the game screen once the engine has begun to open it;
 * while games are open, it opens one beside them, and one already open just comes to the front, as a tap on an open
 * game does (docs/multi-profile.md, "The switcher"). A tap on one of Mudlet's games adds it as a profile of its name,
 * then connects the same way. Its top bar opens the settings and Help and about. [selected] is the profile whose
 * editor is open beside the list, if one is. A PTB from GitHub tells of a newer one above the list ([PtbUpdateNotice]).
 * After a game's profile is deleted, a line above the list tells that the game stays offered, as desktop's dialog does,
 * since the list itself shows no sign of what was deleted ([DeletedProfile]). A swipe on one of Mudlet's games, or
 * TalkBack's action, hides it ([HiddenGames]), with an Undo; "Show N hidden games" at the end lists those hidden, each
 * with a button that shows it again.
 */
@Composable
fun ProfileListScreen(
    onOpenGame: () -> Unit,
    onEditProfile: (name: String?) -> Unit,
    onOpenSelfTest: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenRemote: () -> Unit,
    selected: String? = null,
) {
    val context = LocalContext.current
    val passwords = remember { PasswordStore(context) }
    val profiles = EngineClient.profiles
    var error by remember { mutableStateOf<String?>(null) }
    val games = EngineClient.sessions
    val defaultGames = rememberDefaultGames()
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbars = remember { SnackbarHostState() }
    // The game whose details are shown, by name; whether one is being added, until the engine answers
    var info by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val activity = LocalActivity.current
    val drop = remember(activity) { activity?.let(::ProfileFileDrop) }
    // The list keeps its first row where it is when rows come above it, as the games do when the engine tells of them
    // after its profiles are shown: bring them into view
    val hasGames = games.isNotEmpty()
    var hadGames by rememberSaveable { mutableStateOf(hasGames) }
    LaunchedEffect(hasGames) {
        if (hasGames && !hadGames) list.scrollToItem(0)
        hadGames = hasGames
    }
    // The error shows at the top, out of view after a tap on a game far down the list
    LaunchedEffect(error) {
        if (error != null) list.animateScrollToItem(0)
    }
    DisposableEffect(Unit) { onDispose { DeletedProfile.name = null } }
    // Only once the profiles are known, as those already added are left out
    val offered = profiles?.let { DefaultGames.offered(defaultGames, it) }.orEmpty()
    val deletedGame = DeletedProfile.name?.let { name -> offered.firstOrNull { it.name.equals(name, ignoreCase = true) } }
    val hiddenNames = HiddenGames.names(context)
    val (hidden, shown) = offered.partition { it.name in hiddenNames }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    // The open game whose close waits for the player to confirm it
    var closing by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(hidden.isEmpty()) {
        if (hidden.isEmpty()) showHidden = false
    }
    LaunchedEffect(profiles, defaultGames) {
        profiles?.let { HiddenGames.show(context, DefaultGames.hiddenWithProfile(defaultGames, it, hiddenNames)) }
    }
    fun edit(name: String?) {
        DeletedProfile.name = null
        onEditProfile(name)
    }

    fun connect(name: String) {
        error = null
        DeletedProfile.name = null
        // Without alongside, the engine would close the games open
        val open = if (games.isEmpty()) EngineClient::openProfile else EngineClient::openProfileAlongside
        open(name, passwords.get(name)) { refused ->
            if (refused == null) onOpenGame() else error = refused
        }
    }

    fun close(game: String) = closeGame(game, scope, snackbars, resources)

    fun hide(game: DefaultGame) {
        // Also false when the swipe's settled state calls again as the row goes
        if (!HiddenGames.hide(context, game.name)) return
        snackbars.currentSnackbarData?.dismiss()
        scope.launch {
            val undone = snackbars.showSnackbar(
                resources.getString(R.string.default_game_hidden, game.name),
                resources.getString(R.string.default_game_hidden_undo),
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (undone == SnackbarResult.ActionPerformed) HiddenGames.show(context, game.name)
        }
    }

    fun connectGame(game: DefaultGame) {
        if (adding) return
        info = null
        DeletedProfile.name = null
        val existing = DefaultGames.profileFor(game, profiles.orEmpty())
        if (existing != null) return connect(existing.name)
        error = null
        adding = true
        EngineClient.saveProfile(game.newProfile()) { refused ->
            adding = false
            if (refused == null) connect(game.name) else error = refused
        }
    }

    MudletScaffold(
        stringResource(R.string.profiles_title),
        actions = {
            HoverTip(stringResource(R.string.settings_title)) { IconButton(onOpenSettings) { Icon(painterResource(R.drawable.ic_settings), it) } }
            HoverTip(stringResource(R.string.about_title)) { IconButton(onOpenAbout) { Icon(painterResource(R.drawable.ic_help), it) } }
        },
        floatingActionButton = {
            val add = stringResource(R.string.profiles_add)
            ExtendedFloatingActionButton(
                onClick = { edit(null) },
                // Material clears the text's semantics, so the icon names the button for TalkBack
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = add) },
                text = { Text(add) },
            )
        },
        snackbarHost = { SnackbarHost(snackbars) },
    ) { padding ->
        val dropTarget = drop?.let { Modifier.dragAndDropTarget(it::accepts, it) } ?: Modifier
        val dropOutline = if (drop?.over == true) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier
        Column(Modifier.fillMaxSize().padding(padding).then(dropTarget).then(dropOutline)) {
            // Above the list, not in it: a lazy list keeps its first visible item in place when an item is put before
            // it, so a notice that comes while the list shows would be out of sight
            if (PtbUpdates.notice != null) PtbUpdateNotice(Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp))
            deletedGame?.let {
                Text(
                    stringResource(R.string.profile_deleted_game_stays, it.name),
                    Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                list,
                // Room below the last item for the Add button, which floats over the list
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
            ) {
                error?.let {
                    item {
                        Text(
                            it,
                            Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (hasGames) {
                    item { SectionHeader(stringResource(R.string.games_title)) }
                    itemsIndexed(games, key = { _, game -> "game:" + game.name }) { i, game ->
                        OpenGameItem(
                            game,
                            i,
                            games.size,
                            onShow = {
                                val other = game.name != EngineClient.front.name
                                if (EngineClient.setFront(game.name) && other) FeatureCallouts.dismiss(context, Feature.GAME_SWITCHING)
                                onOpenGame()
                            },
                            onClose = { if (ConnectionState.of(game).live) closing = game.name else close(game.name) },
                        )
                    }
                    item { SectionHeader(stringResource(R.string.profiles_all)) }
                }
                when {
                    profiles == null -> item { Text(stringResource(R.string.profiles_waiting), style = MaterialTheme.typography.bodyLarge) }

                    profiles.isEmpty() -> item { Text(stringResource(R.string.profiles_empty), style = MaterialTheme.typography.bodyLarge) }

                    else -> itemsIndexed(profiles, key = { _, profile -> "profile:" + profile.name }) { i, profile ->
                        ProfileItem(
                            profile,
                            i,
                            profiles.size,
                            selected = profile.name == selected,
                            onConnect = { connect(profile.name) },
                            onEdit = { edit(profile.name) },
                        )
                    }
                }
                item(key = "import") {
                    // Not in the title bar: an icon more there moves the first that a TV's remote goes to from above
                    // the first game's Connect to above its Edit, and the remote's down then passes Connect by
                    FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileImport()
                        OutlinedButton(onOpenRemote) { Text(stringResource(R.string.remote_title)) }
                    }
                }
                if (onOpenSelfTest != null) {
                    item { OutlinedButton(onOpenSelfTest, Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.selftest_title)) } }
                }
                if (offered.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.default_games_title)) }
                    itemsIndexed(shown, key = { _, game -> "default:" + game.name }) { i, game ->
                        SwipeToHide(enabled = !adding, onHide = { hide(game) }) {
                            DefaultGameItem(
                                game,
                                i,
                                shown.size,
                                enabled = !adding,
                                onConnect = { connectGame(game) },
                                onInfo = { info = game.name },
                                onHide = { hide(game) },
                            )
                        }
                    }
                }
                if (hidden.isNotEmpty()) {
                    item(key = "hiddenGames") {
                        val count = hidden.size
                        TextButton(
                            { showHidden = !showHidden },
                            Modifier.padding(top = if (shown.isEmpty()) 0.dp else 8.dp, bottom = if (showHidden) 8.dp else 0.dp),
                        ) {
                            Text(if (showHidden) stringResource(R.string.default_games_show_fewer) else pluralStringResource(R.plurals.default_games_show_hidden, count, count))
                            Icon(
                                painterResource(if (showHidden) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                                contentDescription = null,
                                Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                    if (showHidden) {
                        itemsIndexed(hidden, key = { _, game -> "hidden:" + game.name }) { i, game ->
                            DefaultGameItem(
                                game,
                                i,
                                hidden.size,
                                enabled = !adding,
                                onConnect = { connectGame(game) },
                                onInfo = { info = game.name },
                                onShow = { HiddenGames.show(context, game.name) },
                            )
                        }
                    }
                }
            }
        }
    }
    ProfileImportDialog()
    closing?.let { game ->
        CloseGameQuestion(
            game,
            onClose = {
                closing = null
                close(game)
            },
            onDismiss = { closing = null },
        )
    }
    defaultGames.firstOrNull { it.name == info }?.let { game ->
        DefaultGameInfo(game, onConnect = { connectGame(game) }, onDismiss = { info = null })
    }
}

/** The profile last deleted, by name, until the list is left or used. Main thread only. */
internal object DeletedProfile {
    var name by mutableStateOf<String?>(null)
}

@Composable
private fun ProfileItem(profile: Profile, index: Int, count: Int, selected: Boolean, onConnect: () -> Unit, onEdit: () -> Unit) {
    val description = stringResource(R.string.profile_description, profile.name, profile.host, profile.port)
    val connectLabel = stringResource(R.string.profile_connect_to, profile.name)
    ListSegment(index, count, selected = selected) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = description }) {
                Text(profile.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.profile_address, profile.host, profile.port),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 48 dp laid out, not 40 with its touch area grown to 48: at a density such as a tablet's 0.625 that growth
            // splits into half pixels, and the button can come out a pixel short of 48 dp
            HoverTip(stringResource(R.string.profile_edit, profile.name)) {
                IconButton(onEdit, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_edit), it) }
            }
            Button(onConnect, Modifier.semantics { contentDescription = connectLabel }) { Text(stringResource(R.string.profile_connect)) }
        }
    }
}

/** An open game, its name, connection state and badges, which a tap brings to the front; then its close button. */
@Composable
private fun OpenGameItem(game: ProfileSession, index: Int, count: Int, onShow: () -> Unit, onClose: () -> Unit) {
    val state = ConnectionState.of(game)
    val stateText = state.text()
    val description = gameDescription(game.name, stateText, game.unread, game.attention)
    ListSegment(index, count) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp)
                    .clickable(onClickLabel = stringResource(R.string.game_show), role = Role.Button, onClick = onShow)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConnectionIcon(state, size = 20.dp)
                Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = description }) {
                    Text(game.name, style = MaterialTheme.typography.titleMedium)
                    Text(stateText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                GameBadges(game.unread, game.attention)
            }
            // As ProfileItem's Edit, 48 dp laid out
            HoverTip(stringResource(R.string.game_close, game.name)) {
                IconButton(onClose, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_close), it) }
            }
        }
    }
}
