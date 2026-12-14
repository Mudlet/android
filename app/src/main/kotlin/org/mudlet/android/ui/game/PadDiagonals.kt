package org.mudlet.android.ui.game

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit
import org.mudlet.android.engine.EngineService

/**
 * Whether each profile's movement pad has the diagonal directions ("Diagonal directions"), on unless the player turned
 * them off for that game (docs/architecture.md, "The movement pad"). Kept in the engine's preferences only while off,
 * so a profile that never had the switch has them. Compose state, so the pad follows a change made elsewhere at once.
 * Main thread only.
 */
internal object PadDiagonals {
    // The values set since the app started, which Compose observes, by the key; the preferences hold the rest
    private val changed = mutableStateMapOf<String, Boolean>()

    /** The pad's [Choice] for the game [game], or with every way where there is no game ([game] empty). */
    fun choice(context: Context, game: String): Choice = Choice(game.ifEmpty { null }, game.isEmpty() || on(context, game))

    /** Whether the profile [name]'s pad has the diagonals. */
    fun on(context: Context, name: String): Boolean {
        val key = key(name)
        return changed[key] ?: prefs(context).getBoolean(key, true)
    }

    fun set(context: Context, name: String, on: Boolean) {
        val key = key(name)
        changed[key] = on
        prefs(context).edit { if (on) remove(key) else putBoolean(key, false) }
    }

    /** Forgets the profile [name]'s choice, as when it is deleted, so that a profile added again of that name has them. */
    fun forget(context: Context, name: String) = set(context, name, true)

    /** Forgets every profile's choice: the tests' start, as a test that stopped short leaves its game's stored. */
    @VisibleForTesting
    fun forgetAll(context: Context) {
        changed.clear()
        val prefs = prefs(context)
        prefs.edit { prefs.all.keys.filter { it.startsWith(PREF_DIAGONALS) }.forEach { remove(it) } }
    }

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(EngineService.PREFS, Context.MODE_PRIVATE)

    // A stored name (CLAUDE.md): by the profile's name ignoring case, as the engine takes it
    private fun key(name: String) = PREF_DIAGONALS + name.lowercase()

    private const val PREF_DIAGONALS = "movementPadDiagonals:"

    /** The game [game]'s "Diagonal directions" as its pad has them, [on] or not; no [game], no switch for them. */
    data class Choice(val game: String?, val on: Boolean) {
        /** Whether the pad has [key]. */
        fun has(key: MovementKey) = on || !key.diagonal

        /** [key], unless it is a way the pad lacks. */
        fun kept(key: MovementKey?) = key?.takeIf(::has)
    }
}
