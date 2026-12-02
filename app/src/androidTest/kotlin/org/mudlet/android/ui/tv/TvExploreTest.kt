package org.mudlet.android.ui.tv

import android.Manifest
import android.app.UiModeManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.json.JSONArray
import org.json.JSONObject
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
import org.mudlet.android.ui.game.GAME_TITLE_TAG
import java.io.File

/** Exploration only, never merged: logs where a remote's D-pad takes the focus on each screen, with screenshots. */
@RunWith(AndroidJUnit4::class)
class TvExploreTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(600_000L)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private lateinit var session: FakeEngine.Session
    private var step = 0

    @Test
    fun walk() {
        val context = compose.activity
        val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType
        val cfg = context.resources.configuration
        log("uiModeType=$uiMode keyboard=${cfg.keyboard} hardKeyboardHidden=${cfg.hardKeyboardHidden} navigation=${cfg.navigation} screen=${cfg.screenWidthDp}x${cfg.screenHeightDp}dp density=${context.resources.displayMetrics.density} fontScale=${cfg.fontScale}")
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            log("device id=$id name='${d.name}' sources=0x${Integer.toHexString(d.sources)} keyboardType=${d.keyboardType} virtual=${d.isVirtual} external=${if (Build.VERSION.SDK_INT >= 29) d.isExternal else "?"} dpad=${d.supportsSource(InputDevice.SOURCE_DPAD)}")
        }
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME, OTHER), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME, OTHER) }
        compose.waitForIdle()
        log("touchMode=${compose.activity.window.decorView.isInTouchMode}")
        shot("profiles-start")
        walk("profiles", "DDDDDDDD", shotEvery = 2)
        walk("profiles", "RRRLLL")
        walk("profiles", "UUUUUUUUUU", shotEvery = 3)

        attempt("open game") {
            compose.onNode(hasContentDescription(context.getString(R.string.profile_connect_to, GAME.name)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            session.profiles(listOf(GAME, OTHER), session.receive("openProfile"))
            compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
            for (n in 1..40L) session.line(n, "Line $n of the game's text.")
            session.tail("HP:100> ")
            compose.waitForIdle()
        }
        log("game: touchMode=${compose.activity.window.decorView.isInTouchMode} imeVisible=${imeVisible()}")
        shot("game-start")
        walk("game", "UUUUUUUUUUUU", shotEvery = 3)
        walk("game", "DDDDDDDDDDDD", shotEvery = 3)
        walk("game", "LLLLRRRRRRRR", shotEvery = 4)
        attempt("input focus") { compose.onNode(hasSetTextAction()).requestFocus() }
        log("input requested: imeVisible=${imeVisible()}")
        focused("after requestFocus")
        shot("game-input-focused")
        key(KeyEvent.KEYCODE_DPAD_CENTER, "C")
        SystemClock.sleep(1500)
        compose.waitForIdle()
        log("after center: imeVisible=${imeVisible()}")
        shot("game-input-center")
        key(KeyEvent.KEYCODE_BACK, "B")
        SystemClock.sleep(1000)
        log("after back: imeVisible=${imeVisible()}")
        focused("after back")
        walk("game-input", "LLRRUUDD")

        attempt("bind up") {
            val keys = JSONArray().put(JSONObject().put("key", 0x01000013).put("modifiers", 0))
            session.send(JSONObject().put("t", "keyBindings").put("keys", keys))
            compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.windows.keyBindings }.isNotEmpty() }
            compose.onNode(hasSetTextAction()).requestFocus()
        }
        walk("game-bound-up", "UU")
        attempt("pressKey for the remote's Up") {
            val request = session.receive("pressKey")
            log("pressKey sent for the remote's Up: $request")
        }

        attempt("settings") {
            compose.onNode(hasContentDescription(context.getString(R.string.game_menu)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            shot("game-menu")
            focused("menu open")
            walk("menu", "DDDDDD")
            key(KeyEvent.KEYCODE_BACK, "B")
        }
        walk("after-menu", "UUU")
        log("done")
    }

    private fun walk(screen: String, keys: String, shotEvery: Int = 0) {
        keys.forEachIndexed { i, k ->
            val code = when (k) {
                'U' -> KeyEvent.KEYCODE_DPAD_UP
                'D' -> KeyEvent.KEYCODE_DPAD_DOWN
                'L' -> KeyEvent.KEYCODE_DPAD_LEFT
                'R' -> KeyEvent.KEYCODE_DPAD_RIGHT
                else -> KeyEvent.KEYCODE_DPAD_CENTER
            }
            key(code, "$k")
            focused("$screen $k")
            if (shotEvery > 0 && (i + 1) % shotEvery == 0) shot("$screen-$i-$k")
        }
    }

    private fun key(code: Int, name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = InputDevice.getDeviceIds().firstOrNull { id -> InputDevice.getDevice(id)?.let { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_DPAD) } == true } ?: -1
        val now = SystemClock.uptimeMillis()
        try {
            instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, device, 0, 0, InputDevice.SOURCE_DPAD))
            instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, code, 0, 0, device, 0, 0, InputDevice.SOURCE_DPAD))
            compose.waitForIdle()
        } catch (e: Throwable) {
            log("key $name failed: $e")
        }
    }

    private fun focused(label: String) {
        val nodes = try {
            compose.onAllNodes(isFocused()).fetchSemanticsNodes() + compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        } catch (e: Throwable) {
            log("$label: focus unreadable: $e")
            return
        }
        log("$label: focused=${nodes.distinctBy { it.id }.joinToString(" | ") { describe(it) }.ifEmpty { "none" }} touchMode=${compose.activity.window.decorView.isInTouchMode}")
    }

    private fun describe(node: SemanticsNode): String {
        val c = node.config
        val text = c.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text.take(40) }
        val desc = c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
        val tag = c.getOrNull(SemanticsProperties.TestTag)
        val edit = c.getOrNull(SemanticsProperties.EditableText)?.text
        val role = c.getOrNull(SemanticsProperties.Role)
        val b = node.boundsInRoot
        return "#${node.id}[text=$text desc=$desc tag=$tag edit=$edit role=$role at=${b.left.toInt()},${b.top.toInt()},${b.right.toInt()},${b.bottom.toInt()}]"
    }

    private fun imeVisible(): Boolean = try {
        compose.runOnIdle { ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
    } catch (e: Throwable) {
        false
    }

    private fun shot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            compose.waitForIdle()
            val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
            val dir = File(instrumentation.targetContext.filesDir, "screenshots").apply { mkdirs() }
            File(dir, "tv-%02d-%s.png".format(++step, name)).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Throwable) {
            log("shot $name failed: $e")
        }
    }

    private fun attempt(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            log("$what failed: $e")
        }
    }

    private fun log(text: String) {
        Log.i("TvExplore", text)
    }

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)
        val OTHER = Profile("Other", "127.0.0.1", 4001, false, "", false)
        const val WAIT_MS = 10_000L
    }
}
