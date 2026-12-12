package com.example.data.audio

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.ai.BoiPokaAiRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

data class AudiobookExportResult(
    val file: File,
    val sentenceCount: Int,
    val durationSeconds: Int
)

/**
 * Exports a page's Bangla Read-Along AI narration into a single studio-mastered offline WAV file
 * (24 kHz 16-bit mono PCM) that users can keep, replay offline, or share via Android Share Sheet.
 */
object AudiobookWavExporter {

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
        var sampleRate = 24000
        var synthesized = 0

        for ((idx, sentence) in cleanSentences.withIndex()) {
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
                val isRiffWav = audio.bytes.size > 44 &&
                    audio.bytes[0] == 'R'.code.toByte() &&
                    audio.bytes[1] == 'I'.code.toByte() &&
                    audio.bytes[2] == 'F'.code.toByte() &&
                    audio.bytes[3] == 'F'.code.toByte()
                val rawPcm = if (isRiffWav) {
                    audio.bytes.copyOfRange(44, audio.bytes.size)
                } else {
                    audio.bytes
                }
                if (rawPcm.size >= 4) {
                    sampleRate = BanglaTtsManager.parseSampleRateFromMime(audio.mimeType)
                    val mastered = BanglaTtsManager.masterAudiobookPcm(
                        pcmData = rawPcm,
                        sampleRate = sampleRate,
                        tailPauseMs = 160
                    )
                    combinedPcm.write(mastered)
                    synthesized++
                }
            }
        }
        onProgress(cleanSentences.size, cleanSentences.size)

        val pcmAll = combinedPcm.toByteArray()
        if (pcmAll.isEmpty() || synthesized == 0) {
            return@withContext Result.failure(IllegalStateException("AI অডিও তৈরি করা যায়নি। ইন্টারনেট সংযোগ পরীক্ষা করুন।"))
        }

        val wavBytes = BanglaTtsManager.wrapPcmAsWav(pcmAll, sampleRate = sampleRate)
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = bookTitle
            .replace(Regex("[^a-zA-Z0-9\\u0980-\\u09FF_\\- ]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifBlank { "BoiPoka_Audiobook" }
        val outFile = File(exportDir, "${safeName}_p${pageNumberOneBased}.wav")
        outFile.writeBytes(wavBytes)

        val durationSec = (pcmAll.size / (sampleRate * 2)).coerceAtLeast(1)
        Result.success(
            AudiobookExportResult(
                file = outFile,
                sentenceCount = synthesized,
                durationSeconds = durationSec
            )
        )
    }

    fun launchShareIntent(context: Context, file: File, bookTitle: String, pageNumberOneBased: Int) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "$bookTitle - Page $pageNumberOneBased Bangla Audiobook")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Save or Share Offline Audiobook").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }
}
