package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.SuggestedWord
import com.example.data.audio.BanglaTtsManager
import com.example.data.audio.TtsPlaybackState
import com.example.data.cloud.CloudSyncRepository
import com.example.data.language.LanguageDetector
import com.example.data.language.LanguageRegistry
import com.example.data.local.PageAiCacheDao
import com.example.data.local.PageAiCacheEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.WordDao
import com.example.data.local.WordEntryEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class WordFilter(val label: String) {
    ALL("All"),
    STARRED("Starred"),
    HIGHLIGHTS("Highlights"),
    NOTES("Notes"),
    DUE("Due"),
    MASTERED("Mastered")
}

class WordbookViewModel(
    private val wordDao: WordDao,
    private val aiRepository: BoiPokaAiRepository,
    private val ttsManager: BanglaTtsManager,
    private val preferencesRepository: UserPreferencesRepository,
    private val cloudSyncRepository: CloudSyncRepository,
    private val pageAiCacheDao: PageAiCacheDao? = null
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(WordFilter.ALL)
    val selectedFilter: StateFlow<WordFilter> = _selectedFilter.asStateFlow()

    private val _aiDefineLoading = MutableStateFlow(false)
    val aiDefineLoading: StateFlow<Boolean> = _aiDefineLoading.asStateFlow()

    private val _aiDefineError = MutableStateFlow<String?>(null)
    val aiDefineError: StateFlow<String?> = _aiDefineError.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _undoDeletePrompt = MutableStateFlow<String?>(null)
    val undoDeletePrompt: StateFlow<String?> = _undoDeletePrompt.asStateFlow()

    @Volatile
    private var lastDeletedWord: WordEntryEntity? = null

    val ttsState: StateFlow<TtsPlaybackState> = ttsManager.state

    fun clearTtsError() {
        ttsManager.clearError()
    }

    val allPageCaches: StateFlow<List<PageAiCacheEntity>> =
        (pageAiCacheDao?.observeAllCaches() ?: flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val words: StateFlow<List<WordEntryEntity>> = combine(
        wordDao.observeAllWords(),
        _searchQuery,
        _selectedFilter
    ) { allWords, query, filter ->
        val now = System.currentTimeMillis()
        val q = query.trim().lowercase()
        allWords.filter { entry ->
            val matchesFilter = when (filter) {
                WordFilter.ALL -> true
                WordFilter.STARRED -> entry.starred
                WordFilter.HIGHLIGHTS -> entry.hasHighlight
                WordFilter.NOTES -> entry.hasPersonalNote
                WordFilter.DUE -> entry.nextReviewAtMillis <= now
                WordFilter.MASTERED -> entry.masteryLevel >= 4
            }
            val matchesQuery = q.isEmpty() ||
                entry.word.lowercase().contains(q) ||
                entry.banglaMeaning.lowercase().contains(q) ||
                entry.personalNote.lowercase().contains(q) ||
                entry.bookTitle.lowercase().contains(q) ||
                entry.targetLanguage.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectFilter(filter: WordFilter) {
        _selectedFilter.value = filter
    }

    fun toggleStar(entry: WordEntryEntity) {
        viewModelScope.launch {
            wordDao.upsertWord(
                entry.copy(
                    starred = !entry.starred,
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
        }
    }

    fun addOrUpdateWord(
        existingId: String? = null,
        word: String,
        partOfSpeech: String,
        banglaMeaning: String,
        literaryNote: String,
        contextSentence: String,
        pronunciation: String,
        bookTitle: String,
        sourceLanguage: String = "",
        targetLanguage: String = ""
    ) {
        val cleanWord = word.trim()
        val cleanMeaning = banglaMeaning.trim()
        if (cleanWord.isBlank() || cleanMeaning.isBlank()) return

        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val resolvedTarget = targetLanguage.ifBlank {
                LanguageRegistry.resolveSelectionTag(prefs.targetLanguage, prefs.targetVariant)
            }
            val resolvedSource = sourceLanguage.ifBlank {
                if (prefs.sourceLanguage == LanguageRegistry.AUTO) {
                    LanguageDetector.detect(cleanWord).language.takeIf { it !in setOf("und", "mixed") } ?: "en"
                } else {
                    LanguageRegistry.resolveSelectionTag(prefs.sourceLanguage, prefs.sourceVariant)
                }
            }
            val existing = existingId?.let { wordDao.getWordById(it) }
                ?: wordDao.findByWordAndTarget(cleanWord, resolvedTarget)

            val now = System.currentTimeMillis()
            val entity = WordEntryEntity(
                id = existingId ?: existing?.id ?: "word_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                bookId = existing?.bookId.orEmpty(),
                bookTitle = bookTitle.trim().ifBlank { existing?.bookTitle.orEmpty().ifBlank { "Personal Wordbook" } },
                word = cleanWord.take(120),
                partOfSpeech = partOfSpeech.trim().take(40),
                banglaMeaning = cleanMeaning.take(500),
                literaryNote = literaryNote.trim().take(1000),
                contextSentence = contextSentence.trim().take(1000),
                pronunciation = pronunciation.trim().take(120),
                pageNumber = existing?.pageNumber ?: 0,
                sourceLanguage = resolvedSource,
                targetLanguage = resolvedTarget,
                highlightColor = existing?.highlightColor.orEmpty(),
                personalNote = existing?.personalNote.orEmpty(),
                startWordIndex = existing?.startWordIndex ?: -1,
                endWordIndex = existing?.endWordIndex ?: -1,
                masteryLevel = existing?.masteryLevel ?: 0,
                reviewCount = existing?.reviewCount ?: 0,
                easeFactor = existing?.easeFactor ?: 2.5,
                nextReviewAtMillis = existing?.nextReviewAtMillis ?: now,
                starred = existing?.starred ?: false,
                updatedAtMillis = now,
                pendingSync = true
            )
            wordDao.upsertWord(entity)
            _statusMessage.value = "Saved \"$cleanWord\" to Wordbook."
        }
    }

    fun defineWordWithAi(
        word: String,
        contextSentence: String,
        onDefined: (SuggestedWord) -> Unit
    ) {
        if (word.trim().isBlank()) return
        viewModelScope.launch {
            _aiDefineLoading.value = true
            _aiDefineError.value = null
            val prefs = preferencesRepository.preferences.first()
            val targetTag = LanguageRegistry.resolveSelectionTag(prefs.targetLanguage, prefs.targetVariant)
            val sourceTag = LanguageRegistry.resolveSelectionTag(prefs.sourceLanguage, prefs.sourceVariant)
            val result = aiRepository.lookupWordOrPassage(
                queryText = word.trim(),
                contextSentence = contextSentence.trim(),
                bookTitle = "Personal Wordbook",
                sourceLanguage = sourceTag,
                targetLanguage = targetTag,
                profile = prefs.translationProfile,
                aiSpeed = prefs.aiSpeed
            )
            result.fold(
                onSuccess = { res ->
                    onDefined(
                        SuggestedWord(
                            word = res.word,
                            partOfSpeech = res.partOfSpeech,
                            banglaMeaning = res.translatedText,
                            literaryNote = res.literaryNote,
                            contextSentence = res.contextSentence,
                            pronunciation = res.pronunciation
                        )
                    )
                },
                onFailure = { _aiDefineError.value = it.localizedMessage ?: "AI definition failed." }
            )
            _aiDefineLoading.value = false
        }
    }

    fun deleteWord(entry: WordEntryEntity) {
        lastDeletedWord = entry
        viewModelScope.launch {
            wordDao.deleteWordById(entry.id)
            if (com.example.data.cloud.safeCurrentFirebaseUser() != null) {
                cloudSyncRepository.deleteCloudWord(entry.id)
            }
            _undoDeletePrompt.value = "Deleted \"${entry.word}\"."
        }
    }

    fun undoLastDeletedWord() {
        val entry = lastDeletedWord ?: return
        lastDeletedWord = null
        _undoDeletePrompt.value = null
        viewModelScope.launch {
            wordDao.upsertWord(
                entry.copy(
                    updatedAtMillis = System.currentTimeMillis(),
                    pendingSync = true
                )
            )
            _statusMessage.value = "Restored \"${entry.word}\"."
        }
    }

    fun clearUndoPrompt() {
        _undoDeletePrompt.value = null
    }

    fun speakWord(entry: WordEntryEntity) {
        ttsManager.speakForLanguage(entry.word, entry.sourceLanguage, "wb_src_${entry.id}")
    }

    fun speakMeaningBangla(entry: WordEntryEntity) {
        val spoken = buildString {
            append(entry.banglaMeaning)
            if (entry.literaryNote.isNotBlank()) {
                append(". ")
                append(entry.literaryNote)
            }
        }
        ttsManager.speakForLanguage(spoken, entry.targetLanguage, "wb_tgt_${entry.id}")
    }

    fun buildCopyAllText(): String {
        val list = words.value
        if (list.isEmpty()) return ""
        return list.joinToString("\n\n") { entry ->
            val pair = "${entry.sourceLanguage.uppercase()}→${entry.targetLanguage.uppercase()}"
            buildString {
                append("${entry.word} [$pair]")
                if (entry.partOfSpeech.isNotBlank()) append(" (${entry.partOfSpeech})")
                append(": ${entry.banglaMeaning}")
                if (entry.literaryNote.isNotBlank()) append("\nNote: ${entry.literaryNote}")
            }
        }
    }

    fun buildCsvExport(): String {
        fun esc(s: String): String = "\"${s.replace("\"", "\"\"")}\""
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("Word,Meaning,PartOfSpeech,Pronunciation,SourceLang,TargetLang,Book,ContextSentence,LiteraryNote,Mastery,Starred")
        words.value.forEach { w ->
            sb.appendLine(
                listOf(
                    esc(w.word),
                    esc(w.banglaMeaning),
                    esc(w.partOfSpeech),
                    esc(w.pronunciation),
                    esc(w.sourceLanguage),
                    esc(w.targetLanguage),
                    esc(w.bookTitle),
                    esc(w.contextSentence),
                    esc(w.literaryNote),
                    w.masteryLevel.toString(),
                    w.starred.toString()
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    fun notifyMessage(msg: String) {
        _statusMessage.value = msg
    }

    fun clearMessages() {
        _statusMessage.value = null
        _aiDefineError.value = null
    }
}
