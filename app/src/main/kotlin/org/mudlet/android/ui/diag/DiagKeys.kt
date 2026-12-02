package org.mudlet.android.ui.diag

import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/** Diagnostics only, not for merging: where a key got to. */
object DiagKeys {
    val log = CopyOnWriteArrayList<String>()

    fun add(what: String) {
        log += "${SystemClock.uptimeMillis() % 100000}:$what"
    }
}
