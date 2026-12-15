package com.example.data.local

import android.util.Log
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.ai.CharacterProfile
import com.example.data.ai.StoryRecapResult
import org.json.JSONArray
import org.json.JSONObject

private const val STORY_RECAP_TAG = "StoryRecapEntity"

/**
 * Offline Room cache for each book's Spoiler-Free Story & Character Recap.
 * Allows instant 0ms offline reload whenever the user returns to a book.
 */
@Entity(tableName = "story_recaps")
data class StoryRecapEntity(
    @PrimaryKey val bookId: String,
    val upToPage: Int,
    val summaryBangla: String,
    val keyEventsJson: String,
    val charactersJson: String,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun toStoryRecapResult(): StoryRecapResult {
        val events = mutableListOf<String>()
        try {
            val arr = JSONArray(keyEventsJson)
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotBlank()) events.add(item)
            }
        } catch (e: Exception) {
            Log.w(STORY_RECAP_TAG, "Failed to parse cached keyEventsJson for book=$bookId: ${e.message}", e)
        }

        val characters = mutableListOf<CharacterProfile>()
        try {
            val arr = JSONArray(charactersJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isBlank()) continue
                characters.add(
                    CharacterProfile(
                        name = name,
                        roleBangla = obj.optString("roleBangla").trim(),
                        descriptionBangla = obj.optString("descriptionBangla").trim()
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(STORY_RECAP_TAG, "Failed to parse cached charactersJson for book=$bookId: ${e.message}", e)
        }

        return StoryRecapResult(
            upToPage = upToPage,
            summaryBangla = summaryBangla,
            keyEventsBangla = events,
            characters = characters,
            latencyMs = 0L
        )
    }

    companion object {
        fun fromResult(bookId: String, result: StoryRecapResult): StoryRecapEntity {
            val eventsArr = JSONArray()
            result.keyEventsBangla.forEach { eventsArr.put(it) }

            val charsArr = JSONArray()
            result.characters.forEach { c ->
                val obj = JSONObject()
                obj.put("name", c.name)
                obj.put("roleBangla", c.roleBangla)
                obj.put("descriptionBangla", c.descriptionBangla)
                charsArr.put(obj)
            }

            return StoryRecapEntity(
                bookId = bookId,
                upToPage = result.upToPage,
                summaryBangla = result.summaryBangla,
                keyEventsJson = eventsArr.toString(),
                charactersJson = charsArr.toString(),
                updatedAtMillis = System.currentTimeMillis()
            )
        }
    }
}
