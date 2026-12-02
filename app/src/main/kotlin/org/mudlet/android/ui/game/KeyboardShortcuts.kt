package org.mudlet.android.ui.game

import android.content.Context
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.annotation.StringRes
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent

internal enum class DesktopShortcut(val keyCode: Int, @StringRes val label: Int) {
    SCRIPTS(AndroidKeyEvent.KEYCODE_E, R.string.shortcut_scripts),
    SETTINGS(AndroidKeyEvent.KEYCODE_P, R.string.shortcut_settings),
    MAP(AndroidKeyEvent.KEYCODE_M, R.string.shortcut_map),
    CONNECT(AndroidKeyEvent.KEYCODE_C, R.string.shortcut_profiles),
    DISCONNECT(AndroidKeyEvent.KEYCODE_D, R.string.connection_disconnect),
    RECONNECT(AndroidKeyEvent.KEYCODE_R, R.string.connection_reconnect),
    CLOSE(AndroidKeyEvent.KEYCODE_W, R.string.shortcut_close),
}

/**
 * Which of the main window's shortcuts desktop Mudlet gives off macOS (`mudlet.cpp`) [event] is, for the screens the
 * app has: Alt+E the scripts, Alt+P the settings, Alt+M the map, Alt+C the games, Alt+D, Alt+R and Alt+W disconnect,
 * reconnect and close the game. As a QShortcut there, it beats a key binding on the same key.
 */
internal fun desktopShortcut(event: ComposeKeyEvent): DesktopShortcut? {
    // The left Alt alone: the right one is AltGr on most layouts, which types
    val leftAlt = event.nativeKeyEvent.metaState and AndroidKeyEvent.META_ALT_LEFT_ON != 0
    if (!leftAlt || event.isCtrlPressed || event.isShiftPressed || event.isMetaPressed) return null
    return DesktopShortcut.entries.firstOrNull { it.keyCode == event.nativeKeyEvent.keyCode }
}

/**
 * The game screen's keys, for Android's list of keyboard shortcuts (Meta+/, `Activity.onProvideKeyboardShortcuts`).
 * [caretKey] is the front game's, which the game screen takes before Tab's word completion and Ctrl+Tab's game
 * switching, so a key it takes is listed as the caret's alone.
 */
internal fun gameShortcuts(context: Context, caretKey: Settings.CaretKey): KeyboardShortcutGroup {
    fun item(@StringRes label: Int, keyCode: Int, modifiers: Int = 0) = KeyboardShortcutInfo(context.getString(label), keyCode, modifiers)
    val tab = AndroidKeyEvent.KEYCODE_TAB
    val ctrl = AndroidKeyEvent.META_CTRL_ON
    val items = DesktopShortcut.entries.mapTo(mutableListOf()) { item(it.label, it.keyCode, AndroidKeyEvent.META_ALT_ON) }
    items += item(R.string.console_search, AndroidKeyEvent.KEYCODE_F, ctrl)
    items += item(R.string.shortcut_history, AndroidKeyEvent.KEYCODE_R, ctrl)
    if (caretKey != Settings.CaretKey.CTRL_TAB) {
        items += item(R.string.shortcut_next_game, tab, ctrl)
        items += item(R.string.shortcut_previous_game, tab, ctrl or AndroidKeyEvent.META_SHIFT_ON)
    }
    if (caretKey != Settings.CaretKey.TAB) items += item(R.string.shortcut_complete, tab)
    items += item(R.string.shortcut_earlier_command, AndroidKeyEvent.KEYCODE_DPAD_UP)
    items += item(R.string.shortcut_later_command, AndroidKeyEvent.KEYCODE_DPAD_DOWN)
    when (caretKey) {
        Settings.CaretKey.NONE -> Unit
        Settings.CaretKey.TAB -> items += item(R.string.shortcut_caret, tab)
        Settings.CaretKey.CTRL_TAB -> items += item(R.string.shortcut_caret, tab, ctrl)
        Settings.CaretKey.F6 -> items += item(R.string.shortcut_caret, AndroidKeyEvent.KEYCODE_F6)
    }
    return KeyboardShortcutGroup(context.getString(R.string.shortcuts_game), items)
}
