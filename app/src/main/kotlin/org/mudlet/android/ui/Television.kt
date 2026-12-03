package org.mudlet.android.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Whether the app is on a TV, Android TV or Google TV, as the system's UI mode says. */
val Configuration.television: Boolean get() = uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

/** What a text field takes from [keyboardOnCentre]: its [modifier] (after the field's own) and its [readOnly]. */
class KeyboardOnCentre(val modifier: Modifier, val readOnly: Boolean)

/**
 * On a TV a text field brings the keyboard up on the remote's centre, TalkBack's click or a pointer's tap, not as the
 * focus comes to it: the keyboard covers much of the screen and takes the remote's D-pad while it shows, so each field
 * the D-pad passed through would hold it there until Back. Elsewhere it changes nothing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun keyboardOnCentre(): KeyboardOnCentre {
    if (!LocalConfiguration.current.television) return KeyboardOnCentre(Modifier, readOnly = false)
    var asked by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboardShows = WindowInsets.isImeVisible
    // A value-based field ignores KeyboardOptions.showKeyboardOnFocus and starts its input session, which brings the
    // keyboard up, as the focus comes to it if it is writeable: only readOnly keeps the session and keyboard away.
    // Once the keyboard is gone, as after Back, it is readOnly again, so the D-pad does not go by the hidden keyboard
    LaunchedEffect(asked, keyboardShows) {
        when {
            !asked -> shown = false
            keyboardShows -> shown = true
            shown -> asked = false
        }
    }
    val modifier = Modifier.focusRequester(focus).onFocusChanged {
        focused = it.isFocused
        if (!focused) asked = false
    }.onPreviewKeyEvent {
        (!asked && it.key == Key.DirectionCenter && it.type == KeyEventType.KeyDown).also { centre -> if (centre) asked = true }
    }.pointerInput(Unit) {
        // Seen before the field's own tap, which does not bring a readOnly field's keyboard up, and left to it
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (waitForUpOrCancellation(PointerEventPass.Initial) != null) asked = true
        }
    }.semantics {
        // The field's own click does not bring a readOnly field's keyboard up
        onClick {
            if (focused) asked = true else focus.requestFocus()
            true
        }
    }
    return KeyboardOnCentre(modifier, readOnly = !asked)
}

private val TV_SIDE = 48.dp
private val TV_EDGE = 27.dp

/** The margins Android's TV guidelines keep clear at the screen's edges, which a TV may crop (overscan). */
private val TV_OVERSCAN = PaddingValues(horizontal = TV_SIDE, vertical = TV_EDGE)

/** [content] inside [TV_OVERSCAN] on a TV, with the margins in the theme's background; elsewhere [content] alone. */
@Composable
fun OverscanSafe(content: @Composable () -> Unit) {
    if (!LocalConfiguration.current.television) return content()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(TV_OVERSCAN)) { content() }
}

/**
 * [TV_OVERSCAN] on a TV, nothing elsewhere: for a sheet's or a tall dialog's content, as each is a window of its own
 * that [OverscanSafe] does not reach.
 */
@Composable
fun overscanInsets(): WindowInsets = if (LocalConfiguration.current.television) WindowInsets(TV_SIDE, TV_EDGE, TV_SIDE, TV_EDGE) else WindowInsets(0)

/** A ModalBottomSheet's content insets, Material's own (the safe area above and below) with [overscanInsets]. */
@Composable
fun sheetInsets(): WindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical).union(overscanInsets())
