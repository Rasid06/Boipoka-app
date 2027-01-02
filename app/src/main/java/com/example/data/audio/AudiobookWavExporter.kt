package com.example.data.audio

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.language.LanguageRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

data class AudiobookExportResult(
    val file: File,
    val sentenceCount: Int,
    val durationSeconds: Int
)

/**
 * Exports a page's Read-Along AI narration into a single studio-mastered offline WAV file
 * (24 kHz 16-bit mono PCM) that users can keep, replay offline, or share via Android Share Sheet.
 */
object AudiobookWavExporter {

    internal fun extractWavPcmPayload(bytes: ByteArray): ByteArray {
        val isRiffWav = bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
        if (!isRiffWav) return bytes

        var offset = 12
        while (offset + 8 <= bytes.size) {
            val isData = bytes[offset] == 'd'.code.toByte() &&
                bytes[offset + 1] == 'a'.code.toByte() &&
                bytes[offset + 2] == 't'.code.toByte() &&
                bytes[offset + 3] == 'a'.code.toByte()
            val chunkSize = ((bytes[offset + 4].toInt() and 0xFF)) or
                ((bytes[offset + 5].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 6].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 7].toInt() and 0xFF) shl 24)
            val dataStart = offset + 8
            if (isData) {
                val safeLen = if (chunkSize > 0 && dataStart + chunkSize <= bytes.size) {
                    chunkSize
                } else {
                    (bytes.size - dataStart).coerceAtLeast(0)
                }
                return bytes.copyOfRange(dataStart, dataStart + safeLen)
            }
            if (chunkSize < 0) break
            // RIFF subchunks are word-aligned (padded to even byte boundary)
            val paddedSize = chunkSize + (chunkSize and 1)
            val nextOffset = dataStart.toLong() + paddedSize.toLong()
            if (nextOffset <= offset || nextOffset > bytes.size) break
            offset = nextOffset.toInt()
        }
        return if (bytes.size > 44) bytes.copyOfRange(44, bytes.size) else ByteArray(0)
    }

    suspend fun exportPageToWav(
        context: Context,
        aiRepository: BoiPokaAiRepository,
        bookTitle: String,
        pageNumberOneBased: Int,
        sentences: List<String>,
        languageTag: String = "bn",
        voicePersona: String,
        useLiteQuality: Boolean,
        narrationStyle: String,
        banglaAccent: String,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<AudiobookExportResult> = withContext(Dispatchers.IO) {
        val cleanSentences = sentences.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanSentences.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("অডিও এক্সপোর্ট করার মতো কোনো বাক্য পাওয়া যায়নি।"))
        }

        val combinedPcm = ByteArrayOutputStream()
        var targetSampleRate: Int? = null
        var synthesized = 0

        for ((idx, sentence) in cleanSentences.withIndex()) {
            currentCoroutineContext().ensureActive()
            onProgress(idx, cleanSentences.size)
            val res = aiRepository.synthesizeHumanSpeech(
                text = sentence,
                languageCode = languageTag,
                voicePersona = voicePersona,
                preferLiteModel = useLiteQuality,
                narrationStyle = narrationStyle,
                banglaAccent = banglaAccent
            )
            val audio = res.getOrNull()
            if (audio != null && audio.bytes.size >= 4) {
                val rawPcm = extractWavPcmPayload(audio.bytes)
                if (rawPcm.size >= 4) {
                    val rate = targetSampleRate ?: BanglaTtsManager.parseSampleRateFromMime(audio.mimeType).also {
                        targetSampleRate = it
                    }
                    val mastered = BanglaTtsManager.masterAudiobookPcm(
                        pcmData = rawPcm,
                        sampleRate = rate,
                        tailPauseMs = 160
                    )
                    combinedPcm.write(mastered)
                    synthesized++
                }
            }
        }
        onProgress(cleanSentences.size, cleanSentences.size)

        val pcmAll = combinedPcm.toByteArray()
        val finalSampleRate = targetSampleRate ?: 24000
        if (pcmAll.isEmpty() || synthesized == 0) {
            return@withContext Result.failure(IllegalStateException("AI অডিও তৈরি করা যায়নি। ইন্টারনেট সংযোগ পরীক্ষা করুন।"))
        }

        val wavBytes = BanglaTtsManager.wrapPcmAsWav(pcmAll, sampleRate = finalSampleRate)
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = bookTitle
            .replace(Regex("[^a-zA-Z0-9\\u0980-\\u09FF_\\- ]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifBlank { "BoiPoka_Audiobook" }
        val outFile = File(exportDir, "${safeName}_p${pageNumberOneBased}.wav")
        outFile.writeBytes(wavBytes)

        val durationSec = (pcmAll.size / (finalSampleRate * 2)).coerceAtLeast(1)
        Result.success(
            AudiobookExportResult(
                file = outFile,
                sentenceCount = synthesized,
                durationSeconds = durationSec
            )
        )
    }

    fun launchShareIntent(
        context: Context,
        file: File,
        bookTitle: String,
        pageNumberOneBased: Int,
        languageTag: String = "bn"
    ) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val langName = LanguageRegistry.displayName(languageTag, includeNative = false)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "$bookTitle - Page $pageNumberOneBased $langName Audiobook")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Save or Share Offline Audiobook").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }.onFailure { err ->
            android.util.Log.w("AudiobookWavExporter", "Failed to launch WAV share intent: ${err.message}", err)
        }
    }
}
