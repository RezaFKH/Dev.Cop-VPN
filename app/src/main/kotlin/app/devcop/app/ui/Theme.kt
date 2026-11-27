package app.devcop.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Amber = Color(0xFFE8A33D)
private val AmberDark = Color(0xFFB97F22)
private val Ink = Color(0xFF12141A)
private val InkLight = Color(0xFFF4F1EA)
private val Teal = Color(0xFF3FB8AF)

private val DarkColors = darkColorScheme(
    primary = Amber,
    onPrimary = Ink,
    secondary = Teal,
    background = Ink,
    onBackground = InkLight,
    surface = Color(0xFF1B1E26),
    onSurface = InkLight,
)

private val LightColors = lightColorScheme(
    primary = AmberDark,
    onPrimary = Color.White,
    secondary = Color(0xFF1F7A74),
    background = InkLight,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
)

@Composable
fun DevCopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
