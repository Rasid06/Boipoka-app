package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local Room database cache for word, phrase, and passage translation snippets.
 * Allows instant offline retrieval (0ms / 0 Gemini API calls) when repeating
 * lookups of the same text snippet across pages, sessions, or books.
 */
@Entity(
    tableName = "translation_snippet_cache",
    indices = [
        Index(value = ["normalizedQuery", "targetLanguage"]),
        Index(value = ["lastAccessedAtMillis"])
    ]
)
data class TranslationCacheEntity(
    @PrimaryKey val cacheKey: String,
    val normalizedQuery: String,
    val queryText: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val profile: String,
    val simplify: Boolean,
    val partOfSpeech: String = "",
    val translatedText: String,
    val coreMeaningsJson: String = "[]",
    val literaryNote: String = "",
    val contextSentence: String = "",
    val pronunciation: String = "",
    val hitCount: Int = 1,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val lastAccessedAtMillis: Long = System.currentTimeMillis()
)
