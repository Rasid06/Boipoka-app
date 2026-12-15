package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.BoiPokaDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * BoiPoka Studio Home Screen Widget:
 * Displays Continue Reading (latest book, page progress, reading streak) and
 * Word of the Day from the reader's local Room Wordbook, with 1-tap launch.
 */
class BoiPokaHomeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snapshot = loadWidgetSnapshot(context.applicationContext)
                appWidgetIds.forEach { widgetId ->
                    val views = buildRemoteViews(context, snapshot)
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } catch (e: Exception) {
                Log.w(WIDGET_TAG, "Widget update failed; keeping previous views: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    internal data class WidgetSnapshot(
        val bookTitle: String,
        val progressLine: String,
        val streakLabel: String,
        val wotdWord: String,
        val wotdMeaning: String
    )

    companion object {
        private const val WIDGET_TAG = "BoiPokaHomeWidget"
        private val FALLBACK_WORDS = listOf(
            "Ephemeral" to "ক্ষণস্থায়ী, অল্পকাল স্থায়ী",
            "Serendipity" to "অপ্রত্যাশিত সৌভাগ্যজনক আবিষ্কার",
            "Luminous" to "উজ্জ্বল, দীপ্তিময়, আলোকোজ্জ্বল",
            "Resilience" to "প্রতিকূলতা কাটিয়ে ওঠার দৃঢ়তা",
            "Solitude" to "প্রশান্ত একাকীত্ব, নির্জনতা",
            "Eloquent" to "বাকপটু, সুবক্তা, প্রাঞ্জল"
        )

        internal fun pickWordOfTheDayIndex(size: Int, dayOfYear: Int): Int {
            if (size <= 0) return 0
            return (dayOfYear.coerceAtLeast(0)) % size
        }

        private suspend fun loadWidgetSnapshot(context: Context): WidgetSnapshot {
            val db = BoiPokaDatabase.getInstance(context)
            val books = runCatching { db.bookDao().getAllBooksOnce() }.getOrDefault(emptyList())
            val words = runCatching { db.wordDao().getAllWordsOnce() }.getOrDefault(emptyList())
            val sessions = runCatching { db.readingSessionDao().getAllSessionsOnce() }.getOrDefault(emptyList())

            val latestBook = books.maxByOrNull { it.lastOpenedAtMillis }
            val bookTitle = latestBook?.title?.take(42) ?: "BoiPoka লাইব্রেরি খুলুন"
            val progressLine = if (latestBook != null) {
                val total = latestBook.totalPages.coerceAtLeast(1)
                val pageOneBased = (latestBook.currentPage + 1).coerceIn(1, total)
                val pct = ((pageOneBased * 100) / total).coerceIn(0, 100)
                "পাতা $pageOneBased / $total ($pct%) • পড়া চালিয়ে যান"
            } else {
                "PDF বা EPUB ইম্পোর্ট করে পড়া শুরু করুন"
            }

            val activeDays = sessions.count { it.readingSeconds >= 30 || it.pagesRead > 0 }
            val streakLabel = if (activeDays > 0) "🔥 $activeDays দিন পাঠ" else "✦ BoiPoka v13"

            val dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            val (wotdWord, wotdMeaning) = if (words.isNotEmpty()) {
                val picked = words[pickWordOfTheDayIndex(words.size, dayOfYear)]
                picked.word to picked.banglaMeaning
            } else {
                FALLBACK_WORDS[pickWordOfTheDayIndex(FALLBACK_WORDS.size, dayOfYear)]
            }

            return WidgetSnapshot(
                bookTitle = bookTitle,
                progressLine = progressLine,
                streakLabel = streakLabel,
                wotdWord = wotdWord,
                wotdMeaning = wotdMeaning
            )
        }

        private fun buildRemoteViews(context: Context, snapshot: WidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_boipoka_home)
            views.setTextViewText(R.id.widget_book_title, snapshot.bookTitle)
            views.setTextViewText(R.id.widget_book_progress, snapshot.progressLine)
            views.setTextViewText(R.id.widget_streak, snapshot.streakLabel)
            views.setTextViewText(R.id.widget_wotd_word, snapshot.wotdWord)
            views.setTextViewText(R.id.widget_wotd_meaning, snapshot.wotdMeaning)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val pendingIntent = PendingIntent.getActivity(context, 4201, launchIntent, flags)
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            return views
        }

        fun requestRefresh(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, BoiPokaHomeWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isNotEmpty()) {
                    val intent = Intent(context, BoiPokaHomeWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            } catch (e: Exception) {
                Log.w(WIDGET_TAG, "Widget refresh broadcast failed: ${e.message}", e)
            }
        }

        /**
         * Requests the Android launcher to pin the BoiPoka Home Screen Widget (API 26+).
         * Returns true if the system pin dialog was invoked, or false if the user should add it
         * manually from their launcher's Widgets drawer.
         */
        fun requestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            return try {
                val manager = AppWidgetManager.getInstance(context)
                if (!manager.isRequestPinAppWidgetSupported) return false
                val provider = ComponentName(context, BoiPokaHomeWidgetProvider::class.java)
                manager.requestPinAppWidget(provider, null, null)
            } catch (e: Exception) {
                Log.w(WIDGET_TAG, "Pin widget request failed: ${e.message}", e)
                false
            }
        }
    }
}
