package org.mudlet.android.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.text.SpannableString
import android.text.style.StyleSpan
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.data.PasswordStore
import org.mudlet.android.protocol.FrameWriter
import org.mudlet.android.protocol.RemoteException
import org.mudlet.android.protocol.RemotePairing
import org.mudlet.android.protocol.RemoteRefusal
import org.mudlet.android.protocol.Transport
import org.mudlet.android.ui.game.Announcer
import org.mudlet.android.ui.remote.RemotePlay
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/** Mudlet on a PC, as [RemotePlay] reaches it, played by a fake engine's one profile. */
internal class FakePc : AutoCloseable {
    val mudlet = FakeEngine(open = listOf(GAME))
    private val usual = RemotePlay.connector

    /** Why the PC cannot be reached, if it cannot. */
    @Volatile var refusal: RemoteRefusal? = null

    /** Whether it refuses the phone's hello, as Mudlet of another protocol version does. */
    @Volatile var otherVersion = false

    /** While set, a connect waits for it, as one looking for a path does. */
    @Volatile var holds: CountDownLatch? = null

    val connects = AtomicInteger()

    init {
        RemotePlay.connector = {
            connects.incrementAndGet()
            holds?.await()
            if (otherVersion) {
                refusingHello() to "host host"
            } else {
                reached()
            }
        }
    }

    private fun reached(): Pair<Transport, String> {
        refusal?.let { why -> throw RemoteException(why, "the test's") }
        return mudlet.connectToGame(GAME) to "host host"
    }

    private fun refusingHello() = object : Transport {
        override val input = ByteArrayInputStream(
            ByteArrayOutputStream().also { FrameWriter(it).write(JSONObject().put("t", "error").put("message", "expected hello with v=1")) }.toByteArray(),
        )
        override val output = ByteArrayOutputStream()
        override fun close() = Unit
    }

    /** The next connection the phone made. The screen connects from an effect, whose frame runs only while [compose] waits. */
    fun next(compose: ComposeTestRule): FakeEngine.Connection {
        var made: FakeEngine.Connection? = null
        compose.waitUntil("the phone connects to the fake PC", ATTACH_MS) {
            made = mudlet.pollOnGame(GAME)
            made != null
        }
        return made!!
    }

    override fun close() {
        RemotePlay.connector = usual
        mudlet.close()
    }

    companion object {
        private const val GAME = "On the PC"
        private const val ATTACH_MS = 10_000L
        val LINK = link("A")

        /** The pairing link of the PC whose id is all [letter]s. */
        fun link(letter: String): String {
            val pairing = JSONObject().put("s", "wss://meet.example/ws").put("id", letter.repeat(22))
                .put("fp", List(32) { "AB" }.joinToString(":")).put("k", "A".repeat(43))
            return "https://meet.example/#" + Base64.getUrlEncoder().withoutPadding().encodeToString(pairing.toString().toByteArray())
        }

        fun share(context: Context, text: CharSequence) = context.startActivity(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )

        /** Leaves no pairing for the next test, as the store and [RemotePlay] outlast one. */
        fun forget() {
            RemotePlay.offered = null
            RemotePlay.forget()
        }
    }
}

/**
 * Playing through Mudlet on a PC (docs/architecture.md, "Playing through Mudlet on a PC"), from the pairing link another
 * app shares: nothing is paired with until the player says so, then the PC's game shows and takes commands, picks up
 * where it was when the player comes back, and says why when the PC cannot be reached.
 */
@RunWith(AndroidJUnit4::class)
class RemoteScreenTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(GameLinkTest.TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var pc: FakePc

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        fake.engine.nextSession()
        pc = FakePc()
        compose.runOnIdle { FakePc.forget() }
    }

    @After
    fun forget() {
        compose.runOnIdle {
            Announcer.touchExplorationOverride = null
            FakePc.forget()
        }
        pc.close()
    }

    @Test
    fun aSharedPairingLinkIsPairedWithOnlyOnceThePlayerSaysSo() {
        FakePc.share(compose.activity.applicationContext, "Pair with me: ${FakePc.LINK}")
        waitFor(hasText(text(R.string.remote_pair_offered)))
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()
        compose.runOnIdle {
            assertNull(RemotePlay.pairing)
            assertNull(RemotePlay.session)
        }

        activate(hasText(text(R.string.remote_pair)))
        pc.next(compose)
        waitFor(hasText(text(R.string.remote_connected_same_network), substring = true))
        compose.runOnIdle { assertEquals(RemotePairing.parse(FakePc.LINK), RemotePlay.pairing) }
        assertNotNull(PasswordStore(compose.activity).get("pc", PasswordStore.Kind.REMOTE)?.let { RemotePairing.fromJson(it) })
    }

    @Test
    fun aStyledPairingLinkIsOfferedToo() {
        val styled = SpannableString(FakePc.LINK).apply { setSpan(StyleSpan(Typeface.BOLD), 0, length, 0) }
        FakePc.share(compose.activity.applicationContext, styled)
        waitFor(hasText(text(R.string.remote_pair_offered)))
        compose.onNodeWithText(text(R.string.remote_pair_replaces)).assertDoesNotExist()
    }

    @Test
    fun aLinkSharedWhilePairedSaysItReplacesThePcAndBackKeepsIt() {
        play()
        val paired = RemotePlay.pairing
        FakePc.share(compose.activity.applicationContext, FakePc.link("B"))
        waitFor(hasText(text(R.string.remote_pair_replaces)))
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor(hasText(text(R.string.profiles_title)))
        compose.runOnIdle {
            assertNull(RemotePlay.offered)
            assertEquals(paired, RemotePlay.pairing)
        }
    }

    @Test
    fun aPastedLinkIsNotInTheSavedState() {
        activate(hasText(text(R.string.remote_title)))
        waitFor(hasText(text(R.string.remote_pair_intro)))
        compose.onNode(hasSetTextAction()).performTextInput(FakePc.LINK)
        waitFor(hasText(FakePc.LINK))
        compose.activityRule.scenario.recreate()
        waitFor(hasText(text(R.string.remote_pair_intro)))
        compose.onNodeWithText(FakePc.LINK).assertDoesNotExist()
    }

    @Test
    fun textThatIsNoPairingLinkIsNotOffered() {
        val refused = text(R.string.remote_pair_invalid)
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeAndWaitForEvent(
            { FakePc.share(compose.activity.applicationContext, "https://meet.example/#news") },
            { it.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && it.text.any { line -> line.toString() == refused } },
            WAIT_MS,
        )
        compose.runOnIdle { assertNull(RemotePlay.offered) }
        compose.onNodeWithText(text(R.string.profiles_title)).assertIsDisplayed()
    }

    @Test
    fun theGameOnThePcShowsAndTakesCommandsAndNothingItDoesNotKnowIsAsked() {
        val game = play()
        game.send(line(1, "Welcome to the game."))
        waitFor(hasText("Welcome to the game."))
        game.send(status("profile", "On the PC loaded"))
        game.send(status("connection", "connected"))
        waitFor(hasText(text(R.string.remote_game_disconnect)))
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()

        val input = compose.onNode(hasSetTextAction())
        input.performTextInput("look")
        input.performImeAction()
        assertEquals("look", game.receive("send").getString("text"))
        activate(hasText(text(R.string.remote_game_disconnect)))
        game.receive("disconnect")
        game.send(status("connection", "disconnected"))
        activate(hasText(text(R.string.remote_game_connect)))
        game.receive("connect")
        val asked = game.received.map { it.getString("t") }.toSet()
        assertEquals("only what Mudlet on a PC takes", emptySet<String>(), asked - TAKEN_BY_THE_PC)
    }

    @Test
    fun hiddenInputGoesAsHiddenInput() {
        val game = play()
        game.send(JSONObject().put("t", "hiddenInput").put("wanted", true))
        val input = compose.onNode(hasSetTextAction())
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { RemotePlay.session?.hiddenInput == true } }
        input.performTextInput("hunter2")
        input.performImeAction()
        assertEquals("hunter2", game.receive("sendHidden").getString("text"))
    }

    @Test
    fun aPcWithNoGameOpenSaysSoAndThatACommandWasNotSent() {
        val game = play(caughtUp = false)
        // While the lines missed still come, nothing is known of the PC's game
        game.send(line(1, "from before"))
        waitFor(hasText("from before"))
        compose.onNode(hasText(text(R.string.remote_no_profile), substring = true)).assertDoesNotExist()
        game.send(SYNCED)
        waitFor(hasText(text(R.string.remote_no_profile), substring = true))
        compose.onNodeWithText(text(R.string.remote_game_connect)).assertDoesNotExist()
        val input = compose.onNode(hasSetTextAction())
        input.performTextInput("look")
        input.performImeAction()
        game.receive("send")
        val notSent = text(R.string.send_error, "no profile is open")
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeAndWaitForEvent(
            {
                game.send(JSONObject().put("t", "error").put("message", "send: no profile is open"))
                // Compose's frames run only while the test waits for them, and the message is shown from one
                compose.waitUntil(WAIT_MS) {
                    compose.runOnIdle { RemotePlay.session?.let { "no profile is open" in it.linkState && it.sendError == null } == true }
                }
            },
            { it.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && it.text.any { line -> line.toString() == notSent } },
            WAIT_MS,
        )
    }

    @Test
    fun aPcOfAnotherVersionSaysSo() {
        pc.otherVersion = true
        pair()
        waitFor(hasText(text(R.string.remote_refused_version)))
        val after = pc.connects.get()
        Thread.sleep(3_000)
        assertTrue("asked ${pc.connects.get() - after} times in 3 s", pc.connects.get() - after <= 3)
    }

    @Test
    fun comingBackAsksOnlyForTheLinesMissed() {
        val game = play()
        game.send(line(1, "before"))
        waitFor(hasText("before"))
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        val back = pc.next(compose)
        assertEquals(1L, back.hello.getLong("lastSeq"))
        back.send(line(2, "while away"))
        waitFor(hasText("while away"))
        compose.onNodeWithText("before").assertIsDisplayed()
    }

    @Test
    fun aGameOpenedOnThePcMeanwhileIsNotSaidToBeClosedOnTheWayBack() {
        val game = play()
        game.send(status("profile", "On the PC closed"))
        waitFor(hasText(text(R.string.remote_no_profile)))
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        val back = pc.next(compose)
        back.send(line(1, "while away"))
        waitFor(hasText("while away"))
        compose.onNode(hasText(text(R.string.remote_no_profile), substring = true)).assertDoesNotExist()
        back.send(status("profile", "On the PC loaded"))
        back.send(SYNCED)
        waitFor(hasText(text(R.string.remote_game_connect)))
    }

    @Test
    fun talkBackReadsTheGamesNewLines() {
        val game = play()
        compose.runOnIdle { Announcer.touchExplorationOverride = true }
        game.send(line(1, "A rat scurries in."))
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { Announcer.current?.text?.contains("A rat scurries in.") == true } }
    }

    @Test
    fun aPcThatCannotBeReachedSaysWhyAndTryAgainTriesAtOnce() {
        pc.refusal = RemoteRefusal.NO_PATH
        pair()
        waitFor(hasText(text(R.string.remote_refused_no_path)))
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()
        // The waits after it are of 1, 2, 4 and then 8 s: in the last, only the button connects within 2 s
        compose.waitUntil(15_000) { pc.connects.get() == 4 }
        pc.refusal = null
        val held = CountDownLatch(1)
        pc.holds = held
        activate(hasText(text(R.string.remote_try_again)))
        compose.waitUntil(2_000) { pc.connects.get() == 5 }
        waitFor(hasText(text(R.string.remote_connecting)))
        compose.onNodeWithText(text(R.string.remote_try_again)).assertIsDisplayed()
        held.countDown()
        pc.next(compose)
        waitFor(hasText(text(R.string.remote_connected_same_network), substring = true))
    }

    @Test
    fun forgettingThePcEndsTheGameAndAsksForAPairingAgain() {
        play()
        activate(hasContentDescription(text(R.string.remote_forget)))
        activate(GameLinkTest.inDialog(text(R.string.remote_forget_confirm)))
        waitFor(hasText(text(R.string.remote_pair_intro)))
        compose.runOnIdle { assertNull(RemotePlay.session) }
        assertFalse(PasswordStore(compose.activity).has("pc", PasswordStore.Kind.REMOTE))
    }

    private fun pair() {
        FakePc.share(compose.activity.applicationContext, FakePc.LINK)
        activate(hasText(text(R.string.remote_pair)))
    }

    private fun play(caughtUp: Boolean = true): FakeEngine.Connection {
        pair()
        val game = pc.next(compose)
        if (caughtUp) game.send(SYNCED)
        waitFor(hasText(text(R.string.remote_connected_same_network), substring = true))
        return game
    }

    private fun line(seq: Long, text: String) = JSONObject().put("t", "line").put("seq", seq).put("text", text)
        .put("runs", JSONArray()).put("prompt", false).put("time", 0)

    private fun status(key: String, value: String) = JSONObject().put("t", "status").put("key", key).put("value", value)

    private fun text(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) = GameLinkTest.waitFor(compose, matcher)

    private fun activate(label: SemanticsMatcher) = GameLinkTest.activate(compose, label)

    private companion object {
        const val WAIT_MS = 10_000L
        val SYNCED: JSONObject = JSONObject().put("t", "synced").put("seq", 0)
        val TAKEN_BY_THE_PC = setOf("hello", "ping", "send", "sendHidden", "dismissHidden", "connect", "disconnect")
    }
}

/** The pairing and the reasons a PC cannot be reached in the debug build's pseudo-locales, none cut short. */
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class RemoteScreenPseudoLocaleTest(private val locale: String) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(GameLinkTest.TIMEOUT_MS)).around(fake)
        .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
        .around(AppLocaleRule(locale))
        .around(compose)

    private lateinit var pc: FakePc

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        fake.engine.nextSession()
        pc = FakePc()
        compose.runOnIdle { FakePc.forget() }
    }

    @After
    fun forget() {
        compose.runOnIdle { FakePc.forget() }
        pc.close()
    }

    @Test
    fun thePairingAndTheLongestReasonFit() {
        pc.refusal = RemoteRefusal.NO_PATH
        FakePc.share(compose.activity.applicationContext, FakePc.LINK)
        assertFits(R.string.remote_pair_offered)
        assertFits(R.string.remote_pair)
        GameLinkTest.activate(compose, hasText(compose.activity.getString(R.string.remote_pair)))
        assertFits(R.string.remote_refused_no_path)
        assertFits(R.string.remote_try_again)
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()
    }

    @Test
    fun theGamesStateFits() {
        FakePc.share(compose.activity.applicationContext, FakePc.LINK)
        GameLinkTest.activate(compose, hasText(compose.activity.getString(R.string.remote_pair)))
        pc.next(compose).send(JSONObject().put("t", "synced").put("seq", 0))
        assertFits(R.string.remote_connected_same_network)
        assertFits(R.string.remote_no_profile)
        compose.onNode(isRoot()).tryPerformAccessibilityChecks()
    }

    private fun assertFits(@StringRes id: Int) {
        val text = compose.activity.getString(id)
        GameLinkTest.waitFor(compose, hasText(text))
        val layouts = ArrayList<TextLayoutResult>()
        val node = compose.onAllNodes(hasText(text), useUnmergedTree = true).onFirst().fetchSemanticsNode()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        assertTrue("$locale: no layout for \"$text\"", layouts.isNotEmpty())
        // Not hasVisualOverflow, which counts a line narrower than the width it was offered (PseudoLocaleTest)
        for (layout in layouts) {
            assertFalse("$locale: \"$text\" is cut short", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
            assertFalse("$locale: \"$text\" has more lines than it may show", layout.multiParagraph.didExceedMaxLines)
            assertTrue("$locale: \"$text\" is taller than its box", layout.multiParagraph.height <= layout.size.height + SLACK_PX)
        }
        val width = compose.onRoot().fetchSemanticsNode().size.width
        val bounds = node.boundsInRoot
        assertTrue("$locale: \"$text\" at $bounds is outside the screen's width $width", bounds.left >= -SLACK_PX && bounds.right <= width + SLACK_PX)
    }

    companion object {
        private const val SLACK_PX = 1f

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun locales() = listOf("en-XA", "ar-XB")
    }
}
