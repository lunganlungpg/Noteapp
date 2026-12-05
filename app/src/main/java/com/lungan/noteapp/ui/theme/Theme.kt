package com.lungan.noteapp.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = InkBlue, onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4F2), onPrimaryContainer = InkBlue,
    secondary = Terracotta, onSecondary = Color.White,
    secondaryContainer = Color(0xFFF7DCD4), onSecondaryContainer = Color(0xFF5A1F12),
    tertiary = Sage, onTertiary = Color.White,
    background = Desk, onBackground = Graphite,
    surface = Paper, onSurface = Graphite,
    surfaceVariant = PaperDeep, onSurfaceVariant = Color(0xFF5C6068),
    surfaceContainer = PaperDeep, surfaceContainerHigh = Color(0xFFEFE9DE), surfaceContainerLow = Paper,
    outline = Color(0xFFCFC7B8), outlineVariant = Color(0xFFE3DCCF)
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C1EE), onPrimary = Color(0xFF0E1A30),
    primaryContainer = Color(0xFF2C3D5E), onPrimaryContainer = Color(0xFFDCE4F2),
    secondary = Color(0xFFF0A38F), onSecondary = Color(0xFF4A1508),
    tertiary = Color(0xFF9CCBAE),
    background = NightDesk, onBackground = NightInk,
    surface = NightSurface, onSurface = NightInk,
    surfaceVariant = Color(0xFF2A2E37), onSurfaceVariant = Color(0xFFB9B4A9),
    surfaceContainer = Color(0xFF252831), surfaceContainerHigh = Color(0xFF2C3039), surfaceContainerLow = NightSurface,
    outline = Color(0xFF4A4F5A), outlineVariant = Color(0xFF353943)
)

/** Follows the system light/dark setting. The writing paper itself always stays paper-coloured. */
@Composable
fun NoteappTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = AppTypography, content = content)
}
