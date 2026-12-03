package org.mudlet.android.ui

import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Esc from a hardware keyboard, which goes back as Back does ([MainActivity]): what it closes first is
 * whatever Back would, but on a screen with an [EscapeEnd] it stops there instead of leaving the screen.
 */
internal object EscapeKey {
    private var end: OnBackPressedCallback? = null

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
}

/**
 * Where Esc's way back ends on this screen: [onEscape] runs in place of leaving it, once nothing the screen has open
 * takes Back first. Back itself, from a button or a gesture, still leaves. Composed before the screen's own back
 * handlers, which Android then asks first.
 */
@Composable
fun EscapeEnd(onEscape: () -> Unit) {
    val latest by rememberUpdatedState(onEscape)
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return
    val owner = LocalLifecycleOwner.current
    val callback = remember {
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = latest()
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
