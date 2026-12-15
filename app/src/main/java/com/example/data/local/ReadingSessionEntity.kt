package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Daily reading habit record stored locally in Room so the Reading Insights dashboard
 * can compute 7-day charts, total reading hours, pace, and estimated book completion time.
 * Uses API 24+ compatible Calendar/SimpleDateFormat (safe on Android 7.0+ without desugaring).
 */
@Entity(tableName = "reading_sessions")
data class ReadingSessionEntity(
    @PrimaryKey val dateKey: String, // ISO-8601 "YYYY-MM-DD"
    val epochDay: Long,
    val readingSeconds: Int = 0,
    val pagesRead: Int = 0,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    companion object {
        private const val MILLIS_PER_DAY = 86_400_000L

        fun todayKeyAndEpoch(): Pair<String, Long> {
            val cal = Calendar.getInstance()
            return formatKeyAndEpoch(cal)
        }

        fun daysAgoKeyAndEpoch(daysAgo: Int): Pair<String, Long> {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
            return formatKeyAndEpoch(cal)
        }

        /**
         * Returns the last [days] days in chronological order as (dateKey "YYYY-MM-DD", 2-letter day label e.g. "Mo").
         */
        fun lastNDaysMetadata(days: Int = 7): List<Pair<String, String>> {
            val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val dayFmt = SimpleDateFormat("EE", Locale.ENGLISH)
            val result = ArrayList<Pair<String, String>>(days)
            for (offset in (days - 1) downTo 0) {
                val cal = Calendar.getInstance()
                cal.add(Calendar.DAY_OF_YEAR, -offset)
                val date = cal.time
                val key = keyFmt.format(date)
                val shortLabel = dayFmt.format(date).take(2)
                result.add(key to shortLabel)
            }
            return result
        }

        private fun formatKeyAndEpoch(cal: Calendar): Pair<String, Long> {
            val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val dateKey = keyFmt.format(cal.time)
            val localMidnight = (cal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val tzOffset = localMidnight.timeZone.getOffset(localMidnight.timeInMillis)
            val epochDay = (localMidnight.timeInMillis + tzOffset) / MILLIS_PER_DAY
            return dateKey to epochDay
        }
    }
}
