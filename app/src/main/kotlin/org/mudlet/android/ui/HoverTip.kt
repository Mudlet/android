package org.mudlet.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.delay

// About as long as Qt waits before a tooltip
private const val HOVER_TIP_DELAY_MS = 700L

/**
 * [content], an icon-only button, with its [label] in a tooltip while a mouse or a trackpad rests on it, as desktop's
 * buttons name themselves. Touch and TalkBack are left as they are: the button already says its label, so the tooltip
 * is hidden from TalkBack. A press hides it until the pointer leaves. [modifier] is the button's place in its parent.
 */
@Composable
fun HoverTip(label: String, modifier: Modifier = Modifier, content: @Composable (label: String) -> Unit) {
    var hovered by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) {
        shown = false
        if (hovered) {
            delay(HOVER_TIP_DELAY_MS)
            shown = true
        }
    }
    val pointer = Modifier.pointerInput(Unit) {
        var pressed = false
        awaitPointerEventScope {
            while (true) {
                // Ahead of the button, which takes the press
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                if (change.type == PointerType.Touch) continue
                // Compose can send leaving as a Move outside the button, not an Exit (as on the emulators while the
                // tooltip shows), so the bounds decide
                val inside = change.position.x in 0f..size.width.toFloat() && change.position.y in 0f..size.height.toFloat()
                when (event.type) {
                    PointerEventType.Enter -> hovered = !pressed

                    PointerEventType.Move -> if (inside) {
                        hovered = !pressed
                    } else {
                        pressed = false
                        hovered = false
                    }

                    PointerEventType.Exit -> {
                        pressed = false
                        hovered = false
                    }

                    PointerEventType.Press -> {
                        pressed = true
                        hovered = false
                    }
                }
            }
        }
    }
    // Min constraints passed on, so a weight or a size given here is the button's
    Box(modifier.then(pointer), propagateMinConstraints = true) {
        content(label)
        if (shown) {
            Popup(popupPositionProvider = BelowOrAbove) {
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.inverseSurface,
                ) {
                    Text(
                        label,
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp).semantics { hideFromAccessibility() },
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

// Under the button, as Qt puts a tooltip, unless the window ends there
private object BelowOrAbove : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2)
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val below = anchorBounds.bottom
        val y = if (below + popupContentSize.height <= windowSize.height) below else (anchorBounds.top - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}
