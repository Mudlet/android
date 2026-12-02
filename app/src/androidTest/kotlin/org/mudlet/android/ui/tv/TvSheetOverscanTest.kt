package org.mudlet.android.ui.tv

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngine
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import org.mudlet.android.ui.game.HISTORY_SHEET_TAG
import org.mudlet.android.ui.scrollSettingsHubTo
import org.mudlet.android.ui.television

/**
 * On CI's Android TV emulator: a sheet's or a dialog's text and controls keep within Android's TV margins, 48dp at the
 * sides and 27dp above and below, as the screens do (TvOverscanTest). Each is a window of its own, which the margins
 * the screens are drawn in do not reach; a sheet's background may reach the edge, as cropping it hides nothing.
 */
@RunWith(AndroidJUnit4::class)
class TvSheetOverscanTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(compose)

    private lateinit var session: FakeEngine.Session

    @Before
    fun showTheProfiles() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        compose.enableAccessibilityChecksOfWhatShows()
        session = fake.engine.nextSession()
        // EngineClient lives as long as the process, so an earlier test's lines would still be there
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
    }

    @Test
    fun theListOfLanguagesKeepsClearOfTheEdges() {
        activate(hasContentDescription(string(R.string.settings_title)))
        waitFor(hasText(string(R.string.settings_new_games)))
        compose.scrollSettingsHubTo(hasText(string(R.string.settings_appearance)))
        activate(hasText(string(R.string.settings_appearance)))
        val row = hasText(string(R.string.settings_language)) and hasClickAction()
        waitFor(row)
        compose.onNode(row).performScrollTo()
        activate(row)
        val cancel = hasText(string(R.string.settings_choice_cancel))
        waitFor(cancel)
        assertInsideTheMargins("the list of languages", cancel)
    }

    @Test
    fun theHistorySheetKeepsClearOfTheEdges() {
        openTheGame()
        activate(hasContentDescription(string(R.string.history_open)))
        waitFor(hasTestTag(HISTORY_SHEET_TAG))
        assertInsideTheMargins("the history sheet", hasTestTag(HISTORY_SHEET_TAG))
    }

    private fun openTheGame() {
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        for (n in 1..30L) session.line(n, "Line $n of the game's text")
        compose.waitForIdle()
    }

    // On the window that has [marker], on the screen: the dialog's window sits where the system centres it
    private fun assertInsideTheMargins(what: String, marker: SemanticsMatcher) {
        compose.waitForIdle()
        val screen = compose.activity.window.decorView
        val dp = compose.density.density
        val (side, edge) = 48f * dp to 27f * dp
        val safe = Rect(side, edge, screen.width - side, screen.height - edge)
        val root = compose.onNode(isRoot() and hasAnyDescendant(marker)).fetchSemanticsNode()
        val outside = mutableListOf<String>()
        fun visit(node: SemanticsNode) {
            val bounds = node.boundsInWindow.translate(node.positionOnScreen - node.positionInWindow)
            // Half a pixel either way for rounding; a scrim covers the whole screen, the edges with the rest
            val covers = bounds.width >= screen.width - 1 && bounds.height >= screen.height - 1
            if (drawsSomething(node) && !bounds.isEmpty && !covers &&
                (bounds.left < safe.left - 0.5f || bounds.top < safe.top - 0.5f || bounds.right > safe.right + 0.5f || bounds.bottom > safe.bottom + 0.5f)
            ) {
                outside += "${node.config} at $bounds"
            }
            node.children.forEach(::visit)
        }
        visit(root)
        assertEquals("$what: text or a control within the TV margins, outside $safe", emptyList<String>(), outside)
    }

    private fun drawsSomething(node: SemanticsNode): Boolean = with(node.config) {
        getOrNull(SemanticsProperties.Text) != null || getOrNull(SemanticsProperties.ContentDescription) != null ||
            getOrNull(SemanticsProperties.EditableText) != null || getOrNull(SemanticsActions.OnClick) != null
    }

    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
