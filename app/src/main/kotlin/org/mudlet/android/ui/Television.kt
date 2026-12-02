package org.mudlet.android.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/** Whether the app is on a TV, Android TV or Google TV, as the system's UI mode says. */
val Configuration.television: Boolean get() = uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

/** The margins Android's TV guidelines keep clear at the screen's edges, which a TV may crop (overscan). */
private val TV_OVERSCAN = PaddingValues(horizontal = 48.dp, vertical = 27.dp)

/** [content] inside [TV_OVERSCAN] on a TV, with the margins in the theme's background; elsewhere [content] alone. */
@Composable
fun OverscanSafe(content: @Composable () -> Unit) {
    if (!LocalConfiguration.current.television) return content()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(TV_OVERSCAN)) { content() }
}
