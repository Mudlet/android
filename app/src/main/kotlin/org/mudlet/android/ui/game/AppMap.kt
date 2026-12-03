package org.mudlet.android.ui.game

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.mudlet.android.R
import org.mudlet.android.protocol.EngineMessage
import org.mudlet.android.protocol.MapBehindText
import org.mudlet.android.protocol.MapCorner
import org.mudlet.android.protocol.MapDownloadState
import org.mudlet.android.protocol.MapFit
import org.mudlet.android.protocol.MapPlacement
import org.mudlet.android.protocol.PxRect
import org.mudlet.android.protocol.RoomMatch
import org.mudlet.android.protocol.TextBehindMap
import org.mudlet.android.protocol.matchRange
import org.mudlet.android.protocol.roomAreas
import org.mudlet.android.ui.AppMapClient
import org.mudlet.android.ui.CONSOLE_BACKGROUND
import org.mudlet.android.ui.ConsoleColors
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.HoverTip
import org.mudlet.android.ui.MapRooms

// How much smaller the map in front is at the end of a back gesture
private const val BACK_SHRINK = 0.1f

// A result's row, room for its two lines, and the results' head, its close button's; they take at most this much of
// the room under the search, leaving some of the map to see where they are over
internal val RESULT_ROW = 56.dp
internal val RESULTS_HEAD = 48.dp
internal const val RESULTS_FRACTION = 0.75f

// An outlined field's padding on both sides of its label, and its trailing button
private val SEARCH_FIELD_CHROME = 16.dp + 48.dp + 16.dp

// The map's three buttons and the file menu's beside the search, each its 48 dp touch target
internal val MAP_BUTTON_SIZE = 48.dp
private val MAP_BUTTONS_WIDTH = MAP_BUTTON_SIZE * 4
private val SEARCH_ROW_PADDING = 8.dp

// The results are filtered by area once they are in at least this many
private const val FILTER_LEAST_AREAS = 3

// A window that is resized, and a keyboard that does not say where it is going, resize the map in many small steps:
// only where it comes to rest is drawn anew
private const val MAP_SIZE_SETTLE_MS = 200L

// How long the map in front takes the keyboard for gone as it opens: longer than the keyboard takes to go
private const val KEYBOARD_GOES_MS = 500L

// How long the full-screen map says the map loaded, once it is shown
private const val LOADED_SHOWN_MS = 5_000L

/**
 * The app's map behind the main console's text (docs/architecture.md, "The map behind the text"), filling the console
 * and following the player. The engine is asked for it at the console's size for as long as this is on the screen, drawn
 * or not, so the map in front has the engine's last frame to show the moment it opens ([FullScreenMap]), and with
 * [behind], the setting, that frame is cut out for it by then ([AppMapClient.cutOutAhead]). It is drawn with [behind]
 * while the map is not [inFront] ([FaintMap]).
 */
@Composable
internal fun BoxScope.BackgroundMap(colors: ConsoleColors, behind: Boolean, inFront: Boolean) {
    DisposableEffect(behind) {
        AppMapClient.cutOutAhead = behind
        onDispose { AppMapClient.cutOutAhead = false }
    }
    MapBox(Modifier.matchParentSize()) { size ->
        AskForMap(AppMapClient.Owner.BACKGROUND, size)
        if (behind && !inFront) FaintMap(colors, size)
    }
}

/**
 * The frame of the app's map behind the console's text, laid out as the engine will draw the map for [box] ([MapFit]):
 * as strong as keeps text in [colors] readable over the colours of its frame ([MapBehindText]), easing up to a stronger
 * frame's, and none where even the console's own background leaves the text too faint. It takes no touches, which go to
 * the console's text, and TalkBack does not read it, as the map in front is there to be read.
 */
@Composable
private fun FaintMap(colors: ConsoleColors, box: IntSize) {
    val foreground = colors.foreground.toArgb() and 0xFFFFFF
    val background = colors.background.toArgb() and 0xFFFFFF
    // Over a map of any colour: before a frame has come, and so that colours which leave the map no room draw none
    val anyMap = remember(colors) { MapBehindText.alpha(foreground, background) }
    if (anyMap <= 0f) return
    val appMap = EngineClient.front.appMap
    val tones = appMap.tones
    val target = remember(colors, tones) { if (tones == null) anyMap else MapBehindText.alpha(foreground, background, tones) }
    val alpha = remember { Animatable(target) }
    // Fainter at once, as easing down would leave the text too faint over the new frame for a moment; the draw takes the
    // lower too, as the effect snaps only after the new frame's first draw
    LaunchedEffect(target) { if (target < alpha.value) alpha.snapTo(target) else alpha.animateTo(target) }
    val map = appMap.map
    // Clipped, as a frame drawn for a larger box is larger than this one
    Canvas(Modifier.fillMaxSize().clipToBounds().clearAndSetSemantics {}) {
        val drawn = map ?: return@Canvas
        val frame = drawn.bitmap ?: return@Canvas
        val fit = MapFit(drawn.w, drawn.h, PxRect(0f, 0f, box.width.toFloat(), box.height.toFloat()), asRedrawn = true)
        drawFrame(frame, fit, minOf(alpha.value, target))
    }
}

/** How the console shows behind the map in front: drawn at [alpha] over [ground]. */
internal class TextBehind(val ground: Color, val alpha: () -> Float)

/**
 * How the main console shows behind the app's map in front (docs/architecture.md, "The map behind the text"): as
 * strongly as keeps the map's rooms and exits at 3:1 against text in [colors] ([TextBehindMap]), over the map's own
 * background colour, which [FullScreenMap] cuts out of its frame. From the first, that strongly, where the frame was cut
 * out ahead ([BackgroundMap]); then easing up to a frame that allows more, at once down to one that allows less, and
 * none before a cut-out frame has come.
 */
@Composable
internal fun textBehindMap(appMap: AppMapClient, colors: ConsoleColors): TextBehind {
    val foreground = colors.foreground.toArgb() and 0xFFFFFF
    val background = colors.background.toArgb() and 0xFFFFFF
    val ground = appMap.overText?.ground
    val target = remember(colors, ground) { TextBehindMap.alpha(ground, foreground, background, CONSOLE_BACKGROUND.toArgb() and 0xFFFFFF) }
    val alpha = remember { Animatable(target) }
    // As FaintMap's: fainter at once, and the draw takes the lower until the effect has snapped
    LaunchedEffect(target) { if (target < alpha.value) alpha.snapTo(target) else alpha.animateTo(target) }
    val under = ground?.background?.let { Color(0xFF shl 24 or it) } ?: colors.background
    return TextBehind(under) { minOf(alpha.value, target) }
}

/** The title bar's button that brings the map to the front, [open], and sends it back. */
@Composable
internal fun MapButton(open: Boolean, onOpen: (Boolean) -> Unit) {
    HoverTip(stringResource(R.string.app_map_show)) {
        IconToggleButton(open, onOpen) { Icon(painterResource(R.drawable.ic_map), it) }
    }
}

/**
 * The app's map small in the console's corner (docs/architecture.md, "The map in the corner"), where [corner] puts it
 * in [console]: the frame drawn for the map behind the text ([BackgroundMap]) cut down to it, as large as it is drawn
 * there, the player, whom it follows, in its middle ([MapFit.centred]), and beside it on request, as beside a script's
 * small mapper ([CornerMap]), its [MapPanel], without the switch to editing it and with a button that hides it, [onHide].
 * A tap on the map calls [onOpen], to bring the map to the front. One group for TalkBack where a script's mapper would
 * be read, the map, read as where the player is, before its panel; [modifier] goes on the group.
 */
@Composable
internal fun AppMapCorner(corner: MapCorner, console: PxRect, onOpen: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val appMap = EngineClient.front.appMap
    val map = appMap.map
    val frame = map?.bitmap
    val mapRect = corner.map.from(corner.bounds)
    val fit = remember(map?.w, map?.h, console, mapRect) { MapFit.centred(map?.w ?: 0, map?.h ?: 0, console, PxRect(0f, 0f, mapRect.w, mapRect.h)) }
    val view = appMap.mover.view
    val room = view?.rooms?.firstOrNull { it.id == view.player }?.name?.ifEmpty { null }
    val label = when {
        view == null -> stringResource(R.string.app_map_corner)
        room == null -> stringResource(R.string.app_map_corner_area, view.areaName)
        else -> stringResource(R.string.app_map_corner_room, view.areaName, room)
    }
    val openLabel = stringResource(R.string.app_map_corner_open)
    val group = Modifier.semantics {
        isTraversalGroup = true
        traversalIndex = WINDOWS_TRAVERSAL_INDEX
    }
    CornerMap(
        corner,
        density,
        modifier.then(group),
        map = { placedMap ->
            Canvas(
                placedMap.background(CONSOLE_BACKGROUND).border(1.dp, MaterialTheme.colorScheme.outline).clipToBounds()
                    .clearAndSetSemantics {
                        contentDescription = label
                        role = Role.Button
                        onClick(openLabel) {
                            onOpen()
                            true
                        }
                    }
                    .clickable(onClickLabel = openLabel, onClick = onOpen),
            ) {
                if (frame != null) drawFrame(frame, fit, shift = appMap.mover.shift)
            }
        },
        panel = { aligned ->
            MapPanel(appMap, frame, fit, map?.viewOnly ?: true, map != null, info = null, infoHeight = 0.dp, aligned, edit = false) {
                HoverTip(stringResource(R.string.app_map_corner_hide)) {
                    IconButton(onHide) { Icon(painterResource(R.drawable.ic_visibility_off), it) }
                }
            }
        },
    )
}

/**
 * The app's map in front, where [modifier] puts it: a search for rooms by name or number beside the map's buttons, its
 * results right under it ([RoomResults]), and the download of the map the game offers ([MapDownloadBar]), over the map
 * as [MapView] draws it, which a tap selects in and a double tap walks on, from the first with the frame the engine drew
 * last, laid out as it will draw the map for here ([MapFit]); with no map drawn, the offer is in its middle
 * ([MapOffer]), or in the bar while a search's results or a refusal would be where it is. Back closes the results, then
 * the room picked, then calls [onClose], after the map shrinks with a predictive back gesture, whose progress goes to
 * [onBackProgress]. It takes the touches on what is under it. With [textBehind] the map is drawn with its background cut
 * out ([AppMapClient.overText]), for the console's text to show through faintly ([textBehindMap]); otherwise it covers
 * what is under it. [besideText], the map beside the text ([MapBesideText]), leaves the last Back to the game screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FullScreenMap(onClose: () -> Unit, textBehind: Boolean, onBackProgress: (Float) -> Unit, modifier: Modifier = Modifier, besideText: Boolean = false) {
    // How far a predictive back gesture has gone: the map shrinks with it, and closes when it is let go
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = !besideText) { gesture ->
        try {
            gesture.collect {
                backProgress = it.progress
                onBackProgress(it.progress)
            }
            onClose()
        } finally {
            backProgress = 0f
            onBackProgress(0f)
        }
    }
    // Its results are of this time the map was in front
    val appMap = EngineClient.front.appMap
    DisposableEffect(appMap) { onDispose { appMap.rooms.closeSearch() } }
    // Before AskForMap below asks for the frame, which is cut out as it is decoded
    DisposableEffect(textBehind) {
        AppMapClient.textBehind = textBehind
        onDispose { AppMapClient.textBehind = false }
    }
    val shrunk = Modifier.graphicsLayer {
        val scale = 1f - backProgress * BACK_SHRINK
        scaleX = scale
        scaleY = scale
    }
    BoxWithConstraints(modifier.then(shrunk).then(if (textBehind) Modifier else Modifier.background(CONSOLE_BACKGROUND))) {
        // Touches between its controls stay off what it covers; under them, so they still take theirs
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        // While the search is edited its last results are not shown: they are of the text before, and they would sit
        // where the keyboard leaves the map no room
        var editing by remember { mutableStateOf(false) }
        val search = appMap.rooms.search
        val resultsShown = search != null && !editing
        // Registered after the map's own, so each takes Back first while it is shown
        BackHandler(appMap.rooms.room != null) { appMap.rooms.close() }
        BackHandler(resultsShown) { appMap.rooms.closeSearch() }
        // Where the field beside the buttons would be too narrow for its label, as in a long translation or a large
        // font, they go under it. The field stays where it is in either, or it would lose its text
        val beside = maxWidth - SEARCH_ROW_PADDING * 2 - MAP_BUTTONS_WIDTH >= searchFieldLeast()
        // Under the field with the keyboard up they would leave the map less than its 48 dp, and the map's touch
        // target, grown to that, would cover them. Still composed, as the file menu's pickers answer into it
        val buttonsAway = !beside && WindowInsets.isImeVisible
        Column(Modifier.matchParentSize()) {
            val map = appMap.map
            val drawn = map != null
            val viewOnly = map?.viewOnly ?: true
            // As the map comes to the front the input line lets its keyboard go (InputLine), which the keyboard says only
            // some frames on: the map would be laid out, and asked for, above the keyboard first. Beside the text the keyboard stays
            val keyboardGoes by produceState(!besideText) {
                delay(KEYBOARD_GOES_MS)
                value = false
            }
            // The buttons are beside the search, not over the map, where they would hide the room's name the engine
            // draws along its top
            Box(Modifier.fillMaxWidth().background(CONSOLE_BACKGROUND).padding(horizontal = SEARCH_ROW_PADDING, vertical = 4.dp)) {
                val buttons = @Composable {
                    // They zoom about the frame's middle, wherever it is drawn
                    val frameOnly = remember(map?.w, map?.h) { MapFit(map?.w ?: 0, map?.h ?: 0, PxRect(0f, 0f, 0f, 0f)) }
                    MapButtons(appMap, map?.bitmap, frameOnly, viewOnly, drawn)
                    MapFileMenu()
                }
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoomSearchField(appMap.rooms, Modifier.weight(1f).onFocusChanged { editing = it.hasFocus })
                        if (beside) buttons()
                    }
                    if (!beside) Row(Modifier.unplacedIf(buttonsAway)) { buttons() }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.matchParentSize()) {
                    // In the map's middle with no map drawn, but not where it would share the map with the search's
                    // results or a refusal at its bottom: whichever is drawn over the other would take its touches and
                    // TalkBack. With a map drawn, none: the map is there
                    val offerInMap = !drawn && !resultsShown && appMap.refusal == null
                    MapDownloadBar(offerHere = !drawn && !offerInMap, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp))
                    MapFileBar(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp))
                    MapBox(Modifier.weight(1f).fillMaxWidth(), keyboardGoes, returning = if (buttonsAway) MAP_BUTTON_SIZE else 0.dp) { size ->
                        // The last frame drawn, whatever size it was asked at, as the engine takes touches at its points
                        val fit = remember(map?.w, map?.h, size) {
                            MapFit(map?.w ?: 0, map?.h ?: 0, PxRect(0f, 0f, size.width.toFloat(), size.height.toFloat()), asRedrawn = true)
                        }
                        AskForMap(AppMapClient.Owner.FULL_SCREEN, size)
                        MapView(
                            appMap,
                            (if (textBehind) appMap.overText?.frame else null) ?: map?.bitmap,
                            fit,
                            viewOnly,
                            drawn,
                            modifier = Modifier.fillMaxSize(),
                            info = map?.info,
                        )
                        if (offerInMap) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                MapOffer(Modifier.padding(16.dp))
                            }
                        }
                    }
                }
                // Right under the search, over the download bar and the map: at most most of the room under it, but at
                // least their head and a whole result. Where there is not that room, as in a short window, they wait
                // for it: squeezed, their close button and rows would be cut off
                if (search != null && resultsShown && maxHeight >= RESULTS_HEAD + RESULT_ROW) {
                    val results = maxOf(maxHeight * RESULTS_FRACTION, RESULTS_HEAD + RESULT_ROW)
                    RoomResults(appMap.rooms, search, Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 8.dp).heightIn(max = results))
                }
            }
        }
    }
}

// After the whole game screen, a traversal group of its own, and before the last announcement
private const val BESIDE_TRAVERSAL_INDEX = 1f

/**
 * The app's map beside the console's text on an expanded screen, as desktop Mudlet's mapper is docked beside the main
 * window's ([MapPlacement]): the map in front's search, buttons and map ([FullScreenMap]), clear of the system bars,
 * the display's cutout and the keyboard, and read by TalkBack after the game screen beside it.
 */
@Composable
internal fun MapBesideText(modifier: Modifier = Modifier) {
    val content = modifier.background(CONSOLE_BACKGROUND).semantics {
        isTraversalGroup = true
        traversalIndex = BESIDE_TRAVERSAL_INDEX
    }
    Box(content.windowInsetsPadding(WindowInsets.safeDrawing)) {
        FullScreenMap(onClose = {}, textBehind = false, onBackProgress = {}, Modifier.fillMaxSize(), besideText = true)
    }
}

// [owner] has the map until it leaves the screen, and asks for it at [size] of the screen, once that has held for a moment
@Composable
private fun AskForMap(owner: AppMapClient.Owner, size: IntSize) {
    val density = LocalDensity.current.density
    var asked by remember { mutableStateOf(false) }
    // From before it knows its size, so the engine is not asked for the map at another's size first
    DisposableEffect(owner) {
        AppMapClient.show(owner, null)
        onDispose { AppMapClient.hide(owner) }
    }
    LaunchedEffect(owner, size, density) {
        if (size == IntSize.Zero) return@LaunchedEffect
        // The first at once, so the map comes as soon as it can
        if (asked) delay(MAP_SIZE_SETTLE_MS)
        AppMapClient.show(owner, AppMapClient.Size.of(size.width, size.height, density))
        asked = true
    }
}

/**
 * A box for a map that ends above the keyboard: [content], each part of which fills it, is told the size the box has
 * once the keyboard is where it is going, or, with [keyboardGoes], gone, less [returning] when it goes, which what is
 * above it takes back then. A map laid out and asked for at that size stays still while the keyboard slides, and is
 * drawn anew once for it, not at each step. The content is composed as the box
 * is measured: it has the size for its first frame, and the box's size and the keyboard's are of the same frame.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapBox(modifier: Modifier, keyboardGoes: Boolean = false, returning: Dp = 0.dp, content: @Composable (IntSize) -> Unit) {
    // What the game screen's `imePadding` takes: its scaffold has taken its bars' part already
    val bars = WindowInsets.systemBars
    val keyboard = WindowInsets.ime.exclude(bars)
    val keyboardAtRest = WindowInsets.imeAnimationTarget.exclude(bars)
    SubcomposeLayout(modifier) { constraints ->
        val going = keyboardGoes || keyboardAtRest.getBottom(this) == 0
        val leaves = keyboard.getBottom(this) - (if (keyboardGoes) 0 else keyboardAtRest.getBottom(this)) - if (going) returning.roundToPx() else 0
        val atRest = IntSize(constraints.maxWidth, (constraints.maxHeight + leaves).coerceAtLeast(0))
        val placeables = subcompose(Unit) { content(atRest) }.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) { placeables.forEach { it.place(0, 0) } }
    }
}

/** Measured, and so still composed, but neither placed nor given room while [away]. */
private fun Modifier.unplacedIf(away: Boolean) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (away) layout(placeable.width, 0) {} else layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** The narrowest the room search's field shows its label whole in: the label's width, beside the field's padding and its button. */
@Composable
internal fun searchFieldLeast(): Dp {
    val label = stringResource(R.string.app_map_search)
    val style = MaterialTheme.typography.bodyLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(label, style, density) { with(density) { measurer.measure(label, style, maxLines = 1).size.width.toDp() } } + SEARCH_FIELD_CHROME
}

/** The room search's field: Enter, or its button, asks [rooms]' map for the rooms whose name holds the text, or whose number it is. */
@Composable
internal fun RoomSearchField(rooms: MapRooms, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    val attached = EngineClient.enginePid > 0
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    // The keyboard goes, so that the results have the room it took: on a small screen it leaves none. The field lets go
    // of the focus too, or the keyboard would come back for it when its input starts after this, as it can when the
    // search follows the first letters at once
    fun find() {
        if (text.isBlank()) return
        keyboard?.hide()
        focus.clearFocus()
        rooms.find(text.trim())
    }

    OutlinedTextField(
        text,
        { text = it },
        modifier,
        enabled = attached,
        singleLine = true,
        // One line each, or the field beside the map's buttons grows a line taller while it is empty, and the map shrinks
        label = { Text(stringResource(R.string.app_map_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = { Text(stringResource(R.string.app_map_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = {
            HoverTip(stringResource(R.string.app_map_search_go)) {
                IconButton(::find, enabled = attached && text.isNotBlank()) { Icon(painterResource(R.drawable.ic_search), it) }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { find() }),
    )
}

/**
 * The results of [rooms]' [search]: how many were found, read out as they come, and a filter by area where they are in
 * many; each a room's name, with what was searched for marked, over its area, number and how far it is, which a tap
 * centres the map on and shows ([MapRooms.showRoom]), keeping the search's text, beside a button that walks there.
 */
@Composable
internal fun RoomResults(rooms: MapRooms, search: MapRooms.RoomSearch, modifier: Modifier = Modifier) {
    val found = search.rooms
    val status = when {
        found == null -> stringResource(R.string.app_map_searching)
        found.isEmpty() -> stringResource(R.string.app_map_no_rooms, search.text)
        search.more -> stringResource(R.string.app_map_results_many, found.size)
        else -> pluralStringResource(R.plurals.app_map_results_count, found.size, found.size)
    }
    val areas = remember(found) { roomAreas(found.orEmpty(), FILTER_LEAST_AREAS) }
    var area by remember(search) { mutableStateOf<Int?>(null) }
    val shown = found.orEmpty().filter { room -> area.let { it == null || it == room.areaId } }
    Surface(modifier, shape = MaterialTheme.shapes.small, tonalElevation = 3.dp, shadowElevation = 3.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    status,
                    Modifier.weight(1f).padding(start = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall,
                )
                HoverTip(stringResource(R.string.app_map_results_close)) {
                    IconButton(rooms::closeSearch) { Icon(painterResource(R.drawable.ic_close), it) }
                }
            }
            if (search.more) {
                Text(
                    stringResource(R.string.app_map_more_rooms),
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (areas.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(area == null, { area = null }, { Text(stringResource(R.string.app_map_all_areas)) })
                    areas.forEach { each ->
                        FilterChip(area == each.id, { area = if (area == each.id) null else each.id }, { Text(each.name, maxLines = 1) })
                    }
                }
            }
            // Each search's and area's list from its top: kept, the list would hold on to the row the last one had first,
            // by its key, and leave the rows before it scrolled out of a short list
            key(search, area) {
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(shown, key = { it.id }) { room -> RoomResult(room, search.text, rooms) }
                }
            }
        }
    }
}

// One of the search's results: [room], with [text], what was searched for, marked in its name, shown on [rooms]' map
@Composable
private fun RoomResult(room: RoomMatch, text: String, rooms: MapRooms) {
    val mark = SpanStyle(background = MaterialTheme.colorScheme.tertiaryContainer, color = MaterialTheme.colorScheme.onTertiaryContainer)
    val name = remember(room.name, text, mark) {
        buildAnnotatedString {
            append(room.name)
            matchRange(room.name, text)?.let { addStyle(mark, it.first, it.last + 1) }
        }
    }
    val place = if (room.steps < 0) {
        stringResource(R.string.app_map_result_place, room.area, room.id)
    } else {
        stringResource(R.string.app_map_result_place_steps, room.area, room.id, roomDistance(room.steps))
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = RESULT_ROW).clickable(role = Role.Button) {
            rooms.showRoom(room.id)
            rooms.ask(room.id)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(start = 16.dp, top = 8.dp, bottom = 8.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            Text(place, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HoverTip(stringResource(R.string.app_map_walk_to, room.name)) {
            IconButton(
                {
                    if (rooms.walk(room.id)) rooms.closeSearch()
                },
                enabled = EngineClient.enginePid > 0 && room.steps > 0,
            ) { Icon(painterResource(R.drawable.ic_directions_walk), it) }
        }
    }
}

/**
 * The download of the map the game offers (docs/architecture.md, "Downloading the map"): while it runs, Mudlet's
 * progress and a Cancel button while it can be stopped; once it ended, how ([MapDownloadEnd]); and, where [offerHere],
 * the button that downloads the map, while the game offers one. Nothing while there is none of these.
 */
@Composable
private fun MapDownloadBar(offerHere: Boolean, modifier: Modifier = Modifier) {
    val download = EngineClient.front.appMap.download
    val end = EngineClient.front.appMap.downloadEnd
    val downloading = download.state == MapDownloadState.DOWNLOADING
    val offer = offerHere && download.offered && !downloading
    if (!downloading && end == null && !offer) return
    Surface(modifier, shape = MaterialTheme.shapes.small, tonalElevation = 3.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            if (downloading) {
                MapDownloadProgress(download)
            } else if (end != null) {
                MapDownloadEnd(end)
            }
            if (offer) {
                DownloadMapButton(download.host, Modifier.align(Alignment.End))
            }
        }
    }
}

// How far the download has got, in Mudlet's words, with Cancel while it can be stopped
@Composable
private fun MapDownloadProgress(download: EngineMessage.MapDownload) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            download.label.ifEmpty { stringResource(R.string.map_download_running, download.host) },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(EngineClient.front.appMap::cancelMapDownload, Modifier.heightIn(min = 48.dp), enabled = download.cancelable && EngineClient.enginePid > 0) {
            Text(stringResource(R.string.map_download_cancel))
        }
    }
    val description = stringResource(R.string.map_download_progress)
    // Mudlet guesses the size until the server says it, which the download can pass: then how far is not known
    val fraction = if (download.maximum > 0 && download.value <= download.maximum) download.value.toFloat() / download.maximum else null
    // Clear of Cancel above it by the 10dp Material's indicator reaches out above and below itself for TalkBack, which
    // would otherwise cover Cancel's touch target
    val bar = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp).semantics { contentDescription = description }
    if (fraction != null) LinearProgressIndicator(progress = { fraction }, bar) else LinearProgressIndicator(bar)
}

// How the last download ended, until dismissed, or a load for a moment once shown, as the map shows it too;
// AppMapClient tells TalkBack as it ends
@Composable
private fun MapDownloadEnd(end: EngineMessage.MapDownload) {
    val text = AppMapClient.endText(end, LocalResources.current) ?: return
    val appMap = EngineClient.front.appMap
    if (end.state == MapDownloadState.LOADED) {
        LaunchedEffect(end) {
            delay(LOADED_SHOWN_MS)
            appMap.dismissDownloadEnd(end)
        }
    }
    val failed = end.state == MapDownloadState.FAILED
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            Modifier.weight(1f),
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
        )
        HoverTip(stringResource(R.string.map_download_dismiss)) {
            IconButton({ appMap.dismissDownloadEnd(end) }) { Icon(painterResource(R.drawable.ic_close), it) }
        }
    }
}

// The button that downloads the map from [host], which the game offers
@Composable
private fun DownloadMapButton(host: String, modifier: Modifier = Modifier) {
    Button(EngineClient.front.appMap::downloadMap, modifier.heightIn(min = 48.dp), enabled = EngineClient.enginePid > 0 && !EngineClient.front.appMap.downloadAsked) {
        Text(stringResource(R.string.map_download, host))
    }
}

/**
 * With no map drawn: that there is none, and the map the game offers, if it offers one and none is downloading. It
 * scrolls where the map has not the room for it, as with a keyboard up, rather than cut its button off.
 */
@Composable
private fun MapOffer(modifier: Modifier = Modifier) {
    val download = EngineClient.front.appMap.download
    if (!download.offered || download.state == MapDownloadState.DOWNLOADING) return
    Surface(modifier, shape = MaterialTheme.shapes.medium, tonalElevation = 3.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.map_download_offered, download.host),
                Modifier.padding(bottom = 12.dp),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            DownloadMapButton(download.host)
        }
    }
}

/**
 * On the game screen, the download the app began by itself ([AppMapClient.autoNotice]; docs/architecture.md,
 * "Downloading the map"): that it runs, with Cancel while Mudlet can stop it, then how it ended, a load going by itself
 * once shown for a moment, as the map in front's bar has it. Not a live region: AppMapClient tells TalkBack, once.
 */
@Composable
internal fun MapAutoDownloadNotice(modifier: Modifier = Modifier) {
    val appMap = EngineClient.front.appMap
    if (!appMap.autoNotice) return
    val download = appMap.download
    val end = appMap.downloadEnd
    val refusal = appMap.autoRefusal
    val running = refusal == null && (download.state == MapDownloadState.DOWNLOADING || appMap.downloadAsked)
    val text = when {
        refusal != null -> stringResource(R.string.map_download_failed, refusal)
        running -> stringResource(R.string.map_auto_download_running, download.host)
        end != null -> AppMapClient.endText(end, LocalResources.current)
        else -> null
    } ?: return
    if (!running && end?.state == MapDownloadState.LOADED) {
        LaunchedEffect(end) {
            delay(LOADED_SHOWN_MS)
            appMap.dismissDownloadEnd(end)
        }
    }
    val cancel: (@Composable () -> Unit)? = if (running && download.cancelable && EngineClient.enginePid > 0) {
        {
            TextButton(appMap::cancelMapDownload, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor)) {
                Text(stringResource(R.string.map_download_cancel))
            }
        }
    } else {
        null
    }
    Snackbar(
        modifier.padding(8.dp),
        action = cancel,
        dismissAction = {
            HoverTip(stringResource(R.string.map_download_dismiss)) {
                IconButton(appMap::dismissAutoNotice) { Icon(painterResource(R.drawable.ic_close), it) }
            }
        },
    ) {
        Text(text)
    }
}
