package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.cloud.onGoogleSignInClicked
import com.example.data.cloud.signOutGoogleAccount
import com.example.ui.theme.BanglaCaptionStyle
import com.example.viewmodel.LibraryViewModel
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ProfileSyncScreen(
    viewModel: LibraryViewModel,
    currentUser: FirebaseUser?,
    onAuthCompleted: () -> Unit,
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dashboard by viewModel.dashboardState.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var signInLoading by remember { mutableStateOf(false) }
    var deletingAccount by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var highlightedCategory by remember { mutableStateOf<SettingsCategoryId?>(null) }

    val prefs = dashboard.preferences

    val searchResults by remember(searchQuery, prefs.developerModeEnabled) {
        derivedStateOf {
            SettingsV13Catalog.search(searchQuery, prefs.developerModeEnabled)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(highlightedCategory) {
        if (highlightedCategory != null) {
            delay(1800L)
            highlightedCategory = null
        }
    }

    // Category index mapping in LazyColumn:
    // 0: Header, 1: Search Bar, 2: Quick Jump Row, 3..12: Categories A..J
    val categoryOrder = remember { SettingsCategoryId.entries }
    var expandedCategories by remember {
        mutableStateOf(
            setOf(
                SettingsCategoryId.ACCOUNT_SYNC,
                SettingsCategoryId.APPEARANCE,
                SettingsCategoryId.AI_TRANSLATION,
                SettingsCategoryId.READING
            )
        )
    }

    fun toggleCategoryExpanded(category: SettingsCategoryId) {
        expandedCategories = if (category in expandedCategories) {
            expandedCategories - category
        } else {
            expandedCategories + category
        }
    }

    fun isSectionExpanded(category: SettingsCategoryId): Boolean =
        searchQuery.isNotBlank() || category in expandedCategories || highlightedCategory == category

    fun jumpToCategory(category: SettingsCategoryId) {
        val offset = 3 + categoryOrder.indexOf(category).coerceAtLeast(0)
        searchQuery = ""
        expandedCategories = expandedCategories + category
        highlightedCategory = category
        scope.launch {
            listState.animateScrollToItem(offset)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .testTag("profile_sync_scroll_column"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Item 0: Header
                item(key = "settings_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_boipoka_logo),
                            contentDescription = "BoiPoka Studio logo",
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Settings & Studio",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("profile_sync_header_title")
                            )
                            Text(
                                text = "সেটিংস, AI অনুবাদ, অডিও ও ক্লাউড সিঙ্ক",
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // Item 1: Offline Bilingual Settings Search Bar + Instant Results
                item(key = "settings_search_bar") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it }
                        )

                        if (searchQuery.isNotBlank()) {
                            if (searchResults.isEmpty()) {
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_search_empty")
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SearchOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(28.dp)
                                        )
                                        Text(
                                            text = "No matching settings found",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "\"$searchQuery\"-এর জন্য কোনো সেটিংস পাওয়া যায়নি। অন্য শব্দ যেমন Theme, Font, TTS, Cache বা ফন্ট লিখে খুঁজুন।",
                                            style = BanglaCaptionStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_search_results_card")
                                ) {
                                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                                        searchResults.forEachIndexed { idx, entry ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .defaultMinSize(minHeight = 52.dp)
                                                    .clickable { jumpToCategory(entry.categoryId) }
                                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                                    .testTag("settings_search_result_${entry.id}"),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = entry.titleEn,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = "${entry.titleBn} • ${entry.categoryId.titleEn}",
                                                        style = BanglaCaptionStyle,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                    contentDescription = "Open ${entry.titleEn}",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (idx < searchResults.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(horizontal = 16.dp),
                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Item 2: Horizontal Category Quick-Jump Row
                item(key = "settings_quick_jump") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_category_quick_jump")
                    ) {
                        items(categoryOrder, key = { it.name }) { cat ->
                            FilterChip(
                                selected = highlightedCategory == cat,
                                onClick = { jumpToCategory(cat) },
                                label = { Text(cat.shortLabel, maxLines = 1, softWrap = false) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .testTag("settings_jump_${cat.name.lowercase()}")
                            )
                        }
                    }
                }

                // A. Account & Cloud Sync
                item(key = SettingsCategoryId.ACCOUNT_SYNC.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.ACCOUNT_SYNC,
                        icon = iconForCategory(SettingsCategoryId.ACCOUNT_SYNC),
                        badgeText = if (currentUser != null) "Connected" else "Local",
                        highlighted = highlightedCategory == SettingsCategoryId.ACCOUNT_SYNC,
                        expanded = isSectionExpanded(SettingsCategoryId.ACCOUNT_SYNC),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.ACCOUNT_SYNC) }
                    ) {
                        AccountSyncSectionContent(
                            dashboard = dashboard,
                            syncState = syncState,
                            currentUser = currentUser,
                            signInLoading = signInLoading,
                            authErrorMessage = authErrorMessage,
                            deletingAccount = deletingAccount,
                            onGoogleSignIn = {
                                authErrorMessage = null
                                signInLoading = true
                                onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    onAuthSuccess = {
                                        signInLoading = false
                                        onAuthCompleted()
                                    },
                                    onAuthError = { msg ->
                                        signInLoading = false
                                        authErrorMessage = msg
                                    },
                                    scope = scope,
                                    onAuthCancelled = { signInLoading = false }
                                )
                            },
                            onSyncNow = { viewModel.syncWithCloud() },
                            onSignOut = {
                                signOutGoogleAccount(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onBeforeSignOut = { viewModel.resetSyncState() },
                                    onSignOutComplete = onSignedOut
                                )
                            },
                            onDeleteAccount = {
                                deletingAccount = true
                                viewModel.deleteCloudAccountAndData(
                                    onComplete = {
                                        deletingAccount = false
                                        signOutGoogleAccount(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            onBeforeSignOut = { viewModel.resetSyncState() },
                                            onSignOutComplete = onSignedOut
                                        )
                                    },
                                    onError = { deletingAccount = false }
                                )
                            }
                        )
                    }
                }

                // B. Appearance & Personalization
                item(key = SettingsCategoryId.APPEARANCE.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.APPEARANCE,
                        icon = iconForCategory(SettingsCategoryId.APPEARANCE),
                        badgeText = prefs.themeMode.uppercase(),
                        highlighted = highlightedCategory == SettingsCategoryId.APPEARANCE,
                        expanded = isSectionExpanded(SettingsCategoryId.APPEARANCE),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.APPEARANCE) }
                    ) {
                        AppearanceSectionContent(prefs = prefs, viewModel = viewModel)
                    }
                }

                // C. AI & Translation
                item(key = SettingsCategoryId.AI_TRANSLATION.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.AI_TRANSLATION,
                        icon = iconForCategory(SettingsCategoryId.AI_TRANSLATION),
                        badgeText = "24 Languages",
                        highlighted = highlightedCategory == SettingsCategoryId.AI_TRANSLATION,
                        expanded = isSectionExpanded(SettingsCategoryId.AI_TRANSLATION),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.AI_TRANSLATION) }
                    ) {
                        AiTranslationSectionContent(prefs = prefs, viewModel = viewModel)
                    }
                }

                // D. Reading Preferences
                item(key = SettingsCategoryId.READING.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.READING,
                        icon = iconForCategory(SettingsCategoryId.READING),
                        badgeText = "${prefs.bnFontSize}sp",
                        highlighted = highlightedCategory == SettingsCategoryId.READING,
                        expanded = isSectionExpanded(SettingsCategoryId.READING),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.READING) }
                    ) {
                        ReadingPreferencesSectionContent(prefs = prefs, viewModel = viewModel)
                    }
                }

                // E. Audio & Voice
                item(key = SettingsCategoryId.AUDIO_VOICE.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.AUDIO_VOICE,
                        icon = iconForCategory(SettingsCategoryId.AUDIO_VOICE),
                        badgeText = "AI TTS",
                        highlighted = highlightedCategory == SettingsCategoryId.AUDIO_VOICE,
                        expanded = isSectionExpanded(SettingsCategoryId.AUDIO_VOICE),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.AUDIO_VOICE) }
                    ) {
                        AudioVoiceSectionContent(prefs = prefs, ttsState = ttsState, viewModel = viewModel)
                    }
                }

                // F. Reading Habits
                item(key = SettingsCategoryId.READING_HABITS.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.READING_HABITS,
                        icon = iconForCategory(SettingsCategoryId.READING_HABITS),
                        badgeText = "${prefs.dailyReadingGoalMinutes}m/day",
                        highlighted = highlightedCategory == SettingsCategoryId.READING_HABITS,
                        expanded = isSectionExpanded(SettingsCategoryId.READING_HABITS),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.READING_HABITS) }
                    ) {
                        ReadingHabitsSectionContent(
                            prefs = prefs,
                            viewModel = viewModel,
                            onShowMessage = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        )
                    }
                }

                // G. Reading Statistics
                item(key = SettingsCategoryId.READING_STATS.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.READING_STATS,
                        icon = iconForCategory(SettingsCategoryId.READING_STATS),
                        badgeText = formatStreakBadge(prefs.studyStreakDays),
                        highlighted = highlightedCategory == SettingsCategoryId.READING_STATS,
                        expanded = isSectionExpanded(SettingsCategoryId.READING_STATS),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.READING_STATS) }
                    ) {
                        ReadingStatisticsSectionContent(dashboard = dashboard, viewModel = viewModel)
                    }
                }

                // H. Performance & Storage
                item(key = SettingsCategoryId.PERFORMANCE_STORAGE.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.PERFORMANCE_STORAGE,
                        icon = iconForCategory(SettingsCategoryId.PERFORMANCE_STORAGE),
                        badgeText = SettingsV13Catalog.formatBytesHuman(dashboard.storageBreakdown.totalCacheBytes),
                        highlighted = highlightedCategory == SettingsCategoryId.PERFORMANCE_STORAGE,
                        expanded = isSectionExpanded(SettingsCategoryId.PERFORMANCE_STORAGE),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.PERFORMANCE_STORAGE) }
                    ) {
                        PerformanceStorageSectionContent(dashboard = dashboard, viewModel = viewModel)
                    }
                }

                // I. Advanced & Developer Settings
                item(key = SettingsCategoryId.ADVANCED_DEV.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.ADVANCED_DEV,
                        icon = iconForCategory(SettingsCategoryId.ADVANCED_DEV),
                        badgeText = if (prefs.developerModeEnabled) "ON" else "OFF",
                        highlighted = highlightedCategory == SettingsCategoryId.ADVANCED_DEV,
                        expanded = isSectionExpanded(SettingsCategoryId.ADVANCED_DEV),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.ADVANCED_DEV) }
                    ) {
                        AdvancedDeveloperSectionContent(
                            prefs = prefs,
                            viewModel = viewModel,
                            onShowMessage = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        )
                    }
                }

                // J. About BoiPoka
                item(key = SettingsCategoryId.ABOUT.name) {
                    SettingsSectionCard(
                        categoryId = SettingsCategoryId.ABOUT,
                        icon = iconForCategory(SettingsCategoryId.ABOUT),
                        badgeText = "v${BuildConfig.VERSION_NAME}",
                        highlighted = highlightedCategory == SettingsCategoryId.ABOUT,
                        expanded = isSectionExpanded(SettingsCategoryId.ABOUT),
                        onToggleExpand = { toggleCategoryExpanded(SettingsCategoryId.ABOUT) }
                    ) {
                        AboutBoiPokaSectionContent(
                            onShowMessage = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        )
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

private fun iconForCategory(category: SettingsCategoryId): ImageVector = when (category) {
    SettingsCategoryId.ACCOUNT_SYNC -> Icons.Default.AccountCircle
    SettingsCategoryId.APPEARANCE -> Icons.Default.Palette
    SettingsCategoryId.AI_TRANSLATION -> Icons.Default.Translate
    SettingsCategoryId.READING -> Icons.AutoMirrored.Filled.MenuBook
    SettingsCategoryId.AUDIO_VOICE -> Icons.Default.GraphicEq
    SettingsCategoryId.READING_HABITS -> Icons.Default.NotificationsActive
    SettingsCategoryId.READING_STATS -> Icons.Default.BarChart
    SettingsCategoryId.PERFORMANCE_STORAGE -> Icons.Default.Speed
    SettingsCategoryId.ADVANCED_DEV -> Icons.Default.Code
    SettingsCategoryId.ABOUT -> Icons.Default.Info
}
