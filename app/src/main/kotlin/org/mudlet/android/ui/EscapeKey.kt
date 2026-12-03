package org.mudlet.android.ui

import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.ModifierNodeElement
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Esc from a hardware keyboard, which goes back as Back does ([MainActivity]): what it closes first is whatever Back
 * would, but on a screen with an [EscapeEnd] it stops there instead of leaving the screen, and goes to the focused
 * field that [takesEscape], if any, in place of the screen's own end.
 */
internal object EscapeKey {
    private var end: OnBackPressedCallback? = null
    var taker: (() -> Unit)? = null
        private set

    fun press(dispatcher: OnBackPressedDispatcher) {
        val end = end
        end?.isEnabled = true
        try {
            dispatcher.onBackPressed()
        } finally {
            end?.isEnabled = false
        }
    }

    fun register(callback: OnBackPressedCallback) {
        end = callback
    }

    fun unregister(callback: OnBackPressedCallback) {
        if (end === callback) end = null
    }

    fun take(action: () -> Unit) {
        taker = action
    }

    fun release(action: () -> Unit) {
        if (taker === action) taker = null
    }
}

/**
 * Esc is [action]'s while this, or something in it, has the focus, once nothing open on the screen takes it first, as
 * desktop's focused widget gets the key. Back is not: a button's or a gesture's goes back as before.
 */
fun Modifier.takesEscape(action: () -> Unit): Modifier = this then TakesEscape(action)

private data class TakesEscape(val action: () -> Unit) : ModifierNodeElement<TakesEscapeNode>() {
    override fun create() = TakesEscapeNode(action)

    override fun update(node: TakesEscapeNode) {
        node.action = action
    }
}

private class TakesEscapeNode(var action: () -> Unit) :
    Modifier.Node(),
    FocusEventModifierNode {
    // One identity for EscapeKey to release, whatever the latest action is
    private val take = { action() }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus) EscapeKey.take(take) else EscapeKey.release(take)
    }

    override fun onDetach() = EscapeKey.release(take)
}

/**
 * Where Esc's way back ends on this screen: [onEscape] runs in place of leaving it, once nothing the screen has open
 * takes Back first, unless a focused field [takesEscape]. Back itself, from a button or a gesture, still leaves.
 * Composed before the screen's own back handlers, which Android then asks first.
 */
@Composable
fun EscapeEnd(onEscape: () -> Unit) {
    val latest by rememberUpdatedState(onEscape)
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return
    val owner = LocalLifecycleOwner.current
    val callback = remember {
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = EscapeKey.taker?.invoke() ?: latest()
        }
    }
    DisposableEffect(dispatcher, owner) {
        dispatcher.addCallback(owner, callback)
        EscapeKey.register(callback)
        onDispose {
            callback.remove()
            EscapeKey.unregister(callback)
        }
    }
}
