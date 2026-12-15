package com.example.data.language

data class LanguageDetectionResult(
    val language: String,
    val confidence: Double,
    val uncertain: Boolean,
    val isMixed: Boolean,
    val dominantScript: String,
    val statusText: String
)

object LanguageDetector {

    private val latinStopwords: Map<String, Set<String>> = mapOf(
        "en" to setOf("the", "and", "of", "to", "in", "is", "that", "it", "was", "for", "with", "this", "from", "have", "are", "their", "would", "when"),
        "fr" to setOf("le", "la", "les", "des", "une", "est", "dans", "pour", "avec", "sur", "pas", "qui", "que", "nous", "vous", "mais", "elle", "sont", "cette"),
        "es" to setOf("el", "la", "los", "las", "de", "del", "que", "en", "por", "para", "con", "una", "como", "pero", "más", "este", "esta", "entre", "sobre"),
        "pt" to setOf("os", "as", "do", "da", "dos", "das", "em", "no", "na", "não", "com", "para", "uma", "por", "mais", "como", "mas", "foi", "são", "muito"),
        "de" to setOf("der", "die", "das", "und", "ist", "nicht", "mit", "auf", "ein", "eine", "ich", "sie", "zu", "von", "für", "den", "dem", "auch", "werden"),
        "it" to setOf("il", "lo", "la", "gli", "che", "non", "per", "con", "una", "sono", "della", "delle", "anche", "più", "nel", "come", "questo", "questa"),
        "nl" to setOf("de", "het", "een", "van", "en", "in", "dat", "op", "is", "voor", "met", "zijn", "niet", "aan", "ook", "maar", "door", "wordt", "naar"),
        "tr" to setOf("ve", "bir", "bu", "da", "de", "için", "ile", "olan", "çok", "ama", "gibi", "olarak", "daha", "kadar", "ancak", "sonra", "var", "yok"),
        "ro" to setOf("și", "în", "de", "cu", "la", "pentru", "care", "este", "din", "pe", "sau", "mai", "fost", "sunt", "acest", "această", "către", "dar"),
        "sw" to setOf("na", "ya", "wa", "kwa", "ni", "katika", "za", "la", "kuwa", "hii", "yake", "watu", "lakini", "kwamba", "pia", "kama", "kutoka", "baada"),
        "ms" to setOf("yang", "dan", "di", "untuk", "ini", "itu", "dengan", "tidak", "adalah", "kerana", "boleh", "dalam", "akan", "kepada", "oleh", "daripada", "awak", "sahaja"),
        "id" to setOf("yang", "dan", "di", "untuk", "ini", "itu", "dengan", "tidak", "adalah", "karena", "bisa", "dalam", "akan", "kepada", "oleh", "dari", "saya", "tersebut"),
        "sr-Latn" to setOf("je", "da", "su", "se", "za", "koji", "koja", "nije", "ili", "kao", "što", "ali", "sam", "smo", "bio", "može", "ovaj", "prema"),
        "qu" to setOf("ñuqa", "qam", "pay", "kay", "chay", "huk", "mana", "icha", "kawsay", "llaqta", "wasi", "allin", "runa", "yaku", "inti", "pacha", "sumaq"),
        "kab" to setOf("akk", "deg", "ɣef", "ur", "ara", "ad", "yid", "neɣ", "imi", "am", "seg", "awal", "tamazight", "tamaziɣt")
    )

    private val persianChars = Regex("[پچژگک]")
    private val persianWords = setOf("است", "که", "در", "این", "برای", "می", "را", "با", "از", "یک", "شد", "های", "آن", "خود", "بود", "شود")
    private val arabicWords = setOf("في", "من", "على", "إلى", "أن", "هذا", "هذه", "التي", "الذي", "كان", "كانت", "مع", "عن", "هو", "هي", "ما", "لا", "قد")
    private val serbianCyrlChars = Regex("[ђјљњћџЂЈЉЊЋЏ]")
    private val zhTradChars = Regex("[這們國來說為時裡會個發對經動面現開見長]")
    private val zhSimpChars = Regex("[这们国来说为时里会个发对经动面现开见长]")

    fun detect(text: String): LanguageDetectionResult {
        val cleaned = text.trim()
        if (cleaned.length < 2) {
            return LanguageDetectionResult(
                language = LanguageRegistry.UNKNOWN,
                confidence = 0.0,
                uncertain = true,
                isMixed = false,
                dominantScript = "Zyyy",
                statusText = "Language uncertain — choose manually"
            )
        }

        val counts = mutableMapOf<String, Int>()
        var totalLetters = 0

        for (ch in cleaned) {
            val code = ch.code
            val script = when {
                code in 0x0980..0x09FF -> "Beng"
                code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFEFF -> "Arab"
                code in 0x0900..0x097F -> "Deva"
                code in 0x0B80..0x0BFF -> "Taml"
                code in 0x0400..0x052F -> "Cyrl"
                code in 0x0370..0x03FF || code in 0x1F00..0x1FFF -> "Grek"
                code in 0x3040..0x309F -> "Hira"
                code in 0x30A0..0x30FF -> "Kana"
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF -> "Hani"
                code in 0x2D30..0x2D7F -> "Tfng"
                ch in 'A'..'Z' || ch in 'a'..'z' || code in 0x00C0..0x024F -> "Latn"
                else -> null
            }
            if (script != null) {
                counts[script] = (counts[script] ?: 0) + 1
                totalLetters++
            }
        }

        if (totalLetters < 2) {
            return LanguageDetectionResult(
                language = LanguageRegistry.UNKNOWN,
                confidence = 0.0,
                uncertain = true,
                isMixed = false,
                dominantScript = "Zyyy",
                statusText = "Language uncertain — choose manually"
            )
        }

        // Group Japanese Kana + Han together
        val effective = counts.toMutableMap()
        val kanaCount = (effective.remove("Hira") ?: 0) + (effective.remove("Kana") ?: 0)
        if (kanaCount > 0) {
            val hanCount = effective.remove("Hani") ?: 0
            effective["Jpan"] = kanaCount + hanCount
        }

        val sorted = effective.entries.sortedByDescending { it.value }
        val dominantScript = sorted.first().key
        val significant = sorted.filter { it.value >= 3 && it.value.toDouble() / totalLetters >= 0.14 }
        if (significant.size > 1) {
            return LanguageDetectionResult(
                language = LanguageRegistry.MIXED,
                confidence = 0.84,
                uncertain = totalLetters < 10,
                isMixed = true,
                dominantScript = dominantScript,
                statusText = "Mixed-language text"
            )
        }

        val words = cleaned.lowercase().split(Regex("[\\s,.;:!?()\\[\\]\"'“”«»—–\\-/]+")).filter { it.isNotBlank() }

        return when (dominantScript) {
            "Beng" -> LanguageDetectionResult("bn", 0.96, totalLetters < 3, false, "Beng", "Detected: Bangla")
            "Taml" -> LanguageDetectionResult("ta", 0.95, totalLetters < 3, false, "Taml", "Detected: Tamil")
            "Grek" -> LanguageDetectionResult("el", 0.95, totalLetters < 3, false, "Grek", "Detected: Greek")
            "Tfng" -> LanguageDetectionResult("zgh", 0.86, totalLetters < 4, false, "Tfng", "Detected: Tamazight")
            "Deva" -> LanguageDetectionResult("hi", 0.90, totalLetters < 4, false, "Deva", "Detected: Hindi")
            "Jpan" -> LanguageDetectionResult("ja", 0.96, totalLetters < 3, false, "Jpan", "Detected: Japanese")
            "Hani" -> {
                val trad = zhTradChars.findAll(cleaned).count()
                val simp = zhSimpChars.findAll(cleaned).count()
                val tag = if (trad > simp) "zh-Hant" else "zh-Hans"
                LanguageDetectionResult(tag, 0.88, totalLetters < 3, false, "Hani", "Detected: ${LanguageRegistry.displayName(tag)}")
            }
            "Arab" -> {
                val faScore = persianChars.findAll(cleaned).count() * 1.5 + words.count { it in persianWords } * 1.6
                val arScore = words.count { it in arabicWords } * 1.6 + if (cleaned.contains("ال")) 0.8 else 0.0
                val tag = if (faScore > arScore) "fa" else "ar"
                val uncertain = (faScore == 0.0 && arScore == 0.0) || totalLetters < 5
                LanguageDetectionResult(tag, if (uncertain) 0.55 else 0.92, uncertain, false, "Arab", "Detected: ${LanguageRegistry.displayName(tag)}")
            }
            "Cyrl" -> {
                val isSerbian = serbianCyrlChars.containsMatchIn(cleaned)
                val tag = if (isSerbian) "sr-Cyrl" else "ru"
                LanguageDetectionResult(tag, 0.90, totalLetters < 5, false, "Cyrl", "Detected: ${LanguageRegistry.displayName(tag)}")
            }
            "Latn" -> detectLatin(cleaned, words)
            else -> LanguageDetectionResult(LanguageRegistry.UNKNOWN, 0.0, true, false, dominantScript, "Language uncertain — choose manually")
        }
    }

    private fun detectLatin(text: String, words: List<String>): LanguageDetectionResult {
        if (words.size == 1 && words[0].matches(Regex("^[a-z'-]{2,40}$"))) {
            return LanguageDetectionResult("en", 0.72, false, false, "Latn", "Detected: English")
        }
        val lower = text.lowercase()
        val scores = mutableMapOf<String, Double>()
        for ((lang, stopSet) in latinStopwords) {
            var score = 0.0
            if (words.isNotEmpty()) {
                val hits = words.count { it in stopSet }
                score += (hits.toDouble() / words.size) * 3.2
                if (hits >= 2) score += 0.35
            }
            when (lang) {
                "fr" -> score += Regex("[éèêëàâùûôîïçœæ]").findAll(lower).count() * 0.35
                "es" -> score += Regex("[ñáéíóúü¿¡]").findAll(lower).count() * 0.4
                "pt" -> score += Regex("[ãõç]").findAll(lower).count() * 0.5
                "de" -> score += Regex("[äöüß]").findAll(lower).count() * 0.45
                "tr" -> score += Regex("[ğışçöü]").findAll(lower).count() * 0.55
                "ro" -> score += Regex("[ăâîșțşţ]").findAll(lower).count() * 0.55
                "sr-Latn" -> score += Regex("[ćčđšž]").findAll(lower).count() * 0.55
            }
            scores[lang] = score
        }

        val ranked = scores.entries.sortedByDescending { it.value }
        val best = ranked.firstOrNull()
        val second = ranked.getOrNull(1)
        if (best == null || best.value < 0.2) {
            return LanguageDetectionResult("en", 0.45, true, false, "Latn", "Language uncertain — choose manually")
        }
        val margin = best.value - (second?.value ?: 0.0)
        val conf = (0.45 + best.value * 0.22 + margin * 0.15).coerceIn(0.35, 0.97)
        val uncertain = best.value < 0.45 || (words.size < 3 && margin < 0.15)
        return LanguageDetectionResult(
            language = best.key,
            confidence = conf,
            uncertain = uncertain,
            isMixed = false,
            dominantScript = "Latn",
            statusText = if (uncertain) "Language uncertain — choose manually" else "Detected: ${LanguageRegistry.displayName(best.key)}"
        )
    }
}
