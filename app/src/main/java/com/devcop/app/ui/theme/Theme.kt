package com.devcop.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

fun getDarkColorScheme(accent: String) = when (accent) {
    "Emerald" -> darkColorScheme(
        primary = Color(0xFF10B981),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF047857),
        background = Color(0xFF0F172A),
        surface = Color(0xFF1E293B),
        onBackground = Color(0xFFF8FAFC),
        onSurface = Color(0xFFF1F5F9),
        secondary = Color(0xFF34D399)
    )
    "Crimson" -> darkColorScheme(
        primary = Color(0xFFEF4444),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFB91C1C),
        background = Color(0xFF0F172A),
        surface = Color(0xFF1E293B),
        onBackground = Color(0xFFF8FAFC),
        onSurface = Color(0xFFF1F5F9),
        secondary = Color(0xFFF87171)
    )
    "Amber" -> darkColorScheme(
        primary = Color(0xFFF59E0B),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD97706),
        background = Color(0xFF0F172A),
        surface = Color(0xFF1E293B),
        onBackground = Color(0xFFF8FAFC),
        onSurface = Color(0xFFF1F5F9),
        secondary = Color(0xFFFBBF24)
    )
    "Blue" -> darkColorScheme(
        primary = Color(0xFF3B82F6),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF1D4ED8),
        background = Color(0xFF0F172A),
        surface = Color(0xFF1E293B),
        onBackground = Color(0xFFF8FAFC),
        onSurface = Color(0xFFF1F5F9),
        secondary = Color(0xFF60A5FA)
    )
    else -> darkColorScheme( // Indigo
        primary = Color(0xFF6366F1),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF4338CA),
        background = Color(0xFF0F172A),
        surface = Color(0xFF1E293B),
        onBackground = Color(0xFFF8FAFC),
        onSurface = Color(0xFFF1F5F9),
        secondary = Color(0xFF10B981)
    )
}

fun getLightColorScheme(accent: String) = when (accent) {
    "Emerald" -> lightColorScheme(
        primary = Color(0xFF059669),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFA7F3D0),
        background = Color(0xFFF8FAFC),
        surface = Color(0xFFFFFFFF),
        onBackground = Color(0xFF0F172A),
        onSurface = Color(0xFF1E293B),
        secondary = Color(0xFF10B981)
    )
    "Crimson" -> lightColorScheme(
        primary = Color(0xFFDC2626),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFECACA),
        background = Color(0xFFF8FAFC),
        surface = Color(0xFFFFFFFF),
        onBackground = Color(0xFF0F172A),
        onSurface = Color(0xFF1E293B),
        secondary = Color(0xFFEF4444)
    )
    "Amber" -> lightColorScheme(
        primary = Color(0xFFD97706),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFEF3C7),
        background = Color(0xFFF8FAFC),
        surface = Color(0xFFFFFFFF),
        onBackground = Color(0xFF0F172A),
        onSurface = Color(0xFF1E293B),
        secondary = Color(0xFFF59E0B)
    )
    "Blue" -> lightColorScheme(
        primary = Color(0xFF2563EB),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDBEAFE),
        background = Color(0xFFF8FAFC),
        surface = Color(0xFFFFFFFF),
        onBackground = Color(0xFF0F172A),
        onSurface = Color(0xFF1E293B),
        secondary = Color(0xFF3B82F6)
    )
    else -> lightColorScheme( // Indigo
        primary = Color(0xFF4F46E5),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE0E7FF),
        background = Color(0xFFF8FAFC),
        surface = Color(0xFFFFFFFF),
        onBackground = Color(0xFF0F172A),
        onSurface = Color(0xFF1E293B),
        secondary = Color(0xFF059669)
    )
}

@Composable
fun DevCopTheme(
    themeMode: String = "System Default",
    accentColor: String = "Indigo",
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        "Dark" -> true
        "Light" -> false
        else -> isSystemInDarkTheme()
    }

    val colorScheme = if (darkTheme) {
        getDarkColorScheme(accentColor)
    } else {
        getLightColorScheme(accentColor)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
