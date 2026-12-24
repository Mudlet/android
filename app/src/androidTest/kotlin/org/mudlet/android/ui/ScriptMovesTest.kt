package org.mudlet.android.ui

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mudlet.android.R
import org.mudlet.android.data.Settings

/**
 * Moving and reordering in the library of each of the script editor's designs, against a fake engine: the menu a long
 * press on a row opens and the same moves as TalkBack's actions on it, where each says the item now is, a package's
 * folder moved into another, and a module's that says why it stays.
 */
@RunWith(Parameterized::class)
class ScriptMovesTest(private val design: Settings.ScriptEditorDesign) {
    private val fake = FakeEngineRule()
    private val compose = createAndroidComposeRule<MainActivity>()
    private val t = ScriptDesignHarness(compose, fake)

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(MainThreadTimeout(ScriptDesignHarness.TIMEOUT_MS)).around(fake)
        .around(ScriptEditorDesignRule(design))
        .around(if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else RuleChain.emptyRuleChain())
        .around(compose)

    private val combat = t.node(1, 0, "Combat", folder = true)
    private val greet = t.node(3, 0, "Greet")
    private val wave = t.node(4, 0, "Wave")
    private val shared = t.node(5, 0, "shared", folder = true, packageName = "shared")
    private val synced = t.node(6, 0, "synced", folder = true, packageName = "synced", pinned = true)

    @Before
    fun openTheLibrary() {
        compose.enableAccessibilityChecksOfWhatShows()
        t.lists["trigger"] = mutableListOf(combat, greet, wave, shared, synced)
        t.openGame()
        t.openLibrary()
    }

    // Its place as the library counts it: One page has the two items apart from the three folders
    private fun place(name: String, among: Int, items: Int) = if (design == Settings.ScriptEditorDesign.ONE_PAGE) t.string(R.string.scripts_stepped_top, name, items, 2) else t.string(R.string.scripts_stepped_top, name, among, 5)

    private fun labels(vararg ids: Int) = ids.map { t.string(it) }

    @Test
    fun anItemMovesAPlaceByItsMenuAndByTalkBacksActionsAndSaysWhereItIs() {
        // One page lists the folders after the items, so there an item steps over items only, and Greet is first of them
        val first = if (design == Settings.ScriptEditorDesign.ONE_PAGE) labels(R.string.scripts_move_to, R.string.scripts_move_down) else labels(R.string.scripts_move_to, R.string.scripts_move_up, R.string.scripts_move_down)
        assertEquals(first, t.actionsOf("Greet").map { it.label })

        t.openMenuOf("Wave")
        t.activate(t.menuItem(t.string(R.string.scripts_move_up)))
        assertEquals("item, parent, position", listOf(4, 0, 1), t.moved("trigger", listOf(combat, wave, greet, shared, synced)))
        t.waitFor(hasText(place("Wave", 2, 1)))

        // Straight after, as TalkBack does it: the new place is said in the old one's turn
        val down = t.actionsOf("Wave").single { it.label == t.string(R.string.scripts_move_down) }
        compose.runOnUiThread { assertTrue(down.action()) }
        assertEquals("item, parent, position", listOf(4, 0, 2), t.moved("trigger", listOf(combat, greet, wave, shared, synced)))
        t.waitFor(hasText(place("Wave", 3, 2)))
        compose.onNode(hasText(place("Wave", 2, 1))).assertDoesNotExist()
    }

    @Test
    fun aPackagesFolderMovesIntoAnotherAndTheFirstFolderHasNoneToStepOver() {
        t.openMenuOf("shared")
        compose.onNode(t.menuItem(t.string(R.string.scripts_move_up))).assertIsEnabled()
        t.activate(t.menuItem(t.string(R.string.scripts_move_to)))
        t.waitFor(hasText(t.string(R.string.scripts_move_title, "shared")))
        // What an uninstall of the package then leaves
        t.waitFor(hasText(t.string(R.string.scripts_move_package, "shared")))
        // And what Mudlet does with what goes into a module
        t.waitFor(t.menuItem("synced") and hasText(t.string(R.string.scripts_move_in_module)))
        t.activate(t.menuItem("Combat"))
        val inside = t.node(5, 1, "shared", folder = true, packageName = "shared")
        assertEquals("item, parent, position", listOf(5, 1, 0), t.moved("trigger", listOf(combat, inside, greet, wave, synced)))
        t.waitFor(hasText(t.string(R.string.scripts_moved, "shared", "Combat")))

        t.openMenuOf("Combat")
        compose.onNode(t.menuItem(t.string(R.string.scripts_move_up))).assertIsNotEnabled()
    }

    @Test
    fun aModulesFolderSaysWhyItStays() {
        assertEquals(emptyList<String>(), t.actionsOf("synced").map { it.label })
        t.openMenuOf("synced")
        t.waitFor(hasText(t.string(R.string.scripts_move_module)) and !hasAnyAncestor(t.library))
        compose.onNode(t.menuItem(t.string(R.string.scripts_move_to))).assertDoesNotExist()
        t.checkAccessibility()
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun designs() = Settings.ScriptEditorDesign.entries
    }
}
