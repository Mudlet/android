package org.mudlet.android.ui.profiles

import org.json.JSONArray
import org.json.JSONObject
import org.mudlet.android.protocol.Profile

/** One of a game's links, as Mudlet's connection dialog shows them: [label] is the game's own, untranslated. */
data class GameLink(val label: String, val url: String)

/**
 * A game Mudlet's connection dialog offers, from its src/TGameDetails.h. Its [description] and link labels are the
 * game's own English, untranslated as on the desktop. [icon] is its logo's file in [DefaultGames.ICON_DIR].
 */
data class DefaultGame(
    val name: String,
    val host: String,
    val port: Int,
    val tls: Boolean,
    val links: List<GameLink>,
    val description: String,
    val icon: String,
    val alternateHosts: List<String>,
) {
    /** The description's first paragraph, for the list. */
    val summary: String get() = description.substringBefore("\n\n").trim()

    /** A new profile for this game, of its name, so that Mudlet treats it as this game, as the desktop's does. */
    fun newProfile() = Profile(name, host, port, tls, login = "", autoReconnect = false)
}

/** The games in assets/games, which scripts/sync-mudlet-games.py writes from Mudlet's list. */
object DefaultGames {
    const val FILE = "games/games.json"
    const val ICON_DIR = "games/icons"

    fun parse(json: String): List<DefaultGame> {
        val games = JSONObject(json).getJSONArray("games")
        return (0 until games.length()).map { i ->
            val g = games.getJSONObject(i)
            val links = g.getJSONArray("links")
            DefaultGame(
                name = g.getString("name"),
                host = g.getString("host"),
                port = g.getInt("port"),
                tls = g.getBoolean("tls"),
                links = (0 until links.length()).map { links.getJSONObject(it) }.map { GameLink(it.getString("label"), it.getString("url")) },
                description = g.getString("description"),
                icon = g.getString("icon"),
                alternateHosts = g.optJSONArray("alternateHosts").strings(),
            )
        }
    }

    /**
     * The player's profile that is [game]: the one of its name, as the desktop takes a profile named after a game for
     * that game, else one at its address (any of its hosts, and its port), so that it is never added twice.
     */
    fun profileFor(game: DefaultGame, profiles: List<Profile>): Profile? = profiles.firstOrNull { it.name.equals(game.name, ignoreCase = true) }
        ?: profiles.firstOrNull { game.isAt(it) }

    private fun DefaultGame.isAt(profile: Profile) = profile.port == port && (listOf(host) + alternateHosts).any { it.equals(profile.host.trim(), ignoreCase = true) }

    /** The game of [games] that [profile] is, by its name or else its address, as [profileFor] has it; null for a game Mudlet does not know. */
    fun gameOf(profile: Profile, games: List<DefaultGame>): DefaultGame? = games.firstOrNull { it.name.equals(profile.name, ignoreCase = true) }
        ?: games.firstOrNull { it.isAt(profile) }

    /** Those of [games] with [query] in their name, then those with it only in what they say of themselves; all for a blank one. */
    fun search(games: List<DefaultGame>, query: String): List<DefaultGame> {
        val text = query.trim()
        if (text.isEmpty()) return games
        val (named, others) = games.partition { it.name.contains(text, ignoreCase = true) }
        return named + others.filter { it.description.contains(text, ignoreCase = true) }
    }

    /** The [games] the player has no profile for yet, which the profile list offers below their profiles. */
    fun offered(games: List<DefaultGame>, profiles: List<Profile>): List<DefaultGame> = games.filter { profileFor(it, profiles) == null }

    /**
     * The names in [hidden] whose game the player now has a profile for, which [HiddenGames] forgets: hiding is only
     * about the offer, so a game whose profile is deleted later is offered again in view, as desktop's list forgets a
     * removed game once a profile of its name is saved.
     */
    fun hiddenWithProfile(games: List<DefaultGame>, profiles: List<Profile>, hidden: Set<String>): Set<String> = games.filter { it.name in hidden && profileFor(it, profiles) != null }.mapTo(HashSet()) { it.name }

    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
}
