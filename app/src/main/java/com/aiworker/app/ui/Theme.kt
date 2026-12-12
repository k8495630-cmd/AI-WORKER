package com.aiworker.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF3949AB), onPrimary = Color.White,
    primaryContainer = Color(0xFFE8EAF6), secondary = Color(0xFFFFA000),
    background = Color(0xFFF7F8FC), surface = Color.White
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9FA8DA), onPrimary = Color(0xFF1A237E),
    primaryContainer = Color(0xFF283593), secondary = Color(0xFFFFC107),
    background = Color(0xFF101218), surface = Color(0xFF1A1C24)
)

@Composable
fun AiWorkerTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
