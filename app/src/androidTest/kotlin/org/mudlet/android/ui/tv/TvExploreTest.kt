package org.mudlet.android.ui.tv

import android.Manifest
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Base64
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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.fail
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
import java.io.ByteArrayOutputStream

/** Exploration only, never merged: reports, in its failure, where a remote's D-pad takes the focus, with small screenshots. */
@RunWith(AndroidJUnit4::class)
class TvExploreTest {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(600_000L)).around(fake).around(compose)

    private lateinit var session: FakeEngine.Session
    private var step = 0
    private val out = StringBuilder()

    @Test
    fun walk() {
        try {
            explore()
        } catch (e: Throwable) {
            log("explore threw: $e")
        }
        fail("TVX-BEGIN\n$out\nTVX-END")
    }

    private fun explore() {
        val context = compose.activity
        log("POST_NOTIFICATIONS granted=${context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED}")
        val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType
        val cfg = context.resources.configuration
        log("uiModeType=$uiMode keyboard=${cfg.keyboard} hardKeyboardHidden=${cfg.hardKeyboardHidden} navigation=${cfg.navigation} screen=${cfg.screenWidthDp}x${cfg.screenHeightDp}dp density=${context.resources.displayMetrics.density} fontScale=${cfg.fontScale}")
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            log("device id=$id name='${d.name}' sources=0x${Integer.toHexString(d.sources)} keyboardType=${d.keyboardType} virtual=${d.isVirtual} dpad=${d.supportsSource(InputDevice.SOURCE_DPAD)}")
        }
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(GAME, OTHER), session.receive("listProfiles"))
        compose.waitUntil(WAIT_MS) { EngineClient.profiles == listOf(GAME, OTHER) }
        compose.waitForIdle()
        SystemClock.sleep(500)
        log("touchMode=${compose.activity.window.decorView.isInTouchMode}")
        bounds("profiles")
        focused("profiles start")
        shot("profiles-start")
        walk("profiles", "D")
        shot("profiles-D1")
        walk("profiles", "DDDDD")
        walk("profiles", "RRLL")
        walk("profiles", "UUUUUUUU")
        // To the game's connect button, then the centre
        var reached = false
        for (i in 0 until 12) {
            if (compose.onAllNodes(hasContentDescription(context.getString(R.string.profile_connect_to, GAME.name)) and isFocused()).fetchSemanticsNodes().isNotEmpty()) {
                reached = true
                break
            }
            key(KeyEvent.KEYCODE_DPAD_DOWN, "D")
        }
        log("connect reached by D: $reached")
        if (reached) key(KeyEvent.KEYCODE_DPAD_CENTER, "C")
        attempt("open game") {
            val opened = try {
                session.receive("openProfile", 3_000)
            } catch (e: Throwable) {
                log("centre did not open: $e")
                compose.onNode(hasContentDescription(context.getString(R.string.profile_connect_to, GAME.name)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
                session.receive("openProfile")
            }
            session.profiles(listOf(GAME, OTHER), opened)
            compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
            for (n in 1..40L) session.line(n, "Line $n of the game's text.")
            session.tail("HP:100> ")
            compose.waitForIdle()
            SystemClock.sleep(500)
        }
        log("game: touchMode=${compose.activity.window.decorView.isInTouchMode} imeVisible=${imeVisible()}")
        bounds("game")
        focused("game start")
        shot("game-start")
        walk("game", "UUUUUUUUUU", shotEvery = 3)
        walk("game", "DDDDDDDDDDDD")
        walk("game", "LLLLRRRRRRRR")
        attempt("input focus") { compose.onNode(hasSetTextAction()).requestFocus() }
        SystemClock.sleep(800)
        log("input requested: imeVisible=${imeVisible()}")
        focused("after requestFocus")
        key(KeyEvent.KEYCODE_DPAD_CENTER, "C")
        SystemClock.sleep(1500)
        compose.waitForIdle()
        log("after center: imeVisible=${imeVisible()}")
        shot("game-input-center")
        key(KeyEvent.KEYCODE_BACK, "B")
        SystemClock.sleep(1000)
        log("after back: imeVisible=${imeVisible()}")
        focused("after back")
        walk("game-input", "UUU")
        shot("game-input-UUU")

        attempt("bind up") {
            val keys = JSONArray().put(JSONObject().put("key", 0x01000013).put("modifiers", 0))
            session.send(JSONObject().put("t", "keyBindings").put("keys", keys))
            compose.waitUntil(WAIT_MS) { compose.runOnIdle { EngineClient.front.windows.keyBindings }.isNotEmpty() }
            compose.onNode(hasSetTextAction()).requestFocus()
        }
        walk("game-bound-up remote", "U")
        attempt("pressKey for the remote's Up") { log("pressKey for the remote's Up: ${session.receive("pressKey", 2_000)}") }
        attempt("input focus again") { compose.onNode(hasSetTextAction()).requestFocus() }
        keyboardKey(KeyEvent.KEYCODE_DPAD_UP)
        attempt("pressKey for the keyboard's Up") { log("pressKey for the keyboard's Up: ${session.receive("pressKey", 2_000)}") }
        focused("after keyboard Up")

        attempt("menu") {
            compose.onNode(hasContentDescription(context.getString(R.string.game_menu)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            SystemClock.sleep(500)
            focused("menu open")
            shot("game-menu")
            walk("menu", "DDDDDDDD")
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
        val device = InputDevice.getDeviceIds().firstOrNull { id -> InputDevice.getDevice(id)?.let { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_DPAD) } == true } ?: -1
        inject(code, device, InputDevice.SOURCE_DPAD, name)
    }

    private fun keyboardKey(code: Int) {
        val device = InputDevice.getDeviceIds().firstOrNull { id -> InputDevice.getDevice(id)?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC } ?: -1
        log("keyboard device $device")
        inject(code, device, InputDevice.SOURCE_KEYBOARD, "keyboard $code")
    }

    private fun inject(code: Int, device: Int, source: Int, name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val now = SystemClock.uptimeMillis()
        try {
            instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, device, 0, 0, source))
            instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, code, 0, 0, device, 0, 0, source))
            compose.waitForIdle()
        } catch (e: Throwable) {
            log("key $name failed: $e")
        }
    }

    private fun bounds(label: String) {
        attempt("bounds") {
            val nodes = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
            val root = compose.activity.window.decorView
            val inner = nodes.filter { it.boundsInRoot.width < root.width - 1 || it.boundsInRoot.height < root.height - 1 }
            log("$label: root ${root.width}x${root.height}px, ${nodes.size} nodes; min left=${inner.minOfOrNull { it.boundsInRoot.left }} top=${inner.minOfOrNull { it.boundsInRoot.top }} max right=${inner.maxOfOrNull { it.boundsInRoot.right }} bottom=${inner.maxOfOrNull { it.boundsInRoot.bottom }}")
        }
    }

    private fun focused(label: String) {
        val nodes = try {
            compose.onAllNodes(isFocused()).fetchSemanticsNodes() + compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        } catch (e: Throwable) {
            log("$label: focus unreadable: $e")
            return
        }
        log("$label: ${nodes.distinctBy { it.id }.joinToString(" | ") { describe(it) }.ifEmpty { "none" }}")
    }

    private fun describe(node: SemanticsNode): String {
        val c = node.config
        val text = c.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text.take(30) }
        val desc = c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
        val tag = c.getOrNull(SemanticsProperties.TestTag)
        val edit = c.getOrNull(SemanticsProperties.EditableText)?.text
        val role = c.getOrNull(SemanticsProperties.Role)
        val b = node.boundsInRoot
        return "#${node.id}[t=$text d=$desc tag=$tag e=$edit r=$role @${b.left.toInt()},${b.top.toInt()},${b.right.toInt()},${b.bottom.toInt()}]"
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
            val small = Bitmap.createScaledBitmap(bitmap, 480, 270, true)
            val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 45, it) }.toByteArray()
            out.append("SHOT ").append("%02d-%s".format(++step, name)).append(' ').append(Base64.encodeToString(bytes, Base64.NO_WRAP)).append('\n')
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
        out.append(text).append('\n')
    }

    private companion object {
        val GAME = Profile("Game", "127.0.0.1", 4000, false, "", false)
        val OTHER = Profile("Other", "127.0.0.1", 4001, false, "", false)
        const val WAIT_MS = 10_000L
    }
}
