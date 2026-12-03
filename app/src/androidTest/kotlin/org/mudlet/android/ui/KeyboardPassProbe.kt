package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.mudlet.android.R
import org.mudlet.android.protocol.Profile
import org.mudlet.android.ui.game.GAME_TITLE_TAG

/** Not for merging: walks each screen with Tab, Shift+Tab and Esc from a hardware keyboard and fails with what it found. */
@RunWith(AndroidJUnit4::class)
class KeyboardPassProbe {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(280_000)).around(fake)
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val report = StringBuilder()
    private val game = Profile("Probe", "127.0.0.1", 4000, false, "", false)
    private val markers = mutableMapOf<String, SemanticsMatcher>()

    private lateinit var session: FakeEngine.Session

    private fun start() {
        markers["profiles"] = hasText(string(R.string.profiles_title))
        markers["game"] = hasTestTag(GAME_TITLE_TAG)
        markers["settings"] = hasText(string(R.string.settings_title))
        markers["about"] = hasText(string(R.string.about_title))
        markers["packages"] = hasText(string(R.string.packages_title, game.name))
        markers["history"] = hasText(string(R.string.history_title))
        session = fake.engine.nextSession()
        session.clear()
        session.synced(0)
        session.profiles(listOf(game), session.receive("listProfiles"))
        compose.waitUntil(10_000) { EngineClient.profiles == listOf(game) }
    }

    private fun finish() = fail("KEYBOARD PASS REPORT\n$report")

    @Test
    fun profilesAndEditor() {
        start()
        step("profiles") { walk("profiles") }
        step("editor") {
            activate(hasContentDescription(string(R.string.profile_edit, game.name)))
            walk("editor")
            esc("editor")
            back("profiles")
        }
        finish()
    }

    @Test
    fun settingsAndAbout() {
        start()
        step("settings") {
            activate(hasContentDescription(string(R.string.settings_title)))
            walk("settings hub")
            activate(hasText(string(R.string.settings_appearance)))
            walk("settings appearance")
            esc("settings appearance")
            esc("settings hub")
            back("profiles")
        }
        step("about") {
            activate(hasContentDescription(string(R.string.about_title)))
            walk("about")
            esc("about")
            back("profiles")
        }
        finish()
    }

    private fun openGame() {
        activate(hasContentDescription(string(R.string.profile_connect_to, game.name)))
        session.profiles(listOf(game), session.receive("openProfile"))
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(GAME_TITLE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        session.line(1, "a line of the game")
    }

    @Test
    fun gameHistoryAndMenu() {
        start()
        step("game") {
            openGame()
            walk("game")
            key(KeyEvent.KEYCODE_R, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
            record("game ctrl+R")
            walk("history")
            esc("history")
            compose.openGameMenu()
            record("game menu opened")
            walk("game menu")
            esc("game menu")
            esc("game")
        }
        finish()
    }

    @Test
    fun scriptsAndPackages() {
        start()
        step("scripts") {
            openGame()
            activate(hasContentDescription(string(R.string.scripts_open, game.name)))
            walk("scripts")
            esc("scripts")
        }
        step("packages") {
            compose.pickFromGameMenu(string(R.string.packages_open, game.name))
            walk("packages")
            esc("packages")
        }
        finish()
    }

    private fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            report.append("!! $name stopped: ${e.toString().take(300)}\n")
        }
    }

    /** Tab until focus cycles or sticks, then Shift+Tab the same, and the clickables Tab never reached. */
    private fun walk(screen: String) {
        val forward = cycle(shift = false)
        val backward = cycle(shift = true)
        val clickables = labels(compose.onAllNodes(hasClickAction()).fetchSemanticsNodes())
        val missed = clickables - forward.toSet()
        report.append("== $screen [${where()}]\n  Tab: ${forward.joinToString(" > ")}\n  Shift+Tab: ${backward.joinToString(" > ")}\n")
        if (missed.isNotEmpty()) report.append("  never focused by Tab: ${missed.joinToString(" | ")}\n")
    }

    private fun cycle(shift: Boolean): List<String> {
        val seen = mutableListOf<String>()
        var same = 0
        repeat(MAX_TABS) {
            key(KeyEvent.KEYCODE_TAB, if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
            val now = focused()
            if (seen.isNotEmpty() && now == seen.last()) {
                if (++same >= 2) {
                    seen.add("(stuck)")
                    return seen
                }
                return@repeat
            }
            same = 0
            if (seen.size > 1 && now == seen.first()) {
                seen.add("(cycle)")
                return seen
            }
            seen.add(now)
        }
        return seen
    }

    private fun esc(from: String) {
        key(KeyEvent.KEYCODE_ESCAPE, 0)
        record("Esc on $from")
    }

    private fun record(what: String) {
        report.append("-- $what -> [${where()}] focus ${focused()}\n")
    }

    private fun back(to: String) {
        if (where().contains(to)) return
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        if (!where().contains(to)) report.append("   (Back did not reach $to: ${where()})\n")
    }

    private fun where(): String = markers.filter { (_, m) -> compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }.keys.joinToString(",")

    private fun focused(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().let { nodes -> if (nodes.isEmpty()) "(none)" else labels(nodes).joinToString("+") }

    private fun labels(nodes: List<SemanticsNode>): List<String> = nodes.map { node ->
        val c = node.config
        val label = c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: c.getOrNull(SemanticsProperties.Text)?.joinToString()
            ?: c.getOrNull(SemanticsProperties.EditableText)?.text?.let { "edit:'$it'" }
            ?: "?"
        val role = c.getOrNull(SemanticsProperties.Role)?.toString()?.let { " ($it)" } ?: ""
        (label.take(40) + role).replace('\n', ' ')
    }.distinct()

    private fun key(code: Int, meta: Int) {
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            instrumentation.sendKeySync(KeyEvent(now, SystemClock.uptimeMillis(), action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD))
        }
        compose.waitForIdle()
        SystemClock.sleep(60)
        compose.waitForIdle()
    }

    private fun string(@StringRes id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun activate(label: SemanticsMatcher) {
        compose.waitUntil(10_000) { compose.onAllNodes(label and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(label and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private companion object {
        const val MAX_TABS = 30
    }
}
