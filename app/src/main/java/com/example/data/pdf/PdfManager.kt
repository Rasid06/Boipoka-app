package com.example.data.pdf

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import com.example.data.local.BookDao
import com.example.data.local.BookEntity
import com.example.data.local.WordDao
import com.example.data.local.WordEntryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

private const val TAG = "PdfManager"

class PdfManager(private val context: Context) {

    private val _lastRenderMs = MutableStateFlow(0L)
    val lastRenderMs: StateFlow<Long> = _lastRenderMs.asStateFlow()

    private val booksDir: File
        get() = File(context.filesDir, "books").apply { if (!exists()) mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { if (!exists()) mkdirs() }

    /**
     * Renders Page 1 (index 0) of a local PDF into a lightweight WebP thumbnail cached in
     * `filesDir/covers/<bookId>_cover.webp`. Returns empty string `""` if the PDF is missing,
     * corrupt, or empty so the UI gracefully falls back to the editorial monogram card.
     */
    suspend fun renderAndCacheCoverThumbnail(
        bookId: String,
        pdfFilePath: String,
        targetWidthPx: Int = 360
    ): String = withContext(Dispatchers.IO) {
        if (pdfFilePath.isBlank()) return@withContext ""
        val pdfFile = File(pdfFilePath)
        renderCoverThumbnailFile(bookId, pdfFile, targetWidthPx)
    }

    internal fun renderCoverThumbnailFile(
        bookId: String,
        pdfFile: File,
        targetWidthPx: Int = 360
    ): String {
        if (!pdfFile.exists() || pdfFile.length() < 8L || !hasValidPdfMagicHeader(pdfFile)) {
            return ""
        }
        val safeId = bookId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(64).ifBlank { "book" }
        val coverFile = File(coversDir, "${safeId}_cover.webp")
        if (coverFile.exists() && coverFile.length() > 64L) {
            return coverFile.absolutePath
        }

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        var bitmap: Bitmap? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount > 0) {
                page = renderer.openPage(0)
                val pageW = page.width.coerceAtLeast(1)
                val pageH = page.height.coerceAtLeast(1)
                val scale = targetWidthPx.toFloat() / pageW.toFloat()
                val width = (pageW * scale).toInt().coerceIn(160, 720)
                val height = (pageH * scale).toInt().coerceIn(220, 1080)

                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.drawColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap = bmp
            }
        } catch (t: Throwable) {
            Log.w(TAG, "PdfRenderer cover render failed for $bookId; falling back to PDFBox: ${t.message}", t)
        } finally {
            try { page?.close() } catch (e: Exception) { Log.w(TAG, "Cover PdfRenderer.Page close failed: ${e.message}", e) }
            try { renderer?.close() } catch (e: Exception) { Log.w(TAG, "Cover PdfRenderer close failed: ${e.message}", e) }
            try { pfd?.close() } catch (e: Exception) { Log.w(TAG, "Cover PFD close failed: ${e.message}", e) }
        }

        if (bitmap == null) {
            bitmap = try {
                com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
                com.tom_roush.pdfbox.pdmodel.PDDocument.load(
                    pdfFile,
                    com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
                ).use { doc ->
                    if (doc.numberOfPages <= 0) null
                    else {
                        val pdPage = doc.getPage(0)
                        val mediaBox = pdPage.mediaBox
                        val pageW = (mediaBox?.width ?: 612f).coerceAtLeast(72f)
                        val scale = (targetWidthPx.toFloat() / pageW).coerceIn(0.35f, 2.0f)
                        com.tom_roush.pdfbox.rendering.PDFRenderer(doc).renderImage(0, scale)
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Graceful monogram fallback: could not render Page-1 cover for $bookId", e)
                null
            }
        }

        val finalBitmap = bitmap ?: return ""
        return try {
            FileOutputStream(coverFile).use { out ->
                @Suppress("DEPRECATION")
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                finalBitmap.compress(format, 84, out)
            }
            if (coverFile.exists() && coverFile.length() > 0L) coverFile.absolutePath else ""
        } catch (e: Exception) {
            Log.w(TAG, "Graceful monogram fallback: could not write Page-1 cover for $bookId", e)
            runCatching { coverFile.delete() }
            ""
        } finally {
            try { finalBitmap.recycle() } catch (e: Exception) { Log.w(TAG, "Cover bitmap recycle failed: ${e.message}", e) }
        }
    }

    private fun extractEpubCoverFile(bookId: String, epubFile: File): String {
        if (!epubFile.exists() || epubFile.length() < 32L) return ""
        val safeId = bookId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(64).ifBlank { "book" }
        val coverFile = File(coversDir, "${safeId}_cover.jpg")
        if (coverFile.exists() && coverFile.length() > 64L) return coverFile.absolutePath
        return EpubBookSession.extractCoverImageToFile(epubFile, coverFile)
    }

    /**
     * Backfills Page-1 cover thumbnails (PDF & EPUB) for any books already in Room whose
     * coverThumbnailPath has not been generated yet.
     */
    suspend fun ensureBookCoverThumbnails(bookDao: BookDao) = withContext(Dispatchers.IO) {
        val allBooks = bookDao.getAllBooksOnce()
        for (book in allBooks) {
            if (book.localFilePath.isBlank()) continue
            val existingCoverValid = book.coverThumbnailPath.isNotBlank() && File(book.coverThumbnailPath).exists()
            if (!existingCoverValid) {
                val localFile = File(book.localFilePath)
                val generated = if (book.localFilePath.endsWith(".epub", ignoreCase = true)) {
                    extractEpubCoverFile(book.id, localFile)
                } else {
                    renderCoverThumbnailFile(book.id, localFile)
                }
                if (generated.isNotBlank()) {
                    bookDao.updateBookCoverThumbnail(book.id, generated)
                }
            }
        }
    }

    /**
     * Imports a user-selected PDF, validates its `%PDF-` magic header, and computes
     * a deterministic SHA-256 content identity (`pdf_<32hex>`) so re-importing the same
     * document preserves bookmarks, cache, and glossary entries seamlessly.
     */
    suspend fun importPdfFromUri(uri: Uri): Result<BookEntity> = withContext(Dispatchers.IO) {
        var tempFile: File? = null
        try {
            val displayName = resolveDisplayName(uri)
                .removeSuffix(".pdf")
                .removeSuffix(".PDF")
                .removeSuffix(".epub")
                .removeSuffix(".EPUB")
                .ifBlank { "Imported Book" }
                .take(180)

            tempFile = File(booksDir, "import_${System.currentTimeMillis()}.tmp")
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        totalBytes += read
                    }
                }
            } ?: return@withContext Result.failure(IllegalStateException("Could not open selected book file."))

            val isPdf = totalBytes >= 8L && hasValidPdfMagicHeader(tempFile)
            val isEpub = !isPdf && totalBytes >= 32L && EpubBookSession.isValidEpubZip(tempFile)
            val rawName = resolveDisplayName(uri)
            val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
            val isPlainText = !isPdf && !isEpub && (
                mimeType.startsWith("text/", ignoreCase = true) ||
                rawName.endsWith(".txt", ignoreCase = true) ||
                rawName.endsWith(".md", ignoreCase = true)
            )

            if (isPlainText) {
                tempFile.delete()
                val textRes = ArticleAndTextImporter.importFromTextUri(
                    context = context,
                    uri = uri,
                    displayName = rawName,
                    booksDir = booksDir
                )
                return@withContext textRes.map { imported ->
                    buildImportedArticleEntity(imported)
                }
            }

            if (!isPdf && !isEpub) {
                tempFile.delete()
                return@withContext Result.failure(IllegalStateException("Selected file is not a valid PDF, EPUB, or TXT book."))
            }

            val sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }
            val now = System.currentTimeMillis()

            if (isEpub) {
                val bookId = "epub_${sha256Hex.take(32)}"
                val destFile = File(booksDir, "$bookId.epub")
                val existedBefore = destFile.exists()
                if (existedBefore) {
                    tempFile.delete()
                } else if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }
                val meta = EpubBookSession.inspectEpub(destFile)
                if (meta == null || meta.pageCount <= 0) {
                    if (!existedBefore) destFile.delete()
                    return@withContext Result.failure(IllegalStateException("Could not read chapters from this EPUB file."))
                }
                val epubCoverPath = extractEpubCoverFile(bookId, destFile)
                val book = BookEntity(
                    id = bookId,
                    title = meta.title.ifBlank { displayName }.take(180),
                    author = meta.author.ifBlank { "EPUB eBook" }.take(120),
                    localFilePath = destFile.absolutePath,
                    coverThumbnailPath = epubCoverPath,
                    totalPages = meta.pageCount,
                    currentPage = 0,
                    bookmarkedPagesCsv = "",
                    lastOpenedAtMillis = now,
                    updatedAtMillis = now,
                    pendingSync = true
                )
                return@withContext Result.success(book)
            }

            val bookId = "pdf_${sha256Hex.take(32)}"
            val destFile = File(booksDir, "$bookId.pdf")
            val existedBefore = destFile.exists()
            if (existedBefore) {
                tempFile.delete()
            } else if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            val pageCount = countPages(destFile)
            if (pageCount <= 0) {
                if (!existedBefore) destFile.delete()
                return@withContext Result.failure(IllegalStateException("The selected PDF has no readable pages or is encrypted."))
            }

            val coverPath = renderCoverThumbnailFile(bookId, destFile)
            val book = BookEntity(
                id = bookId,
                title = displayName,
                author = "Personal Library PDF",
                localFilePath = destFile.absolutePath,
                coverThumbnailPath = coverPath,
                totalPages = pageCount,
                currentPage = 0,
                bookmarkedPagesCsv = "",
                lastOpenedAtMillis = now,
                updatedAtMillis = now,
                pendingSync = true
            )
            Result.success(book)
        } catch (e: Exception) {
            tempFile?.delete()
            Log.e(TAG, "Failed to import PDF/EPUB", e)
            Result.failure(e)
        }
    }

    fun openEpubSession(filePath: String): EpubBookSession? {
        val file = File(filePath)
        if (!file.exists()) return null
        return EpubBookSession(file)
    }

    suspend fun importPastedTextAsBook(
        title: String,
        author: String = "BoiPoka Note",
        rawText: String
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        ArticleAndTextImporter.importFromText(
            context = context,
            title = title,
            author = author,
            rawText = rawText,
            booksDir = booksDir
        ).map { imported -> buildImportedArticleEntity(imported) }
    }

    suspend fun importWebUrlAsBook(urlString: String): Result<BookEntity> = withContext(Dispatchers.IO) {
        ArticleAndTextImporter.importFromWebUrl(
            urlString = urlString,
            booksDir = booksDir
        ).map { imported -> buildImportedArticleEntity(imported) }
    }

    private fun buildImportedArticleEntity(imported: ImportedArticleBook): BookEntity {
        val now = System.currentTimeMillis()
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(imported.epubFile).use { fis ->
            val buf = ByteArray(8192)
            var r: Int
            while (fis.read(buf).also { r = it } != -1) {
                digest.update(buf, 0, r)
            }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        val bookId = "epub_${sha.take(32)}"
        val finalFile = File(booksDir, "$bookId.epub")
        if (imported.epubFile.absolutePath != finalFile.absolutePath) {
            if (!finalFile.exists()) {
                if (!imported.epubFile.renameTo(finalFile)) {
                    imported.epubFile.copyTo(finalFile, overwrite = true)
                    imported.epubFile.delete()
                }
            } else {
                imported.epubFile.delete()
            }
        }
        return BookEntity(
            id = bookId,
            title = imported.title.take(180),
            author = imported.author.take(120),
            localFilePath = finalFile.absolutePath,
            coverThumbnailPath = "",
            totalPages = imported.pageCount.coerceAtLeast(1),
            currentPage = 0,
            bookmarkedPagesCsv = "",
            lastOpenedAtMillis = now,
            updatedAtMillis = now,
            pendingSync = true
        )
    }

    /**
     * Converts a multi-page batch of camera-captured book page bitmaps into a real PDF book
     * stored in the user's BoiPoka Library (where ML Kit On-Device OCR makes every scanned
     * word tappable and translatable automatically).
     */
    suspend fun createPdfBookFromScannedBitmaps(
        title: String,
        pages: List<Bitmap>
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("কমপক্ষে ১টি পেজ স্ক্যান করুন।"))
        }
        val safeTitle = title.trim().ifBlank { "Scanned Book" }.take(180)
        val tempFile = File(booksDir, "scan_${System.currentTimeMillis()}.tmp")
        val document = PdfDocument()
        try {
            try {
                val targetPageW = 1240
                pages.forEachIndexed { idx, bmp ->
                    val bmpW = bmp.width.coerceAtLeast(1)
                    val bmpH = bmp.height.coerceAtLeast(1)
                    val targetPageH = ((targetPageW.toFloat() / bmpW.toFloat()) * bmpH).toInt().coerceIn(800, 2200)
                    val pageInfo = PdfDocument.PageInfo.Builder(targetPageW, targetPageH, idx + 1).create()
                    val page = document.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    val dstRect = android.graphics.Rect(0, 0, targetPageW, targetPageH)
                    canvas.drawBitmap(bmp, null, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))
                    document.finishPage(page)
                }
                FileOutputStream(tempFile).use { out ->
                    document.writeTo(out)
                }
            } finally {
                runCatching { document.close() }
            }

            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(tempFile).use { fis ->
                val buf = ByteArray(16 * 1024)
                var r: Int
                while (fis.read(buf).also { r = it } != -1) {
                    digest.update(buf, 0, r)
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val bookId = "pdf_${sha.take(32)}"
            val destFile = File(booksDir, "$bookId.pdf")
            if (destFile.exists()) {
                tempFile.delete()
            } else if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            val coverPath = renderCoverThumbnailFile(bookId, destFile)
            val now = System.currentTimeMillis()
            Result.success(
                BookEntity(
                    id = bookId,
                    title = safeTitle,
                    author = "Camera Scan (${pages.size} pages)",
                    localFilePath = destFile.absolutePath,
                    coverThumbnailPath = coverPath,
                    totalPages = pages.size,
                    currentPage = 0,
                    bookmarkedPagesCsv = "",
                    shelfName = "Scanned",
                    lastOpenedAtMillis = now,
                    updatedAtMillis = now,
                    pendingSync = true
                )
            )
        } catch (e: Exception) {
            runCatching { document.close() }
            runCatching { tempFile.delete() }
            Log.e(TAG, "Failed to create PDF book from scanned bitmaps", e)
            Result.failure(e)
        }
    }

    /**
     * Copies a generated Bangla PDF file into BoiPoka's internal library directory, computes
     * its SHA-256 identity, renders a Page-1 cover thumbnail, and returns a ready BookEntity.
     */
    suspend fun importGeneratedPdfIntoLibrary(
        sourcePdfFile: File,
        title: String,
        author: String = "BoiPoka Bangla PDF",
        shelfName: String = "Bangla PDF"
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        if (!sourcePdfFile.exists() || sourcePdfFile.length() < 64L || !hasValidPdfMagicHeader(sourcePdfFile)) {
            return@withContext Result.failure(IllegalStateException("তৈরি করা PDF ফাইলটি সঠিক নয়।"))
        }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(sourcePdfFile).use { fis ->
                val buf = ByteArray(16 * 1024)
                var r: Int
                while (fis.read(buf).also { r = it } != -1) {
                    digest.update(buf, 0, r)
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val bookId = "pdf_${sha.take(32)}"
            val destFile = File(booksDir, "$bookId.pdf")
            if (sourcePdfFile.absolutePath != destFile.absolutePath) {
                sourcePdfFile.copyTo(destFile, overwrite = true)
            }
            val pageCount = countPages(destFile).coerceAtLeast(1)
            val coverPath = renderCoverThumbnailFile(bookId, destFile)
            val now = System.currentTimeMillis()
            Result.success(
                BookEntity(
                    id = bookId,
                    title = title.trim().ifBlank { "বাংলা PDF বই" }.take(180),
                    author = author.take(120),
                    localFilePath = destFile.absolutePath,
                    coverThumbnailPath = coverPath,
                    totalPages = pageCount,
                    currentPage = 0,
                    bookmarkedPagesCsv = "",
                    shelfName = shelfName,
                    lastOpenedAtMillis = now,
                    updatedAtMillis = now,
                    pendingSync = true
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import generated Bangla PDF into library", e)
            Result.failure(e)
        }
    }

    suspend fun renderPageBitmap(
        filePath: String,
        pageIndex: Int,
        targetWidthPx: Int = 1080
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists()) return@withContext null

        val startMs = System.currentTimeMillis()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount == 0) return@withContext null
            val safeIndex = pageIndex.coerceIn(0, renderer.pageCount - 1)
            page = renderer.openPage(safeIndex)

            val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
            val width = (page.width * scale).toInt().coerceIn(320, 1800)
            val height = (page.height * scale).toInt().coerceIn(320, 2600)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            _lastRenderMs.value = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            bitmap
        } catch (e: Exception) {
            Log.e(TAG, "Failed to render PDF page $pageIndex", e)
            null
        } finally {
            try { page?.close() } catch (e: Exception) { Log.w(TAG, "Render PdfRenderer.Page close failed: ${e.message}", e) }
            try { renderer?.close() } catch (e: Exception) { Log.w(TAG, "Render PdfRenderer close failed: ${e.message}", e) }
            try { pfd?.close() } catch (e: Exception) { Log.w(TAG, "Render PFD close failed: ${e.message}", e) }
        }
    }

    fun openBookSession(filePath: String): PdfBookSession? {
        if (filePath.isBlank()) return null
        val file = File(filePath)
        if (!file.exists()) return null
        return PdfBookSession(context, file)
    }

    fun recordRenderTime(ms: Long) {
        _lastRenderMs.value = ms.coerceAtLeast(1L)
    }

    fun deleteLocalPdf(filePath: String, coverPath: String = "") {
        if (filePath.isNotBlank()) {
            try {
                val file = File(filePath)
                if (file.exists() && file.parentFile?.absolutePath == booksDir.absolutePath) {
                    file.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete local PDF file", e)
            }
        }
        if (coverPath.isNotBlank()) {
            try {
                val cFile = File(coverPath)
                if (cFile.exists() && cFile.parentFile?.absolutePath == coversDir.absolutePath) {
                    cFile.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete local cover thumbnail", e)
            }
        }
    }

    private data class BundledAssetBook(
        val assetName: String,
        val downloadFileName: String,
        val title: String,
        val author: String
    )

    private val bundledAssetBooks = listOf(
        BundledAssetBook(
            assetName = "a_thousand_splendid_suns.pdf",
            downloadFileName = "A_Thousand_Splendid_Suns.pdf",
            title = "A Thousand Splendid Suns",
            author = "Khaled Hosseini"
        )
    )

    /**
     * Imports any bundled PDF assets into the app's internal Room library (once per asset)
     * and exports a copy to the device's Downloads folder on Android 10+ so it is immediately
     * available both inside BoiPoka and via the system file picker.
     */
    suspend fun ensureBundledLibraryBooks(bookDao: BookDao) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("boipoka_bundled_assets_v1", Context.MODE_PRIVATE)
        for (entry in bundledAssetBooks) {
            val seedKey = "seeded_${entry.assetName}"
            if (prefs.getBoolean(seedKey, false)) continue

            var tempFile: File? = null
            try {
                tempFile = File(booksDir, "asset_${System.currentTimeMillis()}.tmp")
                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L

                context.assets.open(entry.assetName).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            totalBytes += read
                        }
                    }
                }

                if (totalBytes < 8L || !hasValidPdfMagicHeader(tempFile)) {
                    tempFile.delete()
                    continue
                }

                val sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }
                val bookId = "pdf_${sha256Hex.take(32)}"
                val destFile = File(booksDir, "$bookId.pdf")
                if (destFile.exists()) {
                    tempFile.delete()
                } else if (!tempFile.renameTo(destFile)) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                }

                val pageCount = countPages(destFile)
                if (pageCount <= 0) {
                    destFile.delete()
                    continue
                }

                val coverPath = renderCoverThumbnailFile(bookId, destFile)
                val now = System.currentTimeMillis() + 1000L
                val existing = bookDao.getBookById(bookId)
                val bookEntity = if (existing != null) {
                    existing.copy(
                        localFilePath = destFile.absolutePath,
                        coverThumbnailPath = coverPath.ifBlank { existing.coverThumbnailPath },
                        totalPages = pageCount,
                        lastOpenedAtMillis = now,
                        updatedAtMillis = now,
                        pendingSync = true
                    )
                } else {
                    BookEntity(
                        id = bookId,
                        title = entry.title,
                        author = entry.author,
                        localFilePath = destFile.absolutePath,
                        coverThumbnailPath = coverPath,
                        totalPages = pageCount,
                        currentPage = 0,
                        bookmarkedPagesCsv = "",
                        lastOpenedAtMillis = now,
                        updatedAtMillis = now,
                        pendingSync = true
                    )
                }
                bookDao.upsertBook(bookEntity)

                runCatching { copyPdfToPublicDownloads(destFile, entry.downloadFileName) }
                prefs.edit().putBoolean(seedKey, true).apply()
            } catch (e: Exception) {
                tempFile?.delete()
                Log.w(TAG, "Skipping bundled asset ${entry.assetName}", e)
            }
        }
    }

    private fun copyPdfToPublicDownloads(sourceFile: File, displayName: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.contentResolver
        val downloadsUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        // Avoid creating duplicate copies if already present in Downloads
        val alreadyExists = resolver.query(
            downloadsUri,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf(displayName),
            null
        )?.use { cursor -> cursor.moveToFirst() } == true
        if (alreadyExists) return

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(downloadsUri, values) ?: return
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
        } catch (e: Exception) {
            resolver.delete(itemUri, null, null)
            throw e
        }
    }

    /**
     * Generates the authentic 3-page BoiPoka Studio v9 Literary Sample Book and seeds
     * the 6 curated literary starter flashcards when the local database is empty.
     */
    suspend fun ensureStarterBookIfEmpty(bookDao: BookDao, wordDao: WordDao) = withContext(Dispatchers.IO) {
        if (bookDao.countBooks() > 0) return@withContext

        val starterId = "boipoka_sample_v9"
        val starterFile = File(booksDir, "$starterId.pdf")
        if (!starterFile.exists()) {
            generateBoiPokaSamplePdf(starterFile)
        }

        val coverPath = renderCoverThumbnailFile(starterId, starterFile)
        val now = System.currentTimeMillis()
        val starterBook = BookEntity(
            id = starterId,
            title = "BoiPoka Literary Sample Book",
            author = "BoiPoka Studio v14 Edition",
            localFilePath = starterFile.absolutePath,
            coverThumbnailPath = coverPath,
            totalPages = 3,
            currentPage = 0,
            bookmarkedPagesCsv = "0",
            lastOpenedAtMillis = now,
            updatedAtMillis = now,
            pendingSync = true
        )
        bookDao.upsertBook(starterBook)

        if (wordDao.getAllWordsOnce().isEmpty()) {
            val starterWords = listOf(
                WordEntryEntity(
                    id = "word_v9_ephemeral",
                    bookId = starterId,
                    bookTitle = starterBook.title,
                    word = "ephemeral",
                    partOfSpeech = "adjective",
                    banglaMeaning = "ক্ষণস্থায়ী, ক্ষণভঙ্গুর",
                    literaryNote = "যে সৌন্দর্য বা অনুভূতি খুব অল্প সময় স্থায়ী হয় কিন্তু মনে গভীর ছাপ রেখে যায়।",
                    contextSentence = "The monsoon dusk painted ephemeral shades of amber across the Padma.",
                    pronunciation = "ih-FEM-er-uhl",
                    pageNumber = 1,
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    masteryLevel = 0,
                    reviewCount = 0,
                    easeFactor = 2.5,
                    nextReviewAtMillis = now - 60_000L,
                    starred = true,
                    updatedAtMillis = now,
                    pendingSync = true
                ),
                WordEntryEntity(
                    id = "word_v9_poignant",
                    bookId = starterId,
                    bookTitle = starterBook.title,
                    word = "poignant",
                    partOfSpeech = "adjective",
                    banglaMeaning = "মর্মস্পর্শী, হৃদয়বিদারক",
                    literaryNote = "কোমল বেদনা ও গভীর স্মৃতিকাতরতায় মন ছুঁয়ে যাওয়া অনুভূতি।",
                    contextSentence = "The boatman's distant song carried a poignant nostalgia through the rain.",
                    pronunciation = "POIN-yuhnt",
                    pageNumber = 1,
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    masteryLevel = 1,
                    reviewCount = 1,
                    easeFactor = 2.5,
                    nextReviewAtMillis = now - 60_000L,
                    starred = true,
                    updatedAtMillis = now - 1000L,
                    pendingSync = true
                ),
                WordEntryEntity(
                    id = "word_v9_equanimity",
                    bookId = starterId,
                    bookTitle = starterBook.title,
                    word = "equanimity",
                    partOfSpeech = "noun",
                    banglaMeaning = "মনের স্থিরতা, প্রশান্তি, সমচিত্ততা",
                    literaryNote = "উৎকণ্ঠা বা ব্যস্ততার মাঝেও মানসিক ভারসাম্য ও ধৈর্য ধরে রাখার ক্ষমতা।",
                    contextSentence = "Deep reading restores equanimity to a restless modern mind.",
                    pronunciation = "ee-kwuh-NIM-ih-tee",
                    pageNumber = 2,
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    masteryLevel = 0,
                    reviewCount = 0,
                    easeFactor = 2.5,
                    nextReviewAtMillis = now - 60_000L,
                    starred = false,
                    updatedAtMillis = now - 2000L,
                    pendingSync = true
                ),
                WordEntryEntity(
                    id = "word_v9_harbinger",
                    bookId = starterId,
                    bookTitle = starterBook.title,
                    word = "harbinger",
                    partOfSpeech = "noun",
                    banglaMeaning = "অগ্রদূত, পূর্বাভাসবাহী",
                    literaryNote = "আসন্ন কোনো পরিবর্তন বা ঋতুর প্রথম বার্তাবাহক।",
                    contextSentence = "Cool river winds became the silent harbinger of the July monsoon.",
                    pronunciation = "HAR-bin-jer",
                    pageNumber = 1,
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    masteryLevel = 1,
                    reviewCount = 1,
                    easeFactor = 2.5,
                    nextReviewAtMillis = now - 60_000L,
                    starred = false,
                    updatedAtMillis = now - 3000L,
                    pendingSync = true
                ),
                WordEntryEntity(
                    id = "word_v9_sagacious",
                    bookId = starterId,
                    bookTitle = starterBook.title,
                    word = "sagacious",
                    partOfSpeech = "adjective",
                    banglaMeaning = "বিচক্ষণ, প্রজ্ঞাবান, দূরদর্শী",
                    literaryNote = "গভীর উপলব্ধি ও সূক্ষ্ম বিচারবুদ্ধিসম্পন্ন।",
                    contextSentence = "A sagacious reader listens not only to words, but to the pauses between them.",
                    pronunciation = "suh-GAY-shuhs",
                    pageNumber = 2,
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    masteryLevel = 0,
                    reviewCount = 0,
                    easeFactor = 2.5,
                    nextReviewAtMillis = now - 60_000L,
                    starred = false,
                    updatedAtMillis = now - 4000L,
                    pendingSync = true
                ),
                WordEntryEntity(
                    id = "word_v9_resilience",
                    bookId = starterId,
                    bookTitle = starterBook.title,
                    word = "resilience",
                    partOfSpeech = "noun",
                    banglaMeaning = "সহনশীলতা, ঘুরে দাঁড়ানোর ক্ষমতা",
                    literaryNote = "প্রতিকূলতা পেরিয়ে নতুন শক্তি নিয়ে ফিরে আসার মানসিক দৃঢ়তা।",
                    contextSentence = "Every classic book is a quiet monument to human resilience and curiosity.",
                    pronunciation = "rih-ZIL-yuhns",
                    pageNumber = 2,
                    sourceLanguage = "en",
                    targetLanguage = "bn",
                    masteryLevel = 1,
                    reviewCount = 1,
                    easeFactor = 2.5,
                    nextReviewAtMillis = now - 60_000L,
                    starred = true,
                    updatedAtMillis = now - 5000L,
                    pendingSync = true
                )
            )
            wordDao.upsertWords(starterWords)
        }
    }

    private fun generateBoiPokaSamplePdf(targetFile: File) {
        val pages = listOf(
            Triple(
                "DEDICATION",
                "To Haris & Farah",
                "For every quiet evening spent turning pages together, questioning unfamiliar words, and discovering whole worlds hidden inside a single sentence.\n\nMay curiosity always remain your compass, and may every language you encounter become a bridge rather than a wall.\n\nWelcome to BoiPoka Studio v13 — a sanctuary built for deep reading across 24 languages, context-aware literary translation, single-page insight, and enduring vocabulary mastery.\n\nTry translating this page, extracting key vocabulary, listening to Bangla narration, or switching between 24 global languages right from the Studio bar below."
            ),
            Triple(
                "CHAPTER ONE",
                "The Monsoon Over Padma",
                "By late afternoon, slate-blue clouds gathered along the eastern bend of the Padma, a silent harbinger of the July monsoon. Cool river winds swept through the veranda where lanterns swayed gently against the twilight.\n\nOut on the darkening water, a lone country boat glided toward the opposite bank. The boatman's distant song carried a poignant nostalgia through the rain, mingling with the scent of wet alluvial earth and blooming kadam flowers.\n\nFor a brief, luminous moment, the monsoon dusk painted ephemeral shades of amber across the swollen tide. Those who watched from the brick ghat knew that rivers remember far more than cities ever care to write down—every departure, every whispered vow, and every unhurried return."
            ),
            Triple(
                "CHAPTER TWO",
                "The Art of Deep Reading in a Restless Age",
                "In an era ruled by hurried headlines and fragmented notifications, sitting down with a demanding book has become an act of quiet rebellion. Deep reading restores equanimity to a restless modern mind.\n\nA sagacious reader listens not only to explicit arguments, but to the pauses, metaphors, and cultural echoes nestled between paragraphs. When a difficult passage slows us down, it is rarely an obstacle; it is an invitation to linger and inhabit another sensibility.\n\nEvery classic book is a quiet monument to human resilience and curiosity. Whether read in English, Bangla, Arabic, Japanese, or Spanish, great literature rewards patience—turning fleeting encounters with unfamiliar words into lifelong companions of thought."
            )
        )

        val document = PdfDocument()
        try {
            val pageWidth = 595
            val pageHeight = 842

            val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(13, 92, 99)
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                letterSpacing = 0.14f
            }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(26, 30, 36)
                textSize = 23f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(200, 75, 49)
                strokeWidth = 2.2f
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(34, 38, 44)
                textSize = 14.5f
                typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(120, 118, 112)
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }

            pages.forEachIndexed { index, (eyebrow, title, body) ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = document.startPage(pageInfo)
                val canvas = page.canvas

                canvas.drawColor(Color.rgb(252, 249, 243))
                canvas.drawText("BOIPOKA STUDIO v13  •  $eyebrow", 56f, 66f, eyebrowPaint)
                canvas.drawText(title, 56f, 114f, titlePaint)
                canvas.drawLine(56f, 132f, 190f, 132f, rulePaint)

                val contentWidth = pageWidth - 112
                val staticLayout = StaticLayout.Builder
                    .obtain(body, 0, body.length, bodyPaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(8f, 1.28f)
                    .build()

                canvas.save()
                canvas.translate(56f, 166f)
                staticLayout.draw(canvas)
                canvas.restore()

                canvas.drawText("Page ${index + 1} of ${pages.size}", pageWidth / 2f - 28f, pageHeight - 44f, footerPaint)
                document.finishPage(page)
            }

            FileOutputStream(targetFile).use { out ->
                document.writeTo(out)
            }
        } finally {
            runCatching { document.close() }
        }
    }

    private fun hasValidPdfMagicHeader(file: File): Boolean {
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(1024)
                val read = fis.read(header)
                if (read <= 0) return false
                val text = String(header, 0, read, Charsets.ISO_8859_1)
                text.contains("%PDF-")
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun countPages(file: File): Int {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            renderer.pageCount
        } catch (e: Exception) {
            Log.e(TAG, "Error inspecting PDF", e)
            0
        } finally {
            try { renderer?.close() } catch (e: Exception) { Log.w(TAG, "countPages PdfRenderer close failed: ${e.message}", e) }
            try { pfd?.close() } catch (e: Exception) { Log.w(TAG, "countPages PFD close failed: ${e.message}", e) }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            } ?: uri.lastPathSegment.orEmpty()
        } catch (_: Exception) {
            uri.lastPathSegment.orEmpty()
        }
    }

    /**
     * Measures real on-disk storage consumption for Books, Database, Covers, and Temporary Cache.
     */
    suspend fun computeStorageBreakdown(ttsAudioCacheBytes: Long): StorageBreakdown = withContext(Dispatchers.IO) {
        fun dirBytes(dir: File?): Long {
            if (dir == null || !dir.exists()) return 0L
            return runCatching {
                dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }.getOrDefault(0L)
        }
        val booksBytes = dirBytes(booksDir)
        val dbDir = context.getDatabasePath("boipoka_studio_v9.db").parentFile
        val dbBytes = dirBytes(dbDir)
        val totalCacheDirBytes = dirBytes(context.cacheDir)
        val tempCacheBytes = (totalCacheDirBytes - ttsAudioCacheBytes).coerceAtLeast(0L)
        val totalAppBytes = booksBytes + dbBytes + totalCacheDirBytes
        StorageBreakdown(
            booksBytes = booksBytes,
            databaseBytes = dbBytes,
            ttsAudioCacheBytes = ttsAudioCacheBytes,
            tempCacheBytes = tempCacheBytes,
            totalAppBytes = totalAppBytes
        )
    }

    /**
     * Clears non-essential temporary files from cacheDir without ever touching user books,
     * bookmarks, highlights, notes, or the Room database.
     */
    suspend fun clearTemporaryCacheFiles(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        runCatching {
            context.cacheDir.listFiles()?.forEach { entry ->
                if (entry.name == "human_tts_cache") return@forEach
                freed += deleteRecursivelyCountingBytes(entry)
            }
        }
        freed
    }

    private fun deleteRecursivelyCountingBytes(file: File): Long {
        var total = 0L
        if (file.isDirectory) {
            file.listFiles()?.forEach { child ->
                total += deleteRecursivelyCountingBytes(child)
            }
        } else {
            total += file.length()
        }
        file.delete()
        return total
    }
}

data class StorageBreakdown(
    val booksBytes: Long = 0L,
    val databaseBytes: Long = 0L,
    val ttsAudioCacheBytes: Long = 0L,
    val tempCacheBytes: Long = 0L,
    val totalAppBytes: Long = 0L
) {
    val totalCacheBytes: Long get() = ttsAudioCacheBytes + tempCacheBytes
}

