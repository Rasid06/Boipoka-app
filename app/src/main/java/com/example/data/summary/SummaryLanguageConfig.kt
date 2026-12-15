package com.example.data.summary

import com.example.data.language.LanguageRegistry
import kotlin.math.pow
import kotlin.math.roundToInt

enum class SummaryDepthPreset(
    val id: String,
    val labelEn: String,
    val labelBn: String,
    val multiplier: Double
) {
    QUICK(
        id = "quick",
        labelEn = "Quick",
        labelBn = "দ্রুত (0.55x)",
        multiplier = 0.55
    ),
    NOVEL_EDITION(
        id = "novel",
        labelEn = "Novel Edition",
        labelBn = "নভেল (1.0x)",
        multiplier = 1.0
    ),
    DEEP(
        id = "deep",
        labelEn = "Deep",
        labelBn = "গভীর (1.35x)",
        multiplier = 1.35
    );

    companion object {
        fun fromId(raw: String?): SummaryDepthPreset =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: NOVEL_EDITION
    }
}

enum class SummaryUnitType {
    WORDS,
    CHARACTERS
}

data class ScriptBudgetProfile(
    val canonicalTag: String,
    val unitsPerPage: Int,
    val unitType: SummaryUnitType,
    val isRtl: Boolean,
    val minSectionUnits: Int,
    val maxSectionUnits: Int,
    val recommendedLineHeightMultiplier: Float,
    val scriptFamilyLabel: String
)

data class SummaryBudgetPlan(
    val totalBookPages: Int,
    val targetPages: Int,
    val totalTargetUnits: Int,
    val chunkSizePages: Int,
    val estimatedSections: Int,
    val profile: ScriptBudgetProfile,
    val estimatedReadMinutes: Int
)

/**
 * Dynamic proportional scaling and script-aware word/character budgeting for the
 * 24-language Full Book Summary Engine.
 *
 * Connected directly to BoiPoka's existing [LanguageRegistry] (all 24 app languages)
 * plus a "same_as_book" option, defaulting to Bengali ("bn").
 */
object SummaryLanguageConfig {

    const val DEFAULT_TARGET_LANGUAGE = "bn"
    const val SAME_AS_BOOK = "same_as_book"
    const val MIN_SUMMARY_PAGES = 3
    const val MAX_SUMMARY_PAGES = 15

    private val CJK_BASE_CODES = setOf("zh", "ja")
    private val KOREAN_BASE_CODES = setOf("ko")
    private val RTL_BASE_CODES = setOf("ar", "ur", "fa", "he", "ps")
    private val INDIC_BASE_CODES = setOf("bn", "hi", "ta", "te", "mr", "gu", "ne", "pa", "kn", "ml", "or", "as", "si")

    /**
     * Book-wise capped target page formula (strictly <= [MAX_SUMMARY_PAGES] = 15 pages for ANY book):
     * Scales smoothly with book length while differentiating Quick, Novel Edition, and Deep presets,
     * and enforces a hard 15-page ceiling even on 500–2000+ page books.
     *
     * Verified outputs (Quick / Novel Edition / Deep):
     * - 10p   -> 3p / 4p / 5p
     * - 100p  -> 4p / 8p / 11p
     * - 250p  -> 6p / 12p / 15p
     * - 500p  -> 9p / 14p / 15p
     * - 800p+ -> 10p / 14p / 15p (never exceeds 15 pages)
     */
    fun calculateTargetPages(totalPages: Int, depth: SummaryDepthPreset = SummaryDepthPreset.NOVEL_EDITION): Int {
        val safePages = totalPages.coerceAtLeast(1)
        val raw = 1.15 * safePages.toDouble().pow(0.42) * depth.multiplier
        val (minCap, maxCap) = when (depth) {
            SummaryDepthPreset.QUICK -> MIN_SUMMARY_PAGES to 10
            SummaryDepthPreset.NOVEL_EDITION -> 4 to 14
            SummaryDepthPreset.DEEP -> 5 to MAX_SUMMARY_PAGES
        }
        return raw.roundToInt().coerceIn(minCap, maxCap).coerceAtMost(MAX_SUMMARY_PAGES)
    }

    /**
     * Compact section chunking so 100% of every section's extracted pages and output fit comfortably
     * inside token limits without ever chopping trailing pages or dropping endings:
     * - Books <= 300 pages: 12 pages per section (within 10–14p range)
     * - Books 301–600 pages: 14 pages per section (within 12–16p range)
     * - Books > 600 pages: 16 pages per section (within 12–16p range)
     */
    fun calculateChunkSizePages(totalPages: Int): Int {
        val safe = totalPages.coerceAtLeast(1)
        return when {
            safe <= 300 -> 12
            safe <= 600 -> 14
            else -> 16
        }
    }

    fun isRtlLanguage(langTag: String?): Boolean {
        if (langTag.isNullOrBlank()) return false
        val base = LanguageRegistry.canonicalize(langTag).substringBefore('-').lowercase()
        return base in RTL_BASE_CODES || LanguageRegistry.isRtl(langTag)
    }

    fun isIndicScript(langTag: String?): Boolean {
        if (langTag.isNullOrBlank()) return false
        val base = LanguageRegistry.canonicalize(langTag).substringBefore('-').lowercase()
        return base in INDIC_BASE_CODES
    }

    fun isCjkScript(langTag: String?): Boolean {
        if (langTag.isNullOrBlank()) return false
        val base = LanguageRegistry.canonicalize(langTag).substringBefore('-').lowercase()
        return base in CJK_BASE_CODES
    }

    fun scriptProfileFor(targetLanguage: String): ScriptBudgetProfile {
        val canon = if (targetLanguage == SAME_AS_BOOK) "en" else LanguageRegistry.canonicalize(targetLanguage)
        val base = canon.substringBefore('-').lowercase()
        return when {
            base in CJK_BASE_CODES -> ScriptBudgetProfile(
                canonicalTag = canon,
                unitsPerPage = 620,
                unitType = SummaryUnitType.CHARACTERS,
                isRtl = false,
                minSectionUnits = 570,
                maxSectionUnits = 1950,
                recommendedLineHeightMultiplier = 1.75f,
                scriptFamilyLabel = "CJK"
            )
            base in KOREAN_BASE_CODES -> ScriptBudgetProfile(
                canonicalTag = canon,
                unitsPerPage = 260,
                unitType = SummaryUnitType.WORDS,
                isRtl = false,
                minSectionUnits = 240,
                maxSectionUnits = 840,
                recommendedLineHeightMultiplier = 1.75f,
                scriptFamilyLabel = "Korean"
            )
            base in RTL_BASE_CODES || LanguageRegistry.isRtl(canon) -> ScriptBudgetProfile(
                canonicalTag = canon,
                unitsPerPage = 290,
                unitType = SummaryUnitType.WORDS,
                isRtl = true,
                minSectionUnits = 320,
                maxSectionUnits = 1100,
                recommendedLineHeightMultiplier = 1.80f,
                scriptFamilyLabel = "RTL"
            )
            base in INDIC_BASE_CODES -> ScriptBudgetProfile(
                canonicalTag = canon,
                unitsPerPage = 300,
                unitType = SummaryUnitType.WORDS,
                isRtl = false,
                minSectionUnits = 320,
                maxSectionUnits = 1100,
                recommendedLineHeightMultiplier = 1.85f,
                scriptFamilyLabel = "Indic"
            )
            else -> ScriptBudgetProfile(
                canonicalTag = canon,
                unitsPerPage = 350,
                unitType = SummaryUnitType.WORDS,
                isRtl = false,
                minSectionUnits = 320,
                maxSectionUnits = 1100,
                recommendedLineHeightMultiplier = 1.65f,
                scriptFamilyLabel = "Latin / European"
            )
        }
    }

    fun buildBudgetPlan(
        totalBookPages: Int,
        targetLanguage: String,
        depth: SummaryDepthPreset
    ): SummaryBudgetPlan {
        val safeTotal = totalBookPages.coerceAtLeast(1)
        val profile = scriptProfileFor(targetLanguage)
        val targetPages = calculateTargetPages(safeTotal, depth)
        val totalTargetUnits = targetPages * profile.unitsPerPage
        val chunkSize = calculateChunkSizePages(safeTotal)
        val estimatedSections = ((safeTotal + chunkSize - 1) / chunkSize).coerceIn(1, 65)
        val readSpeedUnitsPerMin = if (profile.unitType == SummaryUnitType.CHARACTERS) 420 else 210
        val estimatedMinutes = (totalTargetUnits / readSpeedUnitsPerMin).coerceAtLeast(2)
        return SummaryBudgetPlan(
            totalBookPages = safeTotal,
            targetPages = targetPages,
            totalTargetUnits = totalTargetUnits,
            chunkSizePages = chunkSize,
            estimatedSections = estimatedSections,
            profile = profile,
            estimatedReadMinutes = estimatedMinutes
        )
    }

    /**
     * Distributes [totalTargetUnits] proportionally across sections by `importanceWeight` (1..5),
     * guaranteeing the sum across all sections NEVER exceeds the book-wise 15-page unit ceiling
     * (`MAX_SUMMARY_PAGES * profile.unitsPerPage`) or [totalTargetUnits], even on 500–1000+ page books
     * with 30–65 sections.
     */
    fun allocateSectionBudgets(
        weights: List<Int>,
        totalTargetUnits: Int,
        profile: ScriptBudgetProfile
    ): List<Int> {
        if (weights.isEmpty()) return emptyList()
        val maxBookUnits = MAX_SUMMARY_PAGES * profile.unitsPerPage
        val effectiveTotal = totalTargetUnits.coerceIn(weights.size * 30, maxBookUnits)
        val clampedWeights = weights.map { it.coerceIn(1, 5) }
        val totalWeight = clampedWeights.sum().coerceAtLeast(1).toDouble()

        val canHonorStandardFloor = weights.size * profile.minSectionUnits <= effectiveTotal
        val floorUnits = if (canHonorStandardFloor) {
            profile.minSectionUnits
        } else {
            (effectiveTotal / (weights.size * 2)).coerceAtLeast(35)
        }
        val ceilUnits = profile.maxSectionUnits.coerceAtLeast(floorUnits)

        val budgets = clampedWeights.map { weight ->
            val share = (effectiveTotal.toDouble() * (weight.toDouble() / totalWeight)).roundToInt()
            share.coerceIn(floorUnits, ceilUnits)
        }.toMutableList()

        // If floor/ceiling clamping pushed the sum above effectiveTotal, scale excess down cleanly
        // so total book output never exceeds the 15-page book-wise cap.
        val currentSum = budgets.sum()
        if (currentSum > effectiveTotal) {
            val excess = currentSum - effectiveTotal
            val reducible = budgets.sumOf { (it - floorUnits).coerceAtLeast(0) }
            if (reducible > 0) {
                var remainingToTrim = excess
                for (i in budgets.indices) {
                    val room = (budgets[i] - floorUnits).coerceAtLeast(0)
                    if (room > 0) {
                        val cut = ((excess.toDouble() * room.toDouble() / reducible.toDouble()).roundToInt())
                            .coerceAtMost(room)
                            .coerceAtMost(remainingToTrim)
                        budgets[i] -= cut
                        remainingToTrim -= cut
                    }
                }
                var idx = budgets.lastIndex
                while (remainingToTrim > 0 && idx >= 0) {
                    if (budgets[idx] > floorUnits) {
                        val step = minOf(budgets[idx] - floorUnits, remainingToTrim)
                        budgets[idx] -= step
                        remainingToTrim -= step
                    }
                    idx--
                }
            }
        }
        return budgets
    }

    fun formatEstimatePreview(
        totalBookPages: Int,
        targetLanguage: String,
        depth: SummaryDepthPreset
    ): String {
        val plan = buildBudgetPlan(totalBookPages, targetLanguage, depth)
        val langLabel = if (targetLanguage == SAME_AS_BOOK) {
            "বইয়ের মূল ভাষা"
        } else {
            val entry = LanguageRegistry.getEntry(targetLanguage)
            if (entry?.id == "bn") "বাংলা" else entry?.let { "${it.englishName} (${it.nativeName})" } ?: targetLanguage
        }
        return "${plan.totalBookPages} পৃষ্ঠার বই → ~${plan.targetPages} পৃষ্ঠার পূর্ণাঙ্গ সামারি ($langLabel • সর্বোচ্চ $MAX_SUMMARY_PAGES পৃষ্ঠা)"
    }

    fun estimateReadingMinutesForText(text: String, targetLanguage: String): Int {
        val clean = text.trim()
        if (clean.isEmpty()) return 0
        val profile = scriptProfileFor(targetLanguage)
        return if (profile.unitType == SummaryUnitType.CHARACTERS) {
            val chars = clean.count { !it.isWhitespace() }
            (chars / 420).coerceAtLeast(1)
        } else {
            val words = clean.split(Regex("\\s+")).count { it.isNotBlank() }
            (words / 210).coerceAtLeast(1)
        }
    }

    fun countNarrativeUnits(text: String, profile: ScriptBudgetProfile): Int {
        val clean = text.trim()
        if (clean.isEmpty()) return 0
        return if (profile.unitType == SummaryUnitType.CHARACTERS) {
            clean.count { !it.isWhitespace() }
        } else {
            clean.split(Regex("\\s+")).count { it.isNotBlank() }
        }
    }

    fun languageDisplayLabel(code: String): String {
        if (code == SAME_AS_BOOK) return "Same as Book (বইয়ের মূল ভাষা)"
        val entry = LanguageRegistry.getEntry(code) ?: return code
        return if (entry.id == "bn") "বাংলা (Bengali)" else "${entry.englishName} (${entry.nativeName})"
    }

    fun shortLanguageBadge(code: String): String {
        if (code == SAME_AS_BOOK) return "AUTO"
        val canon = LanguageRegistry.canonicalize(code)
        return if (canon == "bn") "বাংলা" else LanguageRegistry.compactCode(canon)
    }

    fun nativeCulturalStyleDirective(targetLanguage: String): String {
        val canon = LanguageRegistry.canonicalize(targetLanguage)
        val base = canon.substringBefore('-').lowercase()
        val langName = LanguageRegistry.displayName(canon, includeNative = true)
        return when (base) {
            "bn" -> """
                Write in smooth, expressive, published-novel modern literary Bengali (চলিত রীতি) like an acclaimed Bengali novelist (never stiff machine translation or textbook bullet summaries).
                - Use natural relationship pronouns (তুই / তুমি / আপনি) accurately matching intimacy, age, and social hierarchy between characters.
                - Use ONE locked canonical Bengali spelling for every character name, place name, and cultural term throughout the entire book (ZERO spelling drift or typos).
                - Translate cultural and language terms accurately (e.g., Farsi = ফারসি, NEVER ফরাসি; namaz = নামাজ).
                - Write 100% pure, natural Bengali prose with ZERO stray untranslated English words or phrases.
                - Ensure flawless Bengali case endings (বিভক্তি) and idiomatic emotional cadence.
            """.trimIndent()
            "hi" -> """
                Write in evocative, fluent modern literary Hindi ($langName) like a published novelist.
                Accurately preserve social intimacy and respect registers (तू / तुम / आप) and natural Hindi cadence.
            """.trimIndent()
            "ja" -> """
                Write in natural, literary Japanese ($langName) like an acclaimed Japanese novelist.
                Preserve character honorifics (-さん, -くん, -ちゃん, -様, polite/plain speech registers) and atmospheric nuance.
            """.trimIndent()
            "ko" -> """
                Write in expressive literary Korean ($langName) preserving natural honorific levels (존댓말 / 반말) based on character relationships and emotional closeness.
            """.trimIndent()
            "ar", "fa", "ur" -> """
                Write in eloquent, rich literary $langName with natural RTL prose rhythm, respectful forms of address, and authentic poetic resonance.
            """.trimIndent()
            "zh" -> """
                Write in graceful, vivid literary $langName prose like an acclaimed novelist, preserving character nuances, emotional subtext, and natural idiomatic expressions.
            """.trimIndent()
            else -> """
                Write in fluent, immersive, literary $langName like an acclaimed native novelist (NOT a stiff word-for-word translation). Preserve cultural register, emotional depth, and authentic character voice.
            """.trimIndent()
        }
    }
}
