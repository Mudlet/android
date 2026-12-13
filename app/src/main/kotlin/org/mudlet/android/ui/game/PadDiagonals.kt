package org.mudlet.android.ui.game

import android.content.Context
import androidx.annotation.VisibleForTesting

// The tests' bite: the shape of "Diagonal directions" with main's behaviour, every way on and nothing kept
@Suppress("UNUSED_PARAMETER")
internal object PadDiagonals {
    fun choice(context: Context, game: String): Choice = Choice(game.ifEmpty { null }, true)

    fun on(context: Context, name: String): Boolean = true

    fun set(context: Context, name: String, on: Boolean) {}

    fun forget(context: Context, name: String) {}

    @VisibleForTesting
    fun forgetAll(context: Context) {}

    data class Choice(val game: String?, val on: Boolean) {
        fun has(key: MovementKey) = true

        fun kept(key: MovementKey?) = key
    }
}
