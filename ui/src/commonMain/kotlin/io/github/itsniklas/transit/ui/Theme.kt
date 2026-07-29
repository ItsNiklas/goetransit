package io.github.itsniklas.transit.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * A sky-and-horizon palette: deep blue for chrome, warm amber for the sun path and for
 * anything that means "this is the shot".
 */
private val Sky = Color(0xFF1B4B8F)
private val SkyLight = Color(0xFFD7E3F8)
private val Amber = Color(0xFFE08700)
private val AmberLight = Color(0xFFFFE2B0)
private val Teal = Color(0xFF00796B)

private val LightScheme = lightColorScheme(
    primary = Sky,
    onPrimary = Color.White,
    primaryContainer = SkyLight,
    onPrimaryContainer = Color(0xFF06214A),
    secondary = Amber,
    onSecondary = Color.White,
    secondaryContainer = AmberLight,
    onSecondaryContainer = Color(0xFF3B2200),
    tertiary = Teal,
    surface = Color(0xFFFCFCFF),
    surfaceVariant = Color(0xFFE2E6EE),
    onSurfaceVariant = Color(0xFF44474E),
    error = Color(0xFFB3261E),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFA9C7FF),
    onPrimary = Color(0xFF06214A),
    primaryContainer = Color(0xFF12386E),
    onPrimaryContainer = SkyLight,
    secondary = Color(0xFFFFB951),
    onSecondary = Color(0xFF3B2200),
    secondaryContainer = Color(0xFF5A3E00),
    onSecondaryContainer = AmberLight,
    tertiary = Color(0xFF54DBC8),
    surface = Color(0xFF111318),
    surfaceVariant = Color(0xFF44474E),
    onSurfaceVariant = Color(0xFFC4C6CF),
    error = Color(0xFFF2B8B5),
)

@Composable
fun TransitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        content = content,
    )
}
