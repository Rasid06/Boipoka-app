package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.TimeZone

private val Context.boipokaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "boipoka_studio_prefs"
)

data class UserStudyPreferences(
    val themeMode: String = "amoled", // "amoled" | "dark" | "light" | "sepia" | "system"
    val accentColorPreset: String = "emerald", // "emerald" | "teal" | "amber" | "violet"
    val uiLanguage: String = "bilingual", // "bilingual" | "bn" | "en"
    val reduceAnimations: Boolean = false,
    val preferredTone: String = "literary", // "literary" | "modern" | "academic"
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f, // 0.75f..1.35f
    val ttsVolume: Float = 1.0f, // 0.2f..1.0f
    val ttsAudioQuality: String = "studio", // "studio" | "lite"
    val ttsNarrationStyle: String = "storyteller", // "storyteller" | "calm" | "dramatic" | "study"
    val ttsBanglaAccent: String = "bn-BD", // "bn-BD" | "bn-IN" | "auto"
    val backgroundAudioEnabled: Boolean = true,
    val dailyGoal: Int = 20,
    val lastSyncedAtMillis: Long = 0L,
    val readerPaperMode: String = "night", // "paper" | "sepia" | "night"
    val pdfPageTurnMode: String = "scroll", // "scroll" (continuous vertical) | "flip" (realistic book page curl)
    // BoiPoka Studio v13 multilingual & AI translation preferences
    val sourceLanguage: String = "auto",
    val sourceVariant: String = "",
    val targetLanguage: String = "bn",
    val targetVariant: String = "",
    val translationMode: String = "book-ai", // "book-ai" | "basic"
    val translationProfile: String = "literary", // "literary" | "high_accuracy" | "standard"
    val aiSpeed: String = "balanced", // "fast" | "balanced" | "deep"
    val enableAsyncQc: Boolean = false,
    val saveTranslationHistory: Boolean = true,
    val bnFontSize: Int = 16, // 13..24sp
    val bnLineHeightMultiplier: Float = 1.6f, // 1.4f (compact) | 1.6f (balanced) | 1.85f (relaxed)
    val bnFontFamily: String = "sans", // "sans" (Hind Siliguri) | "serif" (Noto Serif Bengali)
    val bnLetterSpacing: Float = 0f, // 0f..1.5f sp
    val bnParagraphSpacing: Int = 10, // 4..24 dp
    val bnTextAlignment: String = "start", // "start" | "justify"
    val readingWidthPercent: Float = 1.0f, // 0.75f..1.0f
    val summaryDepth: String = "concise", // "concise" | "detailed"
    val bnAutoPlay: Boolean = false,
    val banglaVoiceMode: String = "human_ai", // "human_ai" | "cloud_natural" | "device"
    val banglaVoicePersona: String = "Sulafat", // "Sulafat" | "Vindemiatrix" | "Aoede" | "Kore" | "Enceladus" | "Algieba" | "Charon" | "Puck"
    val studyStreakDays: Int = 1,
    val lastStudyEpochDay: Long = 0L,
    val todayReviewedCount: Int = 0,
    val dailyAiCallsUsed: Int = 0,
    val dailyAiLimit: Int = 50,
    val lastAiQuotaEpochDay: Long = 0L,
    val autoPreTranslateNextPage: Boolean = true,
    val volumeKeyPageTurn: Boolean = true,
    val keepScreenOn: Boolean = true,
    val nightDimmerLevel: Float = 0f, // 0f..0.65f warm eye-shield overlay
    val dailyReadingGoalMinutes: Int = 15, // 5..120 min daily reading target
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 22, // 22:00 (10 PM) default evening reading reminder
    val dailyReminderMinute: Int = 0,
    val autoScrollSpeed: Float = 1.0f, // 0.5f..3.0f hands-free reading speed
    val developerModeEnabled: Boolean = false
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR_PRESET = stringPreferencesKey("accent_color_preset")
        val UI_LANGUAGE = stringPreferencesKey("ui_language")
        val REDUCE_ANIMATIONS = booleanPreferencesKey("reduce_animations")
        val PREFERRED_TONE = stringPreferencesKey("preferred_tone")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOLUME = floatPreferencesKey("tts_volume")
        val TTS_AUDIO_QUALITY = stringPreferencesKey("tts_audio_quality")
        val TTS_NARRATION_STYLE = stringPreferencesKey("tts_narration_style")
        val TTS_BANGLA_ACCENT = stringPreferencesKey("tts_bangla_accent")
        val BACKGROUND_AUDIO_ENABLED = booleanPreferencesKey("background_audio_enabled")
        val DAILY_GOAL = intPreferencesKey("daily_goal")
        val LAST_SYNCED_AT = longPreferencesKey("last_synced_at")
        val READER_PAPER_MODE = stringPreferencesKey("reader_paper_mode")
        val PDF_PAGE_TURN_MODE = stringPreferencesKey("pdf_page_turn_mode")
        val SOURCE_LANGUAGE = stringPreferencesKey("source_language")
        val SOURCE_VARIANT = stringPreferencesKey("source_variant")
        val TARGET_LANGUAGE = stringPreferencesKey("target_language")
        val TARGET_VARIANT = stringPreferencesKey("target_variant")
        val TRANSLATION_MODE = stringPreferencesKey("translation_mode")
        val TRANSLATION_PROFILE = stringPreferencesKey("translation_profile")
        val AI_SPEED = stringPreferencesKey("ai_speed")
        val ENABLE_ASYNC_QC = booleanPreferencesKey("enable_async_qc")
        val SAVE_TRANSLATION_HISTORY = booleanPreferencesKey("save_translation_history")
        val BN_FONT_SIZE = intPreferencesKey("bn_font_size")
        val BN_LINE_HEIGHT_MULT = floatPreferencesKey("bn_line_height_mult")
        val BN_FONT_FAMILY = stringPreferencesKey("bn_font_family")
        val BN_LETTER_SPACING = floatPreferencesKey("bn_letter_spacing")
        val BN_PARAGRAPH_SPACING = intPreferencesKey("bn_paragraph_spacing")
        val BN_TEXT_ALIGNMENT = stringPreferencesKey("bn_text_alignment")
        val READING_WIDTH_PERCENT = floatPreferencesKey("reading_width_percent")
        val SUMMARY_DEPTH = stringPreferencesKey("summary_depth")
        val BN_AUTO_PLAY = booleanPreferencesKey("bn_auto_play")
        val BANGLA_VOICE_MODE = stringPreferencesKey("bangla_voice_mode")
        val BANGLA_VOICE_PERSONA = stringPreferencesKey("bangla_voice_persona")
        val STUDY_STREAK_DAYS = intPreferencesKey("study_streak_days")
        val LAST_STUDY_EPOCH_DAY = longPreferencesKey("last_study_epoch_day")
        val TODAY_REVIEWED_COUNT = intPreferencesKey("today_reviewed_count")
        val DAILY_AI_CALLS_USED = intPreferencesKey("daily_ai_calls_used")
        val LAST_AI_QUOTA_EPOCH_DAY = longPreferencesKey("last_ai_quota_epoch_day")
        val AUTO_PRETRANSLATE_NEXT_PAGE = booleanPreferencesKey("auto_pretranslate_next_page")
        val VOLUME_KEY_PAGE_TURN = booleanPreferencesKey("volume_key_page_turn")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val NIGHT_DIMMER_LEVEL = floatPreferencesKey("night_dimmer_level")
        val DAILY_READING_GOAL_MINUTES = intPreferencesKey("daily_reading_goal_minutes")
        val DAILY_REMINDER_ENABLED = booleanPreferencesKey("daily_reminder_enabled")
        val DAILY_REMINDER_HOUR = intPreferencesKey("daily_reminder_hour")
        val DAILY_REMINDER_MINUTE = intPreferencesKey("daily_reminder_minute")
        val AUTO_SCROLL_SPEED = floatPreferencesKey("auto_scroll_speed")
        val DEVELOPER_MODE_ENABLED = booleanPreferencesKey("developer_mode_enabled")
    }

    private fun localEpochDay(nowMillis: Long): Long {
        val offsetMs = TimeZone.getDefault().getOffset(nowMillis).toLong()
        return (nowMillis + offsetMs) / 86_400_000L
    }

    val preferences: Flow<UserStudyPreferences> = context.boipokaDataStore.data
        .catch { e ->
            if (e is IOException) {
                emit(emptyPreferences())
            } else {
                throw e
            }
        }
        .map { prefs ->
        val nowEpochDay = localEpochDay(System.currentTimeMillis())
        val savedEpochDay = prefs[Keys.LAST_STUDY_EPOCH_DAY] ?: 0L
        val savedStreak = (prefs[Keys.STUDY_STREAK_DAYS] ?: 1).coerceAtLeast(1)
        val savedTodayCount = if (savedEpochDay == nowEpochDay) (prefs[Keys.TODAY_REVIEWED_COUNT] ?: 0) else 0
        val savedQuotaEpochDay = prefs[Keys.LAST_AI_QUOTA_EPOCH_DAY] ?: 0L
        val savedDailyAiCalls = if (savedQuotaEpochDay == nowEpochDay) (prefs[Keys.DAILY_AI_CALLS_USED] ?: 0) else 0
        UserStudyPreferences(
            themeMode = prefs[Keys.THEME_MODE] ?: "amoled",
            accentColorPreset = (prefs[Keys.ACCENT_COLOR_PRESET] ?: "emerald").let {
                if (it in setOf("emerald", "teal", "amber", "violet")) it else "emerald"
            },
            uiLanguage = (prefs[Keys.UI_LANGUAGE] ?: "bilingual").let {
                if (it in setOf("bilingual", "bn", "en")) it else "bilingual"
            },
            reduceAnimations = prefs[Keys.REDUCE_ANIMATIONS] ?: false,
            preferredTone = prefs[Keys.PREFERRED_TONE] ?: "literary",
            ttsSpeed = (prefs[Keys.TTS_SPEED] ?: 1.0f).coerceIn(0.7f, 1.6f),
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.75f, 1.35f),
            ttsVolume = (prefs[Keys.TTS_VOLUME] ?: 1.0f).coerceIn(0.2f, 1.0f),
            ttsAudioQuality = (prefs[Keys.TTS_AUDIO_QUALITY] ?: "studio").let {
                if (it in setOf("studio", "lite")) it else "studio"
            },
            ttsNarrationStyle = (prefs[Keys.TTS_NARRATION_STYLE] ?: "storyteller").let {
                if (it in setOf("storyteller", "calm", "dramatic", "study")) it else "storyteller"
            },
            ttsBanglaAccent = (prefs[Keys.TTS_BANGLA_ACCENT] ?: "bn-BD").let {
                if (it in setOf("bn-BD", "bn-IN", "auto")) it else "bn-BD"
            },
            backgroundAudioEnabled = prefs[Keys.BACKGROUND_AUDIO_ENABLED] ?: true,
            dailyGoal = prefs[Keys.DAILY_GOAL] ?: 20,
            lastSyncedAtMillis = prefs[Keys.LAST_SYNCED_AT] ?: 0L,
            readerPaperMode = prefs[Keys.READER_PAPER_MODE] ?: "night",
            pdfPageTurnMode = (prefs[Keys.PDF_PAGE_TURN_MODE] ?: "scroll").let {
                if (it in setOf("scroll", "flip")) it else "scroll"
            },
            sourceLanguage = prefs[Keys.SOURCE_LANGUAGE] ?: "auto",
            sourceVariant = prefs[Keys.SOURCE_VARIANT] ?: "",
            targetLanguage = prefs[Keys.TARGET_LANGUAGE] ?: "bn",
            targetVariant = prefs[Keys.TARGET_VARIANT] ?: "",
            translationMode = prefs[Keys.TRANSLATION_MODE] ?: "book-ai",
            translationProfile = prefs[Keys.TRANSLATION_PROFILE] ?: "literary",
            aiSpeed = prefs[Keys.AI_SPEED] ?: "balanced",
            enableAsyncQc = prefs[Keys.ENABLE_ASYNC_QC] ?: false,
            saveTranslationHistory = prefs[Keys.SAVE_TRANSLATION_HISTORY] ?: true,
            bnFontSize = (prefs[Keys.BN_FONT_SIZE] ?: 16).coerceIn(13, 24),
            bnLineHeightMultiplier = (prefs[Keys.BN_LINE_HEIGHT_MULT] ?: 1.6f).coerceIn(1.35f, 2.0f),
            bnFontFamily = (prefs[Keys.BN_FONT_FAMILY] ?: "sans").let {
                if (it.equals("serif", ignoreCase = true)) "serif" else "sans"
            },
            bnLetterSpacing = (prefs[Keys.BN_LETTER_SPACING] ?: 0f).coerceIn(0f, 1.5f),
            bnParagraphSpacing = (prefs[Keys.BN_PARAGRAPH_SPACING] ?: 10).coerceIn(4, 24),
            bnTextAlignment = (prefs[Keys.BN_TEXT_ALIGNMENT] ?: "start").let {
                if (it == "justify") "justify" else "start"
            },
            readingWidthPercent = (prefs[Keys.READING_WIDTH_PERCENT] ?: 1.0f).coerceIn(0.75f, 1.0f),
            summaryDepth = prefs[Keys.SUMMARY_DEPTH] ?: "concise",
            bnAutoPlay = prefs[Keys.BN_AUTO_PLAY] ?: false,
            banglaVoiceMode = prefs[Keys.BANGLA_VOICE_MODE] ?: "human_ai",
            banglaVoicePersona = prefs[Keys.BANGLA_VOICE_PERSONA] ?: "Sulafat",
            studyStreakDays = savedStreak,
            lastStudyEpochDay = savedEpochDay,
            todayReviewedCount = savedTodayCount,
            dailyAiCallsUsed = savedDailyAiCalls,
            dailyAiLimit = 50,
            lastAiQuotaEpochDay = savedQuotaEpochDay,
            autoPreTranslateNextPage = prefs[Keys.AUTO_PRETRANSLATE_NEXT_PAGE] ?: true,
            volumeKeyPageTurn = prefs[Keys.VOLUME_KEY_PAGE_TURN] ?: true,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            nightDimmerLevel = (prefs[Keys.NIGHT_DIMMER_LEVEL] ?: 0f).coerceIn(0f, 0.65f),
            dailyReadingGoalMinutes = (prefs[Keys.DAILY_READING_GOAL_MINUTES] ?: 15).coerceIn(5, 120),
            dailyReminderEnabled = prefs[Keys.DAILY_REMINDER_ENABLED] ?: false,
            dailyReminderHour = (prefs[Keys.DAILY_REMINDER_HOUR] ?: 22).coerceIn(0, 23),
            dailyReminderMinute = (prefs[Keys.DAILY_REMINDER_MINUTE] ?: 0).coerceIn(0, 59),
            autoScrollSpeed = (prefs[Keys.AUTO_SCROLL_SPEED] ?: 1.0f).coerceIn(0.5f, 3.0f),
            developerModeEnabled = prefs[Keys.DEVELOPER_MODE_ENABLED] ?: false
        )
    }

    suspend fun recordFlashcardReviewToday(nowMillis: Long = System.currentTimeMillis()) {
        val todayEpoch = localEpochDay(nowMillis)
        context.boipokaDataStore.edit { prefs ->
            val lastEpoch = prefs[Keys.LAST_STUDY_EPOCH_DAY] ?: 0L
            val currentStreak = (prefs[Keys.STUDY_STREAK_DAYS] ?: 1).coerceAtLeast(1)
            val newStreak = when {
                lastEpoch == todayEpoch -> currentStreak
                lastEpoch == todayEpoch - 1L -> currentStreak + 1
                else -> 1
            }
            val prevCount = if (lastEpoch == todayEpoch) (prefs[Keys.TODAY_REVIEWED_COUNT] ?: 0) else 0
            prefs[Keys.STUDY_STREAK_DAYS] = newStreak
            prefs[Keys.LAST_STUDY_EPOCH_DAY] = todayEpoch
            prefs[Keys.TODAY_REVIEWED_COUNT] = prevCount + 1
        }
    }

    suspend fun recordAiCallToday(nowMillis: Long = System.currentTimeMillis()) {
        val todayEpoch = localEpochDay(nowMillis)
        context.boipokaDataStore.edit { prefs ->
            val lastEpoch = prefs[Keys.LAST_AI_QUOTA_EPOCH_DAY] ?: 0L
            val prevCalls = if (lastEpoch == todayEpoch) (prefs[Keys.DAILY_AI_CALLS_USED] ?: 0) else 0
            prefs[Keys.LAST_AI_QUOTA_EPOCH_DAY] = todayEpoch
            prefs[Keys.DAILY_AI_CALLS_USED] = prevCalls + 1
        }
    }

    suspend fun setThemeMode(mode: String) {
        context.boipokaDataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setAccentColorPreset(preset: String) {
        val normalized = if (preset in setOf("emerald", "teal", "amber", "violet")) preset else "emerald"
        context.boipokaDataStore.edit { it[Keys.ACCENT_COLOR_PRESET] = normalized }
    }

    suspend fun setUiLanguage(language: String) {
        val normalized = if (language in setOf("bilingual", "bn", "en")) language else "bilingual"
        context.boipokaDataStore.edit { it[Keys.UI_LANGUAGE] = normalized }
    }

    suspend fun setReduceAnimations(reduce: Boolean) {
        context.boipokaDataStore.edit { it[Keys.REDUCE_ANIMATIONS] = reduce }
    }

    suspend fun setPreferredTone(tone: String) {
        context.boipokaDataStore.edit { it[Keys.PREFERRED_TONE] = tone }
    }

    suspend fun setTtsSpeed(speed: Float) {
        context.boipokaDataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.7f, 1.6f) }
    }

    suspend fun setTtsPitch(pitch: Float) {
        context.boipokaDataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.75f, 1.35f) }
    }

    suspend fun setTtsVolume(volume: Float) {
        context.boipokaDataStore.edit { it[Keys.TTS_VOLUME] = volume.coerceIn(0.2f, 1.0f) }
    }

    suspend fun setTtsAudioQuality(quality: String) {
        val normalized = if (quality in setOf("studio", "lite")) quality else "studio"
        context.boipokaDataStore.edit { it[Keys.TTS_AUDIO_QUALITY] = normalized }
    }

    suspend fun setBackgroundAudioEnabled(enabled: Boolean) {
        context.boipokaDataStore.edit { it[Keys.BACKGROUND_AUDIO_ENABLED] = enabled }
    }

    suspend fun setDailyGoal(goal: Int) {
        context.boipokaDataStore.edit { it[Keys.DAILY_GOAL] = goal.coerceIn(5, 200) }
    }

    suspend fun setLastSyncedAt(timestampMillis: Long) {
        context.boipokaDataStore.edit { it[Keys.LAST_SYNCED_AT] = timestampMillis }
    }

    suspend fun setReaderPaperMode(mode: String) {
        context.boipokaDataStore.edit { it[Keys.READER_PAPER_MODE] = mode }
    }

    suspend fun setPdfPageTurnMode(mode: String) {
        val normalized = if (mode in setOf("scroll", "flip")) mode else "scroll"
        context.boipokaDataStore.edit { it[Keys.PDF_PAGE_TURN_MODE] = normalized }
    }

    suspend fun setSourceLanguage(langId: String, variant: String = "") {
        context.boipokaDataStore.edit {
            it[Keys.SOURCE_LANGUAGE] = langId
            it[Keys.SOURCE_VARIANT] = variant
        }
    }

    suspend fun setTargetLanguage(langId: String, variant: String = "") {
        context.boipokaDataStore.edit {
            it[Keys.TARGET_LANGUAGE] = langId
            it[Keys.TARGET_VARIANT] = variant
        }
    }

    suspend fun setTranslationMode(mode: String) {
        context.boipokaDataStore.edit { it[Keys.TRANSLATION_MODE] = mode }
    }

    suspend fun setTranslationProfile(profile: String) {
        context.boipokaDataStore.edit { it[Keys.TRANSLATION_PROFILE] = profile }
    }

    suspend fun setAiSpeed(speed: String) {
        context.boipokaDataStore.edit { it[Keys.AI_SPEED] = speed }
    }

    suspend fun setEnableAsyncQc(enabled: Boolean) {
        context.boipokaDataStore.edit { it[Keys.ENABLE_ASYNC_QC] = enabled }
    }

    suspend fun setSaveTranslationHistory(enabled: Boolean) {
        context.boipokaDataStore.edit { it[Keys.SAVE_TRANSLATION_HISTORY] = enabled }
    }

    suspend fun setBnFontSize(sizeSp: Int) {
        context.boipokaDataStore.edit { it[Keys.BN_FONT_SIZE] = sizeSp.coerceIn(13, 24) }
    }

    suspend fun setBnLineHeightMultiplier(multiplier: Float) {
        context.boipokaDataStore.edit { it[Keys.BN_LINE_HEIGHT_MULT] = multiplier.coerceIn(1.35f, 2.0f) }
    }

    suspend fun setBnFontFamily(family: String) {
        val normalized = if (family.equals("serif", ignoreCase = true)) "serif" else "sans"
        context.boipokaDataStore.edit { it[Keys.BN_FONT_FAMILY] = normalized }
    }

    suspend fun setBnLetterSpacing(spacingSp: Float) {
        context.boipokaDataStore.edit { it[Keys.BN_LETTER_SPACING] = spacingSp.coerceIn(0f, 1.5f) }
    }

    suspend fun setBnParagraphSpacing(spacingDp: Int) {
        context.boipokaDataStore.edit { it[Keys.BN_PARAGRAPH_SPACING] = spacingDp.coerceIn(4, 24) }
    }

    suspend fun setBnTextAlignment(alignment: String) {
        val normalized = if (alignment == "justify") "justify" else "start"
        context.boipokaDataStore.edit { it[Keys.BN_TEXT_ALIGNMENT] = normalized }
    }

    suspend fun setReadingWidthPercent(percent: Float) {
        context.boipokaDataStore.edit { it[Keys.READING_WIDTH_PERCENT] = percent.coerceIn(0.75f, 1.0f) }
    }

    suspend fun setSummaryDepth(depth: String) {
        context.boipokaDataStore.edit { it[Keys.SUMMARY_DEPTH] = depth }
    }

    suspend fun setBnAutoPlay(autoPlay: Boolean) {
        context.boipokaDataStore.edit { it[Keys.BN_AUTO_PLAY] = autoPlay }
    }

    suspend fun setBanglaVoiceMode(mode: String) {
        context.boipokaDataStore.edit { it[Keys.BANGLA_VOICE_MODE] = mode }
    }

    suspend fun setBanglaVoicePersona(persona: String) {
        context.boipokaDataStore.edit { it[Keys.BANGLA_VOICE_PERSONA] = persona }
    }

    suspend fun setTtsNarrationStyle(style: String) {
        val clean = if (style in setOf("storyteller", "calm", "dramatic", "study")) style else "storyteller"
        context.boipokaDataStore.edit { it[Keys.TTS_NARRATION_STYLE] = clean }
    }

    suspend fun setTtsBanglaAccent(accent: String) {
        val clean = if (accent in setOf("bn-BD", "bn-IN", "auto")) accent else "bn-BD"
        context.boipokaDataStore.edit { it[Keys.TTS_BANGLA_ACCENT] = clean }
    }

    suspend fun setAutoPreTranslateNextPage(enabled: Boolean) {
        context.boipokaDataStore.edit { it[Keys.AUTO_PRETRANSLATE_NEXT_PAGE] = enabled }
    }

    suspend fun setVolumeKeyPageTurn(enabled: Boolean) {
        context.boipokaDataStore.edit { it[Keys.VOLUME_KEY_PAGE_TURN] = enabled }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        context.boipokaDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setNightDimmerLevel(level: Float) {
        context.boipokaDataStore.edit { it[Keys.NIGHT_DIMMER_LEVEL] = level.coerceIn(0f, 0.65f) }
    }

    suspend fun setDailyReadingGoalMinutes(minutes: Int) {
        context.boipokaDataStore.edit { it[Keys.DAILY_READING_GOAL_MINUTES] = minutes.coerceIn(5, 120) }
    }

    suspend fun setDailyReminder(enabled: Boolean, hour: Int = 22, minute: Int = 0) {
        context.boipokaDataStore.edit {
            it[Keys.DAILY_REMINDER_ENABLED] = enabled
            it[Keys.DAILY_REMINDER_HOUR] = hour.coerceIn(0, 23)
            it[Keys.DAILY_REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setAutoScrollSpeed(speed: Float) {
        context.boipokaDataStore.edit { it[Keys.AUTO_SCROLL_SPEED] = speed.coerceIn(0.5f, 3.0f) }
    }

    suspend fun setDeveloperModeEnabled(enabled: Boolean) {
        context.boipokaDataStore.edit { it[Keys.DEVELOPER_MODE_ENABLED] = enabled }
    }
}
