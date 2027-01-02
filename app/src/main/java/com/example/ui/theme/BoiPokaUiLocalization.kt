package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.UserStudyPreferences

@Immutable
data class BoiPokaUiStrings(
    val mode: String = "bilingual",
    val navLibrary: String = "Library",
    val navWordbook: String = "Wordbook",
    val navFlashcards: String = "Flashcards",
    val navAccount: String = "Account",
    val importBook: String = "Import Book",
    val importTextOrUrl: String = "Text / URL",
    val translatePage: String = "Translate",
    val listenAudiobook: String = "Listen",
    val saveAudio: String = "Save Audio",
    val settingsTitle: String = "Settings & Sync",
    val backupData: String = "Backup Data",
    val restoreData: String = "Restore Data"
) {
    companion object {
        fun forLanguageMode(uiLanguage: String): BoiPokaUiStrings = when (uiLanguage.lowercase()) {
            "bn" -> BoiPokaUiStrings(
                mode = "bn",
                navLibrary = "লাইব্রেরি",
                navWordbook = "শব্দকোষ",
                navFlashcards = "ফ্ল্যাশকার্ড",
                navAccount = "সেটিংস",
                importBook = "বই ইমপোর্ট",
                importTextOrUrl = "টেক্সট / লিংক",
                translatePage = "অনুবাদ",
                listenAudiobook = "শুনুন",
                saveAudio = "অডিও সেভ",
                settingsTitle = "সেটিংস ও সিঙ্ক",
                backupData = "ব্যাকআপ নিন",
                restoreData = "রিস্টোর করুন"
            )
            "en" -> BoiPokaUiStrings(
                mode = "en",
                navLibrary = "Library",
                navWordbook = "Wordbook",
                navFlashcards = "Flashcards",
                navAccount = "Settings",
                importBook = "Import Book",
                importTextOrUrl = "Text / Web",
                translatePage = "Translate",
                listenAudiobook = "Listen",
                saveAudio = "Save Audio",
                settingsTitle = "Settings & Sync",
                backupData = "Backup Data",
                restoreData = "Restore Data"
            )
            else -> BoiPokaUiStrings(
                mode = "bilingual",
                navLibrary = "Library",
                navWordbook = "Wordbook",
                navFlashcards = "Flashcards",
                navAccount = "Account",
                importBook = "Import • বই",
                importTextOrUrl = "Text / URL",
                translatePage = "Translate",
                listenAudiobook = "Listen",
                saveAudio = "Save Audio",
                settingsTitle = "Settings & Sync",
                backupData = "Backup • ব্যাকআপ",
                restoreData = "Restore • রিস্টোর"
            )
        }
    }
}

@Immutable
data class BanglaReadingTypographyConfig(
    val fontSizeSp: Int = 16,
    val lineHeightMultiplier: Float = 1.6f,
    val fontFamilyKey: String = "sans",
    val letterSpacingSp: Float = 0f,
    val paragraphSpacingDp: Int = 10,
    val textAlignmentKey: String = "start",
    val readingWidthPercent: Float = 1.0f
) {
    val textAlign: TextAlign
        get() = if (textAlignmentKey == "justify") TextAlign.Justify else TextAlign.Start

    val paragraphSpacing: Dp
        get() = paragraphSpacingDp.coerceIn(4, 24).dp

    val clampedWidthFraction: Float
        get() = readingWidthPercent.coerceIn(0.75f, 1.0f)

    fun toBodyTextStyle(
        overrideFontSizeSp: Int = fontSizeSp,
        overrideLineHeightMultiplier: Float = lineHeightMultiplier,
        overrideFontFamilyKey: String = fontFamilyKey
    ): TextStyle = resolveBanglaBodyStyle(
        fontSizeSp = overrideFontSizeSp,
        lineHeightMultiplier = overrideLineHeightMultiplier.coerceIn(1.45f, 2.1f),
        fontFamilyKey = overrideFontFamilyKey
    ).copy(
        letterSpacing = if (letterSpacingSp > 0.01f) letterSpacingSp.coerceIn(0f, 1.5f).sp else 0.sp,
        textAlign = textAlign
    )

    companion object {
        fun fromPreferences(prefs: UserStudyPreferences): BanglaReadingTypographyConfig =
            BanglaReadingTypographyConfig(
                fontSizeSp = prefs.bnFontSize,
                lineHeightMultiplier = prefs.bnLineHeightMultiplier,
                fontFamilyKey = prefs.bnFontFamily,
                letterSpacingSp = prefs.bnLetterSpacing,
                paragraphSpacingDp = prefs.bnParagraphSpacing,
                textAlignmentKey = prefs.bnTextAlignment,
                readingWidthPercent = prefs.readingWidthPercent
            )
    }
}

val LocalBoiPokaStrings = staticCompositionLocalOf { BoiPokaUiStrings() }
val LocalReduceAnimations = staticCompositionLocalOf { false }
val LocalBanglaReadingConfig = staticCompositionLocalOf { BanglaReadingTypographyConfig() }
