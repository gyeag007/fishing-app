package com.fishingapp.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color

private val RiverGreen = Color(0xFF155B4A)
private val DeepRiver = Color(0xFF0B3D36)
private val SpringGreen = Color(0xFF83B79A)
private val WarmSand = Color(0xFFF4F1E8)
private val RiverInk = Color(0xFF1C2A27)
private val MutedInk = Color(0xFF586761)
private val PaleWater = Color(0xFFE7F0EC)

private val LightColors = lightColorScheme(
    primary = RiverGreen,
    onPrimary = Color.White,
    primaryContainer = PaleWater,
    onPrimaryContainer = DeepRiver,
    secondary = Color(0xFF627B58),
    tertiary = Color(0xFFB56B3B),
    background = WarmSand,
    surface = Color(0xFFFFFEFA),
    onSurface = RiverInk,
    onSurfaceVariant = MutedInk,
    error = Color(0xFF9B3531),
)

private val DarkColors = darkColorScheme(
    primary = SpringGreen,
    onPrimary = DeepRiver,
    primaryContainer = Color(0xFF204E43),
    onPrimaryContainer = Color(0xFFD9F1E5),
    secondary = Color(0xFFB5CBAA),
    tertiary = Color(0xFFE4A276),
    background = Color(0xFF101B18),
    surface = Color(0xFF17231F),
    onSurface = Color(0xFFE4ECE7),
    onSurfaceVariant = Color(0xFFBAC8C1),
)

@Composable
fun FishingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
