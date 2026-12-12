package com.example.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets

data class LocalBackupSummary(
    val booksCount: Int,
    val wordsCount: Int,
    val glossaryCount: Int,
    val sessionsCount: Int,
    val chatMessagesCount: Int
)

/**
 * 100% offline JSON backup & merge-restore engine for BoiPoka Studio study data
 * (Book metadata/bookmarks/shelves, Wordbook/Highlights/Notes, Glossary, Reading Analytics,
 * and Ask-Your-Book chat logs) using zero-permission Android SAF documents.
 */
object LocalBackupManager {

    private const val BACKUP_FORMAT_VERSION = 14

    suspend fun exportBackupToUri(
        context: Context,
        uri: Uri,
        bookDao: BookDao,
        wordDao: WordDao,
        glossaryDao: GlossaryDao,
        readingSessionDao: ReadingSessionDao? = null,
        bookChatDao: BookChatDao? = null
    ): Result<LocalBackupSummary> = withContext(Dispatchers.IO) {
        try {
            val books = bookDao.getAllBooksOnce()
            val words = wordDao.getAllWordsOnce()
            val glossary = glossaryDao.getAllGlossaryOnce()
            val sessions = readingSessionDao?.getAllSessionsOnce().orEmpty()
            val chats = bookChatDao?.getAllMessagesOnce().orEmpty()

            val jsonText = serializeBackupJson(books, words, glossary, sessions, chats)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(jsonText.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            } ?: return@withContext Result.failure(IllegalStateException("ব্যাকআপ ফাইলে লেখা যায়নি।"))

            Result.success(
                LocalBackupSummary(
                    booksCount = books.size,
                    wordsCount = words.size,
                    glossaryCount = glossary.size,
                    sessionsCount = sessions.size,
                    chatMessagesCount = chats.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreBackupFromUri(
        context: Context,
        uri: Uri,
        bookDao: BookDao,
        wordDao: WordDao,
        glossaryDao: GlossaryDao,
        readingSessionDao: ReadingSessionDao? = null,
        bookChatDao: BookChatDao? = null
    ): Result<LocalBackupSummary> = withContext(Dispatchers.IO) {
        try {
            val jsonText = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(StandardCharsets.UTF_8).readText()
            } ?: return@withContext Result.failure(IllegalStateException("ব্যাকআপ ফাইল পড়া যায়নি।"))

            restoreBackupFromJson(
                jsonText = jsonText,
                bookDao = bookDao,
                wordDao = wordDao,
                glossaryDao = glossaryDao,
                readingSessionDao = readingSessionDao,
                bookChatDao = bookChatDao
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun serializeBackupJson(
        books: List<BookEntity>,
        words: List<WordEntryEntity>,
        glossary: List<GlossaryEntity>,
        sessions: List<ReadingSessionEntity>,
        chats: List<BookChatMessageEntity>
    ): String {
        val root = JSONObject().apply {
            put("app", "BoiPokaStudio")
            put("version", BACKUP_FORMAT_VERSION)
            put("exportedAtMillis", System.currentTimeMillis())

            put("books", JSONArray().apply {
                books.forEach { b ->
                    put(JSONObject().apply {
                        put("id", b.id)
                        put("title", b.title)
                        put("author", b.author)
                        put("totalPages", b.totalPages)
                        put("currentPage", b.currentPage)
                        put("bookmarkedPagesCsv", b.bookmarkedPagesCsv)
                        put("shelfName", b.shelfName)
                        put("isFavorite", b.isFavorite)
                        put("lastOpenedAtMillis", b.lastOpenedAtMillis)
                        put("updatedAtMillis", b.updatedAtMillis)
                    })
                }
            })

            put("words", JSONArray().apply {
                words.forEach { w ->
                    put(JSONObject().apply {
                        put("id", w.id)
                        put("bookId", w.bookId)
                        put("bookTitle", w.bookTitle)
                        put("word", w.word)
                        put("partOfSpeech", w.partOfSpeech)
                        put("banglaMeaning", w.banglaMeaning)
                        put("literaryNote", w.literaryNote)
                        put("contextSentence", w.contextSentence)
                        put("pronunciation", w.pronunciation)
                        put("pageNumber", w.pageNumber)
                        put("sourceLanguage", w.sourceLanguage)
                        put("targetLanguage", w.targetLanguage)
                        put("highlightColor", w.highlightColor)
                        put("personalNote", w.personalNote)
                        put("startWordIndex", w.startWordIndex)
                        put("endWordIndex", w.endWordIndex)
                        put("masteryLevel", w.masteryLevel)
                        put("reviewCount", w.reviewCount)
                        put("easeFactor", w.easeFactor)
                        put("nextReviewAtMillis", w.nextReviewAtMillis)
                        put("starred", w.starred)
                        put("updatedAtMillis", w.updatedAtMillis)
                    })
                }
            })

            put("glossary", JSONArray().apply {
                glossary.forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id)
                        put("documentId", g.documentId)
                        put("sourceTerm", g.sourceTerm)
                        put("targetTerm", g.targetTerm)
                        put("sourceLanguage", g.sourceLanguage)
                        put("targetLanguage", g.targetLanguage)
                        put("notes", g.notes)
                        put("approved", g.approved)
                        put("locked", g.locked)
                        put("updatedAtMillis", g.updatedAtMillis)
                    })
                }
            })

            put("readingSessions", JSONArray().apply {
                sessions.forEach { s ->
                    put(JSONObject().apply {
                        put("dateKey", s.dateKey)
                        put("epochDay", s.epochDay)
                        put("readingSeconds", s.readingSeconds)
                        put("pagesRead", s.pagesRead)
                        put("updatedAtMillis", s.updatedAtMillis)
                    })
                }
            })

            put("bookChats", JSONArray().apply {
                chats.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("bookId", c.bookId)
                        put("isUser", c.isUser)
                        put("text", c.text)
                        put("citedPagesCsv", c.citedPagesCsv)
                        put("createdAtMillis", c.createdAtMillis)
                    })
                }
            })
        }
        return root.toString(2)
    }

    internal suspend fun restoreBackupFromJson(
        jsonText: String,
        bookDao: BookDao,
        wordDao: WordDao,
        glossaryDao: GlossaryDao,
        readingSessionDao: ReadingSessionDao? = null,
        bookChatDao: BookChatDao? = null
    ): Result<LocalBackupSummary> {
        return try {
            val root = JSONObject(jsonText)
            if (root.optString("app") != "BoiPokaStudio") {
                return Result.failure(IllegalArgumentException("এটি বৈধ BoiPoka Studio ব্যাকআপ ফাইল নয়।"))
            }

            var restoredBooks = 0
            val booksArr = root.optJSONArray("books") ?: JSONArray()
            for (i in 0 until booksArr.length()) {
                val obj = booksArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { continue }
                val existing = bookDao.getBookById(id)
                val updatedAt = obj.optLong("updatedAtMillis", System.currentTimeMillis())
                if (existing != null) {
                    if (updatedAt >= existing.updatedAtMillis) {
                        bookDao.upsertBook(
                            existing.copy(
                                title = obj.optString("title", existing.title),
                                author = obj.optString("author", existing.author),
                                currentPage = obj.optInt("currentPage", existing.currentPage)
                                    .coerceIn(0, existing.totalPages.coerceAtLeast(1) - 1),
                                bookmarkedPagesCsv = obj.optString("bookmarkedPagesCsv", existing.bookmarkedPagesCsv),
                                shelfName = obj.optString("shelfName", existing.shelfName),
                                isFavorite = obj.optBoolean("isFavorite", existing.isFavorite),
                                lastOpenedAtMillis = maxOf(existing.lastOpenedAtMillis, obj.optLong("lastOpenedAtMillis", 0L)),
                                updatedAtMillis = updatedAt,
                                pendingSync = true
                            )
                        )
                        restoredBooks++
                    }
                } else {
                    bookDao.upsertBook(
                        BookEntity(
                            id = id,
                            title = obj.optString("title", "Restored Book"),
                            author = obj.optString("author", ""),
                            localFilePath = "",
                            totalPages = obj.optInt("totalPages", 1).coerceAtLeast(1),
                            currentPage = obj.optInt("currentPage", 0).coerceAtLeast(0),
                            bookmarkedPagesCsv = obj.optString("bookmarkedPagesCsv", ""),
                            shelfName = obj.optString("shelfName", ""),
                            isFavorite = obj.optBoolean("isFavorite", false),
                            lastOpenedAtMillis = obj.optLong("lastOpenedAtMillis", System.currentTimeMillis()),
                            updatedAtMillis = updatedAt,
                            pendingSync = true
                        )
                    )
                    restoredBooks++
                }
            }

            var restoredWords = 0
            val wordsArr = root.optJSONArray("words") ?: JSONArray()
            val wordsToUpsert = mutableListOf<WordEntryEntity>()
            for (i in 0 until wordsArr.length()) {
                val obj = wordsArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { continue }
                val word = obj.optString("word").ifBlank { continue }
                wordsToUpsert += WordEntryEntity(
                    id = id,
                    bookId = obj.optString("bookId", ""),
                    bookTitle = obj.optString("bookTitle", ""),
                    word = word,
                    partOfSpeech = obj.optString("partOfSpeech", ""),
                    banglaMeaning = obj.optString("banglaMeaning", ""),
                    literaryNote = obj.optString("literaryNote", ""),
                    contextSentence = obj.optString("contextSentence", ""),
                    pronunciation = obj.optString("pronunciation", ""),
                    pageNumber = obj.optInt("pageNumber", 0),
                    sourceLanguage = obj.optString("sourceLanguage", "en"),
                    targetLanguage = obj.optString("targetLanguage", "bn"),
                    highlightColor = obj.optString("highlightColor", "amber"),
                    personalNote = obj.optString("personalNote", ""),
                    startWordIndex = obj.optInt("startWordIndex", -1),
                    endWordIndex = obj.optInt("endWordIndex", -1),
                    masteryLevel = obj.optInt("masteryLevel", 0).coerceIn(0, 5),
                    reviewCount = obj.optInt("reviewCount", 0).coerceAtLeast(0),
                    easeFactor = obj.optDouble("easeFactor", 2.5).coerceIn(1.0, 5.0),
                    nextReviewAtMillis = obj.optLong("nextReviewAtMillis", System.currentTimeMillis()),
                    starred = obj.optBoolean("starred", false),
                    updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis()),
                    pendingSync = true
                )
                restoredWords++
            }
            if (wordsToUpsert.isNotEmpty()) wordDao.upsertWords(wordsToUpsert)

            var restoredGlossary = 0
            val glossArr = root.optJSONArray("glossary") ?: JSONArray()
            for (i in 0 until glossArr.length()) {
                val obj = glossArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { continue }
                glossaryDao.upsertGlossary(
                    GlossaryEntity(
                        id = id,
                        documentId = obj.optString("documentId", "global"),
                        sourceTerm = obj.optString("sourceTerm", ""),
                        targetTerm = obj.optString("targetTerm", ""),
                        sourceLanguage = obj.optString("sourceLanguage", "en"),
                        targetLanguage = obj.optString("targetLanguage", "bn"),
                        notes = obj.optString("notes", ""),
                        approved = obj.optBoolean("approved", true),
                        locked = obj.optBoolean("locked", false),
                        updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis()),
                        pendingSync = true
                    )
                )
                restoredGlossary++
            }

            var restoredSessions = 0
            if (readingSessionDao != null) {
                val sessionsArr = root.optJSONArray("readingSessions") ?: JSONArray()
                for (i in 0 until sessionsArr.length()) {
                    val obj = sessionsArr.optJSONObject(i) ?: continue
                    val dateKey = obj.optString("dateKey").ifBlank { continue }
                    val epochDay = obj.optLong("epochDay", System.currentTimeMillis() / 86_400_000L)
                    readingSessionDao.upsert(
                        ReadingSessionEntity(
                            dateKey = dateKey,
                            epochDay = epochDay,
                            readingSeconds = obj.optInt("readingSeconds", 0),
                            pagesRead = obj.optInt("pagesRead", 0),
                            updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis())
                        )
                    )
                    restoredSessions++
                }
            }

            var restoredChats = 0
            if (bookChatDao != null) {
                val chatsArr = root.optJSONArray("bookChats") ?: JSONArray()
                for (i in 0 until chatsArr.length()) {
                    val obj = chatsArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { continue }
                    val citedCsv = obj.optString("citedPagesCsv", "").ifBlank {
                        val legacyPage = obj.optInt("citedPageNumber", -1)
                        if (legacyPage > 0) legacyPage.toString() else ""
                    }
                    bookChatDao.upsertMessage(
                        BookChatMessageEntity(
                            id = id,
                            bookId = obj.optString("bookId", ""),
                            isUser = obj.optBoolean("isUser", true),
                            text = obj.optString("text", ""),
                            citedPagesCsv = citedCsv,
                            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
                        )
                    )
                    restoredChats++
                }
            }

            Result.success(
                LocalBackupSummary(
                    booksCount = restoredBooks,
                    wordsCount = restoredWords,
                    glossaryCount = restoredGlossary,
                    sessionsCount = restoredSessions,
                    chatMessagesCount = restoredChats
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
