package com.example.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Exports and imports BoiPoka Studio vocabulary decks in standard Anki-compatible
 * tab-separated (.tsv) and comma-separated (.csv) formats using zero-permission SAF.
 */
object AnkiDeckExporter {

    fun toAnkiTsv(words: List<WordEntryEntity>): String {
        val sb = StringBuilder()
        sb.append("#separator:tab\n")
        sb.append("#html:false\n")
        sb.append("#columns:Front\tBack\tPronunciation\tContext\tTags\n")
        for (w in words) {
            val front = sanitizeCell(w.word)
            val back = sanitizeCell(
                buildString {
                    append(w.banglaMeaning)
                    if (w.partOfSpeech.isNotBlank()) append(" (${w.partOfSpeech})")
                    if (w.literaryNote.isNotBlank()) append(" — ${w.literaryNote}")
                }
            )
            val pron = sanitizeCell(w.pronunciation)
            val ctx = sanitizeCell(w.contextSentence)
            val tags = sanitizeCell(
                listOfNotNull(
                    "boipoka",
                    w.bookTitle.takeIf { it.isNotBlank() }?.replace(Regex("\\s+"), "_")?.take(32),
                    if (w.starred) "starred" else null
                ).joinToString(" ")
            )
            sb.append(front).append('\t')
                .append(back).append('\t')
                .append(pron).append('\t')
                .append(ctx).append('\t')
                .append(tags).append('\n')
        }
        return sb.toString()
    }

    fun parseTsvOrCsv(rawText: String, targetLanguage: String = "bn"): List<WordEntryEntity> {
        val now = System.currentTimeMillis()
        val results = mutableListOf<WordEntryEntity>()
        val lines = rawText.replace("\r\n", "\n").lineSequence()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank() || line.startsWith("#")) continue
            val cells = if (line.contains('\t')) {
                line.split('\t')
            } else {
                parseCsvRow(line)
            }
            if (cells.size < 2) continue
            val word = cells[0].trim().take(120)
            val meaning = cells[1].trim().take(500)
            if (word.isBlank() || meaning.isBlank()) continue
            if (word.equals("front", ignoreCase = true) || word.equals("word", ignoreCase = true)) continue

            val pronunciation = cells.getOrNull(2)?.trim().orEmpty().take(120)
            val contextSentence = cells.getOrNull(3)?.trim().orEmpty().take(500)
            results += WordEntryEntity(
                id = "anki_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                bookId = "imported_deck",
                bookTitle = "Imported Anki Deck",
                word = word,
                partOfSpeech = "",
                banglaMeaning = meaning,
                literaryNote = "",
                contextSentence = contextSentence,
                pronunciation = pronunciation,
                pageNumber = 0,
                sourceLanguage = "en",
                targetLanguage = targetLanguage.ifBlank { "bn" },
                masteryLevel = 0,
                reviewCount = 0,
                easeFactor = 2.5,
                nextReviewAtMillis = now,
                starred = false,
                updatedAtMillis = now,
                pendingSync = true
            )
        }
        return results
    }

    suspend fun exportToUri(context: Context, uri: Uri, words: List<WordEntryEntity>): Result<Int> =
        withContext(Dispatchers.IO) {
            try {
                val payload = toAnkiTsv(words)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                } ?: return@withContext Result.failure(IllegalStateException("Anki ফাইল সেভ করা যায়নি।"))
                Result.success(words.size)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        wordDao: WordDao,
        targetLanguage: String = "bn"
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(StandardCharsets.UTF_8).readText()
            } ?: return@withContext Result.failure(IllegalStateException("ফাইল পড়া যায়নি।"))
            val parsed = parseTsvOrCsv(raw, targetLanguage)
            if (parsed.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("ফাইলে কোনো বৈধ শব্দ-অর্থ পাওয়া যায়নি।"))
            }
            val toInsert = mutableListOf<WordEntryEntity>()
            for (item in parsed) {
                val existing = wordDao.findByWordAndTarget(item.word, item.targetLanguage)
                if (existing == null) {
                    toInsert += item
                }
            }
            if (toInsert.isNotEmpty()) {
                wordDao.upsertWords(toInsert)
            }
            Result.success(toInsert.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sanitizeCell(value: String): String =
        value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    private fun parseCsvRow(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    out += cur.toString()
                    cur.clear()
                }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString()
        return out
    }
}
