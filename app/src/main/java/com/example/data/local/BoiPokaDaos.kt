package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class PageCacheRangeMeta(
    val pageNumber: Int,
    val targetLanguage: String,
    val tone: String,
    val literaryNotes: String
)

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY lastOpenedAtMillis DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    fun observeBookById(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    suspend fun getBookById(bookId: String): BookEntity?

    @Query("SELECT * FROM books")
    suspend fun getAllBooksOnce(): List<BookEntity>

    @Query("SELECT COUNT(*) FROM books")
    suspend fun countBooks(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(books: List<BookEntity>)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBookById(bookId: String)

    @Query("UPDATE books SET pendingSync = 0 WHERE id = :bookId")
    suspend fun markBookSynced(bookId: String)

    @Query("UPDATE books SET currentPage = :currentPage, lastOpenedAtMillis = :nowMillis, updatedAtMillis = :nowMillis, pendingSync = 1 WHERE id = :bookId")
    suspend fun updateReadingProgress(bookId: String, currentPage: Int, nowMillis: Long)

    @Query("UPDATE books SET coverThumbnailPath = :coverPath WHERE id = :bookId")
    suspend fun updateBookCoverThumbnail(bookId: String, coverPath: String)
}

@Dao
interface WordDao {
    @Query("SELECT * FROM wordbook_entries ORDER BY updatedAtMillis DESC")
    fun observeAllWords(): Flow<List<WordEntryEntity>>

    @Query("SELECT * FROM wordbook_entries WHERE bookId = :bookId ORDER BY pageNumber ASC, updatedAtMillis DESC")
    fun observeWordsForBook(bookId: String): Flow<List<WordEntryEntity>>

    @Query("SELECT * FROM wordbook_entries WHERE nextReviewAtMillis <= :nowMillis ORDER BY nextReviewAtMillis ASC")
    fun observeDueFlashcards(nowMillis: Long): Flow<List<WordEntryEntity>>

    @Query("SELECT * FROM wordbook_entries")
    suspend fun getAllWordsOnce(): List<WordEntryEntity>

    @Query("SELECT * FROM wordbook_entries WHERE id = :wordId LIMIT 1")
    suspend fun getWordById(wordId: String): WordEntryEntity?

    @Query("SELECT * FROM wordbook_entries WHERE LOWER(word) = LOWER(:word) AND bookId = :bookId LIMIT 1")
    suspend fun findByWordAndBook(word: String, bookId: String): WordEntryEntity?

    @Query("SELECT * FROM wordbook_entries WHERE LOWER(word) = LOWER(:word) AND LOWER(targetLanguage) = LOWER(:targetLanguage) LIMIT 1")
    suspend fun findByWordAndTarget(word: String, targetLanguage: String): WordEntryEntity?

    @Query("SELECT COUNT(*) FROM wordbook_entries")
    fun observeWordCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWord(entry: WordEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWords(entries: List<WordEntryEntity>)

    @Query("DELETE FROM wordbook_entries WHERE id = :wordId")
    suspend fun deleteWordById(wordId: String)

    @Query("UPDATE wordbook_entries SET pendingSync = 0 WHERE id = :wordId")
    suspend fun markWordSynced(wordId: String)
}

@Dao
interface PageAiCacheDao {
    @Query("SELECT * FROM page_ai_cache WHERE bookId = :bookId AND pageNumber = :pageNumber AND targetLanguage = :targetLanguage AND tone = :tone AND glossaryHash = :glossaryHash LIMIT 1")
    fun observePageCache(
        bookId: String,
        pageNumber: Int,
        targetLanguage: String,
        tone: String,
        glossaryHash: String = PageAiCacheEntity.DEFAULT_GLOSSARY_HASH
    ): Flow<PageAiCacheEntity?>

    @Query("SELECT * FROM page_ai_cache WHERE bookId = :bookId AND pageNumber = :pageNumber AND targetLanguage = :targetLanguage AND tone = :tone AND glossaryHash = :glossaryHash LIMIT 1")
    suspend fun getPageCache(
        bookId: String,
        pageNumber: Int,
        targetLanguage: String,
        tone: String,
        glossaryHash: String = PageAiCacheEntity.DEFAULT_GLOSSARY_HASH
    ): PageAiCacheEntity?

    @Query("SELECT * FROM page_ai_cache WHERE bookId = :bookId AND pageNumber = :pageNumber AND targetLanguage = :targetLanguage AND glossaryHash = :glossaryHash AND summaryBangla != '' ORDER BY updatedAtMillis DESC LIMIT 1")
    fun observeAnyToneSummaryForPage(
        bookId: String,
        pageNumber: Int,
        targetLanguage: String,
        glossaryHash: String = PageAiCacheEntity.DEFAULT_GLOSSARY_HASH
    ): Flow<PageAiCacheEntity?>

    @Query("SELECT * FROM page_ai_cache WHERE bookId = :bookId AND pageNumber = :pageNumber AND targetLanguage = :targetLanguage AND glossaryHash = :glossaryHash ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getPageCacheByGlossaryHash(
        bookId: String,
        pageNumber: Int,
        targetLanguage: String,
        glossaryHash: String = PageAiCacheEntity.DEFAULT_GLOSSARY_HASH
    ): PageAiCacheEntity?

    @Query("SELECT * FROM page_ai_cache WHERE bookId = :bookId AND pageNumber = :pageNumber LIMIT 1")
    suspend fun getAnyToneCacheForPage(bookId: String, pageNumber: Int): PageAiCacheEntity?

    @Query("SELECT * FROM page_ai_cache WHERE bookId = :bookId ORDER BY pageNumber ASC, updatedAtMillis DESC")
    suspend fun getCachesForBook(bookId: String): List<PageAiCacheEntity>

    @Query("SELECT pageNumber, targetLanguage, tone, literaryNotes FROM page_ai_cache WHERE bookId = :bookId AND pageNumber BETWEEN :startZero AND :endZero AND banglaTranslation != ''")
    suspend fun getCacheMetaInRange(bookId: String, startZero: Int, endZero: Int): List<PageCacheRangeMeta>

    @Query("SELECT * FROM page_ai_cache WHERE bookId = :bookId ORDER BY pageNumber ASC, updatedAtMillis DESC")
    fun observeCachesForBook(bookId: String): Flow<List<PageAiCacheEntity>>

    @Query("SELECT * FROM page_ai_cache ORDER BY bookId ASC, pageNumber ASC")
    fun observeAllCaches(): Flow<List<PageAiCacheEntity>>

    @Query("SELECT * FROM page_ai_cache ORDER BY bookId ASC, pageNumber ASC")
    suspend fun getAllCachesOnce(): List<PageAiCacheEntity>

    @Query("SELECT COUNT(*) FROM page_ai_cache")
    fun observeTotalCacheCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM page_ai_cache WHERE bookId = :bookId AND banglaTranslation != ''")
    fun observeTranslatedPageCount(bookId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCache(cache: PageAiCacheEntity)

    @Query("DELETE FROM page_ai_cache WHERE bookId = :bookId")
    suspend fun deleteCachesForBook(bookId: String)

    @Query("DELETE FROM page_ai_cache")
    suspend fun clearAllCaches()

    @Query("UPDATE page_ai_cache SET pendingSync = 0 WHERE id = :cacheId")
    suspend fun markCacheSynced(cacheId: String)
}

@Dao
interface GlossaryDao {
    @Query("SELECT * FROM glossary_entries ORDER BY updatedAtMillis DESC")
    fun observeAllGlossary(): Flow<List<GlossaryEntity>>

    @Query("SELECT * FROM glossary_entries WHERE documentId = :documentId OR documentId = 'global' ORDER BY locked DESC, updatedAtMillis DESC")
    fun observeGlossaryForBook(documentId: String): Flow<List<GlossaryEntity>>

    @Query("SELECT * FROM glossary_entries")
    suspend fun getAllGlossaryOnce(): List<GlossaryEntity>

    @Query("SELECT * FROM glossary_entries WHERE id = :glossaryId LIMIT 1")
    suspend fun getGlossaryById(glossaryId: String): GlossaryEntity?

    @Query("SELECT COUNT(*) FROM glossary_entries")
    fun observeGlossaryCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGlossary(entry: GlossaryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGlossaryList(entries: List<GlossaryEntity>)

    @Query("DELETE FROM glossary_entries WHERE id = :glossaryId")
    suspend fun deleteGlossaryById(glossaryId: String)

    @Query("UPDATE glossary_entries SET pendingSync = 0 WHERE id = :glossaryId")
    suspend fun markGlossarySynced(glossaryId: String)
}

@Dao
interface TranslationCacheDao {
    @Query("SELECT * FROM translation_snippet_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByKey(cacheKey: String): TranslationCacheEntity?

    @Query(
        "SELECT * FROM translation_snippet_cache " +
            "WHERE normalizedQuery = :normalizedQuery " +
            "AND targetLanguage = :targetLanguage " +
            "AND profile = :profile " +
            "AND simplify = :simplify " +
            "ORDER BY lastAccessedAtMillis DESC LIMIT 1"
    )
    suspend fun findBestMatch(
        normalizedQuery: String,
        targetLanguage: String,
        profile: String,
        simplify: Boolean
    ): TranslationCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: TranslationCacheEntity)

    @Query(
        "UPDATE translation_snippet_cache " +
            "SET hitCount = hitCount + 1, lastAccessedAtMillis = :accessedAtMillis " +
            "WHERE cacheKey = :cacheKey"
    )
    suspend fun recordHit(cacheKey: String, accessedAtMillis: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM translation_snippet_cache")
    fun observeCachedSnippetCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM translation_snippet_cache")
    suspend fun countCachedSnippets(): Int

    @Query(
        "DELETE FROM translation_snippet_cache WHERE cacheKey IN " +
            "(SELECT cacheKey FROM translation_snippet_cache ORDER BY lastAccessedAtMillis ASC LIMIT :evictCount)"
    )
    suspend fun evictOldest(evictCount: Int)

    @Query("DELETE FROM translation_snippet_cache")
    suspend fun clearAll()
}

@Dao
interface ReadingSessionDao {
    @Query("SELECT * FROM reading_sessions ORDER BY epochDay DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int = 30): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions ORDER BY epochDay DESC")
    suspend fun getAllSessionsOnce(): List<ReadingSessionEntity>

    @Query("SELECT * FROM reading_sessions WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getByDateKey(dateKey: String): ReadingSessionEntity?

    @Query("SELECT COALESCE(SUM(readingSeconds), 0) FROM reading_sessions")
    fun observeTotalReadingSeconds(): Flow<Int>

    @Query("SELECT COALESCE(SUM(pagesRead), 0) FROM reading_sessions")
    fun observeTotalPagesRead(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: ReadingSessionEntity)
}

@Dao
interface StoryRecapDao {
    @Query("SELECT * FROM story_recaps WHERE bookId = :bookId LIMIT 1")
    suspend fun getForBook(bookId: String): StoryRecapEntity?

    @Query("SELECT * FROM story_recaps WHERE bookId = :bookId LIMIT 1")
    fun observeForBook(bookId: String): Flow<StoryRecapEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(recap: StoryRecapEntity)

    @Query("DELETE FROM story_recaps WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)
}

@Dao
interface BookChatDao {
    @Query("SELECT * FROM book_chat_messages WHERE bookId = :bookId ORDER BY createdAtMillis ASC")
    fun observeMessagesForBook(bookId: String): Flow<List<BookChatMessageEntity>>

    @Query("SELECT * FROM book_chat_messages WHERE bookId = :bookId ORDER BY createdAtMillis ASC")
    suspend fun getMessagesForBookOnce(bookId: String): List<BookChatMessageEntity>

    @Query("SELECT * FROM book_chat_messages ORDER BY createdAtMillis ASC")
    suspend fun getAllMessagesOnce(): List<BookChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: BookChatMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<BookChatMessageEntity>)

    @Query("DELETE FROM book_chat_messages WHERE bookId = :bookId")
    suspend fun clearMessagesForBook(bookId: String)
}



