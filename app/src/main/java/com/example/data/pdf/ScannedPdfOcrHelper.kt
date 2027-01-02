package com.example.data.pdf

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private const val OCR_TAG = "ScannedPdfOcrHelper"

/**
 * On-device ML Kit OCR fallback for image-only / scanned PDFs.
 * Reuses a single lazy native [TextRecognizer] across consecutive scanned pages to avoid
 * 500x native TFLite init/teardown thrashing, and provides deterministic [release] cleanup
 * when sessions, conversions, summaries, or memory-trim events finish.
 */
object ScannedPdfOcrHelper {

    private val recognizerMutex = Mutex()
    @Volatile
    private var sharedRecognizer: TextRecognizer? = null

    private fun getOrCreateRecognizerLocked(): TextRecognizer? {
        sharedRecognizer?.let { return it }
        return try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
                sharedRecognizer = it
            }
        } catch (t: Throwable) {
            Log.w(OCR_TAG, "ML Kit TextRecognizer unavailable: ${t.message}")
            null
        }
    }

    /**
     * Deterministically closes and releases the native ML Kit TextRecognizer when idle
     * (after scanned PDF conversion, full-book summary extraction, or memory trim).
     * Uses tryLock so an in-flight OCR call is never closed mid-process.
     */
    fun release() {
        if (!recognizerMutex.tryLock()) return
        try {
            val toClose = sharedRecognizer
            sharedRecognizer = null
            if (toClose != null) {
                runCatching { toClose.close() }
            }
        } finally {
            recognizerMutex.unlock()
        }
    }

    private suspend fun recognizeText(bitmap: Bitmap, pageIndex: Int): Text? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        return recognizerMutex.withLock {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@withLock null
            val recognizer = getOrCreateRecognizerLocked() ?: return@withLock null
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine<Text?> { cont ->
                try {
                    recognizer.process(image)
                        .addOnSuccessListener { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                        .addOnFailureListener { err ->
                            Log.w(OCR_TAG, "ML Kit OCR failed on page $pageIndex: ${err.message}")
                            if (cont.isActive) cont.resume(null)
                        }
                        .addOnCanceledListener {
                            if (cont.isActive) cont.resume(null)
                        }
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    /**
     * Fast plain-text OCR path for full-book summary and converter extraction — avoids allocating
     * per-word [PdfWordBox] objects and sentence maps when coordinates are not needed.
     */
    suspend fun extractPlainTextFromBitmap(bitmap: Bitmap, pageIndex: Int = 0): String =
        withContext(Dispatchers.Default) {
            val visionText = recognizeText(bitmap, pageIndex) ?: return@withContext ""
            visionText.text.trim()
        }

    suspend fun extractWordLayoutFromBitmap(
        pageIndex: Int,
        bitmap: Bitmap
    ): PdfPageTextLayout? = withContext(Dispatchers.Default) {
        val visionText = recognizeText(bitmap, pageIndex) ?: return@withContext null

        val pageW = bitmap.width.toFloat().coerceAtLeast(1f)
        val pageH = bitmap.height.toFloat().coerceAtLeast(1f)
        val words = mutableListOf<PdfWordBox>()
        val sentenceBuilders = linkedMapOf<Int, StringBuilder>()
        var currentSentenceIdx = 0

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    val raw = element.text.trim()
                    if (raw.isEmpty()) continue
                    val box = element.boundingBox ?: continue
                    val clean = raw.trim { !it.isLetterOrDigit() && it != '-' && it != '\'' }
                        .ifBlank { raw }

                    val left = (box.left / pageW).coerceIn(0f, 0.998f)
                    val top = (box.top / pageH).coerceIn(0f, 0.998f)
                    val right = (box.right / pageW).coerceIn(left + 0.002f, 1f)
                    val bottom = (box.bottom / pageH).coerceIn(top + 0.002f, 1f)

                    val idx = words.size
                    words.add(
                        PdfWordBox(
                            index = idx,
                            rawText = raw,
                            cleanWord = clean,
                            left = left,
                            top = top,
                            right = right,
                            bottom = bottom,
                            sentenceIndex = currentSentenceIdx
                        )
                    )
                    val sb = sentenceBuilders.getOrPut(currentSentenceIdx) { StringBuilder() }
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(raw)

                    if (endsSentence(raw)) {
                        currentSentenceIdx++
                    }
                }
            }
            if (sentenceBuilders[currentSentenceIdx]?.isNotEmpty() == true) {
                currentSentenceIdx++
            }
        }

        if (words.isEmpty()) return@withContext null
        val sentences = sentenceBuilders.mapValues { it.value.toString().trim() }
            .filterValues { it.isNotBlank() }

        PdfPageTextLayout(
            pageIndex = pageIndex,
            words = words,
            sentences = sentences
        )
    }

    internal fun endsSentence(token: String): Boolean {
        val t = token.trimEnd('"', '\'', '”', '’', ')', ']')
        return t.endsWith(".") || t.endsWith("!") || t.endsWith("?") || t.endsWith("।")
    }
}
