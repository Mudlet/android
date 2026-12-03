package org.mudlet.android.ui

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.BuildConfig
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.update.PtbUpdates
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Where About says updates come from, as a TalkBack user meets it. A test build from GitHub has "Check for updates",
 * which asks at once and says it is the newest, offers Download, or says it could not ask. A copy Google Play installed
 * opens Play's page, and any other opens the releases. The debug build is the stable app, which never checks, so the
 * test stands in for a PTB from GitHub, for Play's install and for GitHub's answer (PtbUpdates.applies,
 * installedByPlay, answerForTest). The pages' addresses are written out, so a changed one fails. The browser is not
 * started: the test sees the intent only.
 */
@RunWith(AndroidJUnit4::class)
class AboutUpdatesTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val browser = Browser()

    private val check get() = hasText(string(R.string.about_updates_check)) and hasClickAction()
    private val download get() = hasContentDescription(string(R.string.ptb_notice_download_description)) and hasClickAction()

    /** Every web page the app asks to open, kept from opening */
    private class Browser : Instrumentation.ActivityMonitor() {
        val opened = CopyOnWriteArrayList<String>()

        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_VIEW || intent.data?.scheme != "https") return null
            opened += intent.dataString
            return Instrumentation.ActivityResult(Activity.RESULT_OK, null)
        }
    }

    @Before
    fun setUp() {
        compose.enableAccessibilityChecksOfWhatShows()
        instrumentation.addMonitor(browser)
        compose.runOnIdle { PtbUpdates.resetForTest(compose.activity) }
        val session = fake.engine.nextSession()
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
    }

    // The app's state, which would outlast the test
    @After
    fun tearDown() {
        instrumentation.removeMonitor(browser)
        compose.runOnIdle {
            PtbUpdates.applies = false
            PtbUpdates.installedByPlay = false
            PtbUpdates.resetForTest(compose.activity)
        }
    }

    @Test
    fun aTestBuildFromGitHubSaysItIsTheNewest() {
        fromGitHub(answer = release(BuildConfig.VERSION_CODE.toLong()))
        activate(check)
        answered(R.string.about_updates_newest)
        compose.onNode(download).assertDoesNotExist()
        compose.onNode(check and isEnabled()).assertExists()
        assertTrue("a page opened in the browser", browser.opened.isEmpty())
    }

    @Test
    fun aTestBuildFromGitHubOffersANewerOne_whoseDownloadOpensTheReleasePage() {
        fromGitHub(answer = release(BuildConfig.VERSION_CODE + 1L))
        activate(check)
        answered(R.string.ptb_notice_text)
        activate(download)
        opens("https://github.com/Mudlet/android/releases/tag/ptb")
    }

    @Test
    fun aTestBuildFromGitHubSaysWhenItCouldNotAsk_andAsksAgain() {
        var answer: String? = null
        fromGitHub { answer }
        activate(check)
        answered(R.string.about_updates_failed)
        answer = release(BuildConfig.VERSION_CODE.toLong())
        activate(check)
        answered(R.string.about_updates_newest)
    }

    @Test
    fun whileGitHubIsAskedItSaysSo_andTheButtonWaits() {
        val held = CountDownLatch(1)
        fromGitHub {
            held.await(WAIT_MS, TimeUnit.MILLISECONDS)
            release(BuildConfig.VERSION_CODE.toLong())
        }
        activate(check)
        answered(R.string.about_updates_checking)
        compose.onNode(check and isEnabled()).assertDoesNotExist()
        held.countDown()
        answered(R.string.about_updates_newest)
    }

    @Test
    fun aCopyGooglePlayInstalledOpensItsPageThere_andDoesNotAskGitHub() {
        compose.runOnIdle {
            PtbUpdates.installedByPlay = true
            PtbUpdates.applies = false
        }
        openAbout()
        waitFor(hasText(string(R.string.about_updates_play)))
        compose.onNode(check).assertDoesNotExist()
        activate(hasText(string(R.string.about_updates_open_play)))
        opens("https://play.google.com/store/apps/details?id=${compose.activity.packageName}")
    }

    @Test
    fun anyOtherCopyOpensTheReleases() {
        openAbout()
        waitFor(hasText(string(R.string.about_updates_releases)))
        compose.onNode(check).assertDoesNotExist()
        activate(hasText(string(R.string.about_updates_open_releases)))
        opens("https://github.com/Mudlet/android/releases")
    }

    // A PTB that Google Play did not install, with About open, to which GitHub gives [answer]
    private fun fromGitHub(answer: () -> String?) {
        compose.runOnIdle {
            PtbUpdates.applies = true
            PtbUpdates.answerForTest = answer
        }
        openAbout()
        waitFor(check)
    }

    private fun fromGitHub(answer: String) = fromGitHub { answer }

    private fun openAbout() = activate(hasContentDescription(string(R.string.about_title)))

    // [id] shows, read out as it appears
    private fun answered(@StringRes id: Int) {
        val text = hasText(string(id))
        waitFor(text)
        compose.onNode(text).assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onAllNodes(isRoot())[0].tryPerformAccessibilityChecks()
    }

    // GitHub's answer for the pre-release, as ptb.yml's github-release job writes its notes
    private fun release(version: Long) = JSONObject()
        .put("tag_name", "ptb")
        .put("prerelease", true)
        .put("body", "Mudlet for Android, public test build.\n\n<!-- versionCode: $version -->")
        .toString()

    private fun opens(url: String) {
        compose.waitUntil(WAIT_MS) { browser.opened.isNotEmpty() }
        assertEquals(listOf(url), browser.opened.toList())
        browser.opened.clear()
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks on what shows. */
    private fun activate(label: SemanticsMatcher) {
        val node = label and hasClickAction()
        waitFor(node)
        compose.onAllNodes(isRoot())[0].tryPerformAccessibilityChecks()
        compose.onNode(node).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        val GAME = Profile("Alpha", "a.example", 23, false, "", false)

        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
