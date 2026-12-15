package com.astra.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DeepNavyBackground = Color(0xFF060A13)
val MidnightSurface = Color(0xFF0D1424)
val ElevatedCardNavy = Color(0xFF131C31)
val IndigoPurpleAccent = Color(0xFF6E6BF2)
val SoftVioletAccent = Color(0xFF8B7FF9)
val TextPrimaryWhite = Color(0xFFF1F5F9)
val TextMutedSlate = Color(0xFF94A3B8)

private val AstraDarkColorScheme = darkColorScheme(
    primary = IndigoPurpleAccent,
    secondary = SoftVioletAccent,
    background = DeepNavyBackground,
    surface = MidnightSurface,
    surfaceVariant = ElevatedCardNavy,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = TextPrimaryWhite,
    onSurface = TextPrimaryWhite,
    onSurfaceVariant = TextMutedSlate
)

@Composable
fun AstraAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AstraDarkColorScheme,
        content = content
    )
}
