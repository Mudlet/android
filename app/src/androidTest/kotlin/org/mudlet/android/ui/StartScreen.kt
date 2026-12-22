package org.mudlet.android.ui

import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.profiles.DefaultGame
import org.mudlet.android.ui.profiles.DefaultGames

/** Scrolls the start screen's list to [matcher], which it lays out only once in view; what is outside the list is there already. */
internal fun AndroidComposeTestRule<*, MainActivity>.scrollStartScreenTo(matcher: SemanticsMatcher) {
    waitUntil(StartScreenHarness.WAIT_MS) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() || runCatching { onNode(hasScrollToNodeAction()).performScrollToNode(matcher) }.isSuccess
    }
    if (onAllNodes(matcher and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) onNode(matcher).performScrollTo()
    onNode(matcher).assertIsDisplayed()
}

/** Goes to Mudlet's games from the player's own, as a double tap under TalkBack does. */
internal fun AndroidComposeTestRule<*, MainActivity>.findAGame() {
    val find = hasText(activity.getString(R.string.start_find)) and hasClickAction()
    scrollStartScreenTo(find)
    onNode(find).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}

/**
 * What goes to the open game [name], read as [description], on the start screen: its row, or for the
 * game in front the Play under the name that is read so. Waits for it to be read so.
 */
internal fun AndroidComposeTestRule<*, MainActivity>.openGameControl(name: String, description: String): SemanticsMatcher {
    val read = hasContentDescription(description)
    waitUntil(StartScreenHarness.WAIT_MS) { onAllNodes(read).fetchSemanticsNodes().isNotEmpty() }
    val row = read and hasClickAction()
    return if (onAllNodes(row).fetchSemanticsNodes().isNotEmpty()) row else hasContentDescription(activity.getString(R.string.start_play_game, name)) and hasClickAction()
}

/** What the start screen's tests share: how a player, or TalkBack, gets to each thing on it. */
internal class StartScreenHarness(private val compose: AndroidComposeTestRule<*, MainActivity>) {
    val add get() = hasText(string(R.string.profiles_add)) and hasClickAction()
    val import get() = hasText(string(R.string.profiles_import)) and hasClickAction()

    /** The control that plays the player's game [name]. */
    fun play(name: String) = hasContentDescription(string(R.string.start_play_game, name)) and hasClickAction()

    /** What an open game is read as, on the control that goes to it or, for the large card, the name over that. */
    fun openGame(name: String, state: String, unread: Int = 0): SemanticsMatcher {
        val description = string(R.string.game_state, name, state)
        return hasContentDescription(if (unread == 0) description else string(R.string.game_description_more, description, compose.activity.resources.getQuantityString(R.plurals.game_unread, unread, unread)))
    }

    /** One of Mudlet's games in the list of those offered, which TalkBack reads with what it says of itself. */
    fun offered(game: DefaultGame) = hasContentDescription(string(R.string.default_game_description, game.name, game.summary.ifEmpty { string(R.string.profile_address, game.host, game.port) })) and hasClickAction()

    fun edit(name: String) = activate(hasContentDescription(string(R.string.profile_edit, name)))

    fun close(name: String) = activate(hasContentDescription(string(R.string.game_close, name)))

    /** Opens the details of [game], one of Mudlet's. */
    fun tellOf(game: DefaultGame) = activate(hasContentDescription(string(R.string.default_game_info, game.name)))

    fun playOffered(game: DefaultGame) {
        bringIn(offered(game))
        activate(offered(game))
    }

    fun bringIn(matcher: SemanticsMatcher) = compose.scrollStartScreenTo(matcher)

    /** What a double tap does under TalkBack: the node's accessibility click, once it is scrolled to. */
    fun activate(matcher: SemanticsMatcher) {
        val control = matcher and hasClickAction()
        bringIn(control)
        compose.onNode(control).performSemanticsAction(SemanticsActions.OnClick)
    }

    fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    fun waitGone(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    // The screen and a dialog or menu over it, each its own root
    fun checkAccessibility() {
        val roots = compose.onAllNodes(isRoot())
        roots.fetchSemanticsNodes().indices.forEach { roots[it].tryPerformAccessibilityChecks() }
    }

    /** The engine answers the UI's listProfiles, sent when it attached, with [profiles]. */
    fun listed(engine: FakeEngine.Session, vararg profiles: Profile) {
        engine.profiles(profiles.toList(), engine.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == profiles.toList() }
        compose.waitForIdle()
    }

    fun game(name: String): DefaultGame = compose.activity.assets.open(DefaultGames.FILE).bufferedReader().use { DefaultGames.parse(it.readText()) }.single { it.name == name }

    fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    companion object {
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L

        val ALPHA = Profile("Alpha", "a.example", 23, false, "", false)
        val BETA = Profile("Beta", "b.example", 4000, true, "", true)

        // Two of Mudlet's games (app/src/main/assets/games), the first far down the list
        const val STICKMUD = "StickMUD"
        const val ACHAEA = "Achaea"
    }
}
