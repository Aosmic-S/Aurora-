package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val AuroraDarkColorScheme = darkColorScheme(
    primary = AuroraPureWhite,
    onPrimary = AuroraBackground,
    primaryContainer = AuroraSurfaceElevated,
    onPrimaryContainer = AuroraTextPrimary,
    secondary = AuroraWarmGold,
    onSecondary = AuroraBackground,
    secondaryContainer = AuroraSurfaceElevated,
    onSecondaryContainer = AuroraWarmGold,
    tertiary = AuroraCyan,
    onTertiary = AuroraBackground,
    background = AuroraBackground,
    onBackground = AuroraTextPrimary,
    surface = AuroraSurface,
    onSurface = AuroraTextPrimary,
    surfaceVariant = AuroraSurfaceElevated,
    onSurfaceVariant = AuroraTextSecondary,
    outline = AuroraBorderSubtle,
    error = AuroraStatusRed,
    onError = Color.Black
)

@Composable
fun AuroraTheme(
    accentColor: Color = AuroraWarmGold,
    content: @Composable () -> Unit
) {
    val dynamicScheme = AuroraDarkColorScheme.copy(
        primary = accentColor,
        secondary = accentColor
    )
    MaterialTheme(
        colorScheme = dynamicScheme,
        typography = Typography,
        content = content
    )
}
