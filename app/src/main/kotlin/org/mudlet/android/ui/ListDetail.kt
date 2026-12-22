package org.mudlet.android.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.mudlet.android.ui.theme.MudletMotion

// Material's expanded window size class starts here
private val EXPANDED_WIDTH = 840.dp

/** Whether this is a detail shown beside its list, whose top bar closes it rather than going back. */
val LocalInDetailPane = staticCompositionLocalOf { false }

private val LIST_PANE_WIDTH = 360.dp

private const val LIST = "list"

// How far the detail beside the list shrinks as a back gesture goes, before it closes
private const val BACK_SHRINK = 0.1f

/**
 * The width there is, in dp of the density now. BoxWithConstraints works its own out once for the pixels it is given, and
 * keeps it when the density alone changes, as with the system's display size, which the Activity takes in place.
 */
internal val BoxWithConstraintsScope.widthNow: Dp @Composable get() = with(LocalDensity.current) { constraints.maxWidth.toDp() }

/**
 * A list and the [detail] of one of its items. Where the screen is expanded they are side by side, with [empty] in the
 * detail's place until an item is picked, and Back (the predictive gesture too, as the detail shrinks with it) closes
 * the detail. Narrower, the list is alone and an item's detail is a screen of its own: [list] is told which it is, so
 * that picking an item opens the detail where it goes. A detail open beside the list fills the screen in its place when
 * the screen gets narrower, as a foldable folding or a window resized, Back closing it, and goes back beside the list
 * when it widens again, what was typed in it kept either way, as the list keeps its own state, such as how far it is
 * scrolled. A detail that comes while the screen is narrow, never shown beside the list, goes to [onNarrowed] to open
 * as a screen of its own. [detail] must be a key a Bundle can hold. With no [empty], the list has the whole screen until
 * an item is picked.
 */
@Composable
fun <K : Any> ListDetail(
    detail: K?,
    onCloseDetail: () -> Unit,
    onNarrowed: (K) -> Unit,
    list: @Composable (twoPane: Boolean) -> Unit,
    detailContent: @Composable (K) -> Unit,
    empty: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val listState = rememberSaveableStateHolder()
    val states = rememberSaveableStateHolder()
    val currentList by rememberUpdatedState(list)
    val currentDetail by rememberUpdatedState(detailContent)
    // Movable, as a SaveableStateHolder alone restores in the new place before the old one gives its state up, in the same frame
    val listPane = remember { movableContentOf { twoPane: Boolean -> listState.SaveableStateProvider(LIST) { currentList(twoPane) } } }
    val detailPane = remember { movableContentOf { key: K -> states.SaveableStateProvider(key) { currentDetail(key) } } }
    var last by remember { mutableStateOf(detail) }
    // The detail last shown beside the list, which stays in place when the screen narrows
    var beside by rememberSaveable { mutableStateOf<K?>(null) }
    LaunchedEffect(detail) {
        // Only when the detail changes, not when another screen is opened over this one: back, the detail is as it was
        last?.takeIf { it != detail }?.let(states::removeState)
        last = detail
        if (detail == null) beside = null
    }
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = detail != null) { events ->
        try {
            events.collect { backProgress = it.progress }
            onCloseDetail()
        } finally {
            backProgress = 0f
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (widthNow < EXPANDED_WIDTH) {
            if (detail != null && detail != beside) LaunchedEffect(detail) { onNarrowed(detail) }
            if (detail != null && detail == beside) detailPane(detail) else listPane(false)
        } else if (detail == null && empty == null) {
            listPane(true)
        } else {
            SideEffect { beside = detail }
            Row(Modifier.fillMaxSize()) {
                // Each pane keeps the system bars' insets of its own side only
                Box(Modifier.width(LIST_PANE_WIDTH).fillMaxHeight().consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End))) {
                    listPane(true)
                }
                VerticalDivider()
                val shrink = 1f - backProgress * BACK_SHRINK
                Box(
                    Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                        .graphicsLayer {
                            scaleX = shrink
                            scaleY = shrink
                        },
                ) {
                    AnimatedContent(
                        detail,
                        transitionSpec = {
                            fadeIn(MudletMotion.effects()) + scaleIn(MudletMotion.spatial(), initialScale = 0.92f) togetherWith
                                fadeOut(MudletMotion.effects())
                        },
                    ) { shown ->
                        CompositionLocalProvider(LocalInDetailPane provides true) {
                            if (shown != null) detailPane(shown) else empty?.invoke()
                        }
                    }
                }
            }
        }
    }
}

/** What the detail's place beside the list shows until an item is picked. */
@Composable
fun DetailPlaceholder(text: String) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text,
                Modifier.padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
}
