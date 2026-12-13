package com.example.data.summary

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

private const val STORAGE_TAG = "SummaryStorage"

enum class BookPrimaryGenre(
    val id: String,
    val labelEn: String,
    val labelBn: String
) {
    ROMANCE("romance", "Romance", "রোমান্স"),
    LITERARY_DRAMA("literary_drama", "Literary Drama", "সাহিত্য নাট্য"),
    THRILLER_MYSTERY("thriller_mystery", "Thriller & Mystery", "থ্রিলার ও রহস্য"),
    FANTASY_SCIFI("fantasy_scifi", "Fantasy & Sci-Fi", "ফ্যান্টাসি ও সাই-ফাই"),
    BIOGRAPHY_MEMOIR("biography_memoir", "Biography & Memoir", "জীবনী ও স্মৃতিকথা"),
    NON_FICTION("non_fiction", "Non-Fiction", "নন-ফিকশন");

    companion object {
        fun fromId(raw: String?): BookPrimaryGenre {
            val clean = raw.orEmpty().trim().lowercase().replace("-", "_").replace(" ", "_")
            return when {
                clean.contains("romance") -> ROMANCE
                clean.contains("thriller") || clean.contains("mystery") || clean.contains("crime") || clean.contains("suspense") -> THRILLER_MYSTERY
                clean.contains("fantasy") || clean.contains("sci") || clean.contains("speculative") -> FANTASY_SCIFI
                clean.contains("bio") || clean.contains("memoir") || clean.contains("autobiography") -> BIOGRAPHY_MEMOIR
                clean.contains("non") || clean.contains("self") || clean.contains("history") || clean.contains("business") || clean.contains("science") -> NON_FICTION
                else -> LITERARY_DRAMA
            }
        }
    }
}

data class BookDna(
    val primaryGenre: BookPrimaryGenre = BookPrimaryGenre.LITERARY_DRAMA,
    val emotionalPalette: List<String> = emptyList(),
    val narrativeVoice: String = "",
    val pacingStyle: String = ""
)

data class MajorTwistClue(
    val revealPage: Int,
    val cluePages: List<Int>,
    val clueToPreserve: String
)

data class BlueprintSection(
    val sectionId: Int,
    val startPage: Int,
    val endPage: Int,
    val importanceWeight: Int,
    val tone: String,
    val mustKeepMoments: List<String>
)

data class BookBlueprint(
    val bookId: String,
    val bookTitle: String,
    val totalPages: Int,
    val sourceLanguage: String,
    val bookDna: BookDna,
    val majorTwists: List<MajorTwistClue>,
    val sections: List<BlueprintSection>,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class SummarySectionOutput(
    val sectionId: Int,
    val startPage: Int,
    val endPage: Int,
    val title: String,
    val story: String,
    val memory: String,
    val importanceWeight: Int = 3,
    val generatedAtMillis: Long = System.currentTimeMillis()
)

data class SavedFullBookSummary(
    val summaryKey: String,
    val bookId: String,
    val bookTitle: String,
    val author: String,
    val totalPages: Int,
    val requestedTargetLanguage: String,
    val resolvedTargetLanguage: String,
    val depthPreset: SummaryDepthPreset,
    val targetPages: Int,
    val genre: BookPrimaryGenre,
    val emotionalPalette: List<String>,
    val totalSections: Int,
    val sections: List<SummarySectionOutput>,
    val rollingMemory: String,
    val completed: Boolean,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val nextSectionIndex: Int get() = sections.size
}

/**
 * Crash-safe local persistence for Full Book Summary Engine:
 * - Store 1 (`fullBookBlueprints/`): Language-neutral Pass 1 [BookBlueprint] keyed by `bookId`
 *   (shared across all 24 languages so switching languages skips Pass 1).
 * - Store 2 (`fullBookSummaries/`): Progressive [SavedFullBookSummary] keyed by
 *   `${bookId}::${targetLangCode}::${depth}` — atomically saved after EVERY completed section.
 */
class SummaryStorage(context: Context) {

    private val rootDir = File(context.applicationContext.filesDir, "full_book_summary_store")
    private val blueprintsDir = File(rootDir, "fullBookBlueprints").apply { mkdirs() }
    private val summariesDir = File(rootDir, "fullBookSummaries").apply { mkdirs() }

    companion object {
        fun buildSummaryKey(bookId: String, targetLangCode: String, depth: SummaryDepthPreset): String {
            return "${bookId.trim()}::${targetLangCode.trim().lowercase()}::${depth.id}"
        }

        private fun hashKey(raw: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.take(16).joinToString("") { "%02x".format(it) }
        }
    }

    private fun blueprintFile(bookId: String): File = File(blueprintsDir, "bp_${hashKey(bookId.trim())}.json")

    private fun summaryFile(summaryKey: String): File = File(summariesDir, "sum_${hashKey(summaryKey)}.json")

    suspend fun saveBlueprint(blueprint: BookBlueprint) = withContext(Dispatchers.IO) {
        val json = serializeBlueprint(blueprint)
        writeAtomic(blueprintFile(blueprint.bookId), json)
    }

    suspend fun loadBlueprint(bookId: String): BookBlueprint? = withContext(Dispatchers.IO) {
        val file = blueprintFile(bookId)
        if (!file.exists()) return@withContext null
        runCatching {
            deserializeBlueprint(file.readText(Charsets.UTF_8))
        }.onFailure {
            Log.w(STORAGE_TAG, "Failed to read blueprint for $bookId: ${it.message}")
        }.getOrNull()
    }

    suspend fun hasBlueprint(bookId: String): Boolean = withContext(Dispatchers.IO) {
        blueprintFile(bookId).exists()
    }

    suspend fun saveSummary(summary: SavedFullBookSummary) = withContext(Dispatchers.IO) {
        val json = serializeSummary(summary)
        writeAtomic(summaryFile(summary.summaryKey), json)
    }

    suspend fun loadSummary(
        bookId: String,
        targetLangCode: String,
        depth: SummaryDepthPreset
    ): SavedFullBookSummary? = withContext(Dispatchers.IO) {
        val key = buildSummaryKey(bookId, targetLangCode, depth)
        val file = summaryFile(key)
        if (!file.exists()) return@withContext null
        runCatching {
            deserializeSummary(file.readText(Charsets.UTF_8))
        }.onFailure {
            Log.w(STORAGE_TAG, "Failed to read summary $key: ${it.message}")
        }.getOrNull()
    }

    suspend fun listSummariesForBook(bookId: String): List<SavedFullBookSummary> = withContext(Dispatchers.IO) {
        summariesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.mapNotNull { file ->
                runCatching { deserializeSummary(file.readText(Charsets.UTF_8)) }.getOrNull()
            }
            ?.filter { it.bookId == bookId }
            ?.sortedByDescending { it.updatedAtMillis }
            .orEmpty()
    }

    suspend fun listAllSummaries(): List<SavedFullBookSummary> = withContext(Dispatchers.IO) {
        summariesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.mapNotNull { file ->
                runCatching { deserializeSummary(file.readText(Charsets.UTF_8)) }.getOrNull()
            }
            ?.sortedByDescending { it.updatedAtMillis }
            .orEmpty()
    }

    suspend fun deleteSummary(summaryKey: String) = withContext(Dispatchers.IO) {
        runCatching { summaryFile(summaryKey).delete() }
    }

    private fun writeAtomic(target: File, content: String) {
        try {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(STORAGE_TAG, "Atomic write failed for ${target.name}: ${e.message}")
        }
    }

    internal fun serializeBlueprint(bp: BookBlueprint): String {
        return JSONObject().apply {
            put("bookId", bp.bookId)
            put("bookTitle", bp.bookTitle)
            put("totalPages", bp.totalPages)
            put("sourceLanguage", bp.sourceLanguage)
            put("createdAtMillis", bp.createdAtMillis)
            put("bookDNA", JSONObject().apply {
                put("primaryGenre", bp.bookDna.primaryGenre.id)
                put("emotionalPalette", JSONArray(bp.bookDna.emotionalPalette))
                put("narrativeVoice", bp.bookDna.narrativeVoice)
                put("pacingStyle", bp.bookDna.pacingStyle)
            })
            put("majorTwists", JSONArray().apply {
                bp.majorTwists.forEach { t ->
                    put(JSONObject().apply {
                        put("revealPage", t.revealPage)
                        put("cluePages", JSONArray(t.cluePages))
                        put("clueToPreserve", t.clueToPreserve)
                    })
                }
            })
            put("sections", JSONArray().apply {
                bp.sections.forEach { s ->
                    put(JSONObject().apply {
                        put("sectionId", s.sectionId)
                        put("startPage", s.startPage)
                        put("endPage", s.endPage)
                        put("importanceWeight", s.importanceWeight)
                        put("tone", s.tone)
                        put("mustKeepMoments", JSONArray(s.mustKeepMoments))
                    })
                }
            })
        }.toString()
    }

    internal fun deserializeBlueprint(raw: String): BookBlueprint {
        val root = JSONObject(raw)
        val dnaObj = root.optJSONObject("bookDNA") ?: JSONObject()
        val paletteArr = dnaObj.optJSONArray("emotionalPalette") ?: JSONArray()
        val palette = (0 until paletteArr.length()).mapNotNull { paletteArr.optString(it).takeIf(String::isNotBlank) }
        val twistsArr = root.optJSONArray("majorTwists") ?: JSONArray()
        val twists = (0 until twistsArr.length()).mapNotNull { i ->
            val t = twistsArr.optJSONObject(i) ?: return@mapNotNull null
            val cpArr = t.optJSONArray("cluePages") ?: JSONArray()
            val cluePages = (0 until cpArr.length()).mapNotNull { j -> cpArr.optInt(j, -1).takeIf { it > 0 } }
            val clue = t.optString("clueToPreserve").trim()
            if (clue.isBlank()) return@mapNotNull null
            MajorTwistClue(
                revealPage = t.optInt("revealPage", 1).coerceAtLeast(1),
                cluePages = cluePages,
                clueToPreserve = clue
            )
        }
        val sectionsArr = root.optJSONArray("sections") ?: JSONArray()
        val sections = (0 until sectionsArr.length()).mapNotNull { i ->
            val s = sectionsArr.optJSONObject(i) ?: return@mapNotNull null
            val mArr = s.optJSONArray("mustKeepMoments") ?: JSONArray()
            val moments = (0 until mArr.length()).mapNotNull { j -> mArr.optString(j).trim().takeIf(String::isNotBlank) }
            BlueprintSection(
                sectionId = s.optInt("sectionId", i + 1),
                startPage = s.optInt("startPage", 1).coerceAtLeast(1),
                endPage = s.optInt("endPage", 1).coerceAtLeast(1),
                importanceWeight = s.optInt("importanceWeight", 3).coerceIn(1, 5),
                tone = s.optString("tone", "immersive"),
                mustKeepMoments = moments
            )
        }
        return BookBlueprint(
            bookId = root.optString("bookId"),
            bookTitle = root.optString("bookTitle"),
            totalPages = root.optInt("totalPages", 1).coerceAtLeast(1),
            sourceLanguage = root.optString("sourceLanguage", "en"),
            bookDna = BookDna(
                primaryGenre = BookPrimaryGenre.fromId(dnaObj.optString("primaryGenre")),
                emotionalPalette = palette,
                narrativeVoice = dnaObj.optString("narrativeVoice"),
                pacingStyle = dnaObj.optString("pacingStyle")
            ),
            majorTwists = twists,
            sections = sections,
            createdAtMillis = root.optLong("createdAtMillis", System.currentTimeMillis())
        )
    }

    internal fun serializeSummary(summary: SavedFullBookSummary): String {
        return JSONObject().apply {
            put("summaryKey", summary.summaryKey)
            put("bookId", summary.bookId)
            put("bookTitle", summary.bookTitle)
            put("author", summary.author)
            put("totalPages", summary.totalPages)
            put("requestedTargetLanguage", summary.requestedTargetLanguage)
            put("resolvedTargetLanguage", summary.resolvedTargetLanguage)
            put("depthPreset", summary.depthPreset.id)
            put("targetPages", summary.targetPages)
            put("genre", summary.genre.id)
            put("emotionalPalette", JSONArray(summary.emotionalPalette))
            put("totalSections", summary.totalSections)
            put("rollingMemory", summary.rollingMemory)
            put("completed", summary.completed)
            put("updatedAtMillis", summary.updatedAtMillis)
            put("sections", JSONArray().apply {
                summary.sections.forEach { sec ->
                    put(JSONObject().apply {
                        put("sectionId", sec.sectionId)
                        put("startPage", sec.startPage)
                        put("endPage", sec.endPage)
                        put("title", sec.title)
                        put("story", sec.story)
                        put("memory", sec.memory)
                        put("importanceWeight", sec.importanceWeight)
                        put("generatedAtMillis", sec.generatedAtMillis)
                    })
                }
            })
        }.toString()
    }

    internal fun deserializeSummary(raw: String): SavedFullBookSummary {
        val root = JSONObject(raw)
        val paletteArr = root.optJSONArray("emotionalPalette") ?: JSONArray()
        val palette = (0 until paletteArr.length()).mapNotNull { paletteArr.optString(it).takeIf(String::isNotBlank) }
        val sectionsArr = root.optJSONArray("sections") ?: JSONArray()
        val sections = (0 until sectionsArr.length()).mapNotNull { i ->
            val s = sectionsArr.optJSONObject(i) ?: return@mapNotNull null
            SummarySectionOutput(
                sectionId = s.optInt("sectionId", i + 1),
                startPage = s.optInt("startPage", 1),
                endPage = s.optInt("endPage", 1),
                title = s.optString("title"),
                story = s.optString("story"),
                memory = s.optString("memory"),
                importanceWeight = s.optInt("importanceWeight", 3).coerceIn(1, 5),
                generatedAtMillis = s.optLong("generatedAtMillis", System.currentTimeMillis())
            )
        }
        return SavedFullBookSummary(
            summaryKey = root.optString("summaryKey"),
            bookId = root.optString("bookId"),
            bookTitle = root.optString("bookTitle"),
            author = root.optString("author"),
            totalPages = root.optInt("totalPages", 1).coerceAtLeast(1),
            requestedTargetLanguage = root.optString("requestedTargetLanguage", SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE),
            resolvedTargetLanguage = root.optString("resolvedTargetLanguage", SummaryLanguageConfig.DEFAULT_TARGET_LANGUAGE),
            depthPreset = SummaryDepthPreset.fromId(root.optString("depthPreset")),
            targetPages = root.optInt("targetPages", 10).coerceAtLeast(5),
            genre = BookPrimaryGenre.fromId(root.optString("genre")),
            emotionalPalette = palette,
            totalSections = root.optInt("totalSections", sections.size).coerceAtLeast(1),
            sections = sections,
            rollingMemory = root.optString("rollingMemory"),
            completed = root.optBoolean("completed", false),
            updatedAtMillis = root.optLong("updatedAtMillis", System.currentTimeMillis())
        )
    }
}
