package com.aiworker.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Brand {
    val Blue = Color(0xFF4F7CFF)
    val Purple = Color(0xFF9B5CFF)
    val Cyan = Color(0xFF22D3EE)
    val Green = Color(0xFF22C55E)
    val Amber = Color(0xFFF59E0B)
    val Red = Color(0xFFFF4D6D)
    val gradient: Brush get() = Brush.linearGradient(listOf(Blue, Purple))
    val gradientSoft: Brush get() = Brush.linearGradient(listOf(Blue.copy(alpha = 0.18f), Purple.copy(alpha = 0.18f)))
}

private val Dark = darkColorScheme(
    primary = Brand.Blue, onPrimary = Color.White,
    primaryContainer = Color(0xFF1B2550), onPrimaryContainer = Color(0xFFDDE4FF),
    secondary = Brand.Purple, onSecondary = Color.White,
    secondaryContainer = Color(0xFF2A1B4D), onSecondaryContainer = Color(0xFFEBDDFF),
    tertiary = Brand.Cyan,
    background = Color(0xFF05070F), onBackground = Color(0xFFE8ECF8),
    surface = Color(0xFF0D1222), onSurface = Color(0xFFE8ECF8),
    surfaceVariant = Color(0xFF161C33), onSurfaceVariant = Color(0xFFAAB3CF),
    outline = Color(0xFF2A3354), outlineVariant = Color(0xFF1E2642),
    error = Brand.Red, onError = Color.White
)

private val Light = lightColorScheme(
    primary = Color(0xFF3A5BFF), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E8FF), onPrimaryContainer = Color(0xFF0F1D5C),
    secondary = Color(0xFF7C3AED), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE3FF), onSecondaryContainer = Color(0xFF2A0D63),
    tertiary = Color(0xFF0891B2),
    background = Color(0xFFF5F7FF), onBackground = Color(0xFF0B1020),
    surface = Color.White, onSurface = Color(0xFF0B1020),
    surfaceVariant = Color(0xFFEBEFFC), onSurfaceVariant = Color(0xFF4A5575),
    outline = Color(0xFFCBD3EE), outlineVariant = Color(0xFFE1E6F7),
    error = Color(0xFFE11D48), onError = Color.White
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp)
)

private val base = Typography()
private val AppType = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
)

val LocalIsDark = staticCompositionLocalOf { true }

@Composable
fun AiWorkerTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalIsDark provides dark) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = AppShapes, typography = AppType, content = content)
    }
}
