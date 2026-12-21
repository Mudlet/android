package org.mudlet.android.ui.tv

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.AppLocaleRule
import org.mudlet.android.ui.EngineClient
import org.mudlet.android.ui.FakeEngineRule
import org.mudlet.android.ui.MainActivity
import org.mudlet.android.ui.MainThreadTimeout
import org.mudlet.android.ui.enableAccessibilityChecksOfWhatShows
import org.mudlet.android.ui.settings.SETTINGS_HUB_TAG
import org.mudlet.android.ui.television
import org.mudlet.android.ui.tv.RemoteWalk.Companion.BACK
import org.mudlet.android.ui.tv.RemoteWalk.Companion.CENTRE
import org.mudlet.android.ui.tv.RemoteWalk.Companion.DOWN
import org.mudlet.android.ui.tv.RemoteWalk.Companion.UP
import org.mudlet.android.ui.tv.RemoteWalk.Companion.WAIT_MS

/**
 * On CI's Android TV emulator, the text fields of the profile editor, of the settings and of pairing with a PC by a remote, in the debug
 * build's pseudo-locales: the D-pad goes through each with no on-screen keyboard coming up, the centre brings it up to
 * type with, as a pointer's tap does, and Back puts it away with the field still focused.
 */
@RunWith(Parameterized::class)
class TvTextFieldsTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val remote = UinputRemote()

    // No notification permission to grant: Android TV grants it at install
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake).around(RestartedKeyboard()).around(OnScreenKeyboard())
        .around(AppLocaleRule(locale)).around(remote).around(compose)

    private val walk = RemoteWalk(compose, remote)

    @Before
    fun showTheProfiles() {
        assertTrue("not a TV: the TV tests are for CI's Android TV emulator", compose.activity.resources.configuration.television)
        walk.countKeys()
        compose.enableAccessibilityChecksOfWhatShows()
        // A new engine instance for each test: EngineClient lives as long as the process, and would keep an earlier
        // test's profiles for the engine it last attached to
        val first = fake.engine.nextSession()
        fake.engine.instance = "$INSTANCE-${System.nanoTime()}"
        first.close()
        val session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
    }

    @Test
    fun theProfileEditorsFieldsGoByTheRemote() = traced {
        activate(hasContentDescription(string(R.string.profile_edit, GAME.name)))
        val host = field(R.string.profile_host)
        val port = field(R.string.profile_port)
        waitFor(host)
        walk.walkTo("the host", host, DOWN, walk.across, DOWN, UP)
        assertNoKeyboard("the host")
        walk.walkTo("the port", port, DOWN)
        assertNoKeyboard("the port")

        walk.press(CENTRE)
        walk.awaitKeyboard("the remote's centre on the port to bring it up", shows = true)
        compose.onNode(port and isFocused()).performTextInput("1")
        waitFor(port and !hasText("${GAME.port}"))
        walk.press(BACK)
        walk.awaitKeyboard("Back to put it away", shows = false)
        assertTrue("Back from the keyboard took the focus off the port, to ${walk.focus()}", walk.focusedNow(port))

        // A pointer's tap, as a TV's touchpad or mouse gives, on a field the focus is not on
        compose.onNode(host).performTouchInput { click() }
        walk.awaitKeyboard("a pointer's tap on the host to bring it up", shows = true)
        assertTrue("the tap did not put the focus on the host, but on ${walk.focus()}", walk.focusedNow(host))
        walk.press(BACK)
        walk.awaitKeyboard("Back to put it away again", shows = false)
    }

    @Test
    fun theSettingsSearchGoesByTheRemote() = traced {
        activate(hasContentDescription(string(R.string.settings_title)) and hasClickAction())
        val search = textField
        val category = hasClickAction() and !textField and hasAnyAncestor(hasTestTag(SETTINGS_HUB_TAG))
        waitFor(search)
        walk.walkTo("the search", search, DOWN, UP)
        assertNoKeyboard("the search")
        walk.walkTo("a category below the search", category, DOWN)
        walk.walkTo("the search again", search, UP)

        walk.press(CENTRE)
        walk.awaitKeyboard("the remote's centre on the search to bring it up", shows = true)
        compose.onNode(search and isFocused()).performTextInput("screen")
        waitFor(hasText(string(R.string.settings_search_all)))
        walk.press(BACK)
        walk.awaitKeyboard("Back to put it away", shows = false)
        assertTrue("Back from the keyboard took the focus off the search, to ${walk.focus()}", walk.focusedNow(search))
    }

    @Test
    fun thePairingLinkGoesByTheRemote() = traced {
        activate(hasContentDescription(string(R.string.remote_title)) and hasClickAction())
        val link = field(R.string.remote_pair_link)
        waitFor(link)
        walk.walkTo("the pairing link", link, DOWN, UP)
        assertNoKeyboard("the pairing link")
        walk.press(CENTRE)
        walk.awaitKeyboard("the remote's centre on the pairing link to bring it up", shows = true)
        walk.press(BACK)
        walk.awaitKeyboard("Back to put it away", shows = false)
    }

    // Long enough for a keyboard the focus brought up to show
    private fun assertNoKeyboard(what: String) {
        SystemClock.sleep(KEYBOARD_SHOWS_MS)
        assertTrue("the focus on $what brought up the on-screen keyboard", !walk.keyboardShows())
    }

    /** Runs [test], and on a failure gives the remote's keys and where the focus went. */
    private fun traced(test: () -> Unit) {
        try {
            test()
        } catch (e: Throwable) {
            throw AssertionError("$locale: ${e.message}\nThe remote's keys:\n${walk.path}", e)
        }
    }

    // Not by its SetText action, which a read-only field has none of
    private val textField = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)

    private fun field(@StringRes label: Int) = textField and hasText(string(label))

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    companion object {
        private val GAME = Profile("Fields", "127.0.0.1", 4000, false, "", false)
        private const val INSTANCE = "fake-tv-fields"
        private const val KEYBOARD_SHOWS_MS = 2_000L
        private const val TIMEOUT_MS = 240_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
