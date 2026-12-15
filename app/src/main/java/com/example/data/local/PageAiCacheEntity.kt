package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.language.LanguageRegistry
import java.security.MessageDigest

@Entity(
    tableName = "page_ai_cache",
    indices = [
        Index(value = ["bookId", "pageNumber", "targetLanguage", "tone", "glossaryHash"]),
        Index(value = ["bookId", "pageNumber"])
    ]
)
data class PageAiCacheEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val pageNumber: Int,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "bn",
    val tone: String = "literary",
    val glossaryHash: String = DEFAULT_GLOSSARY_HASH,
    val englishExcerpt: String = "",
    val banglaTranslation: String = "",
    val literaryNotes: String = "",
    val suggestedWordsJson: String = "[]",
    val summaryHeadline: String = "",
    val summaryBangla: String = "",
    val summaryDepth: String = "concise",
    val summaryMood: String = "",
    val keyPointsJson: String = "[]",
    val keyConceptsJson: String = "[]",
    val englishTakeaway: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val pendingSync: Boolean = true
) {
    companion object {
        const val DEFAULT_GLOSSARY_HASH = "default"

        fun computeGlossaryHash(
            bookId: String,
            targetLanguage: String,
            entries: List<GlossaryEntity>
        ): String {
            val canonicalTarget = LanguageRegistry.canonicalize(targetLanguage)
            val activeRules = entries
                .filter {
                    it.approved &&
                        (it.documentId == bookId || it.documentId == "global") &&
                        LanguageRegistry.canonicalize(it.targetLanguage) == canonicalTarget &&
                        it.sourceTerm.isNotBlank() &&
                        it.targetTerm.isNotBlank()
                }
                .map { "${it.sourceTerm.trim().lowercase()}=>${it.targetTerm.trim()}:${it.locked}" }
                .distinct()
                .sorted()

            if (activeRules.isEmpty()) return DEFAULT_GLOSSARY_HASH
            val payload = activeRules.joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }.take(12)
            return "g_$hex"
        }

        fun buildId(
            bookId: String,
            pageNumber: Int,
            tone: String,
            targetLanguage: String = "bn",
            glossaryHash: String = DEFAULT_GLOSSARY_HASH
        ): String {
            val safeBookId = bookId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(56)
            val safeLang = targetLanguage.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").lowercase().take(12)
            val safeTone = tone.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").lowercase().take(16)
            val safeHash = glossaryHash.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").lowercase().take(16)
                .ifBlank { DEFAULT_GLOSSARY_HASH }
            return if (safeHash == DEFAULT_GLOSSARY_HASH) {
                "${safeBookId}_p${pageNumber}_${safeLang}_${safeTone}"
            } else {
                "${safeBookId}_p${pageNumber}_${safeLang}_${safeTone}_${safeHash}"
            }
        }
    }
}

