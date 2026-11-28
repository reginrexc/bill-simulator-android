package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val themeProfile by ThemeManager.currentTheme.collectAsState()

    val baseColorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val colorScheme = when (themeProfile) {
        ThemeProfile.PROFESSIONAL -> baseColorScheme
        ThemeProfile.OCEAN -> baseColorScheme.copy(
            primary = OceanPrimary,
            secondary = OceanSecondary,
            tertiary = OceanTertiary,
            primaryContainer = if (!darkTheme) OceanPrimaryContainer else baseColorScheme.primaryContainer,
            onPrimaryContainer = if (!darkTheme) OceanOnPrimaryContainer else baseColorScheme.onPrimaryContainer,
            background = if (!darkTheme) OceanBackground else baseColorScheme.background,
            surface = if (!darkTheme) OceanSurface else baseColorScheme.surface,
            surfaceVariant = if (!darkTheme) OceanSurfaceVariant else baseColorScheme.surfaceVariant,
            outlineVariant = if (!darkTheme) OceanOutlineVariant else baseColorScheme.outlineVariant
        )
        ThemeProfile.FOREST -> baseColorScheme.copy(
            primary = ForestPrimary,
            secondary = ForestSecondary,
            tertiary = ForestTertiary,
            primaryContainer = if (!darkTheme) ForestPrimaryContainer else baseColorScheme.primaryContainer,
            onPrimaryContainer = if (!darkTheme) ForestOnPrimaryContainer else baseColorScheme.onPrimaryContainer,
            background = if (!darkTheme) ForestBackground else baseColorScheme.background,
            surface = if (!darkTheme) ForestSurface else baseColorScheme.surface,
            surfaceVariant = if (!darkTheme) ForestSurfaceVariant else baseColorScheme.surfaceVariant,
            outlineVariant = if (!darkTheme) ForestOutlineVariant else baseColorScheme.outlineVariant
        )
        ThemeProfile.SUNSET -> baseColorScheme.copy(
            primary = SunsetPrimary,
            secondary = SunsetSecondary,
            tertiary = SunsetTertiary,
            primaryContainer = if (!darkTheme) SunsetPrimaryContainer else baseColorScheme.primaryContainer,
            onPrimaryContainer = if (!darkTheme) SunsetOnPrimaryContainer else baseColorScheme.onPrimaryContainer,
            background = if (!darkTheme) SunsetBackground else baseColorScheme.background,
            surface = if (!darkTheme) SunsetSurface else baseColorScheme.surface,
            surfaceVariant = if (!darkTheme) SunsetSurfaceVariant else baseColorScheme.surfaceVariant,
            outlineVariant = if (!darkTheme) SunsetOutlineVariant else baseColorScheme.outlineVariant
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
