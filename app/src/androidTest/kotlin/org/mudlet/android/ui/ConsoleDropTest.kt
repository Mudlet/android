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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.json.JSONObject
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
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.DroppedFiles
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import java.io.File

/**
 * A file or a link dragged from another app onto the game's text, as the Files app or a browser drags one, against a
 * fake engine: the file is copied where the engine can read it under the name it has, which packages that take a drop
 * read its kind from, and the engine is sent `drop` with the copy's path, or with the link's text, for desktop's
 * `sysDropEvent` and `sysDropUrlEvent`.
 */
@RunWith(AndroidJUnit4::class)
class ConsoleDropTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(TIMEOUT_MS)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session
    private val context get() = compose.activity
    private var source: View? = null

    @Before
    fun openTheGameScreen() {
        compose.enableAccessibilityChecksOfWhatShows()
        session = fake.engine.nextSession()
        session.clear()
        session.line(1, LINE)
        session.synced(1)
        session.profiles(listOf(GAME), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME) }
        activate(hasContentDescription(string(R.string.profile_connect_to, GAME.name)))
        session.profiles(listOf(GAME), session.receive("openProfile"))
        waitFor(hasTestTag(GAME_TITLE_TAG))
        // As the engine does as the profile loads: EngineClient outlives a test, so an earlier one's would be there
        session.status("profile", "${GAME.name} loaded")
        session.settings(emptyMap(), session.receive("getSettings").getLong("id"))
        compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.settingsAvailable } }
        waitFor(hasText(LINE))
    }

    @After
    fun cleanUp() {
        compose.runOnUiThread { source?.let { (it.parent as? ViewGroup)?.removeView(it) } }
        MapFileStaging.folder(context.cacheDir).listFiles()?.filter { it.name == PACKAGE }?.forEach { it.delete() }
        DroppedFiles.folder(context).deleteRecursively()
    }

    @Test
    fun aFileDroppedOnTheGamesTextIsGivenToTheEngineUnderItsOwnName() {
        val uri = shared(PACKAGE, CONTENT)
        dragOntoTheText(ClipData(ClipDescription("package", arrayOf("application/octet-stream")), ClipData.Item(uri)))

        val drop = session.receive("drop")
        val paths = drop.getJSONArray("paths")
        assertEquals(1, paths.length())
        val copy = File(paths.getString(0))
        assertEquals("the copy keeps the document's name, and so its suffix", PACKAGE, copy.name)
        assertEquals(DroppedFiles.folder(context), copy.parentFile?.parentFile)
        assertEquals(CONTENT, copy.readText())
        assertFalse("a file alone carries no text", drop.has("text"))
        assertPoint(drop)
        checkAccessibility()
    }

    @Test
    fun aLinkDroppedOnTheGamesTextIsGivenToTheEngineAsText() {
        dragOntoTheText(ClipData.newPlainText("link", LINK))

        val drop = session.receive("drop")
        assertEquals(LINK, drop.getString("text"))
        assertFalse("a link alone carries no files", drop.has("paths"))
        assertPoint(drop)
    }

    private fun assertPoint(drop: JSONObject) {
        assertTrue("x and y are whole numbers in the main window: $drop", drop.get("x") is Int && drop.get("y") is Int && drop.getInt("x") >= 0 && drop.getInt("y") >= 0)
    }

    /**
     * Drags [clip] as another app's window would, with Android's own drag and drop: from a view laid over the screen's
     * corner, by touches injected as a finger's, onto the game's line.
     */
    private fun dragOntoTheText(clip: ClipData) {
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
        val line = compose.onNode(hasText(LINE)).fetchSemanticsNode().boundsInWindow.center
        val to = Offset(window[0] + line.x, window[1] + line.y)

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
    private fun shared(name: String, text: String): Uri {
        val file = File(MapFileStaging.folder(context.cacheDir).apply { mkdirs() }, name)
        file.writeText(text)
        return FileProvider.getUriForFile(context, "${context.packageName}.mapfiles", file)
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(WAIT_MS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun checkAccessibility() {
        val roots = compose.onAllNodes(isRoot())
        roots.fetchSemanticsNodes().indices.forEach { roots[it].tryPerformAccessibilityChecks() }
    }

    /** What a double tap does under TalkBack: the node's accessibility click. */
    private fun activate(label: SemanticsMatcher) {
        waitFor(label and hasClickAction())
        compose.onNode(label and hasClickAction()).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun string(@StringRes id: Int, vararg args: Any) = context.getString(id, *args)

    private companion object {
        val GAME = Profile("Console drop", "127.0.0.1", 4000, false, "", false)
        const val LINE = "You stand in a field."
        const val PACKAGE = "dropped-test.mpackage"
        const val CONTENT = "a package's bytes"
        const val LINK = "https://mudlet.org/"
        const val SOURCE_PX = 96
        const val DRAG_START_MS = 500L
        const val DRAG_STEPS = 10
        const val STEP_MS = 30L
        const val WAIT_MS = 10_000L

        // Below the per-test timeout native/tests/android_instrumented.py gives the runner, so this one reports first
        const val TIMEOUT_MS = 240_000L
    }
}
