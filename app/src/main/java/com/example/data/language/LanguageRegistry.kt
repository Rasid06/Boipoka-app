package com.example.data.language

import java.util.Locale

data class LanguageVariant(
    val tag: String,
    val label: String,
    val script: String,
    val isRtl: Boolean = false
)

data class LanguageEntry(
    val id: String,
    val canonicalTag: String,
    val englishName: String,
    val nativeName: String,
    val aliases: List<String>,
    val isRtl: Boolean = false,
    val ttsSupported: Boolean = true,
    val ttsLangPrefix: String = id,
    val defaultVariant: String = "",
    val variants: List<LanguageVariant> = emptyList()
)

object LanguageRegistry {
    const val AUTO = "auto"
    const val MIXED = "mixed"
    const val UNKNOWN = "und"

    val languages: List<LanguageEntry> = listOf(
        LanguageEntry("en", "en", "English", "English", listOf("en", "eng", "english")),
        LanguageEntry("fr", "fr", "French", "Français", listOf("fr", "fra", "fre", "french", "français")),
        LanguageEntry("ar", "ar", "Arabic", "العربية", listOf("ar", "ara", "arb", "arabic", "العربية"), isRtl = true),
        LanguageEntry("es", "es", "Spanish", "Español", listOf("es", "spa", "spanish", "español")),
        LanguageEntry("pt", "pt", "Portuguese", "Português", listOf("pt", "por", "portuguese", "português")),
        LanguageEntry("de", "de", "German", "Deutsch", listOf("de", "deu", "ger", "german", "deutsch")),
        LanguageEntry(
            id = "ber",
            canonicalTag = "zgh",
            englishName = "Berber / Tamazight",
            nativeName = "ⵜⴰⵎⴰⵣⵉⵖⵜ / Tamaziɣt",
            aliases = listOf("ber", "zgh", "tzm", "kab", "berber", "tamazight", "amazigh"),
            ttsSupported = false,
            ttsLangPrefix = "zgh",
            defaultVariant = "zgh",
            variants = listOf(
                LanguageVariant("zgh", "Standard Moroccan Tamazight (zgh)", "Tfng"),
                LanguageVariant("tzm", "Central Atlas Tamazight (tzm)", "Tfng"),
                LanguageVariant("kab", "Kabyle (kab)", "Latn")
            )
        ),
        LanguageEntry("sw", "sw", "Swahili", "Kiswahili", listOf("sw", "swa", "swahili", "kiswahili")),
        LanguageEntry(
            id = "hbs",
            canonicalTag = "sr-Latn",
            englishName = "Serbo-Croatian",
            nativeName = "Srpskohrvatski / Српскохрватски",
            aliases = listOf("sh", "hbs", "sr", "sr-latn", "sr-cyrl", "hr", "bs", "serbian", "croatian", "bosnian", "serbo-croatian"),
            ttsLangPrefix = "sr",
            defaultVariant = "sr-Latn",
            variants = listOf(
                LanguageVariant("sr-Latn", "Serbian — Latin (sr-Latn)", "Latn"),
                LanguageVariant("sr-Cyrl", "Serbian — Cyrillic (sr-Cyrl)", "Cyrl"),
                LanguageVariant("hr", "Croatian (hr)", "Latn"),
                LanguageVariant("bs", "Bosnian (bs)", "Latn")
            )
        ),
        LanguageEntry("ru", "ru", "Russian", "Русский", listOf("ru", "rus", "russian", "русский")),
        LanguageEntry("ms", "ms", "Malay", "Bahasa Melayu", listOf("ms", "msa", "may", "zsm", "malay", "bahasa melayu")),
        LanguageEntry("id", "id", "Indonesian", "Bahasa Indonesia", listOf("id", "in", "ind", "indonesian", "bahasa indonesia")),
        LanguageEntry("it", "it", "Italian", "Italiano", listOf("it", "ita", "italian", "italiano")),
        LanguageEntry(
            id = "zh",
            canonicalTag = "zh-Hans",
            englishName = "Chinese (Mandarin)",
            nativeName = "中文 (普通话)",
            aliases = listOf("zh", "cmn", "zh-cn", "zh-tw", "zh-hans", "zh-hant", "chinese", "mandarin", "中文"),
            ttsLangPrefix = "zh",
            defaultVariant = "zh-Hans",
            variants = listOf(
                LanguageVariant("zh-Hans", "Mandarin — Simplified (zh-Hans)", "Hans"),
                LanguageVariant("zh-Hant", "Mandarin — Traditional (zh-Hant)", "Hant")
            )
        ),
        LanguageEntry("nl", "nl", "Dutch", "Nederlands", listOf("nl", "nld", "dut", "dutch", "nederlands")),
        LanguageEntry("fa", "fa", "Persian / Farsi", "فارسی", listOf("fa", "fas", "per", "pes", "prs", "persian", "farsi", "فارسی"), isRtl = true),
        LanguageEntry(
            id = "qu",
            canonicalTag = "qu",
            englishName = "Quechua",
            nativeName = "Runasimi",
            aliases = listOf("qu", "que", "quz", "quy", "quechua", "runasimi"),
            ttsSupported = false,
            ttsLangPrefix = "qu",
            defaultVariant = "qu",
            variants = listOf(
                LanguageVariant("qu", "Quechua — General (qu)", "Latn"),
                LanguageVariant("quz", "Cusco Quechua (quz)", "Latn"),
                LanguageVariant("quy", "Ayacucho Quechua (quy)", "Latn")
            )
        ),
        LanguageEntry("ta", "ta", "Tamil", "தமிழ்", listOf("ta", "tam", "tamil", "தமிழ்")),
        LanguageEntry("tr", "tr", "Turkish", "Türkçe", listOf("tr", "tur", "turkish", "türkçe")),
        LanguageEntry("ro", "ro", "Romanian", "Română", listOf("ro", "ron", "rum", "mo", "romanian", "română")),
        LanguageEntry("el", "el", "Greek", "Ελληνικά", listOf("el", "ell", "gre", "greek", "ελληνικά")),
        LanguageEntry("hi", "hi", "Hindi", "हिन्दी", listOf("hi", "hin", "hindi", "हिन्दी")),
        LanguageEntry("bn", "bn", "Bengali / Bangla", "বাংলা", listOf("bn", "ben", "bengali", "bangla", "বাংলা")),
        LanguageEntry("ja", "ja", "Japanese", "日本語", listOf("ja", "jpn", "japanese", "日本語"))
    )

    private val aliasMap = mapOf(
        "in" to "id",
        "mo" to "ro",
        "cmn" to "zh-Hans",
        "pes" to "fa",
        "prs" to "fa",
        "sh" to "sr-Latn",
        "zh-cn" to "zh-Hans",
        "zh-sg" to "zh-Hans",
        "zh-tw" to "zh-Hant",
        "zh-hk" to "zh-Hant",
        "sr" to "sr-Cyrl",
        "eng" to "en",
        "fra" to "fr",
        "ara" to "ar",
        "spa" to "es",
        "por" to "pt",
        "deu" to "de",
        "swa" to "sw",
        "rus" to "ru",
        "msa" to "ms",
        "ind" to "id",
        "ita" to "it",
        "nld" to "nl",
        "fas" to "fa",
        "que" to "qu",
        "tam" to "ta",
        "tur" to "tr",
        "ron" to "ro",
        "ell" to "el",
        "hin" to "hi",
        "ben" to "bn",
        "jpn" to "ja"
    )

    private val byId = languages.associateBy { it.id }
    private val byTag: Map<String, LanguageEntry> = buildMap {
        for (entry in languages) {
            put(entry.id.lowercase(), entry)
            put(entry.canonicalTag.lowercase(), entry)
            for (v in entry.variants) {
                put(v.tag.lowercase(), entry)
            }
        }
    }

    fun canonicalize(rawTag: String?): String {
        val input = rawTag.orEmpty().trim().replace('_', '-')
        if (input.isEmpty()) return UNKNOWN
        val lower = input.lowercase()
        if (lower == AUTO || lower == MIXED || lower == UNKNOWN || lower == "unknown") {
            return if (lower == "unknown") UNKNOWN else lower
        }
        aliasMap[lower]?.let { return it }
        val parts = input.split('-').filter { it.isNotBlank() }
        if (parts.isEmpty()) return UNKNOWN
        val base = aliasMap[parts[0].lowercase()] ?: parts[0].lowercase()
        if (parts.size == 1) return base
        val formatted = buildList {
            add(base.substringBefore('-'))
            for (i in 1 until parts.size) {
                val sub = parts[i]
                when {
                    sub.length == 4 && sub.all { it.isLetter() } ->
                        add(sub.lowercase().replaceFirstChar { it.uppercase() })
                    sub.length == 2 && sub.all { it.isLetter() } ->
                        add(sub.uppercase())
                    else -> add(sub.lowercase())
                }
            }
        }.joinToString("-")
        return aliasMap[formatted.lowercase()] ?: formatted
    }

    fun getEntry(idOrTag: String?): LanguageEntry? {
        if (idOrTag.isNullOrBlank()) return null
        val raw = idOrTag.trim()
        byId[raw]?.let { return it }
        val canon = canonicalize(raw)
        byTag[canon.lowercase()]?.let { return it }
        val base = canon.substringBefore('-').lowercase()
        return byId[base] ?: byTag[base]
    }

    fun resolveSelectionTag(choiceIdOrTag: String?, explicitVariant: String = ""): String {
        if (choiceIdOrTag.isNullOrBlank() || choiceIdOrTag == AUTO) return AUTO
        if (explicitVariant.isNotBlank()) return canonicalize(explicitVariant)
        val entry = getEntry(choiceIdOrTag) ?: return canonicalize(choiceIdOrTag)
        val canon = canonicalize(choiceIdOrTag)
        if (entry.variants.any { it.tag.equals(canon, ignoreCase = true) }) return canon
        return if (entry.defaultVariant.isNotBlank()) entry.defaultVariant else entry.canonicalTag
    }

    fun displayName(codeOrTag: String?, includeNative: Boolean = false): String {
        val raw = codeOrTag.orEmpty().trim()
        if (raw.isEmpty() || raw == UNKNOWN || raw == "unknown") return "Uncertain"
        if (raw == AUTO) return "Auto Detect"
        if (raw == MIXED) return "Mixed Languages"
        val entry = getEntry(raw) ?: return raw
        val canon = canonicalize(raw)
        val variant = entry.variants.firstOrNull { it.tag.equals(canon, ignoreCase = true) }
        val base = variant?.label ?: entry.englishName
        return if (includeNative && variant == null) "$base (${entry.nativeName})" else base
    }

    fun shortPillCode(codeOrTag: String?): String {
        val raw = codeOrTag.orEmpty().trim()
        if (raw.isEmpty() || raw == AUTO) return "AUTO"
        if (raw == MIXED) return "MIX"
        if (raw == UNKNOWN) return "AUTO"
        val canon = canonicalize(raw)
        val entry = getEntry(canon)
        val code = canon.substringBefore('-').uppercase()
        return if (code == "BN") "BN (বাংলা)" else "$code (${entry?.englishName?.substringBefore('/')?.trim() ?: code})"
    }

    fun compactCode(codeOrTag: String?): String {
        val raw = codeOrTag.orEmpty().trim()
        if (raw.isEmpty() || raw == AUTO || raw == UNKNOWN) return "AUTO"
        if (raw == MIXED) return "MIX"
        val canon = canonicalize(raw)
        return canon.substringBefore('-').uppercase(Locale.US)
    }

    fun isRtl(codeOrTag: String?): Boolean = getEntry(codeOrTag)?.isRtl == true

    fun isSameLanguage(sourceTag: String?, targetTag: String?): Boolean {
        if (sourceTag.isNullOrBlank() || targetTag.isNullOrBlank()) return false
        if (sourceTag in setOf(AUTO, MIXED, UNKNOWN, "unknown")) return false
        val srcEntry = getEntry(sourceTag)
        val tgtEntry = getEntry(targetTag)
        val cSrc = canonicalize(sourceTag)
        val cTgt = canonicalize(targetTag)
        if (srcEntry != null && tgtEntry != null) {
            if (srcEntry.id in setOf("zh", "hbs", "ber")) return cSrc.equals(cTgt, ignoreCase = true)
            return srcEntry.id == tgtEntry.id
        }
        return cSrc.equals(cTgt, ignoreCase = true)
    }

    fun filter(query: String): List<LanguageEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return languages
        return languages.filter { entry ->
            entry.englishName.lowercase().contains(q) ||
                entry.nativeName.lowercase().contains(q) ||
                entry.id.lowercase().contains(q) ||
                entry.canonicalTag.lowercase().contains(q) ||
                entry.aliases.any { it.lowercase().contains(q) }
        }
    }

    fun toLocale(tagOrId: String?): Locale {
        val canon = canonicalize(tagOrId)
        return when (canon) {
            "bn" -> Locale.forLanguageTag("bn-BD")
            "zh-Hans" -> Locale.SIMPLIFIED_CHINESE
            "zh-Hant" -> Locale.TRADITIONAL_CHINESE
            else -> Locale.forLanguageTag(canon)
        }
    }
}
