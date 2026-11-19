package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

/** User-selectable theme modes, persisted in DataStore. */
enum class AppThemeMode(val displayName: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System Default"),
    PEACH("Peach"),
    CREAM("Cream"),
    GREEN_NATURE("Green Nature"),
    ROSE("Rose"),
    AMOLED_DARK("AMOLED Dark");

    companion object {
        fun fromName(name: String?): AppThemeMode =
            entries.firstOrNull { it.name == name } ?: PEACH
    }
}

fun resolvePalette(mode: AppThemeMode, systemDark: Boolean): HealthMindPalette = when (mode) {
    AppThemeMode.LIGHT -> HealthMindPalette.light()
    AppThemeMode.DARK -> HealthMindPalette.dark()
    AppThemeMode.SYSTEM -> if (systemDark) HealthMindPalette.dark() else HealthMindPalette.light()
    AppThemeMode.PEACH -> HealthMindPalette.peach()
    AppThemeMode.CREAM -> HealthMindPalette.cream()
    AppThemeMode.GREEN_NATURE -> HealthMindPalette.greenNature()
    AppThemeMode.ROSE -> HealthMindPalette.rose()
    AppThemeMode.AMOLED_DARK -> HealthMindPalette.amoledDark()
}

private fun buildColorScheme(p: HealthMindPalette) = if (p.isDark) {
    darkColorScheme(
        primary = p.primaryTerracotta,
        onPrimary = p.warmBackground,
        primaryContainer = p.primaryLight,
        onPrimaryContainer = p.textPrimary,
        secondary = p.secondaryPeach,
        onSecondary = p.textPrimary,
        background = p.warmBackground,
        onBackground = p.textPrimary,
        surface = p.warmSurface,
        onSurface = p.textPrimary,
        surfaceVariant = p.warmSurfaceVariant,
        onSurfaceVariant = p.textSecondary,
        outline = p.warmBorder,
        error = p.healthDanger,
        onError = p.warmBackground
    )
} else {
    lightColorScheme(
        primary = p.primaryTerracotta,
        onPrimary = p.warmSurface,
        primaryContainer = p.secondaryPeach,
        onPrimaryContainer = p.textPrimary,
        secondary = p.primaryLight,
        onSecondary = p.warmSurface,
        background = p.warmBackground,
        onBackground = p.textPrimary,
        surface = p.warmSurface,
        onSurface = p.textPrimary,
        surfaceVariant = p.warmSurfaceVariant,
        onSurfaceVariant = p.textSecondary,
        outline = p.warmBorder,
        error = p.healthDanger,
        onError = p.warmSurface
    )
}

@Composable
fun HealthMindTheme(
    themeMode: AppThemeMode = AppThemeMode.PEACH,
    content: @Composable () -> Unit,
) {
    val palette = resolvePalette(themeMode, isSystemInDarkTheme())

    // Push palette into global state so semantic color names (used across
    // every screen, including Canvas draw lambdas) reflect the selection.
    SideEffect { ThemeState.palette = palette }

    MaterialTheme(
        colorScheme = buildColorScheme(palette),
        typography = Typography,
        content = content
    )
}