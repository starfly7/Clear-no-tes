package io.github.starfly7.clearnotes.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF2E7D32),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8E6C9),
    secondary = Color(0xFF558B2F),
    surface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFFE8F5E9),
    onSurface = Color(0xFF1B1B1B),
    onSurfaceVariant = Color(0xFF424242),
    error = Color(0xFFC62828)
)

@Composable
fun ClearNotesTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColors, content = content)
}
