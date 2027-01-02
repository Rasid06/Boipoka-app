package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// BoiPoka Studio v13 — Clean Light Editorial Parchment & Deep Emerald
val PeacockTealPrimary = Color(0xFF0A6B5C)
val OnPeacockTeal = Color(0xFFFFFFFF)
val PeacockTealContainer = Color(0xFFD2F1E8)
val OnPeacockTealContainer = Color(0xFF032D26)

val TerracottaSecondary = Color(0xFF1F6F63)
val OnTerracotta = Color(0xFFFFFFFF)
val TerracottaContainer = Color(0xFFE0F2EE)
val OnTerracottaContainer = Color(0xFF0A332D)

val AntiqueGoldTertiary = Color(0xFFB47812)
val OnAntiqueGold = Color(0xFFFFFFFF)
val AntiqueGoldContainer = Color(0xFFFCF0D4)
val OnAntiqueGoldContainer = Color(0xFF362100)

val PaperBackground = Color(0xFFF8F7F3)
val PaperSurface = Color(0xFFFDFCF9)
val PaperSurfaceContainerLow = Color(0xFFF3F1EA)
val PaperSurfaceContainer = Color(0xFFECEAE1)
val PaperSurfaceContainerHigh = Color(0xFFE4E0D5)
val PaperSurfaceElevated = Color(0xFFFFFFFF)
val LiteraryInk = Color(0xFF11161D)
val LiteraryInkMuted = Color(0xFF566171)
val LiteraryOutline = Color(0xFFC9C4B8)
val LiteraryOutlineVariant = Color(0xFFE3DFD5)

// BoiPoka Studio v13 — Ultra-Clean Carbon Obsidian & Luminous Emerald Dark Theme
val DarkPeacockPrimary = Color(0xFF34D399)
val DarkOnPeacock = Color(0xFF03241B)
val DarkPeacockContainer = Color(0xFF0E2B25)
val DarkOnPeacockContainer = Color(0xFFA7F3D0)

// Clean Frosted Slate-Emerald Secondary (replaces muddy terracotta brown)
val DarkTerracottaSecondary = Color(0xFF6EE7B7)
val DarkOnTerracotta = Color(0xFF04261E)
val DarkTerracottaContainer = Color(0xFF152825)
val DarkOnTerracottaContainer = Color(0xFFD1FAE5)

// Refined Subtle Gold Accent (used sparingly for micro-accents & highlights)
val DarkGoldTertiary = Color(0xFFF0B95B)
val DarkOnGold = Color(0xFF2D1C00)
val DarkGoldContainer = Color(0xFF221D14)
val DarkOnGoldContainer = Color(0xFFFBE2B4)

val MidnightBackground = Color(0xFF090C10)
val MidnightSurface = Color(0xFF0D1218)
val MidnightSurfaceContainerLow = Color(0xFF121821)
val MidnightSurfaceContainer = Color(0xFF171F2A)
val MidnightSurfaceContainerHigh = Color(0xFF1E2836)
val ParchmentTextDark = Color(0xFFF4F7FA)
val ParchmentTextMutedDark = Color(0xFF8B98A8)
val MidnightOutline = Color(0xFF2C3A4D)
val MidnightOutlineVariant = Color(0xFF1C2634)

// BoiPoka Studio v11 — Warm Sepia (#F4ECD8) Eye-Comfort Theme Tokens
val SepiaBackground = Color(0xFFF4ECD8)
val SepiaSurface = Color(0xFFF8F1E0)
val SepiaSurfaceContainerLow = Color(0xFFEDE3CA)
val SepiaSurfaceContainer = Color(0xFFE6DABF)
val SepiaSurfaceContainerHigh = Color(0xFFDDD0B2)
val SepiaInk = Color(0xFF2B2118)
val SepiaInkMuted = Color(0xFF635343)
val SepiaOutline = Color(0xFFC4B59B)
val SepiaOutlineVariant = Color(0xFFDAD0BC)

// BoiPoka Studio v11 — AMOLED Night (#000000) Pitch-Black OLED Theme Tokens
val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF05070A)
val AmoledSurfaceContainerLow = Color(0xFF0A0E13)
val AmoledSurfaceContainer = Color(0xFF10161E)
val AmoledSurfaceContainerHigh = Color(0xFF161F2A)
val AmoledOutline = Color(0xFF243040)
val AmoledOutlineVariant = Color(0xFF151D28)

// Reader Paper Overlay Tints
val ReaderSepiaCanvas = Color(0xFFF4ECD8)
val ReaderNightCanvas = Color(0xFF0B0F14)

// Semantic Status Accents
val MasteryEmerald = Color(0xFF10B981)
val MasteryAmber = Color(0xFFF59E0B)
val LightMasteryEmerald = Color(0xFF047857) // WCAG AA >= 4.9:1 on Light Paper & Sepia
val LightMasteryAmber = Color(0xFF92400E)   // WCAG AA >= 6.0:1 on Light Paper & Sepia
val ErrorCrimson = Color(0xFFDC2626)
val DarkErrorCrimson = Color(0xFFFCA5A5)

@Composable
fun adaptiveMasteryEmerald(): Color =
    if (MaterialTheme.colorScheme.background.luminance() > 0.5f) LightMasteryEmerald else MasteryEmerald

@Composable
fun adaptiveMasteryAmber(): Color =
    if (MaterialTheme.colorScheme.background.luminance() > 0.5f) LightMasteryAmber else MasteryAmber
