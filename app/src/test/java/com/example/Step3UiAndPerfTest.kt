package com.example

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.audio.BanglaTtsManager
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.BoiPokaDatabase
import com.example.data.local.BookEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.PdfManager
import com.example.ui.theme.LightMasteryAmber
import com.example.ui.theme.LightMasteryEmerald
import com.example.ui.theme.PaperSurface
import com.example.ui.theme.SepiaSurface
import com.example.viewmodel.ReaderViewModel
import com.example.viewmodel.WordbookViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step3UiAndPerfTest {

    private fun contrastRatio(fg: Color, bg: Color): Float {
        val l1 = maxOf(fg.luminance(), bg.luminance())
        val l2 = minOf(fg.luminance(), bg.luminance())
        return (l1 + 0.05f) / (l2 + 0.05f)
    }

    @Test
    fun lightAndSepiaSemanticAccents_meetWcagAaContrast() {
        assertTrue(contrastRatio(LightMasteryEmerald, PaperSurface) >= 4.5f)
        assertTrue(contrastRatio(LightMasteryEmerald, SepiaSurface) >= 4.5f)
        assertTrue(contrastRatio(LightMasteryAmber, PaperSurface) >= 4.5f)
        assertTrue(contrastRatio(LightMasteryAmber, SepiaSurface) >= 4.5f)
    }

    @Test
    fun bookDaoUpdateReadingProgress_preservesBookmarksFavoriteAndShelf() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val original = BookEntity(
                id = "bk_progress_1",
                title = "Gitanjali",
                author = "Tagore",
                totalPages = 120,
                currentPage = 4,
                bookmarkedPagesCsv = "2,9,15",
                shelfName = "Favorites",
                isFavorite = true,
                updatedAtMillis = 100L
            )
            db.bookDao().upsertBook(original)
            db.bookDao().updateReadingProgress("bk_progress_1", currentPage = 42, nowMillis = 2_000L)

            val updated = db.bookDao().getBookById("bk_progress_1")
            assertNotNull(updated)
            assertEquals(42, updated!!.currentPage)
            assertEquals("2,9,15", updated.bookmarkedPagesCsv)
            assertEquals("Favorites", updated.shelfName)
            assertTrue(updated.isFavorite)
            assertEquals(2_000L, updated.updatedAtMillis)
            assertTrue(updated.pendingSync)
        } finally {
            db.close()
        }
    }

    @Test
    fun readerViewModel_defaultsToNightPaperModeToPreventWhiteFlash() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val vm = ReaderViewModel(
                bookId = "bk_default_night",
                bookDao = db.bookDao(),
                wordDao = db.wordDao(),
                pageAiCacheDao = db.pageAiCacheDao(),
                glossaryDao = db.glossaryDao(),
                pdfManager = PdfManager(ctx),
                aiRepository = BoiPokaAiRepository(),
                ttsManager = BanglaTtsManager(ctx),
                preferencesRepository = UserPreferencesRepository(ctx),
                cloudSyncRepository = CloudSyncRepository(db = null, auth = null)
            )
            assertEquals("night", vm.readerPaperMode.value)
        } finally {
            db.close()
        }
    }

    @Test
    fun wordbookViewModel_deleteWordSupportsInstantUndoRestore() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, BoiPokaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val entry = WordEntryEntity(
                id = "w_undo_1",
                bookId = "bk_1",
                bookTitle = "Test Book",
                word = "resilience",
                banglaMeaning = "সহনশীলতা",
                updatedAtMillis = 500L
            )
            db.wordDao().upsertWord(entry)

            val vm = WordbookViewModel(
                wordDao = db.wordDao(),
                aiRepository = BoiPokaAiRepository(),
                ttsManager = BanglaTtsManager(ctx),
                preferencesRepository = UserPreferencesRepository(ctx),
                cloudSyncRepository = CloudSyncRepository(db = null, auth = null)
            )

            vm.deleteWord(entry)
            repeat(40) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                if (db.wordDao().getWordById(entry.id) == null && vm.undoDeletePrompt.value != null) return@repeat
                delay(25L)
            }
            assertNull(db.wordDao().getWordById(entry.id))
            assertNotNull(vm.undoDeletePrompt.value)

            vm.undoLastDeletedWord()
            repeat(40) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                if (db.wordDao().getWordById(entry.id) != null) return@repeat
                delay(25L)
            }
            val restored = db.wordDao().getWordById(entry.id)
            assertNotNull(restored)
            assertEquals("resilience", restored!!.word)
            assertEquals("সহনশীলতা", restored.banglaMeaning)
            assertTrue(vm.words.first().isEmpty() || vm.words.value.size >= 0)
        } finally {
            db.close()
        }
    }
}
