package io.github.starfly7.clearnotes.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.data.ThemeMode

private val LightColors = lightColorScheme(
    // Low-vision contrast (audited 2026-12-27): primary is dark enough to
    // stay at least 4.5:1 as text on every surface it lands on, including
    // the Material dialog container (surfaceContainerHigh) — the previous
    // 0xFF2E7D32 measured only 4.19:1 there. 0xFF1B5E20 is the green the
    // launcher icon already uses. outlineVariant is set to the outline
    // value so dividers and boundaries stay visible (the Material default
    // measured 1.63:1).
    primary = Color(0xFF1B5E20),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8E6C9),
    secondary = Color(0xFF33691E),
    outlineVariant = Color(0xFF79747E),
    surface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFFE8F5E9),
    onSurface = Color(0xFF1B1B1B),
    onSurfaceVariant = Color(0xFF424242),
    error = Color(0xFFC62828)
)

// Low-vision text sizes (Kimberly's standard, 2026-12-28): button
// labels must be readable without a magnifier or high contrast.
// Material's default button label (labelLarge) is 14sp, which is too
// small, so every button that does not set its own size gets 18sp
// from here; buttons that do set a size are set to 18sp at the call
// site. Dialog and explanatory text (bodyMedium, 14sp by default)
// is raised to 16sp the same way. Sizes stay in sp, so the system
// font-size setting still scales everything.
private val ClearTypography = Typography(
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.1.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.25.sp
    )
)

private val DarkColors = darkColorScheme(
    // Dark counterpart of the low-vision light scheme: the primary
    // is a light green that stays at least 4.5:1 as text on the dark
    // surfaces it lands on, and text colors stay near-white on
    // near-black so body text keeps the same contrast the light
    // scheme gives. outlineVariant matches the light scheme's rule:
    // dividers and boundaries stay clearly visible.
    primary = Color(0xFF81C784),
    onPrimary = Color(0xFF003300),
    primaryContainer = Color(0xFF1B5E20),
    onPrimaryContainer = Color(0xFFC8E6C9),
    secondary = Color(0xFFAED581),
    outlineVariant = Color(0xFF938F99),
    surface = Color(0xFF121212),
    surfaceVariant = Color(0xFF1E2B1E),
    onSurface = Color(0xFFF1F1F1),
    onSurfaceVariant = Color(0xFFCACACA),
    error = Color(0xFFEF9A9A)
)

@Composable
fun ClearNotesTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = ClearTypography,
        content = content
    )
}
