package com.example.data.pdf

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private const val OCR_TAG = "ScannedPdfOcrHelper"

/**
 * On-device ML Kit OCR fallback for image-only / scanned PDFs.
 * Converts detected visual text blocks, lines, and elements into normalized PdfWordBox coordinates
 * so tap-to-select word, sentence selection, and drag highlighting work seamlessly on scanned PDFs.
 */
object ScannedPdfOcrHelper {

    suspend fun extractWordLayoutFromBitmap(
        pageIndex: Int,
        bitmap: Bitmap
    ): PdfPageTextLayout? = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@withContext null
        val recognizer = try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } catch (t: Throwable) {
            Log.w(OCR_TAG, "ML Kit TextRecognizer unavailable: ${t.message}")
            return@withContext null
        }

        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val visionText = suspendCancellableCoroutine<com.google.mlkit.vision.text.Text?> { cont ->
                try {
                    recognizer.process(image)
                        .addOnSuccessListener { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                        .addOnFailureListener { err ->
                            Log.w(OCR_TAG, "ML Kit OCR failed on page $pageIndex: ${err.message}")
                            if (cont.isActive) cont.resume(null)
                        }
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resume(null)
                }
            } ?: return@withContext null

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

                        val left = (box.left / pageW).coerceIn(0f, 1f)
                        val top = (box.top / pageH).coerceIn(0f, 1f)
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
        } finally {
            runCatching { recognizer.close() }
        }
    }

    internal fun endsSentence(token: String): Boolean {
        val t = token.trimEnd('"', '\'', '”', '’', ')', ']')
        return t.endsWith(".") || t.endsWith("!") || t.endsWith("?") || t.endsWith("।")
    }
}
