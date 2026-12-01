package com.alraad.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkScheme =
    darkColorScheme(
        primary = AlRaadColors.Primary,
        onPrimary = Color.White,
        secondary = AlRaadColors.AccentGold,
        background = AlRaadColors.Background,
        surface = AlRaadColors.Surface,
        surfaceVariant = AlRaadColors.SurfaceElevated,
        outline = AlRaadColors.Border,
        onBackground = AlRaadColors.TextPrimary,
        onSurface = AlRaadColors.TextPrimary,
        onSurfaceVariant = AlRaadColors.TextSecondary,
        error = AlRaadColors.Error,
    )

@Composable
fun AlRaadTheme(
    // forced dark-first
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    // Intentionally ignore light theme to avoid flash
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = AlRaadTypography,
        shapes = AlRaadMaterialShapes,
        content = content,
    )
}
