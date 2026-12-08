package com.ilauncher.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LauncherColors = darkColorScheme(
    primary = Color(0xFF5D7FCC),
    secondary = Color(0xFFB6A4D8),
    background = Color(0xFF7389C8),
    surface = Color(0xFFEEF1F8),
    onPrimary = Color.White,
    onBackground = Color.White,
    onSurface = Color(0xFF172033)
)

@Composable
fun ILauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LauncherColors, content = content)
}
