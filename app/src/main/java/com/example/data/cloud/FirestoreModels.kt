package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val preferredTone: String = "literary",
    val dailyGoal: Long = 20L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudBookRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val author: String = "",
    val totalPages: Long = 1L,
    val currentPage: Long = 0L,
    val bookmarkedPages: List<Long> = emptyList(),
    val shelfName: String = "",
    val favorite: Boolean = false,
    val lastOpenedAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudWordEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val bookId: String = "",
    val bookTitle: String = "",
    val word: String = "",
    val partOfSpeech: String = "",
    val banglaMeaning: String = "",
    val literaryNote: String = "",
    val contextSentence: String = "",
    val pronunciation: String = "",
    val pageNumber: Long = 0L,
    val sourceLanguage: String = "en",
    val targetLanguage: String = "bn",
    val highlightColor: String = "amber",
    val personalNote: String = "",
    val startWordIndex: Long = -1L,
    val endWordIndex: Long = -1L,
    val masteryLevel: Long = 0L,
    val reviewCount: Long = 0L,
    val easeFactor: Double = 2.5,
    val nextReviewAtMillis: Long = 0L,
    val starred: Boolean = false,
    val updatedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudPageNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val bookId: String = "",
    val pageNumber: Long = 0L,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "bn",
    val tone: String = "literary",
    val englishExcerpt: String = "",
    val banglaTranslation: String = "",
    val literaryNotes: String = "",
    val summaryHeadline: String = "",
    val summaryBangla: String = "",
    val keyPoints: List<String> = emptyList(),
    val updatedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudGlossaryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val documentId: String = "global",
    val sourceTerm: String = "",
    val targetTerm: String = "",
    val sourceLanguage: String = "en",
    val targetLanguage: String = "bn",
    val notes: String = "",
    val approved: Boolean = true,
    val locked: Boolean = false,
    val updatedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
