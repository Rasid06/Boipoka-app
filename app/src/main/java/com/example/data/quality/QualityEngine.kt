package com.example.data.quality

import com.example.data.language.LanguageDetector
import com.example.data.language.LanguageRegistry
import com.example.data.local.GlossaryEntity
import kotlin.math.roundToInt

const val QUALITY_DISCLAIMER =
    "AI-estimated translation quality — not a validated academic or human rating."

data class QualitySubscores(
    val meaningAccuracy: Int? = null,
    val contextualAccuracy: Int? = null,
    val grammarFluency: Int? = null,
    val terminologyConsistency: Int? = null,
    val completeness: Int? = null
)

data class QualityScoreResult(
    val score: Int?,
    val incomplete: Boolean,
    val uncertain: Boolean,
    val missingDimensions: List<String>,
    val breakdown: QualitySubscores,
    val label: String,
    val disclaimer: String = QUALITY_DISCLAIMER
)

data class QcRecord(
    val sourceText: String,
    val initialTranslation: String,
    val reviewedTranslation: String = "",
    val manualTranslation: String = "",
    val activeVariant: String = "initial", // "initial" | "reviewed" | "manual"
    val approved: Boolean = false,
    val locked: Boolean = false,
    val autoPassesCompleted: Int = 0,
    val reviewStatus: String = "pending", // "pending" | "verified" | "corrected" | "style-suggestion" | "human-review" | "rejected" | "disabled"
    val correctionType: String = "none",
    val notes: List<String> = emptyList(),
    val scoreResult: QualityScoreResult? = null,
    val sourceLanguage: String = "en",
    val targetLanguage: String = "bn"
) {
    fun displayTranslation(): String = when {
        activeVariant == "manual" && manualTranslation.isNotBlank() -> manualTranslation
        activeVariant == "reviewed" && reviewedTranslation.isNotBlank() -> reviewedTranslation
        else -> initialTranslation
    }
}

object QualityEngine {

    /**
     * Evidence-based weighted scorer (35/25/20/10/10).
     * Never fabricates missing subscores — withholds numeric score if any dimension is missing.
     */
    fun computeWeightedScore(
        subscores: QualitySubscores,
        insufficientContext: Boolean = false
    ): QualityScoreResult {
        val missing = buildList {
            if (subscores.meaningAccuracy == null || subscores.meaningAccuracy !in 0..100) add("meaningAccuracy")
            if (subscores.contextualAccuracy == null || subscores.contextualAccuracy !in 0..100) add("contextualAccuracy")
            if (subscores.grammarFluency == null || subscores.grammarFluency !in 0..100) add("grammarFluency")
            if (subscores.terminologyConsistency == null || subscores.terminologyConsistency !in 0..100) add("terminologyConsistency")
            if (subscores.completeness == null || subscores.completeness !in 0..100) add("completeness")
        }

        if (insufficientContext || missing.isNotEmpty()) {
            return QualityScoreResult(
                score = null,
                incomplete = missing.isNotEmpty(),
                uncertain = true,
                missingDimensions = missing,
                breakdown = subscores,
                label = if (insufficientContext) {
                    "Insufficient context — score withheld"
                } else {
                    "Incomplete review (missing: ${missing.joinToString(", ")})"
                }
            )
        }

        val meaning = subscores.meaningAccuracy ?: 0
        val contextual = subscores.contextualAccuracy ?: 0
        val grammar = subscores.grammarFluency ?: 0
        val terminology = subscores.terminologyConsistency ?: 0
        val completeness = subscores.completeness ?: 0
        val weighted = (
            meaning * 0.35 +
                contextual * 0.25 +
                grammar * 0.20 +
                terminology * 0.10 +
                completeness * 0.10
            ).roundToInt()

        val label = when {
            weighted >= 88 -> "High Quality"
            weighted >= 72 -> "Good"
            else -> "Needs Human Review"
        }

        return QualityScoreResult(
            score = weighted,
            incomplete = false,
            uncertain = false,
            missingDimensions = emptyList(),
            breakdown = subscores,
            label = label
        )
    }

    /**
     * Deterministic checks: numeric preservation (ASCII/Bangla/Arabic-Indic digits),
     * length completeness, target script check, and glossary adherence.
     */
    fun runDeterministicChecks(
        sourceText: String,
        translatedText: String,
        targetLanguage: String,
        glossaryMatches: List<GlossaryEntity> = emptyList()
    ): List<String> {
        val notes = mutableListOf<String>()
        val srcNums = Regex("\\d+(?:[.,]\\d+)?").findAll(sourceText).count()
        val tgtNums = Regex("[\\d\u09E6-\u09EF\u0660-\u0669\u06F0-\u06F9]+").findAll(translatedText).count()
        if (srcNums > 0 && tgtNums == 0) {
            notes.add("[error] Numeric values in source text appear missing in translation.")
        }

        val canonTgt = LanguageRegistry.canonicalize(targetLanguage)
        val minLengthRatio = if (canonTgt in setOf("zh-Hans", "zh-Hant", "ja")) 0.16 else 0.24
        if (sourceText.trim().length > 45 && translatedText.trim().length < sourceText.trim().length * minLengthRatio) {
            notes.add("[error] Translation appears significantly shorter than source text; verify completeness.")
        }

        val expectedScript = mapOf(
            "bn" to "Beng", "ar" to "Arab", "fa" to "Arab", "hi" to "Deva",
            "ta" to "Taml", "el" to "Grek", "ru" to "Cyrl", "sr-Cyrl" to "Cyrl",
            "zh-Hans" to "Hani", "zh-Hant" to "Hani", "ja" to "Jpan"
        )[canonTgt]
        if (expectedScript != null && translatedText.trim().length >= 6) {
            val det = LanguageDetector.detect(translatedText)
            if (det.dominantScript != expectedScript && det.dominantScript != "Zyyy" && !det.isMixed) {
                notes.add("[error] Output does not appear written in expected ${LanguageRegistry.displayName(canonTgt)} script.")
            }
        }

        val lowerTgt = translatedText.lowercase()
        for (entry in glossaryMatches) {
            if (!entry.approved) continue
            val variants = entry.targetTerm.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
            if (variants.isNotEmpty() && variants.none { lowerTgt.contains(it) }) {
                val sev = if (entry.locked) "error" else "warning"
                notes.add("[$sev] Glossary term \"${entry.sourceTerm}\" should map to \"${entry.targetTerm}\".")
            }
        }
        return notes
    }

    fun findMatchingGlossary(
        sourceText: String,
        sourceLanguage: String,
        targetLanguage: String,
        documentId: String,
        entries: List<GlossaryEntity>
    ): List<GlossaryEntity> {
        if (sourceText.isBlank() || entries.isEmpty()) return emptyList()
        val canonSrc = LanguageRegistry.canonicalize(sourceLanguage)
        val canonTgt = LanguageRegistry.canonicalize(targetLanguage)
        val lowerText = sourceText.lowercase()

        return entries.filter { entry ->
            if (!entry.approved) return@filter false
            if (LanguageRegistry.canonicalize(entry.targetLanguage) != canonTgt) return@filter false
            if (canonSrc !in setOf("auto", "mixed", "und") &&
                LanguageRegistry.canonicalize(entry.sourceLanguage) != canonSrc
            ) {
                return@filter false
            }
            if (documentId.isNotBlank() && entry.documentId != "global" && entry.documentId != documentId) {
                return@filter false
            }
            val term = entry.sourceTerm.trim()
            if (term.isEmpty()) return@filter false
            if (Regex("[\u4E00-\u9FFF\u3040-\u30FF]").containsMatchIn(term)) {
                lowerText.contains(term.lowercase())
            } else {
                val escaped = Regex.escape(term)
                Regex("(?<![\\p{L}\\p{N}])$escaped(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(sourceText)
            }
        }
    }

    fun applyReview(
        record: QcRecord,
        reviewedTranslation: String,
        hasGenuineError: Boolean,
        needsHumanReview: Boolean,
        correctionType: String,
        scoreResult: QualityScoreResult,
        notes: List<String>,
        isManualRetry: Boolean = false
    ): QcRecord {
        if (record.locked || record.approved) return record
        if (!isManualRetry && record.autoPassesCompleted >= 1) return record

        val cleanReviewed = reviewedTranslation.trim()
        val hasChange = cleanReviewed.isNotBlank() && cleanReviewed != record.initialTranslation
        val status = when {
            needsHumanReview -> "human-review"
            hasChange && hasGenuineError -> "corrected"
            hasChange -> "style-suggestion"
            else -> "verified"
        }

        return record.copy(
            reviewedTranslation = if (hasChange) cleanReviewed else "",
            activeVariant = if (hasChange && hasGenuineError) "reviewed" else record.activeVariant,
            autoPassesCompleted = record.autoPassesCompleted + 1,
            reviewStatus = status,
            correctionType = correctionType.ifBlank { if (hasGenuineError) "error" else "none" },
            notes = notes,
            scoreResult = scoreResult
        )
    }
}
