package org.mudlet.android.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import org.mudlet.android.data.Settings
import org.mudlet.android.ui.television

/**
 * Material 3, light or dark as the system is set, in the wallpaper's colours (Android 12 and later) while
 * [wallpaperColours] is on, else in Mudlet's own. Material's type and shape scales; text sizes are in sp, so they
 * follow the system font scale. The game's own colours (the console, the windows, labels and bars the scripts draw)
 * do not come from here. On a TV, what has the remote's focus is marked more strongly than Material's own.
 */
@Composable
fun MudletTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    wallpaperColours: Boolean = Settings.wallpaperColours.value,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // Android recreates the activity when the wallpaper's colours change, so these keys are all it depends on
    val colors = remember(context, darkTheme, wallpaperColours) { mudletColorScheme(context, darkTheme, wallpaperColours) }
    val tv = LocalConfiguration.current.television
    MaterialTheme(colorScheme = colors) {
        if (tv) CompositionLocalProvider(LocalRippleConfiguration provides TV_RIPPLE, content = content) else content()
    }
}

// Material's focused state layer, a tenth of the content colour, is lost from across a room; the rest are Material's
private val TV_RIPPLE = RippleConfiguration(rippleAlpha = RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.32f, hoveredAlpha = 0.08f, pressedAlpha = 0.1f))

/** The wallpaper's colours where the system has them (Android 12 and later) and [wallpaper] asks for them, else Mudlet's. */
fun mudletColorScheme(context: Context, dark: Boolean, wallpaper: Boolean): ColorScheme = when {
    wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    dark -> MudletDarkColors
    else -> MudletLightColors
}

/** Whether this device can theme the app from the wallpaper, and so whether the setting is offered. */
val wallpaperColoursAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
