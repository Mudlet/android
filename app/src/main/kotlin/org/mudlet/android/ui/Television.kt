package org.mudlet.android.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/** Whether the app is on a TV, Android TV or Google TV, as the system's UI mode says. */
val Configuration.television: Boolean get() = uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

private val TV_SIDE = 48.dp
private val TV_EDGE = 27.dp

/** The margins Android's TV guidelines keep clear at the screen's edges, which a TV may crop (overscan). */
private val TV_OVERSCAN = PaddingValues(horizontal = TV_SIDE, vertical = TV_EDGE)

/** [content] inside [TV_OVERSCAN] on a TV, with the margins in the theme's background; elsewhere [content] alone. */
@Composable
fun OverscanSafe(content: @Composable () -> Unit) {
    if (!LocalConfiguration.current.television) return content()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(TV_OVERSCAN)) { content() }
}

/**
 * [TV_OVERSCAN] on a TV, nothing elsewhere: for a sheet's or a tall dialog's content, as each is a window of its own
 * that [OverscanSafe] does not reach.
 */
@Composable
fun overscanInsets(): WindowInsets = if (LocalConfiguration.current.television) WindowInsets(TV_SIDE, TV_EDGE, TV_SIDE, TV_EDGE) else WindowInsets(0)

/** A ModalBottomSheet's content insets, Material's own (the safe area above and below) with [overscanInsets]. */
@Composable
fun sheetInsets(): WindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical).union(overscanInsets())
