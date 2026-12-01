package org.mudlet.android.ui.profiles

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.mudlet.android.ui.MainActivity.Companion.PREFS_UI

/**
 * The games of "More games" the player hid, by name, kept in the `ui` preferences as `hiddenGames`, which is the
 * player's data. Main thread only.
 */
object HiddenGames {
    private const val KEY = "hiddenGames"

    // What this session changed, as snapshot state so the list follows; until then the preferences hold it all
    private var changed by mutableStateOf<Set<String>?>(null)

    fun names(context: Context): Set<String> = changed ?: prefs(context).getStringSet(KEY, null).orEmpty()

    /** Hides [name]; false if it was hidden already. */
    fun hide(context: Context, name: String): Boolean = store(context, names(context) + name)

    /** Shows [games] again; false if none was hidden. */
    fun show(context: Context, games: Set<String>): Boolean = store(context, names(context) - games)

    fun show(context: Context, name: String): Boolean = show(context, setOf(name))

    private fun store(context: Context, hidden: Set<String>): Boolean {
        if (hidden == names(context)) return false
        changed = hidden
        prefs(context).edit { putStringSet(KEY, hidden) }
        return true
    }

    /** None hidden, stored or in this session: the tests' start. */
    @VisibleForTesting
    fun reset(context: Context) {
        prefs(context).edit(commit = true) { remove(KEY) }
        newSession()
    }

    /** What this session holds dropped, as a new process starts, so what follows is read from the preferences. */
    @VisibleForTesting
    fun newSession() {
        changed = null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
}
