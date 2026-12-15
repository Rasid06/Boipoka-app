package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.audio.BanglaTtsManager
import com.example.data.audio.TtsPlaybackState
import com.example.data.local.AnkiDeckExporter
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserStudyPreferences
import com.example.data.local.WordDao
import com.example.data.local.WordEntryEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StudyDeckMode(val label: String) {
    DUE("Due Now"),
    ALL("All Words"),
    STARRED("Starred")
}

enum class ReviewRating(val label: String, val quality: Int) {
    AGAIN("Again", 1),
    HARD("Hard", 3),
    GOOD("Good", 4),
    EASY("Easy", 5)
}

enum class StudyDrillType(val label: String) {
    FLIP("Flip Cards"),
    MCQ_QUIZ("MCQ Quiz"),
    LISTENING("Listening"),
    TYPING("Spelling")
}

data class FlashcardSessionState(
    val deckMode: StudyDeckMode = StudyDeckMode.DUE,
    val drillType: StudyDrillType = StudyDrillType.FLIP,
    val queue: List<WordEntryEntity> = emptyList(),
    val currentIndex: Int = 0,
    val revealed: Boolean = false,
    val reviewedCount: Int = 0,
    val rememberedCount: Int = 0,
    val sessionActive: Boolean = false,
    val sessionCompleted: Boolean = false
) {
    val currentCard: WordEntryEntity?
        get() = queue.getOrNull(currentIndex)
}

class FlashcardViewModel(
    private val wordDao: WordDao,
    private val ttsManager: BanglaTtsManager,
    private val preferencesRepository: UserPreferencesRepository? = null
) : ViewModel() {

    val allWords: StateFlow<List<WordEntryEntity>> = wordDao.observeAllWords()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val studyPreferences: StateFlow<UserStudyPreferences> =
        (preferencesRepository?.preferences ?: flowOf(UserStudyPreferences()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UserStudyPreferences())

    val ttsState: StateFlow<TtsPlaybackState> = ttsManager.state

    private val _session = MutableStateFlow(FlashcardSessionState())
    val session: StateFlow<FlashcardSessionState> = _session.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun clearTtsError() {
        ttsManager.clearError()
    }

    fun selectDeckMode(mode: StudyDeckMode) {
        _session.update { it.copy(deckMode = mode) }
    }

    fun selectDrillType(drillType: StudyDrillType) {
        _session.update { it.copy(drillType = drillType) }
    }

    fun startSession(
        mode: StudyDeckMode = _session.value.deckMode,
        drillType: StudyDrillType = _session.value.drillType
    ) {
        val now = System.currentTimeMillis()
        val source = allWords.value
        val filtered = when (mode) {
            StudyDeckMode.DUE -> source.filter { it.nextReviewAtMillis <= now }.ifEmpty { source }
            StudyDeckMode.ALL -> source
            StudyDeckMode.STARRED -> source.filter { it.starred }
        }.shuffled()

        _session.value = FlashcardSessionState(
            deckMode = mode,
            drillType = drillType,
            queue = filtered,
            currentIndex = 0,
            revealed = false,
            reviewedCount = 0,
            rememberedCount = 0,
            sessionActive = filtered.isNotEmpty(),
            sessionCompleted = false
        )
    }

    fun exportAnkiDeck(context: Context, uri: Uri) {
        viewModelScope.launch {
            val words = allWords.value
            if (words.isEmpty()) {
                _statusMessage.value = "এক্সপোর্ট করার মতো কোনো শব্দ এখনো নেই।"
                return@launch
            }
            val res = AnkiDeckExporter.exportToUri(context, uri, words)
            _statusMessage.value = res.fold(
                onSuccess = { count -> "Anki ডেক (.tsv) সেভ হয়েছে ($count টি শব্দ)!" },
                onFailure = { it.localizedMessage ?: "Anki এক্সপোর্ট ব্যর্থ।" }
            )
        }
    }

    fun importAnkiDeck(context: Context, uri: Uri) {
        viewModelScope.launch {
            val targetLang = studyPreferences.value.targetLanguage.ifBlank { "bn" }
            val res = AnkiDeckExporter.importFromUri(context, uri, wordDao, targetLang)
            _statusMessage.value = res.fold(
                onSuccess = { count -> "$count টি নতুন শব্দ ওয়ার্ডবুকে ইমপোর্ট হয়েছে!" },
                onFailure = { it.localizedMessage ?: "ফাইল ইমপোর্ট ব্যর্থ।" }
            )
        }
    }

    fun toggleReveal() {
        _session.update { it.copy(revealed = !it.revealed) }
    }

    fun rateCurrentCard(rating: ReviewRating) {
        val current = _session.value
        val card = current.currentCard ?: return
        ttsManager.stop()

        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L
        val q = rating.quality

        val newEase = (card.easeFactor + (0.1 - (5 - q) * (0.08 + (5 - q) * 0.02)))
            .coerceIn(1.3, 3.0)

        val (newMastery, intervalMillis) = when (rating) {
            ReviewRating.AGAIN -> 0 to (10L * 60L * 1000L) // 10 minutes
            ReviewRating.HARD -> (card.masteryLevel.coerceAtLeast(1)).coerceAtMost(5) to (1L * dayMs)
            ReviewRating.GOOD -> {
                val nextLevel = (card.masteryLevel + 1).coerceAtMost(5)
                val days = when (nextLevel) {
                    1 -> 1L
                    2 -> 3L
                    3 -> 7L
                    4 -> 14L
                    else -> 30L
                }
                nextLevel to (days * dayMs)
            }
            ReviewRating.EASY -> {
                val nextLevel = (card.masteryLevel + 2).coerceAtMost(5)
                val days = when (nextLevel) {
                    2 -> 4L
                    3 -> 10L
                    4 -> 21L
                    else -> 45L
                }
                nextLevel to (days * dayMs)
            }
        }

        val updatedCard = card.copy(
            masteryLevel = newMastery,
            reviewCount = card.reviewCount + 1,
            easeFactor = newEase,
            nextReviewAtMillis = now + intervalMillis,
            updatedAtMillis = now,
            pendingSync = true
        )

        viewModelScope.launch {
            wordDao.upsertWord(updatedCard)
            preferencesRepository?.recordFlashcardReviewToday(now)
        }

        val nextIdx = current.currentIndex + 1
        val finished = nextIdx >= current.queue.size
        _session.update {
            it.copy(
                currentIndex = nextIdx,
                revealed = false,
                reviewedCount = it.reviewedCount + 1,
                rememberedCount = it.rememberedCount + if (rating != ReviewRating.AGAIN) 1 else 0,
                sessionActive = !finished,
                sessionCompleted = finished
            )
        }
    }

    fun shuffleCurrentSession() {
        _session.update { current ->
            if (current.queue.size <= 1) return@update current
            val remaining = current.queue.drop(current.currentIndex).shuffled()
            current.copy(
                queue = remaining,
                currentIndex = 0,
                revealed = false
            )
        }
    }

    fun exitSession() {
        ttsManager.stop()
        _session.update {
            it.copy(
                sessionActive = false,
                sessionCompleted = false,
                revealed = false
            )
        }
    }

    fun speakFront(card: WordEntryEntity) {
        ttsManager.speakForLanguage(card.word, card.sourceLanguage, "fc_src_${card.id}")
    }

    fun speakBackBangla(card: WordEntryEntity) {
        val text = buildString {
            append(card.banglaMeaning)
            if (card.literaryNote.isNotBlank()) {
                append(". ")
                append(card.literaryNote)
            }
        }
        ttsManager.speakForLanguage(text, card.targetLanguage, "fc_tgt_${card.id}")
    }

    companion object {
        fun nextIntervalPreview(card: WordEntryEntity, rating: ReviewRating): String = when (rating) {
            ReviewRating.AGAIN -> "10m"
            ReviewRating.HARD -> "1d"
            ReviewRating.GOOD -> {
                val nextLevel = (card.masteryLevel + 1).coerceAtMost(5)
                val days = when (nextLevel) {
                    1 -> 1
                    2 -> 3
                    3 -> 7
                    4 -> 14
                    else -> 30
                }
                "${days}d"
            }
            ReviewRating.EASY -> {
                val nextLevel = (card.masteryLevel + 2).coerceAtMost(5)
                val days = when (nextLevel) {
                    2 -> 4
                    3 -> 10
                    4 -> 21
                    else -> 45
                }
                "${days}d"
            }
        }
    }
}
