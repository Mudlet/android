package org.mudlet.android.ui.game

import android.view.InputDevice
import android.view.KeyCharacterMap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.mudlet.android.R
import org.mudlet.android.data.PasswordStore
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.KeyBinding
import org.mudlet.android.protocol.MapCorner
import org.mudlet.android.protocol.MapPlace
import org.mudlet.android.protocol.MapPlacement
import org.mudlet.android.protocol.PxRect
import org.mudlet.android.protocol.RefusedCertificate
import org.mudlet.android.ui.CertificateFacts
import org.mudlet.android.ui.ConsoleColors
import org.mudlet.android.ui.ConsoleFonts
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.EscapeEnd
import org.mudlet.android.ui.Feature
import org.mudlet.android.ui.FeatureCallout
import org.mudlet.android.ui.FeatureCallouts
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.MudletTopBar
import org.mudlet.android.ui.ProfileSession
import org.mudlet.android.ui.ScriptWindowsClient
import kotlin.math.roundToInt
import kotlin.properties.Delegates
import kotlin.reflect.KClass

/**
 * The console with the windows the game's scripts draw around it, the input line, and the row below it, top to bottom,
 * under a title bar whose title is the game ([GameTitle]): the front game's name and connection, which opens the game
 * sheet ([GameSheet]) with Reconnect, Disconnect, the open games and "Open another game", which goes back to the profile
 * list ([onBack]), where Connect opens one more beside those open. While the player's own Disconnect, or no connection
 * yet, leaves the game disconnected, the bar's first button connects it again, where the bar has room for it; its menu ([GameMenuButton]) has
 * Reconnect, Disconnect (Stop while connecting), the search of the text, the profile's packages ([onOpenPackages]),
 * the settings and Help and about ([onOpenAbout]). While a connection the player did not end is being dealt with, a banner under the title bar says so,
 * with what to do about it ([ConnectionBanner]). The row below the input line holds, once the game has played a sound
 * in this session or while anything is muted, desktop Mudlet's Sound button ([SoundButton]), then the quick bar's
 * pinned commands, and takes no room with neither. TalkBack reads the game's title first, then the title bar's
 * buttons, the banner, the console, the input line and that row, then the script windows and their switcher, then the
 * button bars. The keyboard pushes them up, so the console shrinks above it. The input line's suggestions and the
 * quick bar's pinned commands come from the profile the engine runs ([rememberEngineSuggestions]), which learns from
 * what is sent. The input line's History button, or Ctrl+R on a hardware keyboard, opens the command history
 * ([HistorySheet]); while the game hides input there is no history and the row has no pinned commands. Why the engine
 * could not send something shows over the console's foot, where the keyboard does not hide it. The title bar's map
 * button swaps the map and the console ([FullScreenMap]), until Back or the button again, and for the game switched
 * to: with the setting, the map is faint behind the text ([BackgroundMap]) and the text faint behind the map in front
 * ([textBehindMap]); without it there is no map behind the text and the map in front covers the console. The title bar
 * and the banner stay above the map in front, and the input line and the row below it, to type and pick commands in.
 * On an expanded screen, with the setting, the map stands beside it all instead ([MapBesideText], [MapPlacement]),
 * read by TalkBack after it, and the map button puts it away and brings it back.
 * The title bar's scripts button opens the profile's script library ([onOpenScripts]); a long press on a line of the
 * console offers to make a trigger from it ([onMakeTrigger], with the line's text). The first time it shows, and after
 * Help's "Take a UI tour", a short tour points out the console, the input line, the scripts and the menu with the
 * settings ([GameTourHost]), once no dialog over the screen asks something more urgent ([tourHeld]).
 * Once two games are open, a callout under the title tells how to switch between them ([Feature.GAME_SWITCHING]), until
 * the player has switched or tapped the title, never over the tour or a dialog.
 *
 * All of it is the front profile's ([EngineClient.front]), and what the screen keeps of a profile, such as the typed
 * line and where the console is scrolled to, waits for it while another is in front. When another game comes to the
 * front, TalkBack says its name and state and the focus goes to its input line. A swipe on the title, or Ctrl+Tab and
 * Ctrl+Shift+Tab on a hardware keyboard, brings the next or the previous game, and the console, or the map in front,
 * slides across with it ([GameSwipe]). Each change of the front game's connection is said once, with the game's name
 * first, so Mudlet's retries after a drop are not each read out. Desktop's Alt shortcuts open the screens they open
 * there ([desktopShortcut]), and a hardware key a key binding of the profile takes goes to the engine.
 *
 * Below the row is the movement pad ([MovementPad]), in the design the player picked, unless the player has put it away,
 * a keyboard is in use, the game hides input or the screen is too small ([movementPadShown]); the Thumb pad folds into
 * a button at the row's start. A tap on a key walks that way ([MovementKey.press]). With [Settings.movementPadOverText]
 * the pad is over the game's text instead, where the player moved it ([PadMover]), and the jump to the newest line
 * above it where it would be under it, except while the map is in front or the screen is folded. On a foldable half open as a laptop is, the game's text is above
 * the fold and the input line, the row and the pad below it ([TabletopFold]).
 */
@Composable
fun GameScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenScripts: () -> Unit,
    onOpenPackages: () -> Unit,
    onMakeTrigger: (String) -> Unit,
    onOpenAbout: () -> Unit,
    tourHeld: Boolean = false,
) {
    val front = EngineClient.front
    val kept = rememberSaveableStateHolder()
    val open = EngineClient.sessions.map { it.name }
    val shown = remember { HashSet<String>() }
    // A profile that closed takes what was kept of it along
    LaunchedEffect(front.name, open) {
        shown.add(front.name)
        val closed = shown.filter { it !in open && it != front.name }
        closed.forEach(kept::removeState)
        shown.removeAll(closed.toSet())
    }
    // Not the profile's: a switch keeps the map in front (docs/multi-profile.md, "Interactions"), and the map beside the
    // text put away
    var mapOpen by rememberSaveable { mutableStateOf(false) }
    var besideHidden by rememberSaveable { mutableStateOf(false) }
    val before = remember { Last<String>() }
    val switched = remember(front.name) {
        val was = before.value
        before.value = front.name
        was != null && was != front.name && front.name.isNotEmpty()
    }
    // Not the profile's either: a slide carries on across the switch it makes
    val scope = rememberCoroutineScope()
    val swipe = remember { GameSwipe(scope) }
    // Esc is the input line's once nothing open on the screen takes it, as on the desktop, so it never leaves the game
    var escaping by remember { mutableStateOf(false) }
    EscapeEnd { escaping = true }
    ScriptWebPageOpener()
    GameTourHost(tourHeld) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val widthDp = maxWidth.value
            val placement = MapPlacement(mapOpen, besideHidden)
            val fits = MapPlacement.fitsBeside(widthDp, Settings.mapBesideText.value, MapPlacement.scriptMapperShown(front.windows.state.windows))
            val place = placement.place(fits)
            val beside = place == MapPlace.BESIDE
            val onMapButton = {
                val toggled = placement.toggled(fits)
                mapOpen = toggled.inFront
                besideHidden = toggled.besideHidden
            }
            // The same tree with the map beside or not, so the game screen keeps its state as the screen folds or widens.
            // Each keeps the system bars' insets of its own side only, as the list and detail panes do
            Row(Modifier.fillMaxSize()) {
                val gameScreen = if (beside) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End)).semantics { isTraversalGroup = true } else Modifier
                Box(Modifier.weight(1f).fillMaxHeight().then(gameScreen)) {
                    kept.SaveableStateProvider(front.name) {
                        ProfileGameScreen(
                            front, switched, place == MapPlace.IN_FRONT, beside, onMapButton, { mapOpen = it }, swipe, onBack, onOpenSettings, onOpenScripts,
                            onOpenPackages, onMakeTrigger, onOpenAbout, escaping, { escaping = false },
                        )
                    }
                }
                if (beside) {
                    VerticalDivider()
                    MapBesideText(Modifier.width(MapPlacement.besideWidthDp(widthDp).dp).fillMaxHeight().consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)))
                }
            }
        }
    }
}

/**
 * Where the main console is in the box of the game's text, which also holds the script's bars, borders and window
 * switcher round it: [gaps] are its distances from each of the box's sides, in pixels, once both are laid out.
 */
private class ConsoleInText {
    var text: LayoutCoordinates? by Delegates.observable(null) { _, _, _ -> measure() }
    var console: LayoutCoordinates? by Delegates.observable(null) { _, _, _ -> measure() }
    var pad: LayoutCoordinates? by Delegates.observable(null) { _, _, _ -> measure() }
    var gaps by mutableStateOf(Rect.Zero)
        private set

    /** The pad over the text, in the console's own coordinates; null while it is not over the text. */
    var padInConsole by mutableStateOf<Rect?>(null)
        private set

    // One within the other, not each in the window, whose bounds a swipe between games cuts at the window's edge
    private fun measure() {
        val text = text?.takeIf { it.isAttached } ?: return
        val console = console?.takeIf { it.isAttached } ?: return
        val inside = text.localBoundingBoxOf(console, clipBounds = false)
        gaps = Rect(inside.left, inside.top, text.size.width - inside.right, text.size.height - inside.bottom)
        padInConsole = pad?.takeIf { it.isAttached }?.let { console.localBoundingBoxOf(it, clipBounds = false) }
    }
}

// What a composition last saw, which changing does not compose again
private class Last<T> {
    var value: T? = null
}

@Composable
private fun ProfileGameScreen(
    c: ProfileSession,
    switched: Boolean,
    mapOpen: Boolean,
    mapBeside: Boolean,
    onMapButton: () -> Unit,
    onMapOpen: (Boolean) -> Unit,
    swipe: GameSwipe,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenScripts: () -> Unit,
    onOpenPackages: () -> Unit,
    onMakeTrigger: (String) -> Unit,
    onOpenAbout: () -> Unit,
    escape: Boolean,
    onEscaped: () -> Unit,
) {
    val suggestions = rememberEngineSuggestions()
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val search = rememberSaveable(saver = ConsoleSearch.Saver) { ConsoleSearch() }
    var gamesOpen by rememberSaveable { mutableStateOf(false) }
    var padFolded by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<String?>(null) }
    val snackbars = remember { SnackbarHostState() }
    val fontLostText = stringResource(R.string.settings_font_lost)
    // Another message took the place of the lost font's, which the player may not have read
    var fontLostReplaced by remember { mutableStateOf(false) }

    // For a newer message to show at once
    fun replaceSnackbar() {
        val shown = snackbars.currentSnackbarData ?: return
        if (shown.visuals.message == fontLostText) fontLostReplaced = false
        shown.dismiss()
    }
    val scope = rememberCoroutineScope()
    val notSent = stringResource(R.string.input_not_sent)
    val context = LocalContext.current
    val passwords = remember { PasswordStore(context) }
    val resources = LocalResources.current
    val hidden = c.hiddenInput
    val boundKeysDown = remember { HashSet<Int>() }
    var screen by remember { mutableStateOf(IntSize.Zero) }
    var columnTop by remember { mutableIntStateOf(0) }
    var columnBottom by remember { mutableIntStateOf(0) }
    var inputHeight by remember { mutableIntStateOf(0) }
    var underInputHeight by remember { mutableIntStateOf(0) }
    val padMover = remember { PadMover(context.applicationContext) }
    val consoleInText = remember { ConsoleInText() }
    var caret by rememberSaveable { mutableStateOf(false) }
    var typedInCaret by remember { mutableStateOf<String?>(null) }
    val consoleCopy = remember { ConsoleCopy() }

    // Null: the focus went elsewhere, a tapped text box say, which keeps it
    fun leaveCaret(typed: String?) {
        caret = false
        if (typed == null) return
        if (typed.isEmpty()) c.windows.focusInputLine() else typedInCaret = typed
    }
    // Hidden input closes the history for good: it does not open again when the password field goes
    LaunchedEffect(hidden) { if (hidden) historyOpen = false }
    // The map in front covers the text, which no keyboard focus then reaches
    LaunchedEffect(mapOpen) { if (mapOpen) caret = false }
    BackHandler(enabled = caret) { leaveCaret("") }
    // The map behind the text is not there to be moved or picked in: once the map in front or beside the text closes, not
    // on a rotation, it shows no room and follows the player again
    LaunchedEffect(mapOpen || mapBeside) {
        if (!mapOpen && !mapBeside) {
            c.appMap.rooms.close()
            if (!c.appMap.mover.following) c.appMap.mover.followPlayer()
        }
    }
    val sendError = c.sendError
    if (sendError != null) {
        val message = stringResource(R.string.send_error, sendError)
        LaunchedEffect(sendError) {
            c.sendErrorShown()
            // The newest reason replaces one still showing; launched apart, as sendErrorShown ends this effect
            replaceSnackbar()
            scope.launch { snackbars.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Long) }
        }
    }

    val games = EngineClient.sessions
    val state = ConnectionState.of(c)
    val stateText = state.text()
    val name = c.name.ifEmpty { stringResource(R.string.game_none) }
    // What Reconnect opens again while no game is open
    val reconnectName = c.name.ifEmpty { EngineClient.lastProfile.orEmpty() }
    val canReconnect = EngineClient.enginePid > 0 && EngineClient.canReconnect
    val canDisconnect = c.name.isNotEmpty() && state.canDisconnect
    val index = games.indexOf(c)
    val previous = games.getOrNull(index - 1)?.name
    val next = if (index >= 0) games.getOrNull(index + 1)?.name else null
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val switchedText = stringResource(R.string.game_state, name, stateText)
    LaunchedEffect(Unit) { if (switched) Announcer.announce(switchedText, assertive = false) }
    val heard = remember { Last<KClass<out ConnectionState>>() }
    val transitionText = stringResource(R.string.connection_announce, name, stateText)
    LaunchedEffect(state::class) {
        val was = heard.value
        heard.value = state::class
        if (was != null && was != state::class) Announcer.announce(transitionText, assertive = false)
    }

    val fontLost = ConsoleFonts.lost
    LaunchedEffect(fontLost) {
        if (!fontLost) return@LaunchedEffect
        do {
            fontLostReplaced = false
            snackbars.showSnackbar(fontLostText, withDismissAction = true, duration = SnackbarDuration.Long)
            // Again once no message shows nor has just gone, as one queued before a newer one would show ahead of it
            while (fontLostReplaced) {
                snapshotFlow { snackbars.currentSnackbarData }.first { it == null }
                delay(BETWEEN_MESSAGES_MS)
                if (snackbars.currentSnackbarData == null) break
            }
        } while (fontLostReplaced)
        // Not where the player left this screen first, who may not have seen it: it is said again
        ConsoleFonts.lostTold()
    }

    fun reconnect() = EngineClient.reconnect(passwords::get) { error ->
        scope.launch { snackbars.showSnackbar(resources.getString(R.string.connection_reconnect_refused, error), withDismissAction = true) }
    }

    fun disconnect() {
        if (!c.disconnect()) {
            scope.launch { snackbars.showSnackbar(resources.getString(R.string.connection_disconnect_refused, resources.getString(R.string.profiles_error_not_attached)), withDismissAction = true) }
        }
    }
    val onReconnect = if (canReconnect) ::reconnect else null

    // Every way to another game, so the callout about switching goes for good once the player has switched
    fun switchTo(game: String): Boolean = EngineClient.setFront(game).also { if (it) FeatureCallouts.dismiss(context, Feature.GAME_SWITCHING) }
    val connectWanted = state == ConnectionState.Disconnected && canReconnect
    val commandsShown = scriptCommandsShown()
    val onDisconnect = if (canDisconnect) ::disconnect else null

    fun close(game: String) = closeGame(game, scope, snackbars, resources) { closed ->
        if (closed && EngineClient.sessions.isEmpty()) onBack()
    }

    val cornerHidden = stringResource(R.string.app_map_corner_hidden, stringResource(R.string.settings_map_in_corner))
    val cornerUndo = stringResource(R.string.app_map_corner_undo)

    fun hideMapInCorner() {
        Settings.mapInCorner.set(false)
        replaceSnackbar()
        scope.launch {
            if (snackbars.showSnackbar(cornerHidden, cornerUndo, withDismissAction = true, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                Settings.mapInCorner.set(true)
            }
        }
    }

    // A command from the quick bar or the history, sent as the input line sends
    fun sendNow(command: String) {
        if (c.sendCommand(command)) suggestions.sent(command) else scope.launch { snackbars.showSnackbar(notSent) }
    }

    fun walk(key: MovementKey) {
        when (val press = key.press(c.windows.keyBindings)) {
            is MovementPress.Command -> c.directions.word(press.line) { word -> if (word != null) sendNow(word) else scope.launch { snackbars.showSnackbar(notSent) } }
            is MovementPress.Binding -> if (!c.windows.pressKey(press.key, press.text)) scope.launch { snackbars.showSnackbar(notSent) }
        }
    }

    // Says where the switch is, as the pad is on from the start and the player may never have seen the setting
    fun hideMovementPad() {
        Settings.movementPad.set(false)
        scope.launch {
            val undone = snackbars.showSnackbar(
                resources.getString(R.string.movement_pad_hidden),
                resources.getString(R.string.movement_pad_undo),
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (undone == SnackbarResult.ActionPerformed) Settings.movementPad.set(true)
        }
    }

    // Movable, as it goes between over the text and under the input line as the map comes and goes, and would lose
    // the walk the Thumb pad repeats, the Room exits pad's choice of all its keys and an open list of designs at each move
    val pad = remember(c) {
        movableContentOf { modifier: Modifier, mover: PadMover? ->
            MovementPad(Settings.movementPadDesign.value, PadDiagonals.choice(context, c.name), onPress = ::walk, onHide = ::hideMovementPad, onFold = { padFolded = true }, exits = c.roomExits, modifier = modifier, mover = mover)
        }
    }

    val secureOfferShown = c.secureOffer && !c.secureOfferPutOff
    val refusedShown = c.refusedCertificate != null && !c.refusedCertificatePutOff
    // AppNavigation's question to a TalkBack player shows over every screen, this one included
    val dialogShown = gamesOpen || (historyOpen && !hidden) || secureOfferShown || refusedShown ||
        (Announcer.touchExploration && !Settings.screenReaderOffered.value)

    // The game's own shortcuts, which desktop's window takes wherever its focus is
    fun desktopShortcutTaken(event: KeyEvent): Boolean {
        val shortcut = desktopShortcut(event) ?: return false
        if (event.type == KeyEventType.KeyDown) {
            when (shortcut) {
                DesktopShortcut.SCRIPTS -> onOpenScripts()
                DesktopShortcut.SETTINGS -> onOpenSettings()
                DesktopShortcut.MAP -> onMapButton()
                DesktopShortcut.CONNECT -> onBack()
                DesktopShortcut.DISCONNECT -> if (canDisconnect) disconnect()
                DesktopShortcut.RECONNECT -> if (canReconnect) reconnect()
                DesktopShortcut.CLOSE -> if (c.name.isNotEmpty()) close(c.name)
            }
        }
        return true
    }

    fun ctrlKeyTaken(event: KeyEvent): Boolean {
        val ctrlR = event.key == Key.R && event.isCtrlPressed && !hidden
        val ctrlTab = event.key == Key.Tab && event.isCtrlPressed
        val ctrlF = event.key == Key.F && event.isCtrlPressed
        if (ctrlF && event.type == KeyEventType.KeyDown) searching = true
        // Both halves of the press, so the focused field types no "r" and the focus stays where it is
        if (ctrlR && event.type == KeyEventType.KeyDown) historyOpen = true
        if (ctrlTab && event.type == KeyEventType.KeyDown) {
            val forward = !event.isShiftPressed
            val target = if (forward) next else previous
            if (target != null && switchTo(target)) swipe.arrive(left = forward != rtl)
        }
        return ctrlR || ctrlTab || ctrlF
    }

    Scaffold(
        // From the title bar, which the text's handler below does not see: what that left comes up here
        Modifier.onKeyEvent { desktopShortcutTaken(it) || ctrlKeyTaken(it) },
        topBar = {
            BoxWithConstraints {
                // Back, the title and each button at 48 dp, and the bar's 4 dp at each end: without that room the title
                // bar squeezes Back and the title under 48 dp, so Connect gives way to the menu's Reconnect
                val buttons = 4 + (if (commandsShown) 1 else 0)
                val connectShown = connectWanted && maxWidth >= 4.dp + 48.dp * (2 + buttons) + 4.dp
                MudletTopBar(name, onBack, titleContent = {
                    FeatureCallout(
                        Feature.GAME_SWITCHING,
                        wanted = games.size > 1 && !dialogShown,
                        title = stringResource(R.string.callout_switch_games_title),
                        // TalkBack takes the swipe for itself: its players switch with the title's actions
                        body = stringResource(if (Announcer.touchExploration) R.string.callout_switch_games_talkback else R.string.callout_switch_games),
                    ) {
                        GameTitle(
                            name,
                            state,
                            index,
                            games.size,
                            othersUnread = games.sumOf { if (it === c) 0L else it.unread },
                            othersAttention = games.any { it !== c && it.attention },
                            onShowGames = {
                                FeatureCallouts.dismiss(context, Feature.GAME_SWITCHING)
                                gamesOpen = true
                            },
                            onReconnect = onReconnect,
                            onDisconnect = onDisconnect,
                            previous = previous,
                            next = next,
                            onSwitch = ::switchTo,
                            swipe = swipe,
                            scriptsStopped = c.scriptsStopped,
                            stateShown = !connectShown,
                        )
                    }
                }) {
                    if (connectShown) {
                        HoverTip(stringResource(R.string.connection_connect_to, reconnectName)) { FilledTonalIconButton(::reconnect) { Icon(painterResource(R.drawable.ic_link), it) } }
                    }
                    ScriptCommandsButton()
                    HoverTip(stringResource(R.string.scripts_open, c.name)) {
                        IconButton(onOpenScripts, Modifier.tourTarget(TourTarget.SCRIPTS)) { Icon(painterResource(R.drawable.ic_auto_fix_high), it) }
                    }
                    MapButton(mapOpen || mapBeside) { onMapButton() }
                    GameMenuButton(
                        c.name,
                        name,
                        reconnectName,
                        connecting = state is ConnectionState.Connecting,
                        onReconnect = onReconnect,
                        onDisconnect = onDisconnect,
                        onSearch = { searching = true },
                        onOpenPackages = onOpenPackages,
                        onOpenSettings = onOpenSettings,
                        onOpenAbout = onOpenAbout,
                        modifier = Modifier.tourTarget(TourTarget.SETTINGS),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().onSizeChanged { screen = it }.padding(padding).consumeWindowInsets(padding).imePadding().onGloballyPositioned {
                columnTop = it.positionInWindow().y.roundToInt()
                columnBottom = columnTop + it.size.height
            }.onPreviewKeyEvent { event ->
                // First, as desktop's beats the profile-switching shortcuts and a key binding on the same key
                if (!mapOpen && HardwareKeys.caretKeyMatches(c.setting(Settings.caretKey), qtKey(event.nativeKeyEvent))) {
                    if (event.type == KeyEventType.KeyDown) if (caret) leaveCaret("") else caret = true
                    return@onPreviewKeyEvent true
                }
                if (desktopShortcutTaken(event)) return@onPreviewKeyEvent true
                // A binding comes next, as desktop's command line claims a bound profile-switching shortcut
                // The caret's keys are its own; one that types goes to the input line on the desktop, whose bindings run
                val typesFromCaret = caret && HardwareKeys.typesFromCaret(event.nativeKeyEvent.metaState, event.nativeKeyEvent.unicodeChar)
                if ((!caret || typesFromCaret || event.type == KeyEventType.KeyUp) && sentToKeyBindings(event, c.windows, boundKeysDown)) {
                    if (typesFromCaret && event.type == KeyEventType.KeyDown) leaveCaret("")
                    return@onPreviewKeyEvent true
                }
                ctrlKeyTaken(event)
            },
        ) {
            val fold = tabletopFold()
            val textAndInput = fold?.textAndInputHeight(columnTop, columnBottom, inputHeight, underInputHeight)
            val density = LocalDensity.current
            val padShown = movementPadShown(hidden, screen)
            val padDesign = Settings.movementPadDesign.value
            // Only the Thumb pad folds; another design shows whole, and the Thumb pad is folded again on a switch back
            val padFoldedAway = padFolded && padDesign == Settings.MovementPadDesign.THUMB
            val padDrawn = padShown && !padFoldedAway
            // Under the input line as without the setting while the map is in front, whose own controls are at the
            // bottom, and on a half-open foldable, where the text is above the fold and the thumb below it
            val padOverText = padDrawn && Settings.movementPadOverText.value && !mapOpen && fold == null
            val upper = if (textAndInput == null) Modifier.weight(1f) else Modifier.height(with(density) { textAndInput.toDp() })
            Column(upper.fillMaxWidth().graphicsLayer { translationX = swipe.offset * size.width }) {
                ConnectionBanner(state, name, onReconnect = onReconnect, onStop = if (c.name.isNotEmpty()) ::disconnect else null, Modifier.fillMaxWidth())
                if (searching) {
                    fun closeSearch() {
                        searching = false
                        search.queryChanged("")
                    }
                    ConsoleSearchBar(
                        search,
                        c.lines,
                        c.linesAdded,
                        ::closeSearch,
                        Modifier.fillMaxWidth(),
                        // The focus goes on to where keys type, as desktop's find bar gives it to its console
                        onEscape = {
                            closeSearch()
                            c.windows.focusInputLine()
                        },
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { consoleInText.text = it }) {
                    val textSizeSp = Settings.textSize.value
                    val font = ConsoleFonts.current
                    val colors = ConsoleColors.of(c.status["consoleColors"])
                    // One map on the screen: none behind the text while it is beside it
                    val behind = Settings.mapBehindText.value && !mapBeside
                    var backProgress by remember { mutableFloatStateOf(0f) }
                    val textBehind = if (mapOpen && behind) textBehindMap(c.appMap, colors) else null
                    // Under the map in front: faint with the setting, or drawn on for a predictive back gesture to show,
                    // but neither read by TalkBack nor reached by a hardware keyboard's focus
                    val covered = if (!mapOpen) Modifier else Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false }
                    val faint = if (textBehind == null) {
                        Modifier
                    } else {
                        Modifier.background(textBehind.ground).graphicsLayer { alpha = textBehind.alpha().let { it + (1f - it) * backProgress } }
                    }
                    // One map on the screen: none behind the text or in its corner while a script's mapper window is
                    // drawn, nor drawn there while the map is in front or beside the text
                    val inCorner = !behind && !mapOpen && !mapBeside && Settings.mapInCorner.value && c.appMap.map?.bitmap != null
                    val mapCorner: (@Composable (MapCorner, PxRect, Modifier) -> Unit)? = if (inCorner) {
                        { place, console, modifier -> AppMapCorner(place, console, onOpen = { onMapOpen(true) }, onHide = ::hideMapInCorner, modifier) }
                    } else {
                        null
                    }
                    ScriptWindowsArea(textSizeSp, font, Modifier.fillMaxSize().then(covered).then(faint), mapCorner) { consoleModifier, mapperDrawn ->
                        Console(
                            c.lines,
                            c.tail,
                            c.linesAdded,
                            textSizeSp = textSizeSp,
                            font = font,
                            colors = colors,
                            onTextSize = Settings.textSize::set,
                            onScreenSize = EngineClient::setGameConsoleSize,
                            onToCommandLine = { picked = it },
                            consoleModifier.onGloballyPositioned { consoleInText.console = it }.tourTarget(TourTarget.CONSOLE),
                            links = c.links,
                            onMakeTrigger = onMakeTrigger,
                            searchQuery = if (searching) search.query else "",
                            searchFound = search.found.takeIf { searching },
                            blinkText = c.setting(Settings.blinkText),
                            timeStamps = c.timeStampsShown,
                            behindText = { if (!mapperDrawn) BackgroundMap(colors, behind, inFront = mapOpen) },
                            caret = caret,
                            onCaretLeft = ::leaveCaret,
                            obscured = mapOpen,
                            copy = consoleCopy,
                            jumpClearOf = if (padOverText) consoleInText.padInConsole else null,
                        )
                    }
                    if (mapOpen) {
                        FullScreenMap(
                            onClose = { onMapOpen(false) },
                            textBehind = textBehind != null,
                            onBackProgress = { backProgress = it },
                            Modifier.fillMaxSize(),
                        )
                    }
                    if (padOverText) {
                        // Over the console alone: the script's bars, borders and window switcher round it stay in reach
                        val inset = with(density) {
                            fun gap(px: Float) = px.coerceAtLeast(0f).toDp() + PAD_OVER_TEXT_MARGIN
                            Modifier.absolutePadding(
                                left = gap(consoleInText.gaps.left),
                                top = gap(consoleInText.gaps.top),
                                right = gap(consoleInText.gaps.right),
                                bottom = gap(consoleInText.gaps.bottom),
                            )
                        }
                        PadOverTextArea(padMover, Modifier.matchParentSize().then(inset)) {
                            pad(Modifier.onSizeChanged { padMover.pad = it }.onGloballyPositioned { consoleInText.pad = it }, padMover)
                        }
                    }
                    // The map in front and the map beside the text show the download in their own bar
                    Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!mapOpen && !mapBeside) MapAutoDownloadNotice()
                        SnackbarHost(snackbars)
                    }
                }
                if (fold != null && textAndInput != null) Spacer(Modifier.height(with(density) { (fold.bottom - fold.top).toDp() }))
                InputLine(
                    hiddenInput = hidden,
                    history = c.history,
                    commandLine = c.commandLine,
                    onCommandLineShown = c::commandLineShown,
                    onSend = { line -> c.sendCommand(line).also { if (it) suggestions.sent(line) } },
                    onSendHidden = { secret -> c.sendHidden(secret).also { if (it) suggestions.sentHidden() } },
                    onDismissHidden = c::dismissHidden,
                    onComplete = c::complete,
                    modifier = Modifier.fillMaxWidth().onSizeChanged { inputHeight = it.height }.padding(start = 8.dp).tourTarget(TourTarget.INPUT_LINE),
                    suggestions = suggestions.answer,
                    onInputChanged = suggestions::inputChanged,
                    picked = picked,
                    onPickedShown = { picked = null },
                    takeFocus = c.windows.focusInput,
                    onFocusTaken = c.windows::inputFocusTaken,
                    mapInFront = mapOpen,
                    focusOnStart = switched,
                    clearAfterSend = c.setting(Settings.clearInputAfterSend),
                    highlightHistory = c.setting(Settings.highlightHistory),
                    onHistory = { historyOpen = true },
                    // A remote reads the text in the caret's mode, the one way it has to reach a line
                    onRemoteUp = { (!mapOpen && (c.lines.isNotEmpty() || c.tail != null)).also { if (it) caret = true } },
                    typed = typedInCaret,
                    onTypedShown = { typedInCaret = null },
                    onCopyConsole = { consoleCopy.copySelection() },
                    escape = escape,
                    onEscaped = onEscaped,
                )
            }
            Column(Modifier.fillMaxWidth().onSizeChanged { underInputHeight = it.height }) {
                if (c.replay.playing) {
                    ReplayBar(c.replay, onPaused = c::setReplayPaused, onFaster = c::changeReplaySpeed, onStop = c::stopReplay, Modifier.fillMaxWidth())
                }
                QuickBar(if (hidden) emptyList() else suggestions.pinned, onSend = ::sendNow, Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    if (padShown && padFoldedAway) {
                        HoverTip(stringResource(R.string.movement_pad_unfold)) { IconButton({ padFolded = false }) { Icon(painterResource(R.drawable.ic_directions_walk), it) } }
                    }
                    val sounds = c.sounds
                    if (sounds.played || sounds.scriptsMuted || sounds.gameMuted) {
                        SoundButton(sounds.scriptsMuted && sounds.gameMuted, onToggle = { c.toggleAllSoundsMuted() })
                    }
                }
                if (padDrawn && !padOverText) pad(Modifier.fillMaxWidth().padding(horizontal = 8.dp), null)
            }
            if (padDrawn && padDesign == Settings.MovementPadDesign.EXITS) {
                DisposableEffect(c) {
                    c.playerExits.watch(true)
                    onDispose { c.playerExits.watch(false) }
                }
            }
        }
    }
    if (historyOpen && !hidden) {
        HistorySheet(suggestions, onPick = { picked = it }, onSend = ::sendNow, onDismiss = { historyOpen = false })
    }
    if (gamesOpen) {
        GameSheet(
            c,
            name,
            games,
            canReconnect,
            onReconnect = ::reconnect,
            onDisconnect = ::disconnect,
            onSwitch = {
                // First: this game's screen is saved as it leaves the front, and an open sheet would show again on its return
                gamesOpen = false
                switchTo(it)
            },
            onClose = ::close,
            onOpenAnother = onBack,
            onDismiss = { gamesOpen = false },
        )
    }
    LaunchedEffect(c.replayRefusal) {
        val reason = c.replayRefusal ?: return@LaunchedEffect
        c.replayRefusalShown()
        // Launched apart, as replayRefusalShown ends this effect
        scope.launch { snackbars.showSnackbar(resources.getString(R.string.game_play_replay_refused, reason), withDismissAction = true) }
    }
    LaunchedEffect(c.secureOfferRefusal) {
        val reason = c.secureOfferRefusal ?: return@LaunchedEffect
        c.secureOfferRefusalShown()
        // Launched apart, as secureOfferRefusalShown ends this effect
        scope.launch { snackbars.showSnackbar(resources.getString(R.string.secure_offer_refused, reason), withDismissAction = true) }
    }
    if (secureOfferShown) {
        fun answer(accept: Boolean) {
            if (!c.answerSecureOffer(accept)) {
                scope.launch { snackbars.showSnackbar(resources.getString(R.string.secure_offer_refused, resources.getString(R.string.profiles_error_not_attached)), withDismissAction = true) }
            }
        }
        // Back is "not now": desktop has only Yes and No, and No turns the offer off for good
        AlertDialog(
            onDismissRequest = c::putOffSecureOffer,
            confirmButton = { TextButton({ answer(true) }) { Text(stringResource(R.string.secure_offer_accept)) } },
            dismissButton = { TextButton({ answer(false) }) { Text(stringResource(R.string.secure_offer_decline)) } },
            title = { Text(stringResource(R.string.secure_offer_title)) },
            text = { Text(stringResource(R.string.secure_offer_text)) },
        )
    }
    val refused = c.refusedCertificate
    if (refused != null && refusedShown) {
        RefusedCertificateDialog(
            refused,
            onAccept = {
                if (c.acceptRefusedCertificate()) {
                    reconnect()
                } else {
                    scope.launch { snackbars.showSnackbar(resources.getString(R.string.certificate_not_accepted, resources.getString(R.string.profiles_error_not_attached)), withDismissAction = true) }
                }
            },
            onOpenSettings = {
                c.putOffRefusedCertificate()
                onOpenSettings()
            },
            onDismiss = c::putOffRefusedCertificate,
        )
    }
}

// Desktop shows these facts only in the profile's preferences; the app asks as the connection ends, and the choice is
// still the game's settings, so it is remembered and can be undone where desktop keeps it
@Composable
private fun RefusedCertificateDialog(certificate: RefusedCertificate, onAccept: () -> Unit, onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            if (certificate.others) {
                TextButton(onOpenSettings) { Text(stringResource(R.string.certificate_open_settings)) }
            } else {
                TextButton(onAccept) { Text(stringResource(R.string.certificate_accept)) }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.certificate_cancel)) } },
        title = { Text(stringResource(R.string.certificate_refused_title)) },
        text = {
            val gap = Modifier.padding(top = 8.dp)
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.certificate_refused_text))
                CertificateFacts(certificate)
                if (certificate.others) {
                    Text(stringResource(R.string.certificate_only_ignore_all), gap)
                } else {
                    if (certificate.expired) Text(stringResource(R.string.certificate_turns_on, stringResource(R.string.settings_accept_expired_certificate)), gap)
                    if (certificate.selfSigned) Text(stringResource(R.string.certificate_turns_on, stringResource(R.string.settings_accept_self_signed_certificate)), gap)
                    Text(stringResource(R.string.certificate_risk), gap)
                }
            }
        },
    )
}

/**
 * Whether [event] is for a key binding of the profile, which is then pressed: a key down whose Qt key the bindings
 * take, outside a script's text box, and the up of a key whose down was, so the focused field types neither half.
 * [down] holds the Android key codes whose down went to the bindings.
 */
private fun sentToKeyBindings(event: KeyEvent, windows: ScriptWindowsClient, down: MutableSet<Int>): Boolean {
    val native = event.nativeKeyEvent
    if (event.type == KeyEventType.KeyUp) return down.remove(native.keyCode)
    if (event.type != KeyEventType.KeyDown || windows.focusedTextBox != null) return false
    val key = qtKey(native) ?: return false
    if (key !in windows.keyBindings) return false
    // Negative for a dead key, which types nothing yet
    val typed = native.unicodeChar
    // Unsent, as with no link to the engine, the key types as any other
    if (!windows.pressKey(key, if (typed > 0) String(Character.toChars(typed)) else "")) return false
    down += native.keyCode
    return true
}

// Longer than one message takes to follow another
private const val BETWEEN_MESSAGES_MS = 500L

// Round the pad over the text, from the text area's edges
private val PAD_OVER_TEXT_MARGIN = 8.dp

/** [native] as Qt names it, as the key bindings do; null for a remote's D-pad, which moves the focus. */
private fun qtKey(native: android.view.KeyEvent): KeyBinding? = if (fromRemote(native)) null else HardwareKeys.of(native.keyCode, native.metaState, native.getUnicodeChar(native.metaState and android.view.KeyEvent.META_SHIFT_MASK))

/** Whether [native] is a D-pad key of a TV remote or a game controller ([HardwareKeys.fromRemote]). */
internal fun fromRemote(native: android.view.KeyEvent): Boolean {
    // The virtual keyboard, as keys made up in code come from, is alphabetic, whether or not its device can be looked up
    val keyboardType = if (native.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD) InputDevice.KEYBOARD_TYPE_ALPHABETIC else native.device?.keyboardType ?: InputDevice.KEYBOARD_TYPE_NONE
    return HardwareKeys.fromRemote(native.keyCode, native.source, keyboardType)
}
