package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "wordbook_entries",
    indices = [
        Index(value = ["bookId", "pageNumber"]),
        Index(value = ["nextReviewAtMillis"])
    ]
)
data class WordEntryEntity(
    @PrimaryKey val id: String,
    val bookId: String = "",
    val bookTitle: String = "",
    val word: String,
    val partOfSpeech: String = "",
    val banglaMeaning: String,
    val literaryNote: String = "",
    val contextSentence: String = "",
    val pronunciation: String = "",
    val pageNumber: Int = 0,
    val sourceLanguage: String = "en",
    val targetLanguage: String = "bn",
    val masteryLevel: Int = 0,
    val reviewCount: Int = 0,
    val easeFactor: Double = 2.5,
    val nextReviewAtMillis: Long = System.currentTimeMillis(),
    val starred: Boolean = false,
    val highlightColor: String = "", // "" | "emerald" | "amber" | "sky" | "rose"
    val personalNote: String = "",
    val startWordIndex: Int = -1,
    val endWordIndex: Int = -1,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val pendingSync: Boolean = true
) {
    val hasHighlight: Boolean
        get() = highlightColor.isNotBlank()

    val hasPersonalNote: Boolean
        get() = personalNote.isNotBlank()
}
