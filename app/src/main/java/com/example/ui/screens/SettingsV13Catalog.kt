package com.example.ui.screens

import java.util.Locale

enum class SettingsCategoryId(
    val shortLabel: String,
    val titleEn: String,
    val titleBn: String,
    val subtitleBn: String
) {
    ACCOUNT_SYNC(
        shortLabel = "Account",
        titleEn = "Account & Cloud Sync",
        titleBn = "অ্যাকাউন্ট ও ক্লাউড সিঙ্ক",
        subtitleBn = "সাইন-ইন ও ক্লাউড ব্যাকআপ"
    ),
    APPEARANCE(
        shortLabel = "Theme",
        titleEn = "Appearance & Personalization",
        titleBn = "থিম ও পার্সোনালাইজেশন",
        subtitleBn = "থিম, অ্যাকসেন্ট রঙ ও ভাষা"
    ),
    AI_TRANSLATION(
        shortLabel = "AI",
        titleEn = "AI & Translation",
        titleBn = "AI ও অনুবাদ সেটিংস",
        subtitleBn = "অনুবাদ ইঞ্জিন, ২৪ ভাষা ও TQC"
    ),
    READING(
        shortLabel = "Reading",
        titleEn = "Reading Preferences",
        titleBn = "পড়ার ফন্ট ও লেআউট",
        subtitleBn = "বাংলা ফন্ট, স্পেসিং ও প্রিভিউ"
    ),
    AUDIO_VOICE(
        shortLabel = "Audio",
        titleEn = "Audio & Voice",
        titleBn = "অডিও ও কণ্ঠস্বর (Gemini AI TTS)",
        subtitleBn = "কণ্ঠস্বর, স্পিড ও ব্যাকগ্রাউন্ড অডিও"
    ),
    READING_HABITS(
        shortLabel = "Habits",
        titleEn = "Reading Habits",
        titleBn = "পড়ার অভ্যাস ও রিমাইন্ডার",
        subtitleBn = "লক্ষ্য, রিমাইন্ডার ও অটো-স্ক্রল"
    ),
    READING_STATS(
        shortLabel = "Stats",
        titleEn = "Reading Statistics",
        titleBn = "পড়ার পরিসংখ্যান ও বিশ্লেষণ",
        subtitleBn = "স্টাডি চার্ট ও পড়ার স্ট্রিক"
    ),
    PERFORMANCE_STORAGE(
        shortLabel = "Storage",
        titleEn = "Performance & Storage",
        titleBn = "পারফরম্যান্স ও স্টোরেজ",
        subtitleBn = "ক্যাশ, ব্যাকআপ ও AI ব্যবহার"
    ),
    ADVANCED_DEV(
        shortLabel = "Advanced",
        titleEn = "Advanced & Developer Settings",
        titleBn = "অ্যাডভান্সড ও ডেভেলপার সেটিংস",
        subtitleBn = "ডেভেলপার মোড ও ডায়াগনস্টিকস"
    ),
    ABOUT(
        shortLabel = "About",
        titleEn = "About BoiPoka",
        titleBn = "বইপোকা স্টুডিও সম্পর্কে",
        subtitleBn = "ভার্সন ১৫.১.০, প্রাইভেসি ও সাপোর্ট"
    )
}

data class SettingsSearchEntry(
    val id: String,
    val categoryId: SettingsCategoryId,
    val titleEn: String,
    val titleBn: String,
    val keywords: List<String>,
    val developerOnly: Boolean = false
)

object SettingsV13Catalog {

    val allEntries: List<SettingsSearchEntry> = listOf(
        // A. Account & Cloud Sync
        SettingsSearchEntry(
            id = "account_profile",
            categoryId = SettingsCategoryId.ACCOUNT_SYNC,
            titleEn = "User Profile & Google Sign-In",
            titleBn = "প্রোফাইল ও গুগল সাইন-ইন",
            keywords = listOf("account", "login", "google", "firebase", "auth", "অ্যাকাউন্ট", "লগইন", "সাইন ইন")
        ),
        SettingsSearchEntry(
            id = "account_delete",
            categoryId = SettingsCategoryId.ACCOUNT_SYNC,
            titleEn = "Delete Account & Cloud Data",
            titleBn = "অ্যাকাউন্ট ও ক্লাউড ডেটা মুছুন",
            keywords = listOf("delete account", "remove account", "delete data", "privacy", "erase cloud", "অ্যাকাউন্ট মুছুন", "ডিলিট")
        ),
        SettingsSearchEntry(
            id = "cloud_sync",
            categoryId = SettingsCategoryId.ACCOUNT_SYNC,
            titleEn = "Cloud Sync & Last Sync Time",
            titleBn = "ক্লাউড সিঙ্ক ও শেষ সিঙ্ক সময়",
            keywords = listOf("sync", "cloud", "firestore", "backup", "সিঙ্ক", "ক্লাউড", "ব্যাকআপ")
        ),
        SettingsSearchEntry(
            id = "sign_out",
            categoryId = SettingsCategoryId.ACCOUNT_SYNC,
            titleEn = "Sign Out",
            titleBn = "সাইন আউট",
            keywords = listOf("logout", "sign out", "লগআউট", "সাইন আউট")
        ),

        // B. Appearance & Personalization
        SettingsSearchEntry(
            id = "theme_mode",
            categoryId = SettingsCategoryId.APPEARANCE,
            titleEn = "Theme Mode (AMOLED Dark / Light / System / Sepia)",
            titleBn = "থিম মোড (AMOLED ডার্ক / লাইট / সিস্টেম / সেপিয়া)",
            keywords = listOf("theme", "amoled", "dark", "light", "sepia", "system", "থিম", "ডার্ক", "লাইট")
        ),
        SettingsSearchEntry(
            id = "accent_color",
            categoryId = SettingsCategoryId.APPEARANCE,
            titleEn = "Accent Color",
            titleBn = "অ্যাকসেন্ট রঙ",
            keywords = listOf("accent", "color", "emerald", "green", "teal", "amber", "violet", "রঙ", "সবুজ")
        ),
        SettingsSearchEntry(
            id = "interface_language",
            categoryId = SettingsCategoryId.APPEARANCE,
            titleEn = "Interface Language",
            titleBn = "ইন্টারফেস ভাষা",
            keywords = listOf("language", "interface", "bangla", "english", "bilingual", "ভাষা", "বাংলা")
        ),
        SettingsSearchEntry(
            id = "animations_display",
            categoryId = SettingsCategoryId.APPEARANCE,
            titleEn = "Animations & Display Preferences",
            titleBn = "অ্যানিমেশন ও ডিসপ্লে সেটিংস",
            keywords = listOf("animation", "motion", "display", "dimmer", "screen", "অ্যানিমেশন", "ডিসপ্লে", "স্ক্রিন")
        ),

        // C. AI & Translation
        SettingsSearchEntry(
            id = "byok_api_keys",
            categoryId = SettingsCategoryId.AI_TRANSLATION,
            titleEn = "BYOK Free API Key (Google Gemini & OpenRouter)",
            titleBn = "নিজের ফ্রি API Key (BYOK • Gemini / OpenRouter)",
            keywords = listOf("byok", "api", "key", "gemini", "openrouter", "free", "quota", "কী", "এপিআই", "কোটা", "ফ্রি")
        ),
        SettingsSearchEntry(
            id = "ai_engine",
            categoryId = SettingsCategoryId.AI_TRANSLATION,
            titleEn = "AI Translation Engine & Thinking Speed",
            titleBn = "AI অনুবাদ ইঞ্জিন ও গতি",
            keywords = listOf("ai", "engine", "translation", "gemini", "offline", "speed", "ইঞ্জিন", "অনুবাদ", "এআই")
        ),
        SettingsSearchEntry(
            id = "offline_mlkit_packs",
            categoryId = SettingsCategoryId.AI_TRANSLATION,
            titleEn = "Offline On-Device Translation Pack (Google ML Kit)",
            titleBn = "অফলাইন অনুবাদ প্যাক (Google ML Kit • ৩০ MB)",
            keywords = listOf("offline", "mlkit", "on-device", "pack", "download", "অফলাইন", "ডাউনলোড", "প্যাক", "ইন্টারনেট ছাড়া")
        ),
        SettingsSearchEntry(
            id = "source_target_lang",
            categoryId = SettingsCategoryId.AI_TRANSLATION,
            titleEn = "Source & Target Language (Auto-Detect)",
            titleBn = "উৎস ও লক্ষ্য ভাষা (অটো-ডিটেক্ট)",
            keywords = listOf("source", "target", "auto", "detect", "24 languages", "উৎস", "লক্ষ্য", "স্বয়ংক্রিয়", "ভাষা")
        ),
        SettingsSearchEntry(
            id = "tqc_auditor",
            categoryId = SettingsCategoryId.AI_TRANSLATION,
            titleEn = "Translation Quality Control (TQC)",
            titleBn = "অনুবাদ মান নিয়ন্ত্রণ (TQC)",
            keywords = listOf("tqc", "quality", "audit", "auditor", "মান", "নিয়ন্ত্রণ", "যাচাই")
        ),
        SettingsSearchEntry(
            id = "translation_style",
            categoryId = SettingsCategoryId.AI_TRANSLATION,
            titleEn = "Translation Style & Profile",
            titleBn = "অনুবাদ শৈলী (সাহিত্যিক / আধুনিক / একাডেমিক)",
            keywords = listOf("tone", "style", "literary", "modern", "academic", "profile", "সাহিত্যিক", "আধুনিক", "একাডেমিক")
        ),
        SettingsSearchEntry(
            id = "translation_history",
            categoryId = SettingsCategoryId.AI_TRANSLATION,
            titleEn = "Translation History & Pre-Translation",
            titleBn = "অনুবাদ ইতিহাস ও প্রি-ট্রান্সলেট",
            keywords = listOf("history", "pre-translate", "next page", "summary", "ইতিহাস", "সারাংশ")
        ),

        // D. Reading Preferences
        SettingsSearchEntry(
            id = "reading_font",
            categoryId = SettingsCategoryId.READING,
            titleEn = "Bangla Typography & Reading Font",
            titleBn = "বাংলা ফন্ট ও টাইপোগ্রাফি",
            keywords = listOf("font", "typography", "sans", "serif", "hind", "noto", "ফন্ট", "বাংলা ফন্ট")
        ),
        SettingsSearchEntry(
            id = "font_size_preview",
            categoryId = SettingsCategoryId.READING,
            titleEn = "Font Size & Live Preview",
            titleBn = "ফন্ট সাইজ ও লাইভ প্রিভিউ",
            keywords = listOf("size", "font size", "preview", "সাইজ", "আকার", "প্রিভিউ")
        ),
        SettingsSearchEntry(
            id = "line_letter_paragraph",
            categoryId = SettingsCategoryId.READING,
            titleEn = "Line Height, Letter & Paragraph Spacing",
            titleBn = "লাইন হাইট, অক্ষর ও অনুচ্ছেদ দূরত্ব",
            keywords = listOf("line height", "letter spacing", "paragraph", "লাইন", "অক্ষর", "অনুচ্ছেদ", "দূরত্ব")
        ),
        SettingsSearchEntry(
            id = "alignment_width_bg",
            categoryId = SettingsCategoryId.READING,
            titleEn = "Text Alignment, Reading Width & Background",
            titleBn = "টেক্সট অ্যালাইনমেন্ট, প্রস্থ ও পেপার ব্যাকগ্রাউন্ড",
            keywords = listOf("alignment", "justify", "width", "background", "paper", "অ্যালাইনমেন্ট", "প্রস্থ", "ব্যাকগ্রাউন্ড")
        ),
        SettingsSearchEntry(
            id = "pdf_page_flip_animation",
            categoryId = SettingsCategoryId.READING,
            titleEn = "PDF Page Flip & Scroll Animation",
            titleBn = "PDF পাতা উল্টানো (Page Flip) ও স্ক্রল অ্যানিমেশন",
            keywords = listOf("flip", "page flip", "curl", "scroll", "animation", "page turn", "পাতা উল্টানো", "ফ্লিপ", "স্ক্রল", "অ্যানিমেশন")
        ),

        // E. Audio & Voice
        SettingsSearchEntry(
            id = "tts_engine_voices",
            categoryId = SettingsCategoryId.AUDIO_VOICE,
            titleEn = "TTS Engine, Gemini AI Voices & Narrator",
            titleBn = "TTS ইঞ্জিন ও বাংলা কণ্ঠস্বর",
            keywords = listOf("tts", "voice", "narrator", "audiobook", "gemini", "কণ্ঠস্বর", "অডিওবুক", "ভয়েস")
        ),
        SettingsSearchEntry(
            id = "speed_pitch_volume",
            categoryId = SettingsCategoryId.AUDIO_VOICE,
            titleEn = "Speaking Speed, Pitch & Volume",
            titleBn = "বলার গতি, পিচ ও ভলিউম",
            keywords = listOf("speed", "pitch", "volume", "rate", "গতি", "পিচ", "ভলিউম", "শব্দ")
        ),
        SettingsSearchEntry(
            id = "background_audio_quality",
            categoryId = SettingsCategoryId.AUDIO_VOICE,
            titleEn = "Background Playback, Audio Quality & Auto-Read",
            titleBn = "ব্যাকগ্রাউন্ড প্লেব্যাক, অডিও মান ও অটো-রিড",
            keywords = listOf("background", "quality", "auto play", "auto read", "ব্যাকগ্রাউন্ড", "অটো প্লে")
        ),

        // F. Reading Habits
        SettingsSearchEntry(
            id = "daily_goal_reminders",
            categoryId = SettingsCategoryId.READING_HABITS,
            titleEn = "Daily Reading Goal & Reminders",
            titleBn = "দৈনিক পড়ার লক্ষ্য ও রিমাইন্ডার",
            keywords = listOf("goal", "reminder", "notification", "flashcard", "লক্ষ্য", "রিমাইন্ডার", "নোটিফিকেশন")
        ),
        SettingsSearchEntry(
            id = "auto_scroll_controls",
            categoryId = SettingsCategoryId.READING_HABITS,
            titleEn = "Auto-Scroll, Volume Page Turn & Keep Screen On",
            titleBn = "অটো-স্ক্রল, ভলিউম বাটন ও স্ক্রিন চালু রাখা",
            keywords = listOf("auto scroll", "timer", "volume", "screen on", "session", "অটো স্ক্রল", "টাইমার")
        ),

        // G. Reading Statistics
        SettingsSearchEntry(
            id = "reading_statistics",
            categoryId = SettingsCategoryId.READING_STATS,
            titleEn = "Reading Time, Weekly Chart, Pages & Streak",
            titleBn = "মোট পড়ার সময়, সাপ্তাহিক চার্ট ও স্ট্রিক",
            keywords = listOf("stats", "statistics", "chart", "weekly", "monthly", "pages", "streak", "completed", "পরিসংখ্যান", "চার্ট", "স্ট্রিক")
        ),

        // H. Performance & Storage
        SettingsSearchEntry(
            id = "cache_storage",
            categoryId = SettingsCategoryId.PERFORMANCE_STORAGE,
            titleEn = "Cache Usage, Local Storage & Clear Cache",
            titleBn = "ক্যাশ ব্যবহার, স্টোরেজ ও ক্যাশ পরিষ্কার",
            keywords = listOf("cache", "storage", "clear", "space", "memory", "ক্যাশ", "স্টোরেজ", "পরিষ্কার")
        ),
        SettingsSearchEntry(
            id = "pdf_ai_diagnostics",
            categoryId = SettingsCategoryId.PERFORMANCE_STORAGE,
            titleEn = "PDF Rendering & AI Usage Diagnostics",
            titleBn = "PDF রেন্ডারিং ও AI ব্যবহারের তথ্য",
            keywords = listOf("pdf", "render", "latency", "quota", "performance", "পারফরম্যান্স", "কোটা")
        ),

        // I. Advanced & Developer Settings
        SettingsSearchEntry(
            id = "developer_mode",
            categoryId = SettingsCategoryId.ADVANCED_DEV,
            titleEn = "Developer Mode",
            titleBn = "ডেভেলপার মোড",
            keywords = listOf("developer", "dev", "debug", "advanced", "ডেভেলপার", "ডিবাগ", "অ্যাডভান্সড")
        ),
        SettingsSearchEntry(
            id = "firebase_diagnostics",
            categoryId = SettingsCategoryId.ADVANCED_DEV,
            titleEn = "Firebase App Check & Diagnostic Logs",
            titleBn = "Firebase ডায়াগনস্টিকস ও ডিবাগ লগ",
            keywords = listOf("firebase", "app check", "token", "logs", "diagnostics", "টোকেন", "লগ"),
            developerOnly = true
        ),

        // J. About BoiPoka
        SettingsSearchEntry(
            id = "about_version",
            categoryId = SettingsCategoryId.ABOUT,
            titleEn = "Application Version (13.0.0) & Credits",
            titleBn = "অ্যাপ ভার্সন (১৩.০.০) ও ক্রেডিট",
            keywords = listOf("about", "version", "13", "credits", "author", "rasid", "সম্পর্কে", "ভার্সন")
        ),
        SettingsSearchEntry(
            id = "legal_support",
            categoryId = SettingsCategoryId.ABOUT,
            titleEn = "Privacy Policy, Terms of Service & Support",
            titleBn = "প্রাইভেসি পলিসি, শর্তাবলী ও সাপোর্ট",
            keywords = listOf("privacy", "terms", "policy", "support", "email", "প্রাইভেসি", "শর্তাবলী", "সাপোর্ট")
        )
    )

    fun search(query: String, developerModeEnabled: Boolean): List<SettingsSearchEntry> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return emptyList()
        val devExplicit = q.contains("dev") || q.contains("debug") || q.contains("ডেভেলপার") || q.contains("ডিবাগ")
        return allEntries.filter { entry ->
            if (entry.developerOnly && !developerModeEnabled && !devExplicit) return@filter false
            entry.titleEn.lowercase(Locale.ROOT).contains(q) ||
                entry.titleBn.lowercase(Locale.ROOT).contains(q) ||
                entry.categoryId.titleEn.lowercase(Locale.ROOT).contains(q) ||
                entry.categoryId.titleBn.lowercase(Locale.ROOT).contains(q) ||
                entry.keywords.any { it.lowercase(Locale.ROOT).contains(q) }
        }
    }

    fun formatBytesHuman(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb.coerceAtLeast(0.1))
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }
}
