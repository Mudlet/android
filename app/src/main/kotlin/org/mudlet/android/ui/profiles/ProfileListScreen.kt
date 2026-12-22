package org.mudlet.android.ui.profiles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.ListSegment
import org.mudlet.android.ui.MudletScaffold
import org.mudlet.android.ui.ProfileSession
import org.mudlet.android.ui.SearchField
import org.mudlet.android.ui.SectionHeader
import org.mudlet.android.ui.game.CloseGameQuestion
import org.mudlet.android.ui.game.ConnectionIcon
import org.mudlet.android.ui.game.ConnectionState
import org.mudlet.android.ui.game.GameBadges
import org.mudlet.android.ui.game.gameDescription
import org.mudlet.android.ui.game.text
import org.mudlet.android.ui.settings.MAX_WIDTH
import org.mudlet.android.ui.widthNow
import org.mudlet.android.update.PtbUpdates

// From here the large card stands beside the rest rather than over it
private val BESIDE_WIDTH = 600.dp

/**
 * The start screen, for picking up where the player left off: the game in front, or while none is open the one last
 * played, large with its Play; the player's other games in short rows under it, the open ones first; and Mudlet's games
 * on a page of their own behind "Find a game", which is what a player with no games starts on (docs/architecture.md,
 * "The start screen"). [selected] is the profile whose editor is open beside it, if one is.
 */
@Composable
fun ProfileListScreen(
    onOpenGame: () -> Unit,
    onEditProfile: (name: String?) -> Unit,
    onOpenSelfTest: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    selected: String? = null,
) {
    val state = rememberStartScreenState(onOpenGame, onEditProfile)
    val finding = state.newcomer || state.discovering
    val back = { state.discovering = false }.takeIf { state.canLeaveDiscovering }
    // Not while an editor is open beside the games: ListDetail's own Back closes it first
    BackHandler(enabled = back != null && selected == null) { state.discovering = false }
    Frame(state, stringResource(if (finding) R.string.start_find else R.string.start_my_games), onOpenSettings, onOpenAbout, onBack = back) { padding ->
        if (finding) Finder(state, onOpenSelfTest, padding) else Home(state, onOpenSelfTest, selected, padding)
    }
    StartScreenDialogs(state)
}

@Composable
private fun Home(state: StartScreenState, onOpenSelfTest: (() -> Unit)?, selected: String?, padding: PaddingValues) {
    val front = state.games.firstOrNull { it.name == EngineClient.front.name } ?: state.games.firstOrNull()
    // Not just the engine's first: a game that was added and not played yet is listed before the one last played
    val last = if (front == null) state.closedProfiles.let { closed -> closed.firstOrNull { it.name == EngineClient.lastProfile } ?: closed.firstOrNull() } else null
    val open = state.games.filter { it != front }
    val others = state.closedProfiles.filter { it != last }
    // Here, with the games, not as the list lays itself out: that can come before this is composed again, and the list would
    // hold what is below the games alone for a moment, then keep it in place as the games came above it, out of view
    val waiting = state.profiles == null
    val offered = state.offered.size
    val list = rememberLazyListState()
    OnGamesAppear(state, list)
    val large = front?.name ?: last?.name
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val beside = widthNow >= BESIDE_WIDTH
        // The list keeps its first row in place as the card comes above it, out of view: brought into view if the list was
        // at its top, not if the player had scrolled it. Asked for, not done at once by scrollToItem, which lays the list out:
        // a resize composes this in the middle of a layout, where that throws
        var stoodBeside by rememberSaveable { mutableStateOf(beside) }
        LaunchedEffect(beside) {
            if (stoodBeside && !beside && list.firstVisibleItemIndex <= 1 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
            stoodBeside = beside
        }
        Row(Modifier.fillMaxSize()) {
            if (beside && large != null) Box(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(padding)) { LargeCard(state, large, front, selected) }
            LazyColumn(Modifier.weight(1f), list, contentPadding = padding) {
                if (!beside && large != null) item("large") { LargeCard(state, large, front, selected) }
                if (open.isNotEmpty()) {
                    item("open") { SectionHeader(stringResource(R.string.games_title)) }
                    itemsIndexed(open, key = { _, game -> "game:" + game.name }) { i, game ->
                        OpenGameItem(
                            game,
                            i,
                            open.size,
                            selected = game.name == selected,
                            onEdit = { state.edit(game.name) },
                            onShow = { state.show(game.name) },
                            onClose = { state.askToClose(game) },
                        )
                    }
                }
                if (waiting) item("waiting") { Text(stringResource(R.string.profiles_waiting), style = MaterialTheme.typography.bodyLarge) }
                if (others.isNotEmpty()) {
                    item("others") { SectionHeader(stringResource(R.string.start_other_games)) }
                    itemsIndexed(others, key = { _, profile -> "profile:" + profile.name }) { i, profile -> OtherGame(state, profile, i, others.size, selected == profile.name) }
                }
                if (offered > 0) item("find") { FindEntry(offered, Modifier.padding(top = 16.dp)) { state.discovering = true } }
                item("ways") { OtherWays(state, onOpenSelfTest, Modifier.padding(top = 16.dp)) }
            }
        }
    }
}

/** The game to go on with: [session] while it is open, with its state, else the one last played. */
@Composable
private fun LargeCard(state: StartScreenState, name: String, session: ProfileSession?, selected: String?) {
    val colours = MaterialTheme.colorScheme
    val connection = session?.let { ConnectionState.of(it) }
    val stateText = connection?.text()
    val over = stateText ?: stringResource(R.string.start_last_played).takeIf { name == EngineClient.lastProfile }
    val description = if (session != null && stateText != null) gameDescription(name, stateText, session.unread, session.attention) else listOfNotNull(name, over).joinToString(", ")
    val game = state.gameNamed(name)
    Surface(Modifier.fillMaxWidth().semantics { isTraversalGroup = true }, shape = MaterialTheme.shapes.extraLarge, color = if (name == selected) colours.secondaryContainer else colours.surfaceContainerHigh) {
        Column(Modifier.padding(start = 20.dp, top = 12.dp, end = 12.dp, bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    connection?.let { ConnectionIcon(it) }
                    // The name's description says it
                    over?.let { Text(it, Modifier.weight(1f, fill = false).semantics { hideFromAccessibility() }, color = colours.onSurfaceVariant, style = MaterialTheme.typography.labelLarge) }
                    session?.let { GameBadges(it.unread, it.attention) }
                }
                HoverTip(stringResource(R.string.profile_edit, name)) { IconButton({ state.edit(name) }, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_edit), it) } }
                if (session != null) {
                    HoverTip(stringResource(R.string.game_close, name)) { IconButton({ state.askToClose(session) }, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_close), it) } }
                }
            }
            Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // The few logos of another shape leave some of the room empty
                if (game != null) GameLogo(game.icon, Modifier.size(LOGO_WIDTH * 2, LOGO_HEIGHT * 2).clip(MaterialTheme.shapes.small).background(colours.surfaceContainerHighest), grow = true)
                Text(
                    name,
                    Modifier.semantics {
                        heading()
                        // Before the buttons above it
                        traversalIndex = -1f
                        if (name == selected) this.selected = true
                        contentDescription = description
                    },
                    style = MaterialTheme.typography.headlineMedium,
                )
                val play = stringResource(R.string.start_play_game, name)
                Button({ if (session != null) state.show(name) else state.connect(name) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = play }) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null)
                    Text(stringResource(R.string.start_play), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                }
                // Play goes to the game as it is, which may be open offline, or disconnected and only to be read
                if (session != null && state.canReconnect(session)) {
                    val reconnect = stringResource(R.string.connection_reconnect_to, name)
                    OutlinedButton({ state.reconnect(session) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = reconnect }) { Text(stringResource(R.string.connection_reconnect)) }
                }
            }
        }
    }
}

/** One of the player's other games in a short row: a tap plays it. */
@Composable
private fun OtherGame(state: StartScreenState, profile: Profile, index: Int, count: Int, selected: Boolean) = ListSegment(index, count, selected = selected) {
    val play = stringResource(R.string.start_play_game, profile.name)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp).clickable(role = Role.Button) { state.connect(profile.name) }
                .semantics {
                    contentDescription = play
                    if (selected) this.selected = true
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(profile.name, Modifier.semantics { hideFromAccessibility() }, style = MaterialTheme.typography.titleMedium)
        }
        HoverTip(stringResource(R.string.profile_edit, profile.name)) {
            IconButton({ state.edit(profile.name) }, Modifier.padding(end = 8.dp).size(48.dp)) { Icon(painterResource(R.drawable.ic_edit), it) }
        }
    }
}

/** "Find a game", which goes to the [count] games Mudlet offers. */
@Composable
private fun FindEntry(count: Int, modifier: Modifier, onFind: () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onFind).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_search), contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.start_find), style = MaterialTheme.typography.titleMedium)
                Text(pluralStringResource(R.plurals.start_find_count, count, count), style = MaterialTheme.typography.bodyMedium)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
    }
}

/** Mudlet's games the player has not added, with a search, which finds those hidden too. */
@Composable
private fun Finder(state: StartScreenState, onOpenSelfTest: (() -> Unit)?, padding: PaddingValues) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = DefaultGames.search(state.shown, query)
    val hidden = DefaultGames.search(state.hidden, query)
    // As in Home, not as the list lays itself out
    val waiting = state.profiles == null
    val newcomer = state.newcomer
    val showHidden = state.showHidden
    val list = rememberLazyListState()
    // At its top for each search: kept in place by its key, the first game before would hide the better matches above it
    LaunchedEffect(list) { snapshotFlow { query }.drop(1).collect { list.scrollToItem(0) } }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (state.offered.isNotEmpty()) SearchField(query, stringResource(R.string.start_search), Modifier.widthIn(max = MAX_WIDTH).fillMaxWidth()) { query = it }
        // Not in the list, which keeps the place Android brings the player back to only while it is empty
        if (waiting) Text(stringResource(R.string.profiles_waiting), Modifier.widthIn(max = MAX_WIDTH).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
        LazyColumn(Modifier.weight(1f).widthIn(max = MAX_WIDTH), list, contentPadding = padding) {
            if (newcomer && query.isBlank()) {
                item("welcome") { Welcome() }
                item("ways") { OtherWays(state, onOpenSelfTest, Modifier.padding(bottom = 16.dp)) }
            }
            if (!waiting && found.isEmpty() && hidden.isEmpty() && query.isNotBlank()) {
                item("none") {
                    Text(stringResource(R.string.start_search_none, query.trim()), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
                }
            }
            itemsIndexed(found, key = { _, game -> "default:" + game.name }) { i, game ->
                SwipeToHide(enabled = !state.adding, onHide = { state.hide(game) }) {
                    DefaultGameItem(
                        game,
                        i,
                        found.size,
                        enabled = !state.adding,
                        onConnect = { state.connectGame(game) },
                        onInfo = { state.info = game.name },
                        onHide = { state.hide(game) },
                    )
                }
            }
            if (hidden.isEmpty()) return@LazyColumn
            if (query.isBlank()) {
                item("hiddenGames") { HiddenGamesToggle(state) }
            } else if (found.isNotEmpty()) {
                item("gap") { Spacer(Modifier.height(8.dp)) }
            }
            if (showHidden || query.isNotBlank()) {
                itemsIndexed(hidden, key = { _, game -> "hidden:" + game.name }) { i, game ->
                    DefaultGameItem(
                        game,
                        i,
                        hidden.size,
                        enabled = !state.adding,
                        onConnect = { state.connectGame(game) },
                        onInfo = { state.info = game.name },
                        onShow = { state.showAgain(game) },
                    )
                }
            }
        }
    }
}

/** What a player with no games yet reads over Mudlet's. */
@Composable
private fun Welcome() = Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(stringResource(R.string.start_welcome_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.start_welcome_text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
}

/**
 * The ways to a game that are not a tap on one: by its address, a profile's file, and in a debug build the self-test. A
 * new way, such as Mudlet on a PC, goes here.
 */
@Composable
private fun OtherWays(state: StartScreenState, onOpenSelfTest: (() -> Unit)?, modifier: Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ state.edit(null) }) { Text(stringResource(R.string.profiles_add)) }
        OutlinedButton(state::importProfile, enabled = Imports.canStart) { Text(stringResource(R.string.profiles_import)) }
        onOpenSelfTest?.let { OutlinedButton(it) { Text(stringResource(R.string.selftest_title)) } }
    }
}

/**
 * What is around both pages, whose [content] this is: the title bar, the snackbars, and above the content what the player
 * is to be told, the engine's refusals among it, where it shows however far the content is scrolled. The content goes on
 * under the system's bar at the foot, and is given the room to leave.
 */
@Composable
private fun Frame(
    state: StartScreenState,
    title: String,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onBack: (() -> Unit)?,
    content: @Composable (PaddingValues) -> Unit,
) {
    MudletScaffold(
        title,
        onBack = onBack,
        actions = {
            HoverTip(stringResource(R.string.settings_title)) { IconButton(onOpenSettings) { Icon(painterResource(R.drawable.ic_settings), it) } }
            HoverTip(stringResource(R.string.about_title)) { IconButton(onOpenAbout) { Icon(painterResource(R.drawable.ic_help), it) } }
        },
        // The scaffold keeps it clear of the system's bars alone, and the search's keyboard would cover an Undo
        snackbarHost = { SnackbarHost(state.snackbars, Modifier.consumeWindowInsets(WindowInsets.systemBars).imePadding()) },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Column(
            Modifier.fillMaxSize()
                .padding(start = padding.calculateStartPadding(direction), top = padding.calculateTopPadding(), end = padding.calculateEndPadding(direction))
                .imePadding().takesProfileFiles(state.drop),
        ) {
            StartScreenNotices(state)
            state.error?.let {
                Text(
                    it,
                    Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Box(Modifier.padding(horizontal = 16.dp)) { ProfileImportStatus() }
            content(PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 16.dp))
        }
    }
}

/**
 * Brings the open games into view, at the top of [list]. A lazy list keeps its first item where it is when items come above
 * it, as the games do when the engine tells of them after its profiles are shown.
 */
@Composable
private fun OnGamesAppear(state: StartScreenState, list: LazyListState) {
    val hasGames = state.games.isNotEmpty()
    var hadGames by rememberSaveable { mutableStateOf(hasGames) }
    LaunchedEffect(hasGames) {
        if (hasGames && !hadGames) list.requestScrollToItem(0)
        hadGames = hasGames
    }
}

/**
 * An open game, its name, connection state and badges, which a tap brings to the front; then its edit button, with
 * [onEdit], and its close button. [selected] marks the one whose editor is open.
 */
@Composable
private fun OpenGameItem(game: ProfileSession, index: Int, count: Int, selected: Boolean, onEdit: () -> Unit, onShow: () -> Unit, onClose: () -> Unit) {
    val state = ConnectionState.of(game)
    val stateText = state.text()
    val description = gameDescription(game.name, stateText, game.unread, game.attention)
    ListSegment(index, count, selected = selected) {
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(game.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
                        // Beside both buttons there is no room for them after the state too, with large text
                        GameBadges(game.unread, game.attention)
                    }
                    Text(stateText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // 48 dp laid out, not 40 with its touch area grown to 48: at a density such as a tablet's 0.625 that growth
            // splits into half pixels, and the button can come out a pixel short of 48 dp
            HoverTip(stringResource(R.string.profile_edit, game.name)) { IconButton(onEdit, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_edit), it) } }
            HoverTip(stringResource(R.string.game_close, game.name)) {
                IconButton(onClose, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_close), it) }
            }
        }
    }
}

/** "Show N hidden games", or "Show fewer games" while they are listed below it. */
@Composable
private fun HiddenGamesToggle(state: StartScreenState, modifier: Modifier = Modifier) {
    val count = state.hidden.size
    TextButton({ state.showHidden = !state.showHidden }, modifier) {
        Text(if (state.showHidden) stringResource(R.string.default_games_show_fewer) else pluralStringResource(R.plurals.default_games_show_hidden, count, count))
        Icon(
            painterResource(if (state.showHidden) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
            contentDescription = null,
            Modifier.padding(start = 8.dp),
        )
    }
}

/** What is told above the list: a newer PTB, and that a game whose profile was deleted stays offered. */
@Composable
private fun StartScreenNotices(state: StartScreenState) {
    if (PtbUpdates.notice != null) PtbUpdateNotice(Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp))
    state.deletedGame?.let {
        Text(
            stringResource(R.string.profile_deleted_game_stays, it.name),
            Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Takes a profile's file dropped on it, outlined while one is dragged over it. */
@Composable
private fun Modifier.takesProfileFiles(drop: ProfileFileDrop?): Modifier {
    if (drop == null) return this
    val outline = if (drop.over) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier
    return dragAndDropTarget(drop::accepts, drop).then(outline)
}

/** The start screen's dialogs: an import's, the question before an open game closes, and a game's details. */
@Composable
private fun StartScreenDialogs(state: StartScreenState) {
    ProfileImportDialog()
    state.closing?.let { game ->
        CloseGameQuestion(
            game,
            onClose = {
                state.closing = null
                state.close(game)
            },
            onDismiss = { state.closing = null },
        )
    }
    state.defaultGames.firstOrNull { it.name == state.info }?.let { game ->
        DefaultGameInfo(game, onConnect = { state.connectGame(game) }, onDismiss = { state.info = null })
    }
}
