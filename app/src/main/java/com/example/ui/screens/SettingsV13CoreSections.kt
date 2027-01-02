package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.OfflineBolt
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ai.BANGLA_ACCENT_OPTIONS
import com.example.data.ai.BANGLA_VOICE_PERSONAS
import com.example.data.ai.NARRATION_STYLE_PRESETS
import com.example.data.audio.TtsPlaybackState
import com.example.data.language.LanguageRegistry
import com.example.data.language.OnDeviceMlKitTranslator
import com.example.data.local.UserStudyPreferences
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.resolveBanglaBodyStyle
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.LibraryDashboardState
import com.example.viewmodel.LibraryViewModel
import com.example.viewmodel.SyncUiState
import com.google.firebase.auth.FirebaseUser
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AccountSyncSectionContent(
    dashboard: LibraryDashboardState,
    syncState: SyncUiState,
    currentUser: FirebaseUser?,
    signInLoading: Boolean,
    authErrorMessage: String?,
    deletingAccount: Boolean = false,
    onGoogleSignIn: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit = {}
) {
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    if (currentUser == null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Guest / Local-Only Mode", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "PDFs, EPUBs, bookmarks, highlights, notes, wordbooks & flashcards stay stored safely offline on your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Ready to merge on sign-in: ${dashboard.books.size} books • ${dashboard.totalWords} words • ${dashboard.glossaryCount} glossary rules",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(12.dp)
            )
        }

        authErrorMessage?.let { err ->
            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        Button(
            onClick = onGoogleSignIn,
            enabled = !signInLoading,
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("google_sign_in_button")
        ) {
            if (signInLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(10.dp))
                Text("Signing in...")
            } else {
                Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sign_in_with_google))
            }
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.CloudDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = currentUser.displayName?.takeIf { it.isNotBlank() } ?: "Google Account",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = currentUser.email ?: "Firebase Cloud Sync Connected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val lastSyncMillis = dashboard.preferences.lastSyncedAtMillis
        val syncStatusText = when (syncState) {
            is SyncUiState.Syncing -> "Synchronizing local Room study data with Firestore..."
            is SyncUiState.Error -> "Sync error: ${syncState.message}"
            is SyncUiState.Success -> {
                val formatted = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(syncState.summary.syncedAtMillis))
                "Last synced at $formatted • ${dashboard.pendingSyncCount} pending local edits"
            }
            SyncUiState.Idle -> {
                if (lastSyncMillis > 0L) {
                    val formatted = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(lastSyncMillis))
                    "Last synced: $formatted • ${dashboard.pendingSyncCount} pending"
                } else {
                    "Signed in • Tap Sync Now to merge study data across devices."
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = syncStatusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (syncState is SyncUiState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onSyncNow,
                enabled = syncState !is SyncUiState.Syncing,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("sync_now_button")
            ) {
                if (syncState is SyncUiState.Syncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sync_now))
            }

            OutlinedButton(
                onClick = onSignOut,
                enabled = !deletingAccount,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.sign_out))
            }
        }

        OutlinedButton(
            onClick = { showDeleteAccountDialog = true },
            enabled = !deletingAccount && syncState !is SyncUiState.Syncing,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("delete_account_button")
        ) {
            if (deletingAccount) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(8.dp))
                Text("Deleting account & cloud data...")
            } else {
                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Delete Account & Cloud Data")
            }
        }

        if (showDeleteAccountDialog) {
            AlertDialog(
                onDismissRequest = { if (!deletingAccount) showDeleteAccountDialog = false },
                title = { Text("Delete Account & Cloud Data?") },
                text = {
                    Text(
                        text = "এটি আপনার Firebase অ্যাকাউন্ট এবং ক্লাউডে সিঙ্ক থাকা সব প্রোফাইল, বইয়ের তথ্য, ওয়ার্ডবুক, নোট ও গ্লসারি স্থায়ীভাবে মুছে ফেলবে।\n\n" +
                            "আপনার ফোনে থাকা লোকাল PDF/EPUB ও অফলাইন ডেটা নিরাপদ থাকবে।",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showDeleteAccountDialog = false
                            onDeleteAccount()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("confirm_delete_account_button")
                    ) {
                        Text("Delete Permanently")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteAccountDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
internal fun AppearanceSectionContent(
    prefs: UserStudyPreferences,
    viewModel: LibraryViewModel
) {
    SettingsChipGroup(
        title = "App Theme (থিম মোড)",
        options = listOf(
            "amoled" to "AMOLED Night",
            "dark" to "Midnight",
            "light" to "Paper Light",
            "sepia" to "Warm Sepia",
            "system" to "System"
        ),
        selectedKey = prefs.themeMode,
        onSelect = viewModel::updateThemeMode,
        testTagPrefix = "theme_chip_"
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    SettingsChipGroup(
        title = "Accent Color (অ্যাকসেন্ট রঙ)",
        options = listOf(
            "emerald" to "Emerald (Default)",
            "teal" to "Ocean Cyan",
            "amber" to "Warm Gold",
            "violet" to "Editorial Violet"
        ),
        selectedKey = prefs.accentColorPreset,
        onSelect = viewModel::updateAccentColorPreset,
        testTagPrefix = "pref_accent_",
        dotColorProvider = { key ->
            when (key) {
                "teal" -> Color(0xFF38BDF8)
                "amber" -> Color(0xFFF5B749)
                "violet" -> Color(0xFFA78BFA)
                else -> Color(0xFF34D399)
            }
        }
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    SettingsChipGroup(
        title = "Interface Language (ইন্টারফেস ভাষা)",
        options = listOf(
            "bilingual" to "বাংলা + English",
            "bn" to "বাংলা",
            "en" to "English"
        ),
        selectedKey = prefs.uiLanguage,
        onSelect = viewModel::updateUiLanguage,
        testTagPrefix = "pref_ui_lang_",
        useBanglaLabel = true
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    SettingsToggleRow(
        title = "Reduce Motion & Animations",
        subtitle = "মসৃণ ও হালকা স্ক্রলিংয়ের জন্য অ্যানিমেশন কমান",
        checked = prefs.reduceAnimations,
        onCheckedChange = viewModel::updateReduceAnimations,
        testTag = "pref_reduce_animations_switch",
        isBanglaSubtitle = true
    )

    SettingsSliderRow(
        title = "Night Eye-Shield Dimmer",
        subtitle = "রাতের অন্ধকারে চোখের আরামের জন্য অতিরিক্ত ডিমার স্তর",
        valueLabel = "${(prefs.nightDimmerLevel * 100).toInt()}%",
        value = prefs.nightDimmerLevel,
        valueRange = 0f..0.65f,
        steps = 12,
        onValueChange = viewModel::updateNightDimmerLevel,
        testTag = "pref_night_dimmer_slider"
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiTranslationSectionContent(
    prefs: UserStudyPreferences,
    viewModel: LibraryViewModel
) {
    val offlineModelState by viewModel.offlineModelState.collectAsStateWithLifecycle()
    val byokConfig by viewModel.byokConfig.collectAsStateWithLifecycle()
    val byokTesting by viewModel.byokTesting.collectAsStateWithLifecycle()
    val byokTestResult by viewModel.byokTestResult.collectAsStateWithLifecycle()
    val byokLiveGeminiModels by viewModel.byokLiveGeminiModels.collectAsStateWithLifecycle()
    val byokLiveOpenRouterModels by viewModel.byokLiveOpenRouterModels.collectAsStateWithLifecycle()
    val byokFetchingModels by viewModel.byokFetchingModels.collectAsStateWithLifecycle()
    val byokModelsStatusMessage by viewModel.byokModelsStatusMessage.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshOfflineTranslationPacks()
    }

    // Optional BYOK AI Provider Panel (Built-in Default + Google Gemini Key + OpenRouter Key)
    com.example.ui.components.ByokProviderConfigPanel(
        config = byokConfig,
        testing = byokTesting,
        testResult = byokTestResult,
        onSelectMode = viewModel::setByokProviderMode,
        onSaveGeminiKey = { viewModel.saveByokGeminiKey(it) },
        onClearGeminiKey = viewModel::clearByokGeminiKey,
        onSaveGeminiKeyAtSlot = { slot, key -> viewModel.saveByokGeminiKeyAtSlot(slot, key) },
        onClearGeminiKeyAtSlot = viewModel::clearByokGeminiKeyAtSlot,
        onSelectGeminiModel = viewModel::setByokGeminiModel,
        onSaveOpenRouterKey = { viewModel.saveByokOpenRouterKey(it) },
        onClearOpenRouterKey = viewModel::clearByokOpenRouterKey,
        onSelectOpenRouterModel = viewModel::setByokOpenRouterModel,
        onToggleAutoFallback = viewModel::setByokAutoFallback,
        onToggleAutoTaskRouting = viewModel::setByokAutoTaskRouting,
        onTestConnection = viewModel::testByokConnection,
        onTestConnectionAtSlot = { mode, slot, key, modelId ->
            viewModel.testByokConnection(mode, key, modelId, slotIndex = slot)
        },
        liveGeminiModels = byokLiveGeminiModels,
        liveOpenRouterModels = byokLiveOpenRouterModels,
        fetchingModels = byokFetchingModels,
        modelsStatusMessage = byokModelsStatusMessage,
        onRefreshLiveModels = viewModel::refreshLiveByokModels
    )

    // v15.1: Summary Engine Model selector (presets, custom slug, OpenRouter sync, Fast Pass 1, Fast Summary Mode)
    com.example.ui.components.SummaryEngineModelCard(
        openRouterKeySaved = byokConfig.hasOpenRouterKey
    )

    SettingsChipGroup(
        title = "Default Translation Engine",
        subtitle = "Book-Grade AI uses Gemini 4 Hydrogen online with automatic Google ML Kit (~30 MB) offline fallback; Offline-First translates full sentences & pages on-device first.",
        options = listOf("book-ai" to "Book-Grade AI", "basic" to "Offline-First"),
        selectedKey = prefs.translationMode,
        onSelect = viewModel::updateTranslationMode,
        testTagPrefix = "pref_engine_"
    )

    // Hybrid On-Device Translation Pack Manager (Google ML Kit ~30 MB)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_mlkit_pack_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (offlineModelState.isBanglaEnglishReady) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (offlineModelState.isBanglaEnglishReady) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.OfflineBolt
                        },
                        contentDescription = null,
                        tint = if (offlineModelState.isBanglaEnglishReady) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Offline On-Device Translation",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Google ML Kit Neural Engine",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = if (offlineModelState.isBanglaEnglishReady) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (offlineModelState.isBanglaEnglishReady) "Ready Offline" else "~30 MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (offlineModelState.isBanglaEnglishReady) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "নেট না থাকলে বা Offline-First মোডে পুরো বাক্য ও পাতা অফলাইনে অনুবাদ হবে; নেট থাকলে Gemini 4 Hydrogen সাহিত্যিক অনুবাদ দেবে।",
                style = BanglaCaptionStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val isDownloadingAny = offlineModelState.downloadingLanguage != null
            if (!offlineModelState.isBanglaEnglishReady) {
                Button(
                    onClick = { viewModel.downloadOfflineLanguagePack("bn") },
                    enabled = !isDownloadingAny,
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_bn_offline_pack_button")
                ) {
                    if (offlineModelState.downloadingLanguage == "bn") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Downloading EN ↔ বাংলা (~30 MB)…")
                    } else {
                        Icon(
                            imageVector = Icons.Default.DownloadForOffline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Download EN ↔ বাংলা Pack (~30 MB)")
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "EN ↔ বাংলা Installed",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { viewModel.deleteOfflineLanguagePack("bn") },
                        enabled = !isDownloadingAny,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("delete_bn_offline_pack_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Remove Bangla offline pack",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Remove")
                    }
                }
            }

            // Optional additional offline packs
            Text(
                text = "Extra Offline Packs (Tap to download or remove)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OnDeviceMlKitTranslator.POPULAR_OFFLINE_PACKS.drop(1).forEach { (code, label) ->
                    val installed = code in offlineModelState.downloadedLanguages
                    val downloadingThis = offlineModelState.downloadingLanguage == code
                    FilterChip(
                        selected = installed,
                        enabled = !isDownloadingAny,
                        onClick = {
                            if (installed) {
                                viewModel.deleteOfflineLanguagePack(code)
                            } else {
                                viewModel.downloadOfflineLanguagePack(code)
                            }
                        },
                        leadingIcon = if (downloadingThis) {
                            {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        } else if (installed) {
                            {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        label = { Text(label, maxLines = 1, softWrap = false) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("offline_pack_chip_$code")
                    )
                }
            }

            offlineModelState.statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            offlineModelState.lastError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    SettingsChipGroup(
        title = "Source Language (অটো-ডিটেক্টসহ)",
        options = listOf(
            LanguageRegistry.AUTO to "Auto-Detect",
            "en" to "English",
            "bn" to "বাংলা",
            "ar" to "العربية",
            "hi" to "हिन्दी",
            "es" to "Español",
            "fr" to "Français"
        ),
        selectedKey = prefs.sourceLanguage,
        onSelect = viewModel::updateSourceLanguage,
        testTagPrefix = "pref_src_lang_"
    )

    SettingsChipGroup(
        title = "Default Target Language (২৪ ভাষা সমর্থিত)",
        options = listOf(
            "bn" to "বাংলা",
            "en" to "English",
            "hi" to "हिन्दी",
            "ar" to "العربية",
            "ur" to "اردو",
            "es" to "Español",
            "ja" to "日本語"
        ),
        selectedKey = prefs.targetLanguage,
        onSelect = viewModel::updateTargetLanguage,
        testTagPrefix = "pref_tgt_lang_"
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    SettingsChipGroup(
        title = "AI Thinking Speed",
        options = listOf("fast" to "Fast (Lite)", "balanced" to "Balanced", "deep" to "Deep"),
        selectedKey = prefs.aiSpeed,
        onSelect = viewModel::updateAiSpeed,
        testTagPrefix = "pref_speed_"
    )

    SettingsChipGroup(
        title = "Translation Style & Register (অনুবাদ শৈলী)",
        options = listOf("literary" to "সাহিত্যিক", "modern" to "আধুনিক", "academic" to "একাডেমিক"),
        selectedKey = prefs.preferredTone,
        onSelect = viewModel::updatePreferredTone,
        testTagPrefix = "pref_tone_",
        useBanglaLabel = true
    )

    SettingsChipGroup(
        title = "Translation Accuracy Profile",
        options = listOf(
            "literary" to "Literary",
            "high_accuracy" to "High Accuracy",
            "standard" to "Standard"
        ),
        selectedKey = prefs.translationProfile,
        onSelect = viewModel::updateTranslationProfile,
        testTagPrefix = "pref_profile_"
    )

    SettingsChipGroup(
        title = "AI Summary Depth",
        options = listOf("concise" to "Concise", "detailed" to "Detailed Analysis"),
        selectedKey = prefs.summaryDepth,
        onSelect = viewModel::updateSummaryDepth,
        testTagPrefix = "pref_summary_depth_"
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    SettingsToggleRow(
        title = "Automatic Quality Control (TQC)",
        subtitle = "Run 10-criteria background audit on passage translations",
        checked = prefs.enableAsyncQc,
        onCheckedChange = viewModel::updateEnableAsyncQc,
        testTag = "pref_auto_qc_switch"
    )

    SettingsToggleRow(
        title = "Save Recent Translation History",
        subtitle = "সাম্প্রতিক অনুবাদের তালিকা লোকাল সেশনে সংরক্ষণ করুন",
        checked = prefs.saveTranslationHistory,
        onCheckedChange = viewModel::updateSaveTranslationHistory,
        testTag = "pref_save_history_switch",
        isBanglaSubtitle = true
    )

    SettingsToggleRow(
        title = "Auto Pre-Translate Next Page",
        subtitle = "পাতা অনুবাদ হলেই পরের পাতা ব্যাকগ্রাউন্ডে ০ সেকেন্ডের জন্য রেডি রাখবে",
        checked = prefs.autoPreTranslateNextPage,
        onCheckedChange = viewModel::updateAutoPreTranslateNextPage,
        testTag = "pref_auto_pretranslate_switch",
        isBanglaSubtitle = true
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReadingPreferencesSectionContent(
    prefs: UserStudyPreferences,
    viewModel: LibraryViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Bangla Typography Style (বাংলা ফন্ট)", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "sans" to "Sans • হিন্দ শিলিগুড়ি",
                "serif" to "Serif • নোটো সেরিফ"
            ).forEach { (key, label) ->
                FilterChip(
                    selected = prefs.bnFontFamily.equals(key, ignoreCase = true),
                    onClick = { viewModel.updateBnFontFamily(key) },
                    label = {
                        Text(
                            text = label,
                            style = BanglaCaptionStyle.copy(fontFamily = resolveBanglaFontFamily(key)),
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("pref_bn_font_$key")
                )
            }
        }
    }

    SettingsSliderRow(
        title = "Reading & Translation Font Size",
        valueLabel = "${prefs.bnFontSize} sp",
        value = prefs.bnFontSize.toFloat(),
        valueRange = 13f..24f,
        steps = 10,
        onValueChange = { viewModel.updateBnFontSize(it.toInt()) },
        testTag = "pref_bn_font_size_slider"
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Line Height (লাইনের দূরত্ব)", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                1.4f to "1.4x Compact",
                1.6f to "1.6x Balanced",
                1.85f to "1.85x Relaxed"
            ).forEach { (mult, label) ->
                val isSelected = kotlin.math.abs(prefs.bnLineHeightMultiplier - mult) < 0.08f
                val tagKey = (mult * 100).toInt()
                FilterChip(
                    selected = isSelected,
                    onClick = { viewModel.updateBnLineHeightMultiplier(mult) },
                    label = { Text(label, maxLines = 1, softWrap = false) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("pref_bn_line_height_$tagKey")
                )
            }
        }
    }

    SettingsSliderRow(
        title = "Letter Spacing (অক্ষরের ফাঁক)",
        valueLabel = String.format(Locale.US, "%.1f sp", prefs.bnLetterSpacing),
        value = prefs.bnLetterSpacing,
        valueRange = 0f..1.5f,
        steps = 14,
        onValueChange = viewModel::updateBnLetterSpacing,
        testTag = "pref_bn_letter_spacing_slider"
    )

    SettingsSliderRow(
        title = "Paragraph Spacing (অনুচ্ছেদের দূরত্ব)",
        valueLabel = "${prefs.bnParagraphSpacing} dp",
        value = prefs.bnParagraphSpacing.toFloat(),
        valueRange = 4f..24f,
        steps = 9,
        onValueChange = { viewModel.updateBnParagraphSpacing(it.toInt()) },
        testTag = "pref_bn_paragraph_spacing_slider"
    )

    SettingsChipGroup(
        title = "Text Alignment (টেক্সট অ্যালাইনমেন্ট)",
        options = listOf("start" to "Left / Natural", "justify" to "Justified"),
        selectedKey = prefs.bnTextAlignment,
        onSelect = viewModel::updateBnTextAlignment,
        testTagPrefix = "pref_text_align_"
    )

    SettingsSliderRow(
        title = "Reading Column Width (পড়ার প্রস্থ)",
        valueLabel = "${(prefs.readingWidthPercent * 100).toInt()}%",
        value = prefs.readingWidthPercent,
        valueRange = 0.75f..1.0f,
        steps = 4,
        onValueChange = viewModel::updateReadingWidthPercent,
        testTag = "pref_reading_width_slider"
    )

    SettingsChipGroup(
        title = "PDF Page Turn & Flip Animation (পাতা উল্টানোর ধরন)",
        options = listOf("scroll" to "Continuous Scroll (স্ক্রল)", "flip" to "Page Flip (পাতা উল্টানো)"),
        selectedKey = prefs.pdfPageTurnMode,
        onSelect = viewModel::updatePdfPageTurnMode,
        testTagPrefix = "pref_page_turn_"
    )

    SettingsChipGroup(
        title = "Reader Page Background",
        options = listOf("night" to "Night Ink", "sepia" to "Warm Sepia", "paper" to "Ivory Paper"),
        selectedKey = prefs.readerPaperMode,
        onSelect = viewModel::updateReaderPaperMode,
        testTagPrefix = "pref_paper_mode_"
    )

    // Live Bangla Typography & Font-Size Preview Card (preserved & enhanced with spacing/alignment)
    val previewBg = when (prefs.readerPaperMode) {
        "paper" -> Color(0xFFFAF8F3)
        "sepia" -> Color(0xFFF4ECD8)
        else -> MaterialTheme.colorScheme.surface
    }
    val previewFg = when (prefs.readerPaperMode) {
        "paper" -> Color(0xFF1A1E24)
        "sepia" -> Color(0xFF2B2118)
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        color = previewBg,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pref_bn_typography_preview")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(prefs.readingWidthPercent.coerceIn(0.75f, 1.0f))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(prefs.bnParagraphSpacing.dp)
        ) {
            val previewStyle = resolveBanglaBodyStyle(
                fontSizeSp = prefs.bnFontSize,
                lineHeightMultiplier = prefs.bnLineHeightMultiplier,
                fontFamilyKey = prefs.bnFontFamily
            ).copy(
                letterSpacing = prefs.bnLetterSpacing.sp,
                textAlign = if (prefs.bnTextAlignment == "justify") TextAlign.Justify else TextAlign.Start
            )
            Text(
                text = "পদ্মার তীরে শ্রাবণের মেঘ জমেছে — গভীর পাঠ মনকে প্রশান্ত ও স্থির করে তোলে।",
                style = previewStyle,
                color = previewFg
            )
            Text(
                text = "বইপোকা স্টুডিও V15-এ আপনার পছন্দমতো ফন্ট, লাইন হাইট ও প্রস্থ রিয়েল-টাইমে দেখুন।",
                style = previewStyle,
                color = previewFg.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
internal fun AudioVoiceSectionContent(
    prefs: UserStudyPreferences,
    ttsState: TtsPlaybackState,
    viewModel: LibraryViewModel
) {
    SettingsChipGroup(
        title = "TTS Voice Engine (কণ্ঠস্বর ইঞ্জিন)",
        subtitle = "Gemini Flash TTS neural Bengali narration with automatic built-in Android TTS fallback.",
        options = listOf(
            "human_ai" to "Gemini AI",
            "cloud_natural" to "Gemini Fast",
            "device" to "Offline Device"
        ),
        selectedKey = prefs.banglaVoiceMode,
        onSelect = viewModel::updateBanglaVoiceMode,
        testTagPrefix = "pref_voice_mode_"
    )

    SettingsChipGroup(
        title = "Bangla Narrator Persona (৮টি স্টুডিও কণ্ঠ • ট্যাপ করে শুনুন)",
        options = BANGLA_VOICE_PERSONAS.map { it.id to it.banglaName },
        selectedKey = prefs.banglaVoicePersona,
        onSelect = viewModel::previewVoicePersona,
        testTagPrefix = "pref_voice_persona_",
        useBanglaLabel = true
    )

    SettingsChipGroup(
        title = "Narration Style (কণ্ঠের ভঙ্গি ও আবেগ)",
        subtitle = "Controls Gemini Flash TTS storytelling emotion, pauses & rhythm.",
        options = NARRATION_STYLE_PRESETS.map { it.id to it.banglaLabel },
        selectedKey = prefs.ttsNarrationStyle,
        onSelect = viewModel::updateTtsNarrationStyle,
        testTagPrefix = "pref_tts_style_",
        useBanglaLabel = true
    )

    SettingsChipGroup(
        title = "Bangla Accent (বাংলা উচ্চারণ)",
        options = BANGLA_ACCENT_OPTIONS,
        selectedKey = prefs.ttsBanglaAccent,
        onSelect = viewModel::updateTtsBanglaAccent,
        testTagPrefix = "pref_tts_accent_",
        useBanglaLabel = true
    )

    SettingsChipGroup(
        title = "AI Audio Quality (অডিও কোয়ালিটি)",
        options = listOf(
            "studio" to "Studio (Expressive)",
            "lite" to "Fast (Low Latency)"
        ),
        selectedKey = prefs.ttsAudioQuality,
        onSelect = viewModel::updateTtsAudioQuality,
        testTagPrefix = "pref_tts_quality_"
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SettingsMetricRow("Active Voice Engine", ttsState.activeEngineLabel)
            SettingsMetricRow(
                "Offline Bangla TTS Pack",
                if (ttsState.banglaVoiceAvailable) "Installed (${ttsState.availableDeviceVoiceCount} voices)" else "Not Installed (AI Voice Active)"
            )
            ttsState.statusNotice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }

    SettingsSliderRow(
        title = "Speaking Speed (বলার গতি)",
        valueLabel = "${String.format(Locale.US, "%.2g", prefs.ttsSpeed)}x",
        value = prefs.ttsSpeed,
        valueRange = 0.7f..1.6f,
        steps = 8,
        onValueChange = viewModel::updateTtsSpeed,
        testTag = "pref_tts_speed_slider"
    )

    SettingsSliderRow(
        title = "Voice Pitch (কণ্ঠের পিচ)",
        valueLabel = "${String.format(Locale.US, "%.2f", prefs.ttsPitch)}x",
        value = prefs.ttsPitch,
        valueRange = 0.75f..1.35f,
        steps = 11,
        onValueChange = viewModel::updateTtsPitch,
        testTag = "pref_tts_pitch_slider"
    )

    SettingsSliderRow(
        title = "Narration Volume (ভলিউম)",
        valueLabel = "${(prefs.ttsVolume * 100).toInt()}%",
        value = prefs.ttsVolume,
        valueRange = 0.2f..1.0f,
        steps = 7,
        onValueChange = viewModel::updateTtsVolume,
        testTag = "pref_tts_volume_slider"
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    SettingsToggleRow(
        title = "Background Audiobook Playback",
        subtitle = "স্ক্রিন লক থাকলেও বাংলা রিড-অ্যালং অডিওবুক চলতে থাকবে",
        checked = prefs.backgroundAudioEnabled,
        onCheckedChange = viewModel::updateBackgroundAudioEnabled,
        testTag = "pref_background_audio_switch",
        isBanglaSubtitle = true
    )

    SettingsToggleRow(
        title = "Auto-Play Translation Audio",
        subtitle = "অনুবাদ শেষ হলে স্বয়ংক্রিয়ভাবে বাংলা কণ্ঠে শোনাবে",
        checked = prefs.bnAutoPlay,
        onCheckedChange = viewModel::updateBnAutoPlay,
        testTag = "pref_autoplay_switch",
        isBanglaSubtitle = true
    )
}
