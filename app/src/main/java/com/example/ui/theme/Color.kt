package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * HealthMind AI semantic palette. All screens read semantic color names
 * (WarmBackground, PrimaryTerracotta, ...) which delegate to the active
 * palette held in ThemeState, so switching themes restyles every screen.
 */
data class HealthMindPalette(
    val isDark: Boolean,
    val warmBackground: Color,
    val warmSurface: Color,
    val warmSurfaceVariant: Color,
    val warmBorder: Color,
    val primaryTerracotta: Color,
    val primaryLight: Color,
    val secondaryPeach: Color,
    val accentTerracotta: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val categoryOrange: Color, val categoryOrangeBg: Color,
    val categoryPurple: Color, val categoryPurpleBg: Color,
    val categoryRed: Color, val categoryRedBg: Color,
    val categoryGreen: Color, val categoryGreenBg: Color,
    val categoryPink: Color, val categoryPinkBg: Color,
    val categoryBlue: Color, val categoryBlueBg: Color,
    val categoryTeal: Color, val categoryTealBg: Color,
    val categoryGrey: Color, val categoryGreyBg: Color,
    val healthSuccess: Color,
    val healthWarning: Color,
    val healthDanger: Color,
    val healthInfo: Color
) {
    companion object {
        fun peach() = HealthMindPalette(
            isDark = false,
            warmBackground = Color(0xFFFFF7F2),
            warmSurface = Color(0xFFFFFFFF),
            warmSurfaceVariant = Color(0xFFFBECE3),
            warmBorder = Color(0xFFF3E5DC),
            primaryTerracotta = Color(0xFFE07A5F),
            primaryLight = Color(0xFFF7D2C4),
            secondaryPeach = Color(0xFFFBECE3),
            accentTerracotta = Color(0xFFD6684D),
            textPrimary = Color(0xFF2D2320),
            textSecondary = Color(0xFF786C66),
            textTertiary = Color(0xFFA59B95),
            categoryOrange = Color(0xFFF28E2B), categoryOrangeBg = Color(0xFFFFF2E8),
            categoryPurple = Color(0xFF7B61FF), categoryPurpleBg = Color(0xFFF2EFFF),
            categoryRed = Color(0xFFE8505B), categoryRedBg = Color(0xFFFEECEE),
            categoryGreen = Color(0xFF48BB78), categoryGreenBg = Color(0xFFEDFDF5),
            categoryPink = Color(0xFFED64A6), categoryPinkBg = Color(0xFFFDF2F8),
            categoryBlue = Color(0xFF4299E1), categoryBlueBg = Color(0xFFEBF8FF),
            categoryTeal = Color(0xFF38B2AC), categoryTealBg = Color(0xFFE6FFFA),
            categoryGrey = Color(0xFF718096), categoryGreyBg = Color(0xFFF7FAFC),
            healthSuccess = Color(0xFF48BB78),
            healthWarning = Color(0xFFED8936),
            healthDanger = Color(0xFFE53E3E),
            healthInfo = Color(0xFF4299E1)
        )

        fun light() = HealthMindPalette(
            isDark = false,
            warmBackground = Color(0xFFFAFAFA),
            warmSurface = Color(0xFFFFFFFF),
            warmSurfaceVariant = Color(0xFFF1F1F1),
            warmBorder = Color(0xFFE4E4E4),
            primaryTerracotta = Color(0xFFE07A5F),
            primaryLight = Color(0xFFF7D2C4),
            secondaryPeach = Color(0xFFFBECE3),
            accentTerracotta = Color(0xFFD6684D),
            textPrimary = Color(0xFF1E1B18),
            textSecondary = Color(0xFF6B6560),
            textTertiary = Color(0xFF9C948E),
            categoryOrange = Color(0xFFF28E2B), categoryOrangeBg = Color(0xFFFFF2E8),
            categoryPurple = Color(0xFF7B61FF), categoryPurpleBg = Color(0xFFF2EFFF),
            categoryRed = Color(0xFFE8505B), categoryRedBg = Color(0xFFFEECEE),
            categoryGreen = Color(0xFF48BB78), categoryGreenBg = Color(0xFFEDFDF5),
            categoryPink = Color(0xFFED64A6), categoryPinkBg = Color(0xFFFDF2F8),
            categoryBlue = Color(0xFF4299E1), categoryBlueBg = Color(0xFFEBF8FF),
            categoryTeal = Color(0xFF38B2AC), categoryTealBg = Color(0xFFE6FFFA),
            categoryGrey = Color(0xFF718096), categoryGreyBg = Color(0xFFF7FAFC),
            healthSuccess = Color(0xFF48BB78),
            healthWarning = Color(0xFFED8936),
            healthDanger = Color(0xFFE53E3E),
            healthInfo = Color(0xFF4299E1)
        )

        fun dark() = HealthMindPalette(
            isDark = true,
            warmBackground = Color(0xFF1C1917),
            warmSurface = Color(0xFF292524),
            warmSurfaceVariant = Color(0xFF352F2C),
            warmBorder = Color(0xFF443D39),
            primaryTerracotta = Color(0xFFE88B71),
            primaryLight = Color(0xFF5A423A),
            secondaryPeach = Color(0xFF3A322D),
            accentTerracotta = Color(0xFFD6684D),
            textPrimary = Color(0xFFFAF7F5),
            textSecondary = Color(0xFFB5ABA4),
            textTertiary = Color(0xFF877D76),
            categoryOrange = Color(0xFFF5A15C), categoryOrangeBg = Color(0xFF3D2E1B),
            categoryPurple = Color(0xFF9C88FF), categoryPurpleBg = Color(0xFF2B2745),
            categoryRed = Color(0xFFF0737C), categoryRedBg = Color(0xFF432226),
            categoryGreen = Color(0xFF6CCB93), categoryGreenBg = Color(0xFF1F3A2C),
            categoryPink = Color(0xFFF286BC), categoryPinkBg = Color(0xFF3F2437),
            categoryBlue = Color(0xFF6FB3EC), categoryBlueBg = Color(0xFF1F3242),
            categoryTeal = Color(0xFF5CC4BE), categoryTealBg = Color(0xFF1B3836),
            categoryGrey = Color(0xFF94A0B0), categoryGreyBg = Color(0xFF2B2E33),
            healthSuccess = Color(0xFF6CCB93),
            healthWarning = Color(0xFFF2A45C),
            healthDanger = Color(0xFFF0737C),
            healthInfo = Color(0xFF6FB3EC)
        )

        fun amoledDark() = dark().copy(
            warmBackground = Color(0xFF000000),
            warmSurface = Color(0xFF0A0A0A),
            warmSurfaceVariant = Color(0xFF141414),
            warmBorder = Color(0xFF242424),
            primaryLight = Color(0xFF3D2C26),
            secondaryPeach = Color(0xFF1A1614)
        )

        fun cream() = HealthMindPalette(
            isDark = false,
            warmBackground = Color(0xFFFBF6EC),
            warmSurface = Color(0xFFFFFDF8),
            warmSurfaceVariant = Color(0xFFF5EDDC),
            warmBorder = Color(0xFFEAE0CB),
            primaryTerracotta = Color(0xFFC08A3E),
            primaryLight = Color(0xFFEBD9B4),
            secondaryPeach = Color(0xFFF5EDDC),
            accentTerracotta = Color(0xFFA8762F),
            textPrimary = Color(0xFF33291A),
            textSecondary = Color(0xFF7A6C52),
            textTertiary = Color(0xFFA79B84),
            categoryOrange = Color(0xFFD99A3D), categoryOrangeBg = Color(0xFFFBF0DC),
            categoryPurple = Color(0xFF8A6FD1), categoryPurpleBg = Color(0xFFF1ECFB),
            categoryRed = Color(0xFFD96A62), categoryRedBg = Color(0xFFFAECEA),
            categoryGreen = Color(0xFF63A375), categoryGreenBg = Color(0xFFEAF4EC),
            categoryPink = Color(0xFFD9749F), categoryPinkBg = Color(0xFFF9ECF1),
            categoryBlue = Color(0xFF5B9BC9), categoryBlueBg = Color(0xFFE9F2F9),
            categoryTeal = Color(0xFF4FA8A0), categoryTealBg = Color(0xFFE5F3F1),
            categoryGrey = Color(0xFF8A8577), categoryGreyBg = Color(0xFFF4F1E8),
            healthSuccess = Color(0xFF63A375),
            healthWarning = Color(0xFFD99A3D),
            healthDanger = Color(0xFFD9534F),
            healthInfo = Color(0xFF5B9BC9)
        )

        fun greenNature() = HealthMindPalette(
            isDark = false,
            warmBackground = Color(0xFFF4FAF4),
            warmSurface = Color(0xFFFFFFFF),
            warmSurfaceVariant = Color(0xFFE6F2E6),
            warmBorder = Color(0xFFD8E8D8),
            primaryTerracotta = Color(0xFF3E8E5A),
            primaryLight = Color(0xFFC4E3CC),
            secondaryPeach = Color(0xFFE6F2E6),
            accentTerracotta = Color(0xFF2F7448),
            textPrimary = Color(0xFF1A2E1F),
            textSecondary = Color(0xFF5E7363),
            textTertiary = Color(0xFF93A697),
            categoryOrange = Color(0xFFD98E3D), categoryOrangeBg = Color(0xFFFAF0DE),
            categoryPurple = Color(0xFF7B61FF), categoryPurpleBg = Color(0xFFF2EFFF),
            categoryRed = Color(0xFFCC5F5F), categoryRedBg = Color(0xFFFAECEC),
            categoryGreen = Color(0xFF3E8E5A), categoryGreenBg = Color(0xFFE2F2E6),
            categoryPink = Color(0xFFD9749F), categoryPinkBg = Color(0xFFF9ECF1),
            categoryBlue = Color(0xFF4299E1), categoryBlueBg = Color(0xFFEBF8FF),
            categoryTeal = Color(0xFF38B2AC), categoryTealBg = Color(0xFFE6FFFA),
            categoryGrey = Color(0xFF6E8072), categoryGreyBg = Color(0xFFEFF5F0),
            healthSuccess = Color(0xFF3E8E5A),
            healthWarning = Color(0xFFD98E3D),
            healthDanger = Color(0xFFCC5F5F),
            healthInfo = Color(0xFF4299E1)
        )

        fun rose() = HealthMindPalette(
            isDark = false,
            warmBackground = Color(0xFFFDF5F6),
            warmSurface = Color(0xFFFFFFFF),
            warmSurfaceVariant = Color(0xFFF8E9EB),
            warmBorder = Color(0xFFEFDCE0),
            primaryTerracotta = Color(0xFFC25B6A),
            primaryLight = Color(0xFFEFC6CD),
            secondaryPeach = Color(0xFFF8E9EB),
            accentTerracotta = Color(0xFFA94957),
            textPrimary = Color(0xFF2E2124),
            textSecondary = Color(0xFF776468),
            textTertiary = Color(0xFFA69396),
            categoryOrange = Color(0xFFE0906B), categoryOrangeBg = Color(0xFFFBEEE6),
            categoryPurple = Color(0xFF96649E), categoryPurpleBg = Color(0xFFF4ECF5),
            categoryRed = Color(0xFFC25B6A), categoryRedBg = Color(0xFFF8E9EB),
            categoryGreen = Color(0xFF5FA882), categoryGreenBg = Color(0xFFE9F4EE),
            categoryPink = Color(0xFFC25B8A), categoryPinkBg = Color(0xFFF8EAF0),
            categoryBlue = Color(0xFF6B96C4), categoryBlueBg = Color(0xFFECF2F9),
            categoryTeal = Color(0xFF4FA8A0), categoryTealBg = Color(0xFFE5F3F1),
            categoryGrey = Color(0xFF8A7478), categoryGreyBg = Color(0xFFF6EFF0),
            healthSuccess = Color(0xFF5FA882),
            healthWarning = Color(0xFFD98E5C),
            healthDanger = Color(0xFFC25B6A),
            healthInfo = Color(0xFF6B96C4)
        )
    }
}

/**
 * Global reactive theme state. Reading `palette` (snapshot state) works in
 * composition AND inside Canvas draw lambdas, so a theme switch restyles
 * the entire app without touching individual screens.
 */
object ThemeState {
    var palette by mutableStateOf(HealthMindPalette.peach())
}

// ---------------------------------------------------------------------------
// Semantic color names used throughout the app. These delegate to the active
// palette so all screens follow the selected theme.
// ---------------------------------------------------------------------------
val WarmBackground: Color get() = ThemeState.palette.warmBackground
val WarmSurface: Color get() = ThemeState.palette.warmSurface
val WarmSurfaceVariant: Color get() = ThemeState.palette.warmSurfaceVariant
val WarmBorder: Color get() = ThemeState.palette.warmBorder

val PrimaryTerracotta: Color get() = ThemeState.palette.primaryTerracotta
val PrimaryLight: Color get() = ThemeState.palette.primaryLight
val SecondaryPeach: Color get() = ThemeState.palette.secondaryPeach
val AccentTerracotta: Color get() = ThemeState.palette.accentTerracotta

val TextPrimary: Color get() = ThemeState.palette.textPrimary
val TextSecondary: Color get() = ThemeState.palette.textSecondary
val TextTertiary: Color get() = ThemeState.palette.textTertiary

val CategoryOrange: Color get() = ThemeState.palette.categoryOrange
val CategoryOrangeBg: Color get() = ThemeState.palette.categoryOrangeBg
val CategoryPurple: Color get() = ThemeState.palette.categoryPurple
val CategoryPurpleBg: Color get() = ThemeState.palette.categoryPurpleBg
val CategoryRed: Color get() = ThemeState.palette.categoryRed
val CategoryRedBg: Color get() = ThemeState.palette.categoryRedBg
val CategoryGreen: Color get() = ThemeState.palette.categoryGreen
val CategoryGreenBg: Color get() = ThemeState.palette.categoryGreenBg
val CategoryPink: Color get() = ThemeState.palette.categoryPink
val CategoryPinkBg: Color get() = ThemeState.palette.categoryPinkBg
val CategoryBlue: Color get() = ThemeState.palette.categoryBlue
val CategoryBlueBg: Color get() = ThemeState.palette.categoryBlueBg
val CategoryTeal: Color get() = ThemeState.palette.categoryTeal
val CategoryTealBg: Color get() = ThemeState.palette.categoryTealBg
val CategoryGrey: Color get() = ThemeState.palette.categoryGrey
val CategoryGreyBg: Color get() = ThemeState.palette.categoryGreyBg

val HealthSuccess: Color get() = ThemeState.palette.healthSuccess
val HealthWarning: Color get() = ThemeState.palette.healthWarning
val HealthDanger: Color get() = ThemeState.palette.healthDanger
val HealthInfo: Color get() = ThemeState.palette.healthInfo