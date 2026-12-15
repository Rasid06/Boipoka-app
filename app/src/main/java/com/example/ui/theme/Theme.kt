package com.example.ui.theme

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LightColorScheme = lightColorScheme(
    primary = PeacockTealPrimary,
    onPrimary = OnPeacockTeal,
    primaryContainer = PeacockTealContainer,
    onPrimaryContainer = OnPeacockTealContainer,
    secondary = TerracottaSecondary,
    onSecondary = OnTerracotta,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = OnTerracottaContainer,
    tertiary = AntiqueGoldTertiary,
    onTertiary = OnAntiqueGold,
    tertiaryContainer = AntiqueGoldContainer,
    onTertiaryContainer = OnAntiqueGoldContainer,
    background = PaperBackground,
    onBackground = LiteraryInk,
    surface = PaperSurface,
    onSurface = LiteraryInk,
    surfaceVariant = PaperSurfaceContainer,
    onSurfaceVariant = LiteraryInkMuted,
    surfaceContainerLowest = PaperSurfaceElevated,
    surfaceContainerLow = PaperSurfaceContainerLow,
    surfaceContainer = PaperSurfaceContainer,
    surfaceContainerHigh = PaperSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFFDAD5C7),
    outline = LiteraryOutline,
    outlineVariant = LiteraryOutlineVariant,
    error = ErrorCrimson
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPeacockPrimary,
    onPrimary = DarkOnPeacock,
    primaryContainer = DarkPeacockContainer,
    onPrimaryContainer = DarkOnPeacockContainer,
    secondary = DarkTerracottaSecondary,
    onSecondary = DarkOnTerracotta,
    secondaryContainer = DarkTerracottaContainer,
    onSecondaryContainer = DarkOnTerracottaContainer,
    tertiary = DarkGoldTertiary,
    onTertiary = DarkOnGold,
    tertiaryContainer = DarkGoldContainer,
    onTertiaryContainer = DarkOnGoldContainer,
    background = MidnightBackground,
    onBackground = ParchmentTextDark,
    surface = MidnightSurface,
    onSurface = ParchmentTextDark,
    surfaceVariant = MidnightSurfaceContainer,
    onSurfaceVariant = ParchmentTextMutedDark,
    surfaceContainerLowest = Color(0xFF0A0E14),
    surfaceContainerLow = MidnightSurfaceContainerLow,
    surfaceContainer = MidnightSurfaceContainer,
    surfaceContainerHigh = MidnightSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFF253142),
    outline = MidnightOutline,
    outlineVariant = MidnightOutlineVariant,
    error = DarkErrorCrimson
)

private val SepiaColorScheme = lightColorScheme(
    primary = PeacockTealPrimary,
    onPrimary = OnPeacockTeal,
    primaryContainer = PeacockTealContainer,
    onPrimaryContainer = OnPeacockTealContainer,
    secondary = TerracottaSecondary,
    onSecondary = OnTerracotta,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = OnTerracottaContainer,
    tertiary = AntiqueGoldTertiary,
    onTertiary = OnAntiqueGold,
    tertiaryContainer = AntiqueGoldContainer,
    onTertiaryContainer = OnAntiqueGoldContainer,
    background = SepiaBackground,
    onBackground = SepiaInk,
    surface = SepiaSurface,
    onSurface = SepiaInk,
    surfaceVariant = SepiaSurfaceContainer,
    onSurfaceVariant = SepiaInkMuted,
    surfaceContainerLowest = SepiaSurface,
    surfaceContainerLow = SepiaSurfaceContainerLow,
    surfaceContainer = SepiaSurfaceContainer,
    surfaceContainerHigh = SepiaSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFFD2C3A2),
    outline = SepiaOutline,
    outlineVariant = SepiaOutlineVariant,
    error = ErrorCrimson
)

private val AmoledColorScheme = darkColorScheme(
    primary = DarkPeacockPrimary,
    onPrimary = DarkOnPeacock,
    primaryContainer = DarkPeacockContainer,
    onPrimaryContainer = DarkOnPeacockContainer,
    secondary = DarkTerracottaSecondary,
    onSecondary = DarkOnTerracotta,
    secondaryContainer = DarkTerracottaContainer,
    onSecondaryContainer = DarkOnTerracottaContainer,
    tertiary = DarkGoldTertiary,
    onTertiary = DarkOnGold,
    tertiaryContainer = DarkGoldContainer,
    onTertiaryContainer = DarkOnGoldContainer,
    background = AmoledBackground,
    onBackground = ParchmentTextDark,
    surface = AmoledSurface,
    onSurface = ParchmentTextDark,
    surfaceVariant = AmoledSurfaceContainer,
    onSurfaceVariant = ParchmentTextMutedDark,
    surfaceContainerLowest = Color(0xFF06090D),
    surfaceContainerLow = AmoledSurfaceContainerLow,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFF1D2836),
    outline = AmoledOutline,
    outlineVariant = AmoledOutlineVariant,
    error = DarkErrorCrimson
)

private fun applyAccentPreset(base: ColorScheme, preset: String, isDark: Boolean): ColorScheme {
    return when (preset) {
        "teal" -> if (isDark) {
            base.copy(
                primary = Color(0xFF38BDF8),
                onPrimary = Color(0xFF042233),
                primaryContainer = Color(0xFF0D283A),
                onPrimaryContainer = Color(0xFFBAE6FD),
                secondary = Color(0xFF7DD3FC),
                secondaryContainer = Color(0xFF132C3C),
                onSecondaryContainer = Color(0xFFE0F2FE)
            )
        } else {
            base.copy(
                primary = Color(0xFF026888),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFD2EFFB),
                onPrimaryContainer = Color(0xFF032A38),
                secondary = Color(0xFF0E7490),
                secondaryContainer = Color(0xFFE0F4FC),
                onSecondaryContainer = Color(0xFF083344)
            )
        }
        "amber" -> if (isDark) {
            base.copy(
                primary = Color(0xFFF5B749),
                onPrimary = Color(0xFF2D1B00),
                primaryContainer = Color(0xFF2D220D),
                onPrimaryContainer = Color(0xFFFDE6B8),
                secondary = Color(0xFFFCD34D),
                secondaryContainer = Color(0xFF292211),
                onSecondaryContainer = Color(0xFFFEF3C7)
            )
        } else {
            base.copy(
                primary = Color(0xFFA66300),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFFCE8C7),
                onPrimaryContainer = Color(0xFF361E00),
                secondary = Color(0xFFB45309),
                secondaryContainer = Color(0xFFFEF0D6),
                onSecondaryContainer = Color(0xFF451A03)
            )
        }
        "violet" -> if (isDark) {
            base.copy(
                primary = Color(0xFFA78BFA),
                onPrimary = Color(0xFF1D0D42),
                primaryContainer = Color(0xFF22183A),
                onPrimaryContainer = Color(0xFFEDE9FE),
                secondary = Color(0xFFC4B5FD),
                secondaryContainer = Color(0xFF201934),
                onSecondaryContainer = Color(0xFFF5F3FF)
            )
        } else {
            base.copy(
                primary = Color(0xFF5B3FD1),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFE9E3FF),
                onPrimaryContainer = Color(0xFF1F0F5C),
                secondary = Color(0xFF6D28D9),
                secondaryContainer = Color(0xFFEDE9FE),
                onSecondaryContainer = Color(0xFF2E1065)
            )
        }
        else -> base // Default signature BoiPoka Emerald Green accent preserved identically
    }
}

val BoiPokaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BoiPokaTheme(
    themeMode: String = "amoled",
    accentColorPreset: String = "emerald",
    content: @Composable () -> Unit
) {
    val isSysDark = isSystemInDarkTheme()
    val (baseScheme, isDark) = when (themeMode) {
        "light" -> LightColorScheme to false
        "sepia" -> SepiaColorScheme to false
        "amoled" -> AmoledColorScheme to true
        "dark" -> DarkColorScheme to true
        else -> if (isSysDark) DarkColorScheme to true else LightColorScheme to false
    }
    val colorScheme = applyAccentPreset(baseScheme, accentColorPreset, isDark)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            runCatching {
                var ctx = view.context
                while (ctx is ContextWrapper && ctx !is Activity) {
                    ctx = ctx.baseContext
                }
                val window = (ctx as? Activity)?.window ?: return@SideEffect
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = BoiPokaShapes,
        content = content
    )
}
