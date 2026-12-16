package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.GAME_TITLE_TAG

/**
 * The four border sizes on a game's Display page against a fake engine, desktop Mudlet's "Display Border": they show
 * the borders the game's scripts set, in desktop's order, a number typed is sent as the field is left, even the one the
 * page shows, one outside Mudlet's range says why and is not sent, and "No borders" takes a number being typed first,
 * then sets all four back to 0 in one request.
 */
@RunWith(AndroidJUnit4::class)
class DisplayBorderTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session

    private fun field(@StringRes label: Int) = hasSetTextAction() and hasText(string(label))

    private val clear get() = hasText(string(R.string.settings_borders_clear)) and hasClickAction()

    @Before
    fun openTheGameScreen() {
        compose.enableAccessibilityChecksOfWhatShows()
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        // As the engine does as the profile loads: EngineClient outlives a test, so an earlier one's would be there
        session.status("profile", "${GAME.name} loaded")
        session.settings(emptyMap(), session.receive("getSettings").getLong("id"))
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.settingsAvailable } }
    }

    @Test
    fun theBordersAScriptSetShowInDesktopsOrder_andATypedOneIsSentAsTheFieldIsLeft() {
        openTheDisplayPage()
        val labels = listOf(R.string.settings_border_top, R.string.settings_border_bottom, R.string.settings_border_left, R.string.settings_border_right)
        labels.zip(listOf("0", "0", "300", "40")) { label, shown -> compose.onNode(field(label)).performScrollTo().assertIsDisplayed().assert(hasText(shown)) }
        val tops = labels.map(::field).plus(clear).map { top(it) }
        assertEquals("top, bottom, left and right, as desktop moves through them, then the row that clears them", tops.sorted(), tops)
        compose.onRoot().tryPerformAccessibilityChecks()

        val left = field(R.string.settings_border_left)
        compose.onNode(left).performScrollTo().performTextClearance()
        compose.onNode(left).performTextInput("120")
        session.assertNoRequest("setSettings", 500)
        compose.onNode(left).performImeAction()
        assertEquals(mapOf("borderLeft" to 120), values(session.receive("setSettings")))

        // Below 0 moves the text beyond the screen, as on desktop
        compose.onNode(left).performTextClearance()
        compose.onNode(left).performTextInput("-25")
        compose.onNode(left).performImeAction()
        assertEquals(mapOf("borderLeft" to -25), values(session.receive("setSettings")))

        compose.onNode(left).performTextClearance()
        compose.onNode(left).performTextInput("1000001")
        val why = string(R.string.settings_whole_number_refused, -1_000_000, 1_000_000)
        compose.waitForIdle()
        compose.onNode(hasText(why), useUnmergedTree = true).assertIsDisplayed()
        assertTrue("TalkBack says the field is in error", compose.onNode(left).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Error) != null)
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNode(left).performImeAction()
        session.assertNoRequest("setSettings", 500)
        // Left, it goes back to the game's, as desktop's spin box does
        compose.onNode(left).assert(hasText("-25"))
        assertTrue("no error once left", compose.onNode(left).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Error) == null)

        // Typed and left by Back, with no Done, it is still taken
        compose.onNode(left).performTextClearance()
        compose.onNode(left).performTextInput("7")
        activate(hasContentDescription(string(R.string.navigate_back)))
        assertEquals(mapOf("borderLeft" to 7), values(session.receive("setSettings")))
        compose.runOnIdle { assertEquals("new games have no borders of their own", 0, Settings.borderLeft.value) }
    }

    @Test
    fun noBordersSetsAllFourBackToNone_inOneRequest() {
        openTheDisplayPage()
        compose.onNode(clear).performScrollTo().assertIsDisplayed()
        val node = compose.onNode(clear).fetchSemanticsNode()
        assertEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
        assertEquals("TalkBack says what a double tap does", string(R.string.settings_borders_clear_button), node.config.getOrNull(SemanticsActions.OnClick)?.label)
        compose.onRoot().tryPerformAccessibilityChecks()

        activate(clear)
        assertEquals(mapOf("borderTop" to 0, "borderLeft" to 0, "borderBottom" to 0, "borderRight" to 0), values(session.receive("setSettings")))
        session.assertNoRequest("setSettings", 500)
        for (label in listOf(R.string.settings_border_left, R.string.settings_border_right)) {
            compose.onNode(field(label)).performScrollTo().assert(hasText("0"))
        }
    }

    // A script may have changed the game's border since the page read it, so the number typed is the player's to send
    @Test
    fun theNumberThePageShowsTypedAgainIsSent() {
        openTheDisplayPage()
        val left = field(R.string.settings_border_left)
        compose.onNode(left).performScrollTo().performTextClearance()
        compose.onNode(left).performTextInput("300")
        compose.onNode(left).performImeAction()
        assertEquals(mapOf("borderLeft" to 300), values(session.receive("setSettings")))
        session.assertNoRequest("setSettings", 500)
    }

    @Test
    fun aNumberBeingTypedIsTakenBeforeNoBorders_whichItThenDoesNotUndo() {
        openTheDisplayPage()
        val top = field(R.string.settings_border_top)
        compose.onNode(top).performScrollTo().performTextClearance()
        compose.onNode(top).performTextInput("50")
        compose.onNode(clear).performScrollTo()
        activate(clear)
        assertEquals(mapOf("borderTop" to 50), values(session.receive("setSettings")))
        assertEquals(mapOf("borderTop" to 0, "borderLeft" to 0, "borderBottom" to 0, "borderRight" to 0), values(session.receive("setSettings")))
        compose.onNode(top).performScrollTo().assert(hasText("0"))
        activate(hasContentDescription(string(R.string.navigate_back)))
        session.assertNoRequest("setSettings", 500)
    }

    // As a hardware keyboard can: the keys and Done before a frame recomposes the field
    @Test
    fun aNumberTypedAndDoneBeforeTheNextFrameIsSentWhole() {
        openTheDisplayPage()
        val left = field(R.string.settings_border_left)
        compose.onNode(left).performScrollTo().performTextClearance()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNode(left).performTextInput("12")
            compose.onNode(left).performImeAction()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        assertEquals(mapOf("borderLeft" to 12), values(session.receive("setSettings")))
    }

    // As a script left them: a wide left border, as a package's side panel takes, and a narrow right one
    private fun openTheDisplayPage() {
        compose.pickFromGameMenu(string(R.string.settings_title))
        val page = hasText(string(R.string.settings_display)) and hasClickAction()
        compose.scrollSettingsHubTo(page)
        activate(page)
        session.settings(SCRIPTS, session.receive("getSettings").getLong("id"))
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.setting(Settings.borderLeft) == 300 } }
        waitFor(field(R.string.settings_border_left))
    }

    // Unclipped: the bounds of a row below the screen's edge are clipped to nothing at the top
    private fun top(matcher: SemanticsMatcher) = compose.onNode(matcher).fetchSemanticsNode().positionInRoot.y

    private fun values(request: JSONObject): Map<String, Any> = request.getJSONObject("values").let { v -> v.keys().asSequence().associateWith { v.get(it) } }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** What a double tap does under TalkBack: the node's accessibility click. */
    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private companion object {
        val GAME = Profile("Borders", "127.0.0.1", 4000, false, "", false)
        val SCRIPTS = mapOf("borderTop" to 0, "borderLeft" to 300, "borderBottom" to 0, "borderRight" to 40)
        const val WAIT_MS = 10_000L
        const val TIMEOUT_MS = 240_000L
    }
}
