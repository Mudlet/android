package org.mudlet.android.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.data.MapFileStaging
import org.mudlet.android.data.ProfileArchive
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.profiles.Imports
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A profile's .zip dragged from another app onto the list of profiles, as the Files app drags one (a content URI the
 * drag grants to read): the player sees what it holds, as when the file is opened with Mudlet, and nothing is written
 * until they confirm. A drop of two files takes neither.
 */
@RunWith(AndroidJUnit4::class)
class ProfileDropTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var engine: FakeEngine.Session
    private val context get() = compose.activity
    private var source: View? = null

    @Before
    fun attach() {
        compose.enableAccessibilityChecksOfWhatShows()
        engine = fake.engine.nextSession()
        engine.profiles(listOf(ALPHA), engine.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(ALPHA) }
        waitFor(alphasRow())
    }

    @After
    fun cleanUp() {
        compose.runOnUiThread {
            source?.let { (it.parent as? ViewGroup)?.removeView(it) }
            Imports.dismiss()
            Imports.forgetEnded()
        }
        MapFileStaging.folder(context.cacheDir).listFiles()?.filter { it.name.startsWith("profile-drop") }?.forEach { it.delete() }
    }

    @Test
    fun aDroppedZipShowsWhatItHoldsAsAnOpenedOneDoes() {
        val uri = archive("profile-drop.zip", "$DROPPED/current/save.xml" to SAVE)
        dragOntoTheList(ClipData(ClipDescription("profile", arrayOf(ProfileArchive.MIME_TYPE)), ClipData.Item(uri)))

        waitFor(inDialog(string(R.string.profile_import_title, DROPPED)))
        compose.onNode(inDialog(string(R.string.profile_import_text))).assertIsDisplayed()
        checkAccessibility()
        assertTrue("nothing is unpacked before the player confirms", stagingEmpty())
        assertFalse(ProfileArchive.folder(context.filesDir, DROPPED).exists())

        activate(inDialog(string(R.string.profile_import_cancel)))
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aDropOfTwoFilesTakesNeither() {
        val first = archive("profile-drop-first.zip", "$DROPPED/current/save.xml" to SAVE)
        val second = archive("profile-drop-second.zip", "Other/current/save.xml" to SAVE)
        val clip = ClipData(ClipDescription("profiles", arrayOf("application/x-zip")), ClipData.Item(first)).apply { addItem(ClipData.Item(second)) }
        dragOntoTheList(clip)

        SystemClock.sleep(QUIET_MS)
        compose.waitForIdle()
        assertEquals(null, compose.runOnIdle { Imports.state })
        assertTrue(compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty())
    }

    /**
     * Drags [clip] as another app's window would, with Android's own drag and drop: from a view laid over the screen's
     * corner, by touches injected as a finger's, onto Alpha's row in the list.
     */
    private fun dragOntoTheList(clip: ClipData) {
        compose.runOnUiThread {
            val view = View(context).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setOnTouchListener { v, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        v.startDragAndDrop(clip, View.DragShadowBuilder(v), null, View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ)
                    }
                    true
                }
            }
            context.addContentView(view, FrameLayout.LayoutParams(SOURCE_PX, SOURCE_PX, Gravity.BOTTOM or Gravity.START))
            source = view
        }
        compose.waitForIdle()
        val window = IntArray(2)
        val corner = IntArray(2)
        compose.runOnUiThread {
            context.window.decorView.getLocationOnScreen(window)
            source!!.getLocationOnScreen(corner)
        }
        val from = Offset(corner[0] + SOURCE_PX / 2f, corner[1] + SOURCE_PX / 2f)
        val row = compose.onNode(alphasRow()).fetchSemanticsNode().boundsInWindow.center
        val to = Offset(window[0] + row.x, window[1] + row.y)

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downTime = SystemClock.uptimeMillis()
        fun touch(action: Int, at: Offset) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            // Once the drag starts the touches go to the system's drag surface, which only an injection with the
            // shell's INJECT_EVENTS reaches: Instrumentation's own is refused there
            assertTrue("the touch reached the screen", instrumentation.uiAutomation.injectInputEvent(event, true))
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, from)
        // The drag starts once the system has the shadow, after the press
        SystemClock.sleep(DRAG_START_MS)
        for (step in 1..DRAG_STEPS) {
            touch(MotionEvent.ACTION_MOVE, lerp(from, to, step / DRAG_STEPS.toFloat()))
            SystemClock.sleep(STEP_MS)
        }
        touch(MotionEvent.ACTION_UP, to)
        compose.waitForIdle()
    }

    // A content URI from the app's own FileProvider, which serves the map-files folder in the cache
    private fun archive(name: String, vararg entries: Pair<String, String>): Uri {
        val file = File(MapFileStaging.folder(context.cacheDir).apply { mkdirs() }, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, text) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.mapfiles", file)
    }

    private fun stagingEmpty() = File(context.cacheDir, "profile-import").listFiles().isNullOrEmpty()

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    // The screen and a dialog over it, each its own root
    private fun checkAccessibility() {
        val roots = compose.onAllNodes(isRoot())
        roots.fetchSemanticsNodes().indices.forEach { roots[it].tryPerformAccessibilityChecks() }
    }

    /** What a double tap does under TalkBack: the node's accessibility click, after the checks. */
    private fun activate(label: SemanticsMatcher) {
        checkAccessibility()
        compose.onNode(label and hasClickAction()).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
    }

    // The row reads as one description, which hides the name's own text
    private fun alphasRow() = hasContentDescription(string(R.string.profile_description, ALPHA.name, ALPHA.host, ALPHA.port))

    private fun string(@StringRes id: Int, vararg args: Any) = context.getString(id, *args)

    private fun inDialog(text: String) = GameLinkTest.inDialog(text)

    private companion object {
        val ALPHA = Profile("Alpha", "a.example", 23, false, "", false)
        const val DROPPED = "Dropped"
        const val SAVE = "<MudletPackage/>"
        const val SOURCE_PX = 96
        const val DRAG_START_MS = 500L
        const val DRAG_STEPS = 10
        const val STEP_MS = 30L
        const val QUIET_MS = 1_000L
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
