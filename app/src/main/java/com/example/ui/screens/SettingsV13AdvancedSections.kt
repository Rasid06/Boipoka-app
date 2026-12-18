package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.data.ai.MODEL_LITE
import com.example.data.ai.MODEL_STANDARD
import com.example.data.ai.MODEL_TTS
import com.example.data.ai.getAppCheckDebugToken
import com.example.data.ai.getFirebaseAppCheckConsoleUrl
import com.example.data.language.OfflineDictionary
import com.example.data.local.ReadingReminderScheduler
import com.example.data.local.UserStudyPreferences
import com.example.ui.theme.BanglaCaptionStyle
import com.example.viewmodel.LibraryDashboardState
import com.example.viewmodel.LibraryViewModel

private const val CREATOR_EMAIL_V13 = "mohammadrasid2006@gmail.com"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReadingHabitsSectionContent(
    prefs: UserStudyPreferences,
    viewModel: LibraryViewModel,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current

    SettingsChipGroup(
        title = "Daily Reading Goal (দৈনিক পড়ার লক্ষ্য)",
        options = listOf(10 to "10 min", 15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "60 min"),
        selectedKey = prefs.dailyReadingGoalMinutes,
        onSelect = viewModel::updateDailyReadingGoalMinutes,
        testTagPrefix = "pref_reading_goal_min_"
    )

    SettingsSliderRow(
        title = "Daily Flashcard Goal (ফ্ল্যাশকার্ড লক্ষ্য)",
        valueLabel = "${prefs.dailyGoal} cards/day",
        value = prefs.dailyGoal.toFloat(),
        valueRange = 5f..60f,
        steps = 10,
        onValueChange = { viewModel.updateDailyGoal(it.toInt()) },
        testTag = "pref_daily_flashcard_goal_slider"
    )

    SettingsSliderRow(
        title = "Auto-Scroll Speed (অটো-স্ক্রল গতি)",
        valueLabel = formatSpeedLabel(prefs.autoScrollSpeed),
        value = prefs.autoScrollSpeed,
        valueRange = 0.5f..3.0f,
        steps = 9,
        onValueChange = viewModel::updateAutoScrollSpeed,
        testTag = "pref_auto_scroll_speed_slider"
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    val reminderPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.updateDailyReminder(true, prefs.dailyReminderHour, prefs.dailyReminderMinute)
            ReadingReminderScheduler.scheduleDailyReminder(context, prefs.dailyReminderHour, prefs.dailyReminderMinute)
            onShowMessage(
                "দৈনিক রিমাইন্ডার চালু (${ReadingReminderScheduler.formatTime12Hour(prefs.dailyReminderHour, prefs.dailyReminderMinute)})"
            )
        } else {
            onShowMessage("রিমাইন্ডারের জন্য Notification পারমিশন প্রয়োজন।")
        }
    }

    SettingsToggleRow(
        title = "Daily Reading Reminder",
        subtitle = if (prefs.dailyReminderEnabled) {
            "প্রতিদিন ${ReadingReminderScheduler.formatTime12Hour(prefs.dailyReminderHour, prefs.dailyReminderMinute)}-এ পড়ার রিমাইন্ডার আসবে"
        } else {
            "প্রতিদিন নির্দিষ্ট সময়ে বই পড়ার হালকা রিমাইন্ডার চালু করুন"
        },
        checked = prefs.dailyReminderEnabled,
        onCheckedChange = { enabled ->
            if (!enabled) {
                viewModel.updateDailyReminder(false, prefs.dailyReminderHour, prefs.dailyReminderMinute)
                ReadingReminderScheduler.cancelDailyReminder(context)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                reminderPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.updateDailyReminder(true, prefs.dailyReminderHour, prefs.dailyReminderMinute)
                ReadingReminderScheduler.scheduleDailyReminder(context, prefs.dailyReminderHour, prefs.dailyReminderMinute)
            }
        },
        testTag = "pref_daily_reminder_switch",
        isBanglaSubtitle = true
    )

    if (prefs.dailyReminderEnabled) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(20 to "8 PM", 21 to "9 PM", 22 to "10 PM", 23 to "11 PM").forEach { (hour, label) ->
                FilterChip(
                    selected = prefs.dailyReminderHour == hour,
                    onClick = {
                        viewModel.updateDailyReminder(true, hour, 0)
                        ReadingReminderScheduler.scheduleDailyReminder(context, hour, 0)
                    },
                    label = { Text(label) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("reminder_hour_$hour")
                )
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    SettingsToggleRow(
        title = "Volume-Key Page Turn",
        subtitle = "ভলিউম বাটন চেপে এক হাতে পাতা উল্টানো (অডিও চালু থাকলে বন্ধ)",
        checked = prefs.volumeKeyPageTurn,
        onCheckedChange = viewModel::updateVolumeKeyPageTurn,
        testTag = "pref_volume_page_turn_switch",
        isBanglaSubtitle = true
    )

    SettingsToggleRow(
        title = "Keep Screen On While Reading",
        subtitle = "পড়ার সময় ফোনের স্ক্রিন অটো বন্ধ হবে না",
        checked = prefs.keepScreenOn,
        onCheckedChange = viewModel::updateKeepScreenOn,
        testTag = "pref_keep_screen_on_switch",
        isBanglaSubtitle = true
    )
}

@Composable
internal fun ReadingStatisticsSectionContent(
    dashboard: LibraryDashboardState,
    viewModel: LibraryViewModel
) {
    val prefs = dashboard.preferences
    val completedBooksCount = dashboard.books.count { it.isCompleted }
    val monthlyReadingMinutes = (dashboard.recentReadingSessions.sumOf { it.readingSeconds } / 60)
    val monthlyPagesRead = dashboard.recentReadingSessions.sumOf { it.pagesRead }

    // Real data summary badges (never fabricated or hardcoded)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsMetricRow("Books Completed", "$completedBooksCount / ${dashboard.books.size}")
            SettingsMetricRow("30-Day Reading Activity", "$monthlyReadingMinutes min • $monthlyPagesRead pages")
            SettingsMetricRow("Saved Wordbook & Due Cards", "${dashboard.totalWords} words • ${dashboard.dueFlashcards} due")
            SettingsMetricRow("Active Reading Streak", formatDaysLabel(prefs.studyStreakDays))
        }
    }

    // Preserves existing ReadingInsightsCard (with real 7-day chart & daily goal tracker)
    ReadingInsightsCard(
        recentSessions = dashboard.recentReadingSessions,
        totalReadingSeconds = dashboard.totalReadingSeconds,
        totalPagesRead = dashboard.totalPagesRead,
        activeBook = dashboard.books.firstOrNull(),
        studyStreakDays = prefs.studyStreakDays,
        dailyReadingGoalMinutes = prefs.dailyReadingGoalMinutes,
        onSelectDailyReadingGoal = viewModel::updateDailyReadingGoalMinutes
    )
}

@Composable
internal fun PerformanceStorageSectionContent(
    dashboard: LibraryDashboardState,
    viewModel: LibraryViewModel
) {
    val prefs = dashboard.preferences
    val perf = dashboard.aiPerf
    val storage = dashboard.storageBreakdown
    val totalLookups = (perf.cacheHits + perf.cacheMisses).coerceAtLeast(1)
    val hitRate = (perf.cacheHits * 100) / totalLookups
    val totalCachedItems = dashboard.cachedPagesCount + dashboard.cachedSnippetsCount

    val context = LocalContext.current
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportLocalBackup(context, uri)
    }
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.restoreLocalBackup(context, uri)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsMetricRow("Total Local Storage Used", SettingsV13Catalog.formatBytesHuman(storage.totalAppBytes))
            SettingsMetricRow("Imported Books Storage", SettingsV13Catalog.formatBytesHuman(storage.booksBytes))
            SettingsMetricRow("Study Database (Room v9)", SettingsV13Catalog.formatBytesHuman(storage.databaseBytes))
            SettingsMetricRow("TTS Audio Cache", SettingsV13Catalog.formatBytesHuman(storage.ttsAudioCacheBytes))
            SettingsMetricRow("Temporary Files Cache", SettingsV13Catalog.formatBytesHuman(storage.tempCacheBytes))
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
            Box(modifier = Modifier.testTag("profile_daily_ai_quota_row")) {
                SettingsMetricRow("Daily AI Usage", "${prefs.dailyAiCallsUsed} / ${prefs.dailyAiLimit} calls today")
            }
            SettingsMetricRow("Cached AI Pages (Room)", "${dashboard.cachedPagesCount} pages")
            Box(modifier = Modifier.testTag("profile_room_snippet_cache_row")) {
                SettingsMetricRow("Cached Snippets (Room)", "${dashboard.cachedSnippetsCount} snippets")
            }
            SettingsMetricRow("Offline Dictionary Entries", "${OfflineDictionary.totalOfflineEntries()} words (0ms local)")
            SettingsMetricRow("Session Cache Hit Rate", "$hitRate% (${perf.cacheHits} hits / ${perf.cacheMisses} misses)")
            SettingsMetricRow("Last AI Translation Latency", if (perf.lastTranslationMs > 0) "${perf.lastTranslationMs} ms" else "—")
            SettingsMetricRow("Last TQC Audit Latency", if (perf.lastQualityReviewMs > 0) "${perf.lastQualityReviewMs} ms" else "—")
            SettingsMetricRow("Last PDF Page Render", if (dashboard.lastPdfRenderMs > 0) "${dashboard.lastPdfRenderMs} ms" else "—")
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = { viewModel.clearTemporaryAudioAndFileCache() },
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .testTag("clear_temp_cache_button")
        ) {
            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Clear Audio/Temp", maxLines = 1)
        }
        OutlinedButton(
            onClick = { viewModel.refreshStorageStats() },
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("refresh_storage_button")
        ) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh storage stats", modifier = Modifier.size(18.dp))
        }
    }

    OutlinedButton(
        onClick = { viewModel.clearAiCache() },
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("clear_ai_cache_button")
    ) {
        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Clear All AI & Audio Caches ($totalCachedItems)")
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    Text(
        text = "Offline Local Backup & Restore (.json)",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = "গুগল সাইন-ইন ছাড়াই আপনার সব বইয়ের বুকমার্ক, হাইলাইট, নোট, ওয়ার্ডবুক, গ্লসারি ও চ্যাট হিস্ট্রি একটি JSON ফাইলে সেভ বা রিস্টোর করুন।",
        style = BanglaCaptionStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = { exportBackupLauncher.launch("boipoka_backup_v14.json") },
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .testTag("export_local_backup_button")
        ) {
            Text("Backup (.json)", maxLines = 1)
        }
        OutlinedButton(
            onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .testTag("restore_local_backup_button")
        ) {
            Text("Restore", maxLines = 1)
        }
    }

    Text(
        text = "Clearing cache never deletes your books, bookmarks, highlights, notes, or Wordbook.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
internal fun AdvancedDeveloperSectionContent(
    prefs: UserStudyPreferences,
    viewModel: LibraryViewModel,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    SettingsToggleRow(
        title = "Enable Developer Mode",
        subtitle = "অ্যাডভান্সড Firebase, App Check ও ডায়াগনস্টিকস দেখান",
        checked = prefs.developerModeEnabled,
        onCheckedChange = viewModel::updateDeveloperModeEnabled,
        testTag = "pref_developer_mode_switch",
        isBanglaSubtitle = true
    )

    if (!prefs.developerModeEnabled) {
        Text(
            text = "Developer tools and debug diagnostics remain hidden in standard reading mode.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("developer_diagnostics_panel")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsMetricRow("Application ID", BuildConfig.APPLICATION_ID, stackValue = true)
            SettingsMetricRow("Version", "${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            SettingsMetricRow("Build Type", if (BuildConfig.DEBUG) "DEBUG" else "RELEASE")
            SettingsMetricRow("Android SDK", "API ${Build.VERSION.SDK_INT} (minSdk 24)")
            SettingsMetricRow("AI Primary / Lite", "$MODEL_STANDARD / $MODEL_LITE", stackValue = true)
            SettingsMetricRow("AI TTS Model", MODEL_TTS, stackValue = true)
            SettingsMetricRow(
                "App Check Provider",
                if (BuildConfig.DEBUG) "DebugAppCheckProviderFactory" else "RecaptchaAppCheckProviderFactory",
                stackValue = true
            )
        }
    }

    if (BuildConfig.DEBUG) {
        val debugToken = remember { getAppCheckDebugToken(context) }
        if (!debugToken.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Firebase App Check Debug Token (Debug Build Only)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Sideloaded debug APKs need this device token allowlisted in Firebase Console (App Check → Manage debug tokens). Release builds use reCAPTCHA Enterprise automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = debugToken,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                clipboard.setText(AnnotatedString(debugToken))
                                onShowMessage("Copied App Check debug token")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("copy_appcheck_debug_token_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Token")
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val url = getFirebaseAppCheckConsoleUrl(context)
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("open_firebase_appcheck_button")
                        ) {
                            Text("Firebase Console")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AboutBoiPokaSectionContent(
    onShowMessage: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var activeDialog by remember { mutableStateOf<Pair<String, String>?>(null) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsMetricRow("Application", "BoiPoka Studio")
            SettingsMetricRow("Version", "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
            SettingsMetricRow("Package ID", BuildConfig.APPLICATION_ID)
            SettingsMetricRow("Creator", "Mohammad Rasid")
        }
    }

    Text(
        text = "BoiPoka Studio v15.1 — Local-first PDF (Scroll + 3D Page Flip), EPUB, Scanned OCR & Web Article reader powered by Gemini 4 Hydrogen, 15-Page Capped Full-Book Summary Engine, ML Kit On-Device Translation & OCR, MediaSession Bluetooth Audiobook Narration with WAV Export, Room persistent Ask-Your-Book chat, 4-mode SM-2 Flashcard Drills, and Cloud + Offline JSON Backup.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = {
                activeDialog = "Privacy Policy" to
                    "BoiPoka Studio v14 is local-first. Your imported PDFs, EPUBs, bookmarks, highlights, notes, chat logs, and flashcards remain stored on your device in Room.\n\n" +
                    "• Online AI translation and Gemini Flash TTS send only the selected passage or page you request to Firebase AI Logic.\n" +
                    "• Cloud Sync is strictly optional and gated behind Google Sign-In with per-user Firestore security rules.\n" +
                    "• Signed-in users can permanently delete their account and all synced cloud data anytime from Settings → Account & Cloud Sync → Delete Account & Cloud Data.\n" +
                    "• We do not sell user data or run third-party advertising trackers."
            },
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .testTag("about_privacy_button")
        ) {
            Text("Privacy Policy", maxLines = 1)
        }
        OutlinedButton(
            onClick = {
                activeDialog = "Terms of Service" to
                    "BoiPoka Studio v14 is designed for personal reading, language learning, and study.\n\n" +
                    "• You retain full ownership of all personal documents, notes, highlights, and wordbooks you import or create.\n" +
                    "• AI translations and summaries are provided as reading aids and may occasionally require human judgment.\n" +
                    "• Please respect applicable copyright laws for books you import."
            },
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .testTag("about_terms_button")
        ) {
            Text("Terms", maxLines = 1)
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Support & Feedback", style = MaterialTheme.typography.titleSmall)
            Text(
                text = CREATOR_EMAIL_V13,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        OutlinedButton(
            onClick = {
                clipboard.setText(AnnotatedString(CREATOR_EMAIL_V13))
                onShowMessage("Copied $CREATOR_EMAIL_V13")
            },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("copy_creator_email_button")
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Copy Email")
        }
    }

    activeDialog?.let { (title, body) ->
        SettingsInfoDialog(
            title = title,
            body = body,
            onDismiss = { activeDialog = null }
        )
    }
}
