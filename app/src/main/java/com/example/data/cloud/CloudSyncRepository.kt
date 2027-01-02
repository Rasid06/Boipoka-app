package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.local.BookDao
import com.example.data.local.BookEntity
import com.example.data.local.GlossaryDao
import com.example.data.local.GlossaryEntity
import com.example.data.local.PageAiCacheDao
import com.example.data.local.PageAiCacheEntity
import com.example.data.local.WordDao
import com.example.data.local.WordEntryEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

data class SyncSummary(
    val pushedBooks: Int,
    val pulledBooks: Int,
    val pushedWords: Int,
    val pulledWords: Int,
    val pushedNotes: Int,
    val pulledNotes: Int,
    val pushedGlossary: Int = 0,
    val pulledGlossary: Int = 0,
    val syncedAtMillis: Long
)

data class CloudDeletionSummary(
    val deletedDocuments: Int,
    val authAccountDeleted: Boolean,
    val requiresRecentLoginForAuthDelete: Boolean = false
)

class CloudSyncRepository(
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth? = safeFirebaseAuthOrNull()
) {
    constructor(context: Context) : this(
        db = try {
            val dbId = context.applicationContext.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(dbId)
        } catch (_: Throwable) {
            null
        },
        auth = safeFirebaseAuthOrNull()
    )

    private val syncMutex = Mutex()

    private fun requireDb(): FirebaseFirestore {
        return db ?: throw IllegalStateException(
            "Firebase Cloud Sync is not configured in this build. Local offline library remains fully available."
        )
    }

    private fun requireAuth(): FirebaseAuth {
        return auth ?: throw IllegalStateException(
            "Firebase Authentication is not configured in this build."
        )
    }

    private fun requireUserId(): String {
        val uid = requireAuth().currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        }
        return uid
    }

    private fun sanitizeDocId(rawId: String): String {
        val cleaned = rawId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
        return cleaned.ifBlank { "doc_${System.currentTimeMillis()}" }
    }

    private fun normalizeTone(tone: String): String =
        if (tone in setOf("literary", "modern", "academic")) tone else "literary"

    suspend fun ensureUserProfile(preferredTone: String, dailyGoal: Int): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val user = requireAuth().currentUser
            docPath = "users/$uid"
            val docRef = requireDb().collection("users").document(uid)
            val snapshot = docRef.get().await()
            val displayName = (user?.displayName?.takeIf { it.isNotBlank() } ?: "BoiPoka Reader").take(80)
            val email = user?.email?.takeIf { it.isNotBlank() }?.take(160)
            val safeTone = normalizeTone(preferredTone)
            val safeGoal = dailyGoal.coerceIn(1, 200)

            if (snapshot.exists()) {
                val updateMap = buildMap<String, Any> {
                    put("displayName", displayName)
                    if (email != null) put("email", email)
                    put("preferredTone", safeTone)
                    put("dailyGoal", safeGoal)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updateMap).await()
            } else {
                val createMap = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", displayName)
                    if (email != null) put("email", email)
                    put("preferredTone", safeTone)
                    put("dailyGoal", safeGoal)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Google Play Account Deletion compliance:
     * Permanently deletes all user-owned Firestore cloud subcollections (books, wordbook,
     * page_notes, glossary), the root profile document, and (when requested) the Firebase Auth
     * account. Local on-device books and Room study data remain untouched.
     */
    suspend fun deleteAllCloudDataAndAccount(
        deleteAuthAccount: Boolean = true
    ): Result<CloudDeletionSummary> {
        var activePath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val firestore = requireDb()
            val userDoc = firestore.collection("users").document(uid)
            val refsToDelete = mutableListOf<DocumentReference>()

            val subCollections = listOf("books", "wordbook", "page_notes", "glossary")
            for (sub in subCollections) {
                activePath = "users/$uid/$sub"
                val snapshot = userDoc.collection(sub).get().await()
                snapshot.documents.forEach { refsToDelete.add(it.reference) }
            }

            activePath = "users/$uid"
            if (userDoc.get().await().exists()) {
                refsToDelete.add(userDoc)
            }

            // Firestore limits WriteBatch to 500 operations; commit safely in chunks of 400.
            for (chunk in refsToDelete.chunked(400)) {
                val batch = firestore.batch()
                chunk.forEach { ref -> batch.delete(ref) }
                batch.commit().await()
            }

            var authDeleted = false
            var needsRecentLogin = false
            if (deleteAuthAccount) {
                val currentUser = requireAuth().currentUser
                if (currentUser != null) {
                    try {
                        currentUser.delete().await()
                        authDeleted = true
                    } catch (_: FirebaseAuthRecentLoginRequiredException) {
                        needsRecentLogin = true
                    }
                }
            }

            Result.success(
                CloudDeletionSummary(
                    deletedDocuments = refsToDelete.size,
                    authAccountDeleted = authDeleted,
                    requiresRecentLoginForAuthDelete = needsRecentLogin
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, activePath)
            Result.failure(e)
        }
    }

    suspend fun syncAllWithLocalRoom(
        bookDao: BookDao,
        wordDao: WordDao,
        pageAiCacheDao: PageAiCacheDao,
        glossaryDao: GlossaryDao? = null,
        preferredTone: String,
        dailyGoal: Int
    ): Result<SyncSummary> = syncMutex.withLock {
        var activePath = "users"
        try {
            withTimeout(30_000L) {
            val uid = requireUserId()
            val firestore = requireDb()
            ensureUserProfile(preferredTone, dailyGoal).getOrThrow()

            // 1. Sync Books
            activePath = "users/$uid/books"
            val remoteBookSnap = firestore.collection("users").document(uid).collection("books").get().await()
            val remoteBooks = remoteBookSnap.toObjects(
                CloudBookRecord::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).associateBy { it.id }

            val localBooks = bookDao.getAllBooksOnce().associateBy { sanitizeDocId(it.id) }
            var pushedBooks = 0
            var pulledBooks = 0

            for ((safeId, localBook) in localBooks) {
                val remote = remoteBooks[safeId]
                val shouldPush = remote == null ||
                    localBook.updatedAtMillis > remote.updatedAtMillis ||
                    (localBook.updatedAtMillis == remote.updatedAtMillis && localBook.pendingSync)
                if (shouldPush) {
                    pushBookInternal(uid, safeId, localBook, existsRemotely = remote != null)
                    bookDao.markBookSynced(localBook.id)
                    pushedBooks++
                } else if (remote.updatedAtMillis > localBook.updatedAtMillis) {
                    val mergedTotalPages = remote.totalPages.toInt().coerceAtLeast(localBook.totalPages).coerceAtLeast(1)
                    val merged = localBook.copy(
                        title = remote.title.ifBlank { localBook.title },
                        author = remote.author.ifBlank { localBook.author },
                        totalPages = mergedTotalPages,
                        currentPage = remote.currentPage.toInt().coerceIn(0, mergedTotalPages - 1),
                        bookmarkedPagesCsv = remote.bookmarkedPages.joinToString(","),
                        shelfName = remote.shelfName.take(60),
                        isFavorite = remote.favorite,
                        lastOpenedAtMillis = maxOf(localBook.lastOpenedAtMillis, remote.lastOpenedAtMillis),
                        updatedAtMillis = remote.updatedAtMillis,
                        pendingSync = false
                    )
                    bookDao.upsertBook(merged)
                    pulledBooks++
                }
            }

            for ((remoteId, remoteBook) in remoteBooks) {
                if (remoteId !in localBooks) {
                    bookDao.upsertBook(
                        BookEntity(
                            id = remoteId,
                            title = remoteBook.title.ifBlank { "Cloud Book" },
                            author = remoteBook.author,
                            localFilePath = "",
                            totalPages = remoteBook.totalPages.toInt().coerceAtLeast(1),
                            currentPage = remoteBook.currentPage.toInt().coerceAtLeast(0),
                            bookmarkedPagesCsv = remoteBook.bookmarkedPages.joinToString(","),
                            shelfName = remoteBook.shelfName.take(60),
                            isFavorite = remoteBook.favorite,
                            lastOpenedAtMillis = remoteBook.lastOpenedAtMillis,
                            updatedAtMillis = remoteBook.updatedAtMillis,
                            pendingSync = false
                        )
                    )
                    pulledBooks++
                }
            }

            // 2. Sync Wordbook & Flashcards
            activePath = "users/$uid/wordbook"
            val remoteWordSnap = firestore.collection("users").document(uid).collection("wordbook").get().await()
            val remoteWords = remoteWordSnap.toObjects(
                CloudWordEntry::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).associateBy { it.id }

            val localWords = wordDao.getAllWordsOnce().associateBy { sanitizeDocId(it.id) }
            var pushedWords = 0
            var pulledWords = 0

            for ((safeId, localWord) in localWords) {
                val remote = remoteWords[safeId]
                val shouldPush = remote == null ||
                    localWord.updatedAtMillis > remote.updatedAtMillis ||
                    (localWord.updatedAtMillis == remote.updatedAtMillis && localWord.pendingSync)
                if (shouldPush) {
                    pushWordInternal(uid, safeId, localWord, existsRemotely = remote != null)
                    wordDao.markWordSynced(localWord.id)
                    pushedWords++
                } else if (remote.updatedAtMillis > localWord.updatedAtMillis) {
                    wordDao.upsertWord(remote.toLocalEntity(localWord.id))
                    pulledWords++
                }
            }

            for ((remoteId, remoteWord) in remoteWords) {
                if (remoteId !in localWords) {
                    wordDao.upsertWord(remoteWord.toLocalEntity(remoteId))
                    pulledWords++
                }
            }

            // 3. Sync Cached AI Page Translations & Summaries
            activePath = "users/$uid/page_notes"
            val remoteNotesSnap = firestore.collection("users").document(uid).collection("page_notes").get().await()
            val remoteNotes = remoteNotesSnap.toObjects(
                CloudPageNote::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).associateBy { it.id }

            val localNotes = pageAiCacheDao.getAllCachesOnce().associateBy { sanitizeDocId(it.id) }
            var pushedNotes = 0
            var pulledNotes = 0

            for ((safeId, localNote) in localNotes) {
                val remote = remoteNotes[safeId]
                val shouldPush = remote == null ||
                    localNote.updatedAtMillis > remote.updatedAtMillis ||
                    (localNote.updatedAtMillis == remote.updatedAtMillis && localNote.pendingSync)
                if (shouldPush) {
                    pushPageNoteInternal(uid, safeId, localNote, existsRemotely = remote != null)
                    pageAiCacheDao.markCacheSynced(localNote.id)
                    pushedNotes++
                } else if (remote.updatedAtMillis > localNote.updatedAtMillis) {
                    pageAiCacheDao.upsertCache(remote.toLocalEntity(localNote))
                    pulledNotes++
                }
            }

            for ((remoteId, remoteNote) in remoteNotes) {
                if (remoteId !in localNotes) {
                    pageAiCacheDao.upsertCache(remoteNote.toLocalEntity(existingLocal = null, overrideId = remoteId))
                    pulledNotes++
                }
            }

            // 4. Sync Document Glossary Terms
            var pushedGlossary = 0
            var pulledGlossary = 0
            if (glossaryDao != null) {
                activePath = "users/$uid/glossary"
                val remoteGlossarySnap = firestore.collection("users").document(uid).collection("glossary").get().await()
                val remoteGlossary = remoteGlossarySnap.toObjects(
                    CloudGlossaryEntry::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).associateBy { it.id }

                val localGlossary = glossaryDao.getAllGlossaryOnce().associateBy { sanitizeDocId(it.id) }

                for ((safeId, localTerm) in localGlossary) {
                    val remote = remoteGlossary[safeId]
                    val shouldPush = remote == null ||
                        localTerm.updatedAtMillis > remote.updatedAtMillis ||
                        (localTerm.updatedAtMillis == remote.updatedAtMillis && localTerm.pendingSync)
                    if (shouldPush) {
                        pushGlossaryInternal(uid, safeId, localTerm, existsRemotely = remote != null)
                        glossaryDao.markGlossarySynced(localTerm.id)
                        pushedGlossary++
                    } else if (remote.updatedAtMillis > localTerm.updatedAtMillis) {
                        glossaryDao.upsertGlossary(remote.toLocalEntity(localTerm.id))
                        pulledGlossary++
                    }
                }

                for ((remoteId, remoteTerm) in remoteGlossary) {
                    if (remoteId !in localGlossary) {
                        glossaryDao.upsertGlossary(remoteTerm.toLocalEntity(remoteId))
                        pulledGlossary++
                    }
                }
            }

            Result.success(
                SyncSummary(
                    pushedBooks = pushedBooks,
                    pulledBooks = pulledBooks,
                    pushedWords = pushedWords,
                    pulledWords = pulledWords,
                    pushedNotes = pushedNotes,
                    pulledNotes = pulledNotes,
                    pushedGlossary = pushedGlossary,
                    pulledGlossary = pulledGlossary,
                    syncedAtMillis = System.currentTimeMillis()
                )
            )
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, activePath)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudBook(bookId: String): Result<Unit> {
        val safeId = sanitizeDocId(bookId)
        var path = "users/unauthenticated/books/$safeId"
        return try {
            val uid = requireUserId()
            val firestore = requireDb()
            path = "users/$uid/books/$safeId"
            firestore.collection("users").document(uid).collection("books").document(safeId).delete().await()
            // Clean up orphaned page_notes for this book so they don't resurrect on the next sync
            runCatching {
                val notesSnap = firestore.collection("users").document(uid).collection("page_notes")
                    .whereEqualTo("bookId", bookId)
                    .get()
                    .await()
                for (chunk in notesSnap.documents.chunked(400)) {
                    val batch = firestore.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudWord(wordId: String): Result<Unit> {
        val safeId = sanitizeDocId(wordId)
        var path = "users/unauthenticated/wordbook/$safeId"
        return try {
            val uid = requireUserId()
            path = "users/$uid/wordbook/$safeId"
            requireDb().collection("users").document(uid).collection("wordbook").document(safeId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudGlossary(glossaryId: String): Result<Unit> {
        val safeId = sanitizeDocId(glossaryId)
        var path = "users/unauthenticated/glossary/$safeId"
        return try {
            val uid = requireUserId()
            path = "users/$uid/glossary/$safeId"
            requireDb().collection("users").document(uid).collection("glossary").document(safeId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private suspend fun pushBookInternal(
        uid: String,
        safeId: String,
        book: BookEntity,
        existsRemotely: Boolean
    ) {
        val docRef = requireDb().collection("users").document(uid).collection("books").document(safeId)
        val bookmarks = book.bookmarkedPageList().take(200)
        val mutableFields = mapOf(
            "title" to book.title.ifBlank { "Untitled Book" }.take(200),
            "author" to book.author.take(120),
            "totalPages" to book.totalPages.coerceIn(1, 10000),
            "currentPage" to book.currentPage.coerceIn(0, 10000),
            "bookmarkedPages" to bookmarks,
            "shelfName" to book.shelfName.take(60),
            "favorite" to book.isFavorite,
            "lastOpenedAtMillis" to book.lastOpenedAtMillis.coerceAtLeast(0L),
            "updatedAtMillis" to book.updatedAtMillis.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (existsRemotely) {
            docRef.update(mutableFields).await()
        } else {
            val createPayload = mutableFields + mapOf(
                "userId" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(createPayload).await()
        }
    }

    private suspend fun pushWordInternal(
        uid: String,
        safeId: String,
        word: WordEntryEntity,
        existsRemotely: Boolean
    ) {
        val docRef = requireDb().collection("users").document(uid).collection("wordbook").document(safeId)
        val mutableFields = mapOf(
            "bookId" to word.bookId.take(128),
            "bookTitle" to word.bookTitle.take(200),
            "word" to word.word.ifBlank { "word" }.take(120),
            "partOfSpeech" to word.partOfSpeech.take(40),
            "banglaMeaning" to word.banglaMeaning.ifBlank { "অর্থ" }.take(500),
            "literaryNote" to word.literaryNote.take(1000),
            "contextSentence" to word.contextSentence.take(1000),
            "pronunciation" to word.pronunciation.take(120),
            "pageNumber" to word.pageNumber.coerceIn(0, 10000),
            "sourceLanguage" to word.sourceLanguage.ifBlank { "en" }.take(24),
            "targetLanguage" to word.targetLanguage.ifBlank { "bn" }.take(24),
            "highlightColor" to word.highlightColor.take(24),
            "personalNote" to word.personalNote.take(1000),
            "startWordIndex" to word.startWordIndex.coerceIn(-1, 50000),
            "endWordIndex" to word.endWordIndex.coerceIn(-1, 50000),
            "masteryLevel" to word.masteryLevel.coerceIn(0, 5),
            "reviewCount" to word.reviewCount.coerceIn(0, 10000),
            "easeFactor" to word.easeFactor.coerceIn(1.0, 5.0),
            "nextReviewAtMillis" to word.nextReviewAtMillis.coerceAtLeast(0L),
            "starred" to word.starred,
            "updatedAtMillis" to word.updatedAtMillis.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (existsRemotely) {
            docRef.update(mutableFields).await()
        } else {
            val createPayload = mutableFields + mapOf(
                "userId" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(createPayload).await()
        }
    }

    private suspend fun pushPageNoteInternal(
        uid: String,
        safeId: String,
        note: PageAiCacheEntity,
        existsRemotely: Boolean
    ) {
        val docRef = requireDb().collection("users").document(uid).collection("page_notes").document(safeId)
        val keyPoints = BoiPokaAiRepository.parseKeyPoints(note.keyPointsJson).take(10)
        val mutableFields = mapOf(
            "bookId" to note.bookId.ifBlank { "book" }.take(128),
            "pageNumber" to note.pageNumber.coerceIn(0, 10000),
            "sourceLanguage" to note.sourceLanguage.ifBlank { "auto" }.take(24),
            "targetLanguage" to note.targetLanguage.ifBlank { "bn" }.take(24),
            "tone" to normalizeTone(note.tone),
            "englishExcerpt" to note.englishExcerpt.take(8000),
            "banglaTranslation" to note.banglaTranslation.take(12000),
            "literaryNotes" to note.literaryNotes.take(3000),
            "summaryHeadline" to note.summaryHeadline.take(300),
            "summaryBangla" to note.summaryBangla.take(4000),
            "keyPoints" to keyPoints,
            "updatedAtMillis" to note.updatedAtMillis.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (existsRemotely) {
            docRef.update(mutableFields).await()
        } else {
            val createPayload = mutableFields + mapOf(
                "userId" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(createPayload).await()
        }
    }

    private suspend fun pushGlossaryInternal(
        uid: String,
        safeId: String,
        entry: GlossaryEntity,
        existsRemotely: Boolean
    ) {
        val docRef = requireDb().collection("users").document(uid).collection("glossary").document(safeId)
        val mutableFields = mapOf(
            "documentId" to entry.documentId.ifBlank { "global" }.take(128),
            "sourceTerm" to entry.sourceTerm.ifBlank { "term" }.take(120),
            "targetTerm" to entry.targetTerm.ifBlank { "translation" }.take(240),
            "sourceLanguage" to entry.sourceLanguage.ifBlank { "en" }.take(24),
            "targetLanguage" to entry.targetLanguage.ifBlank { "bn" }.take(24),
            "notes" to entry.notes.take(500),
            "approved" to entry.approved,
            "locked" to entry.locked,
            "updatedAtMillis" to entry.updatedAtMillis.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (existsRemotely) {
            docRef.update(mutableFields).await()
        } else {
            val createPayload = mutableFields + mapOf(
                "userId" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(createPayload).await()
        }
    }

    private fun CloudWordEntry.toLocalEntity(localId: String): WordEntryEntity =
        WordEntryEntity(
            id = localId,
            bookId = bookId,
            bookTitle = bookTitle,
            word = word,
            partOfSpeech = partOfSpeech,
            banglaMeaning = banglaMeaning,
            literaryNote = literaryNote,
            contextSentence = contextSentence,
            pronunciation = pronunciation,
            pageNumber = pageNumber.toInt(),
            sourceLanguage = sourceLanguage.ifBlank { "en" },
            targetLanguage = targetLanguage.ifBlank { "bn" },
            highlightColor = highlightColor.take(24),
            personalNote = personalNote.take(1000),
            startWordIndex = startWordIndex.toInt().coerceIn(-1, 50000),
            endWordIndex = endWordIndex.toInt().coerceIn(-1, 50000),
            masteryLevel = masteryLevel.toInt().coerceIn(0, 5),
            reviewCount = reviewCount.toInt().coerceAtLeast(0),
            easeFactor = easeFactor.coerceIn(1.0, 5.0),
            nextReviewAtMillis = nextReviewAtMillis,
            starred = starred,
            updatedAtMillis = updatedAtMillis,
            pendingSync = false
        )

    private fun CloudPageNote.toLocalEntity(
        existingLocal: PageAiCacheEntity?,
        overrideId: String = existingLocal?.id ?: id
    ): PageAiCacheEntity =
        PageAiCacheEntity(
            id = overrideId,
            bookId = bookId,
            pageNumber = pageNumber.toInt(),
            sourceLanguage = sourceLanguage.ifBlank { "auto" },
            targetLanguage = targetLanguage.ifBlank { "bn" },
            tone = normalizeTone(tone),
            englishExcerpt = englishExcerpt,
            banglaTranslation = banglaTranslation,
            literaryNotes = literaryNotes,
            suggestedWordsJson = existingLocal?.suggestedWordsJson ?: "[]",
            summaryHeadline = summaryHeadline,
            summaryBangla = summaryBangla,
            summaryDepth = existingLocal?.summaryDepth ?: "concise",
            summaryMood = existingLocal?.summaryMood ?: "",
            keyPointsJson = BoiPokaAiRepository.serializeKeyPoints(keyPoints),
            keyConceptsJson = existingLocal?.keyConceptsJson ?: "[]",
            englishTakeaway = existingLocal?.englishTakeaway ?: "",
            updatedAtMillis = updatedAtMillis,
            pendingSync = false
        )

    private fun CloudGlossaryEntry.toLocalEntity(localId: String): GlossaryEntity =
        GlossaryEntity(
            id = localId,
            documentId = documentId.ifBlank { "global" },
            sourceTerm = sourceTerm,
            targetTerm = targetTerm,
            sourceLanguage = sourceLanguage.ifBlank { "en" },
            targetLanguage = targetLanguage.ifBlank { "bn" },
            notes = notes,
            approved = approved,
            locked = locked,
            updatedAtMillis = updatedAtMillis,
            pendingSync = false
        )
}
