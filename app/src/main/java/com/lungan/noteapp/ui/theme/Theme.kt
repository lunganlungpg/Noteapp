package com.lungan.noteapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val PaperColorScheme = lightColorScheme(
    primary = AccentOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9B8),
    onPrimaryContainer = AccentOrangeDeep,
    secondary = AccentBlue,
    onSecondary = Color.White,
    tertiary = AccentGreen,
    onTertiary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF2EBDB),
    onSurfaceVariant = InkSoft,
    outline = PaperLine,
    outlineVariant = GridLine,
    error = AccentRed,
    onError = Color.White
)

@Composable
fun NoteappTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // App is intentionally light-paper only; dark theme forced off.
    MaterialTheme(
        colorScheme = PaperColorScheme,
        typography = NoteappTypography,
        content = content
    )
}
