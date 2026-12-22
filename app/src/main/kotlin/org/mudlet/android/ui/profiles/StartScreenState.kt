package org.mudlet.android.ui.profiles

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.mudlet.android.R
import org.mudlet.android.data.PasswordStore
import org.mudlet.android.data.ProfileArchive
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.Feature
import org.mudlet.android.ui.FeatureCallouts
import org.mudlet.android.ui.ProfileSession
import org.mudlet.android.ui.game.ConnectionState
import org.mudlet.android.ui.game.closeGame
import org.mudlet.android.ui.game.live

/** The profile last deleted, by name, until the list is left or used. Main thread only. */
internal object DeletedProfile {
    var name by mutableStateOf<String?>(null)
}

/**
 * What the start screen knows and does: the player's profiles, the games open and those Mudlet offers, and what a tap on
 * each does. [ProfileListScreen] only places them. Main thread only.
 */
@Stable
internal class StartScreenState(
    private val context: Context,
    private val scope: CoroutineScope,
    val drop: ProfileFileDrop?,
    defaultGames: State<List<DefaultGame>>,
    info: MutableState<String?>,
    closing: MutableState<String?>,
    showHidden: MutableState<Boolean>,
    discovering: MutableState<Boolean?>,
    onOpenGame: State<() -> Unit>,
    onEditProfile: State<(name: String?) -> Unit>,
    private val onImport: () -> Unit,
) {
    private val passwords = PasswordStore(context)
    private val openGame by onOpenGame
    private val editProfile by onEditProfile

    val snackbars = SnackbarHostState()

    /** The engine's profiles, the last used first; null until it has listed them. */
    val profiles: List<Profile>? get() = EngineClient.profiles

    /** The games open. */
    val games: List<ProfileSession> get() = EngineClient.sessions

    /** Mudlet's games, those the player has a profile for among them. */
    val defaultGames by defaultGames

    /** Why the engine refused what was last asked of it. */
    var error by mutableStateOf<String?>(null)
        private set

    /** The game whose details are shown, by name. */
    var info by info

    /** The open game whose close waits for the player to confirm it. */
    var closing by closing

    /** Whether the hidden games are listed too. */
    var showHidden by showHidden

    private var discoveringPicked by discovering

    /** Whether the player has no game yet, of their own or open, as on the app's first start. */
    val newcomer: Boolean get() = profiles?.isEmpty() == true && games.isEmpty()

    /**
     * Whether the page of Mudlet's games shows rather than the player's own: as the player chose, or until they have a
     * game of their own.
     */
    var discovering: Boolean
        get() = discoveringPicked ?: newcomer
        set(value) {
            discoveringPicked = value
        }

    /** Goes back to the player's own games if [profiles] has one that [known], the names listed before, has not. */
    fun showWhatWasAdded(known: List<String>) {
        if (profiles.orEmpty().any { it.name !in known }) discoveringPicked = null
    }

    /** Whether that page can be left for the player's own games: they have some. */
    val canLeaveDiscovering: Boolean get() = discovering && !newcomer

    /** Whether one of Mudlet's games is being added, until the engine answers. */
    var adding by mutableStateOf(false)
        private set

    /** Those of [profiles] that are not open. */
    val closedProfiles: List<Profile> get() = profiles.orEmpty().filter { EngineClient.session(it.name) == null }

    /** The game of Mudlet's that the player's game [name] is, if it is one: of its name, or else of its profile's address. */
    fun gameNamed(name: String): DefaultGame? {
        val profile = profiles?.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return defaultGames.firstOrNull { it.name.equals(name, ignoreCase = true) }
        return DefaultGames.gameOf(profile, defaultGames)
    }

    /** Mudlet's games the player has no profile for: none until the profiles are known, as those already added are left out. */
    val offered: List<DefaultGame> by derivedStateOf { profiles?.let { DefaultGames.offered(this.defaultGames, it) }.orEmpty() }

    /** Those of [offered] the player hid. */
    val hidden: List<DefaultGame> by derivedStateOf {
        val names = HiddenGames.names(context)
        offered.filter { it.name in names }
    }

    /** Those of [offered] in view. */
    val shown: List<DefaultGame> by derivedStateOf {
        val names = HiddenGames.names(context)
        offered.filter { it.name !in names }
    }

    /** The game whose profile was just deleted, which stays offered. */
    val deletedGame: DefaultGame? get() = DeletedProfile.name?.let { name -> offered.firstOrNull { it.name.equals(name, ignoreCase = true) } }

    /** Opens the editor of the profile [name], or of a new one for null. */
    fun edit(name: String?) {
        DeletedProfile.name = null
        editProfile(name)
    }

    /** Lets the player pick a profile's .zip to import. */
    fun importProfile() = onImport()

    /** Brings the open game [name] to the front and goes to it. */
    fun show(name: String) {
        val other = name != EngineClient.front.name
        if (EngineClient.setFront(name) && other) FeatureCallouts.dismiss(context, Feature.GAME_SWITCHING)
        openGame()
    }

    /** Whether nothing dials for the open [game], and [reconnect] can: not while the app has no engine to ask. */
    fun canReconnect(game: ProfileSession): Boolean = when (ConnectionState.of(game)) {
        ConnectionState.Disconnected, ConnectionState.Lost, ConnectionState.Unreachable, is ConnectionState.Failed -> game.lastAddress != null
        else -> false
    }

    /** Connects the open [game] again and goes to it. Not by [connect]: the engine takes a profile it still means to connect as it is. */
    fun reconnect(game: ProfileSession) {
        error = null
        DeletedProfile.name = null
        if (EngineClient.setFront(game.name) && game.reconnect()) openGame() else error = context.getString(R.string.profiles_error_not_attached)
    }

    /** Closes [game], asking first while that would end a connection. */
    fun askToClose(game: ProfileSession) {
        if (ConnectionState.of(game).live) closing = game.name else close(game.name)
    }

    fun close(game: String) = closeGame(game, scope, snackbars, context.resources)

    /** Opens the profile [name] with its stored password, beside the games open, and goes to it once the engine has begun to. */
    fun connect(name: String) {
        error = null
        DeletedProfile.name = null
        // Without alongside, the engine would close the games open
        val open = if (games.isEmpty()) EngineClient::openProfile else EngineClient::openProfileAlongside
        open(name, passwords.get(name)) { refused ->
            if (refused == null) openGame() else error = refused
        }
    }

    /** Connects to [game], one of Mudlet's, adding it as a profile of its name first. */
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

    /** Hides [game], with an Undo. */
    fun hide(game: DefaultGame) {
        // Also false when the swipe's settled state calls again as the row goes
        if (!HiddenGames.hide(context, game.name)) return
        snackbars.currentSnackbarData?.dismiss()
        scope.launch {
            val undone = snackbars.showSnackbar(
                context.getString(R.string.default_game_hidden, game.name),
                context.getString(R.string.default_game_hidden_undo),
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (undone == SnackbarResult.ActionPerformed) showAgain(game)
        }
    }

    /** Shows [game], hidden before, again. */
    fun showAgain(game: DefaultGame) {
        HiddenGames.show(context, game.name)
    }

    /** Forgets the hidden games the player has a profile for: hiding is about the offer alone. */
    fun forgetHiddenWithProfile() {
        profiles?.let { HiddenGames.show(context, DefaultGames.hiddenWithProfile(defaultGames, it, HiddenGames.names(context))) }
    }
}

/** The start screen's [StartScreenState], which goes to a game by [onOpenGame] and to a profile's editor by [onEditProfile]. */
@Composable
internal fun rememberStartScreenState(onOpenGame: () -> Unit, onEditProfile: (name: String?) -> Unit): StartScreenState {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val drop = remember(activity) { activity?.let(::ProfileFileDrop) }
    val defaultGames = rememberUpdatedState(rememberDefaultGames())
    val info = rememberSaveable { mutableStateOf<String?>(null) }
    val closing = rememberSaveable { mutableStateOf<String?>(null) }
    val showHidden = rememberSaveable { mutableStateOf(false) }
    val discovering = rememberSaveable { mutableStateOf<Boolean?>(null) }
    val openGame = rememberUpdatedState(onOpenGame)
    val editProfile = rememberUpdatedState(onEditProfile)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) Imports.start(context.applicationContext, uri)
    }
    val state = remember(context, drop) {
        StartScreenState(context, scope, drop, defaultGames, info, closing, showHidden, discovering, openGame, editProfile) { picker.launch(ProfileArchive.MIME_TYPES.toTypedArray()) }
    }
    DisposableEffect(Unit) { onDispose { DeletedProfile.name = null } }
    LaunchedEffect(state.hidden.isEmpty()) {
        if (state.hidden.isEmpty()) state.showHidden = false
    }
    LaunchedEffect(state.profiles, state.defaultGames) { state.forgetHiddenWithProfile() }
    // Whichever way it came: a tap on Mudlet's, the editor, an import or a link. Saved, as one can come while another screen shows
    var known by rememberSaveable { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(state.profiles) {
        val names = state.profiles?.map { it.name } ?: return@LaunchedEffect
        known?.let(state::showWhatWasAdded)
        known = names
    }
    return state
}
