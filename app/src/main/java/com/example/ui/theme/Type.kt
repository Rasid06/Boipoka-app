package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.example.R

// HindSiliguri/NotoSerifBengali TTFs already include generous OpenType ascent/descent metrics
// for Bengali matra and vowel marks, so explicit lineHeight (>= 1.45x) with includeFontPadding = false
// prevents clipping without double-padding vertical height.
private val BengaliSafePlatformStyle = PlatformTextStyle(includeFontPadding = false)
private val BengaliSafeLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

// Single Normal weight mapping per static TTF lets Compose's FontSynthesis render crisp
// bold/semibold weight contrast instead of flattening Bold down to Regular strokes.
val SoraFontFamily = FontFamily(
    Font(R.font.sora, FontWeight.Normal)
)

val OutfitFontFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal),
    Font(R.font.outfit_semibold, FontWeight.SemiBold),
    Font(R.font.outfit_bold, FontWeight.Bold)
)

val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal)
)

val HindSiliguriFontFamily = FontFamily(
    Font(R.font.hind_siliguri, FontWeight.Normal),
    Font(R.font.hind_siliguri_semibold, FontWeight.SemiBold),
    Font(R.font.hind_siliguri_bold, FontWeight.Bold)
)

val NotoSerifBengaliFontFamily = FontFamily(
    Font(R.font.noto_serif_bengali, FontWeight.Normal),
    Font(R.font.noto_serif_bengali_bold, FontWeight.Bold)
)

fun resolveBanglaFontFamily(styleKey: String): FontFamily =
    if (styleKey.equals("serif", ignoreCase = true)) NotoSerifBengaliFontFamily else HindSiliguriFontFamily

fun resolveBanglaBodyStyle(
    fontSizeSp: Int = 16,
    lineHeightMultiplier: Float = 1.6f,
    fontFamilyKey: String = "sans"
): TextStyle {
    val safeSize = fontSizeSp.coerceIn(13, 24)
    val safeMult = lineHeightMultiplier.coerceIn(1.45f, 2.1f)
    return BanglaLiteraryBodyStyle.copy(
        fontFamily = resolveBanglaFontFamily(fontFamilyKey),
        fontSize = safeSize.sp,
        lineHeight = (safeSize * safeMult).sp,
        platformStyle = BengaliSafePlatformStyle,
        lineHeightStyle = BengaliSafeLineHeightStyle
    )
}

/**
 * Signature clean, rich architectural wordmark style for the "BoiPoka" brand header.
 */
val BoiPokaBrandTitleStyle = TextStyle(
    fontFamily = SoraFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 28.sp,
    lineHeight = 32.sp,
    letterSpacing = (-0.75).sp
)

val BanglaLiteraryBodyStyle = TextStyle(
    fontFamily = HindSiliguriFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 16.sp,
    lineHeight = 26.sp,
    letterSpacing = 0.sp,
    platformStyle = BengaliSafePlatformStyle,
    lineHeightStyle = BengaliSafeLineHeightStyle
)

val BanglaHeadlineStyle = TextStyle(
    fontFamily = HindSiliguriFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 20.sp,
    lineHeight = 29.sp,
    letterSpacing = 0.sp,
    platformStyle = BengaliSafePlatformStyle,
    lineHeightStyle = BengaliSafeLineHeightStyle
)

val BanglaCaptionStyle = TextStyle(
    fontFamily = HindSiliguriFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    lineHeight = 19.sp,
    letterSpacing = 0.sp,
    platformStyle = BengaliSafePlatformStyle,
    lineHeightStyle = BengaliSafeLineHeightStyle
)

val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = SoraFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.7).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = SoraFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 25.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        platformStyle = BengaliSafePlatformStyle
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        platformStyle = BengaliSafePlatformStyle
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.sp,
        platformStyle = BengaliSafePlatformStyle
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
        platformStyle = BengaliSafePlatformStyle
    )
)
