package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

data class AsifExtraColors(
    val glassSurface: Color,
    val glassElevated: Color,
    val glassBorder: Color,
    val glowBlue: Color,
    val glowPurple: Color,
    val isDark: Boolean
)

val LocalAsifColors = staticCompositionLocalOf {
    AsifExtraColors(
        glassSurface = GlassSurfaceDark,
        glassElevated = GlassSurfaceElevated,
        glassBorder = GlassBorderSubtle,
        glowBlue = NeonGlowBlue,
        glowPurple = NeonGlowPurple,
        isDark = true
    )
}

private val DarkColors = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = ObsidianBlack,
    primaryContainer = Color(0xFF0C2A44),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = RoyalPurple,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF241645),
    onSecondaryContainer = Color(0xFFDDD6FE),
    tertiary = Color(0xFF22C55E),
    background = ObsidianBlack,
    onBackground = TextPrimaryDark,
    surface = MidnightNavy,
    onSurface = TextPrimaryDark,
    surfaceVariant = Color(0xFF151E35),
    onSurfaceVariant = TextSecondaryDark,
    outline = GlassBorderDark,
    outlineVariant = GlassBorderSubtle,
    error = StatusDanger,
    onError = Color.White
)

private val LightColors = lightColorScheme(
    primary = ElectricBlueDim,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = RoyalPurpleDim,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF4C1D95),
    tertiary = Color(0xFF16A34A),
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0x330F172A),
    outlineVariant = LightBorder,
    error = StatusDanger,
    onError = Color.White
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun AsifsMethodTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val extra = if (darkTheme) {
        AsifExtraColors(
            glassSurface = GlassSurfaceDark,
            glassElevated = GlassSurfaceElevated,
            glassBorder = GlassBorderSubtle,
            glowBlue = NeonGlowBlue,
            glowPurple = NeonGlowPurple,
            isDark = true
        )
    } else {
        AsifExtraColors(
            glassSurface = LightSurface.copy(alpha = 0.92f),
            glassElevated = LightSurface,
            glassBorder = LightBorder,
            glowBlue = ElectricBlueDim.copy(alpha = 0.14f),
            glowPurple = RoyalPurpleDim.copy(alpha = 0.12f),
            isDark = false
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalAsifColors provides extra) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
