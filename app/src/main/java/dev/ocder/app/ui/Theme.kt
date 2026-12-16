package dev.ocder.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFF4FD1C5),
    onPrimary = Color(0xFF00201D),
    secondary = Color(0xFF9AD0C8),
    background = Color(0xFF0F1B1A),
    surface = Color(0xFF14231F),
    surfaceVariant = Color(0xFF1D302C),
    error = Color(0xFFFF8A80),
)

@Composable
fun OcderTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, content = content)
