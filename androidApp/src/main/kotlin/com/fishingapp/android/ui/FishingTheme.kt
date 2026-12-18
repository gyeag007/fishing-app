package com.fishingapp.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal val RiverBlue = Color(0xFF0756A4)
internal val Sun = Color(0xFFFFBC35)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0065B9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEEFF),
    onPrimaryContainer = Color(0xFF063F77),
    secondary = Color(0xFF007266),
    secondaryContainer = Color(0xFFDCEEFF),
    onSecondaryContainer = Color(0xFF0756A4),
    tertiary = Color(0xFF975100),
    background = Color(0xFFEFF4FA),
    onBackground = Color(0xFF102840),
    surface = Color.White,
    surfaceContainer = Color.White,
    surfaceVariant = Color(0xFFE9F1FA),
    onSurface = Color(0xFF102840),
    onSurfaceVariant = Color(0xFF49627A),
    outlineVariant = Color(0xFFD4E1ED),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8ECCFF),
    onPrimary = Color(0xFF00365F),
    primaryContainer = Color(0xFF163E63),
    onPrimaryContainer = Color(0xFFDDEFFF),
    secondary = Color(0xFF76DCC9),
    secondaryContainer = Color(0xFF173D61),
    onSecondaryContainer = Color(0xFF9ED4FF),
    tertiary = Color(0xFFFFC175),
    background = Color(0xFF081625),
    onBackground = Color(0xFFE7F2FF),
    surface = Color(0xFF11253B),
    surfaceContainer = Color(0xFF11253B),
    surfaceVariant = Color(0xFF1B344D),
    onSurface = Color(0xFFE7F2FF),
    onSurfaceVariant = Color(0xFFB2C9DD),
    outlineVariant = Color(0xFF304B64),
)

@Composable
fun FishingTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}
