package org.mudlet.android.ui.game

import android.content.Context

// The bite run's stand-in: main has no place for the pad, so the tests' reset does nothing
internal object PadPlaces {
    fun forget(context: Context) = Unit

    fun newSession() = Unit
}
