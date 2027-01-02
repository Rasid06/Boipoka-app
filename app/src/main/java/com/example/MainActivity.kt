package com.example

import android.content.ComponentCallbacks2
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.ai.configureAppCheck
import com.example.data.cloud.attemptAutoSignIn
import com.example.data.cloud.safeAuthStateFlow
import com.example.data.cloud.safeFirebaseAuthOrNull
import com.example.ui.screens.FlashcardScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProfileSyncScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.WordbookScreen
import com.example.ui.theme.BanglaReadingTypographyConfig
import com.example.ui.theme.BoiPokaTheme
import com.example.ui.theme.BoiPokaUiStrings
import com.example.ui.theme.LocalBanglaReadingConfig
import com.example.ui.theme.LocalBoiPokaStrings
import com.example.ui.theme.LocalReduceAnimations
import com.example.viewmodel.AppContainer
import com.example.viewmodel.FlashcardViewModel
import com.example.viewmodel.LibraryViewModel
import com.example.viewmodel.ReaderViewModel
import com.example.viewmodel.WordbookViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

private const val ROUTE_LIBRARY = "library"
private const val ROUTE_WORDBOOK = "wordbook"
private const val ROUTE_FLASHCARDS = "flashcards"
private const val ROUTE_SYNC = "sync"
private const val ROUTE_READER = "reader/{bookId}"

private data class TopLevelTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelTabs = listOf(
    TopLevelTab(
        route = ROUTE_LIBRARY,
        labelRes = R.string.nav_library,
        selectedIcon = Icons.AutoMirrored.Filled.MenuBook,
        unselectedIcon = Icons.AutoMirrored.Outlined.MenuBook,
        testTag = "nav_tab_library"
    ),
    TopLevelTab(
        route = ROUTE_WORDBOOK,
        labelRes = R.string.nav_wordbook,
        selectedIcon = Icons.Default.Translate,
        unselectedIcon = Icons.Outlined.Translate,
        testTag = "nav_tab_wordbook"
    ),
    TopLevelTab(
        route = ROUTE_FLASHCARDS,
        labelRes = R.string.nav_flashcards,
        selectedIcon = Icons.Default.Style,
        unselectedIcon = Icons.Outlined.Style,
        testTag = "nav_tab_flashcards"
    ),
    TopLevelTab(
        route = ROUTE_SYNC,
        labelRes = R.string.nav_sync,
        selectedIcon = Icons.Default.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_tab_sync"
    )
)

object ReaderHardwareKeyBridge {
    /**
     * Registered while ReaderScreen is active with volume-key page turning enabled (and audio idle).
     * Receives +1 for Volume Down (next page) or -1 for Volume Up (previous page).
     */
    @Volatile
    var onVolumeKeyPageTurn: ((Int) -> Boolean)? = null
}

class MainActivity : ComponentActivity() {
    private var consumedVolumeDown = false
    private var consumedVolumeUp = false

    private val _incomingPdfUri = MutableStateFlow<Uri?>(null)
    private val incomingPdfUri: StateFlow<Uri?> = _incomingPdfUri.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE any UI or Firebase calls
        configureAppCheck(this, intent)

        if (savedInstanceState == null) {
            handleExternalPdfIntent(intent)
        }
        enableEdgeToEdge()

        setContent {
            BoiPokaStudioApp(
                incomingPdfUriFlow = incomingPdfUri,
                onConsumeIncomingPdfUri = { _incomingPdfUri.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternalPdfIntent(intent)
    }

    private fun handleExternalPdfIntent(intent: Intent?) {
        val uri = extractExternalPdfUri(intent)
        if (uri != null) {
            _incomingPdfUri.value = uri
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val handler = ReaderHardwareKeyBridge.onVolumeKeyPageTurn
        if (handler != null) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    val handled = handler(1)
                    consumedVolumeDown = handled
                    if (handled) return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    val handled = handler(-1)
                    consumedVolumeUp = handled
                    if (handled) return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (consumedVolumeDown) {
                consumedVolumeDown = false
                return true
            }
            KeyEvent.KEYCODE_VOLUME_UP -> if (consumedVolumeUp) {
                consumedVolumeUp = false
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                AppContainer.trimMemoryIfCreated(aggressive = true)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                AppContainer.trimMemoryIfCreated(aggressive = false)
            }
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun extractExternalPdfUri(intent: Intent?): Uri? {
            if (intent == null) return null
            return when (intent.action) {
                Intent.ACTION_VIEW -> intent.data
                Intent.ACTION_SEND -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                }
                else -> null
            }
        }
    }
}

@Composable
fun BoiPokaStudioApp(
    incomingPdfUriFlow: StateFlow<Uri?>? = null,
    onConsumeIncomingPdfUri: () -> Unit = {}
) {
    val context = LocalContext.current
    val container = remember(context) { AppContainer.getInstance(context) }
    val auth = remember { safeFirebaseAuthOrNull() }
    val currentUser by remember(auth) { safeAuthStateFlow(auth) }
        .collectAsStateWithLifecycle(initialValue = auth?.currentUser)

    // Silent auto-sign-in attempt on cold launch for previously authorized Google accounts;
    // falls back seamlessly into Guest / Local-Only Mode if unauthenticated.
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val credentialManager = CredentialManager.create(context)
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {},
            onUnauthenticated = {},
            scope = scope
        )
    }

    val prefs by container.preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = com.example.data.local.UserStudyPreferences()
    )

    // Keep global Bangla human voice configuration synchronized with user preferences
    LaunchedEffect(
        prefs.banglaVoiceMode,
        prefs.banglaVoicePersona,
        prefs.ttsSpeed,
        prefs.ttsPitch,
        prefs.ttsVolume,
        prefs.ttsAudioQuality,
        prefs.ttsNarrationStyle,
        prefs.ttsBanglaAccent
    ) {
        container.ttsManager.configureVoice(prefs.banglaVoiceMode, prefs.banglaVoicePersona)
        container.ttsManager.setSpeechRate(prefs.ttsSpeed)
        container.ttsManager.setPitch(prefs.ttsPitch)
        container.ttsManager.setVolume(prefs.ttsVolume)
        container.ttsManager.setAudioQuality(prefs.ttsAudioQuality)
        container.ttsManager.setNarrationStyle(prefs.ttsNarrationStyle)
        container.ttsManager.setBanglaAccent(prefs.ttsBanglaAccent)
    }

    val libraryViewModel: LibraryViewModel = viewModel(
        key = "library_${currentUser?.uid ?: "guest"}",
        factory = viewModelFactory {
            initializer {
                LibraryViewModel(
                    bookDao = container.bookDao,
                    wordDao = container.wordDao,
                    pageAiCacheDao = container.pageAiCacheDao,
                    glossaryDao = container.glossaryDao,
                    pdfManager = container.pdfManager,
                    aiRepository = container.aiRepository,
                    ttsManager = container.ttsManager,
                    preferencesRepository = container.preferencesRepository,
                    cloudSyncRepository = container.cloudSyncRepository,
                    readingSessionDao = container.readingSessionDao,
                    onDeviceTranslator = container.onDeviceTranslator,
                    bookChatDao = container.bookChatDao,
                    storyRecapDao = container.storyRecapDao
                )
            }
        }
    )

    val wordbookViewModel: WordbookViewModel = viewModel(
        key = "wordbook_${currentUser?.uid ?: "guest"}",
        factory = viewModelFactory {
            initializer {
                WordbookViewModel(
                    wordDao = container.wordDao,
                    aiRepository = container.aiRepository,
                    ttsManager = container.ttsManager,
                    preferencesRepository = container.preferencesRepository,
                    cloudSyncRepository = container.cloudSyncRepository,
                    pageAiCacheDao = container.pageAiCacheDao
                )
            }
        }
    )

    val flashcardViewModel: FlashcardViewModel = viewModel(
        key = "flashcard_${currentUser?.uid ?: "guest"}",
        factory = viewModelFactory {
            initializer {
                FlashcardViewModel(
                    wordDao = container.wordDao,
                    ttsManager = container.ttsManager,
                    preferencesRepository = container.preferencesRepository
                )
            }
        }
    )

    // Automatically merge/sync local Room data whenever a Google user signs in
    currentUser?.uid?.let { uid ->
        key(uid) {
            LaunchedEffect(uid) {
                libraryViewModel.syncWithCloud()
            }
        }
    }

    val uiStrings = remember(prefs.uiLanguage) { BoiPokaUiStrings.forLanguageMode(prefs.uiLanguage) }
    val readingConfig = remember(
        prefs.bnFontSize,
        prefs.bnLineHeightMultiplier,
        prefs.bnFontFamily,
        prefs.bnLetterSpacing,
        prefs.bnParagraphSpacing,
        prefs.bnTextAlignment,
        prefs.readingWidthPercent
    ) { BanglaReadingTypographyConfig.fromPreferences(prefs) }

    CompositionLocalProvider(
        LocalBoiPokaStrings provides uiStrings,
        LocalReduceAnimations provides prefs.reduceAnimations,
        LocalBanglaReadingConfig provides readingConfig
    ) {
        BoiPokaTheme(
            themeMode = prefs.themeMode,
            accentColorPreset = prefs.accentColorPreset
        ) {
            val navController = rememberNavController()
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route
            val showPrimaryChrome = currentRoute in topLevelTabs.map { it.route }

            val tabLabelForRoute: @Composable (String, Int) -> String = { route, fallbackRes ->
                when (route) {
                    ROUTE_LIBRARY -> uiStrings.navLibrary
                    ROUTE_WORDBOOK -> uiStrings.navWordbook
                    ROUTE_FLASHCARDS -> uiStrings.navFlashcards
                    ROUTE_SYNC -> uiStrings.navAccount
                    else -> stringResource(fallbackRes)
                }
            }

            // Handle "Open With BoiPoka" PDFs from File Manager, WhatsApp, Telegram, or Downloads
            val pendingPdfUri by (incomingPdfUriFlow ?: remember { MutableStateFlow(null) })
                .collectAsStateWithLifecycle(initialValue = null)
            LaunchedEffect(pendingPdfUri) {
                val uri = pendingPdfUri ?: return@LaunchedEffect
                onConsumeIncomingPdfUri()
                libraryViewModel.importPdf(uri) { importedBookId ->
                    navController.navigate("reader/$importedBookId") {
                        launchSingleTop = true
                    }
                }
            }

            val navigateTopLevel: (String) -> Unit = { route ->
                navController.navigate(route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 680.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        if (showPrimaryChrome && !useNavigationRail) {
                            Column {
                                HorizontalDivider(
                                    thickness = 0.8.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                )
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    tonalElevation = 0.dp,
                                    modifier = Modifier.defaultMinSize(minHeight = 68.dp)
                                ) {
                                    topLevelTabs.forEach { tab ->
                                        val selected = currentRoute == tab.route
                                        val tabLabel = tabLabelForRoute(tab.route, tab.labelRes)
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { navigateTopLevel(tab.route) },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            ),
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = tabLabel
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = tabLabel,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                    ),
                                                    maxLines = 1
                                                )
                                            },
                                            modifier = Modifier.testTag(tab.testTag)
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (showPrimaryChrome && useNavigationRail) {
                            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                                topLevelTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    val tabLabel = tabLabelForRoute(tab.route, tab.labelRes)
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateTopLevel(tab.route) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tabLabel
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = tabLabel,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }

                    val reduceMotion = prefs.reduceAnimations
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_LIBRARY,
                        enterTransition = {
                            if (reduceMotion) EnterTransition.None
                            else if (targetState.destination.route == ROUTE_READER) {
                                fadeIn(tween(240)) + slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 8 }
                            } else {
                                fadeIn(tween(180))
                            }
                        },
                        exitTransition = {
                            if (reduceMotion) ExitTransition.None
                            else if (initialState.destination.route == ROUTE_READER) {
                                fadeOut(tween(200)) + slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 8 }
                            } else {
                                fadeOut(tween(150))
                            }
                        },
                        popEnterTransition = {
                            if (reduceMotion) EnterTransition.None else fadeIn(tween(190))
                        },
                        popExitTransition = {
                            if (reduceMotion) ExitTransition.None
                            else fadeOut(tween(200)) + slideOutHorizontally(tween(230, easing = FastOutSlowInEasing)) { it / 8 }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(ROUTE_LIBRARY) {
                            LibraryScreen(
                                viewModel = libraryViewModel,
                                isSignedIn = currentUser != null,
                                userDisplayName = currentUser?.displayName,
                                onOpenBook = { bookId ->
                                    navController.navigate("reader/$bookId")
                                },
                                onNavigateWordbook = { navigateTopLevel(ROUTE_WORDBOOK) },
                                onNavigateFlashcards = { navigateTopLevel(ROUTE_FLASHCARDS) },
                                onNavigateSync = { navigateTopLevel(ROUTE_SYNC) }
                            )
                        }

                        composable(ROUTE_WORDBOOK) {
                            WordbookScreen(viewModel = wordbookViewModel)
                        }

                        composable(ROUTE_FLASHCARDS) {
                            FlashcardScreen(viewModel = flashcardViewModel)
                        }

                        composable(ROUTE_SYNC) {
                            ProfileSyncScreen(
                                viewModel = libraryViewModel,
                                currentUser = currentUser,
                                onAuthCompleted = {
                                    // LaunchedEffect(uid) triggers automatic local-to-cloud merge
                                },
                                onSignedOut = {
                                    libraryViewModel.resetSyncState()
                                }
                            )
                        }

                        composable(
                            route = ROUTE_READER,
                            arguments = listOf(navArgument("bookId") { type = NavType.StringType })
                        ) { entry ->
                            val bookId = entry.arguments?.getString("bookId").orEmpty()
                            val readerViewModel: ReaderViewModel = viewModel(
                                key = "reader_$bookId",
                                factory = viewModelFactory {
                                    initializer {
                                        ReaderViewModel(
                                            bookId = bookId,
                                            bookDao = container.bookDao,
                                            wordDao = container.wordDao,
                                            pageAiCacheDao = container.pageAiCacheDao,
                                            glossaryDao = container.glossaryDao,
                                            pdfManager = container.pdfManager,
                                            aiRepository = container.aiRepository,
                                            ttsManager = container.ttsManager,
                                            preferencesRepository = container.preferencesRepository,
                                            cloudSyncRepository = container.cloudSyncRepository,
                                            readingSessionDao = container.readingSessionDao,
                                            storyRecapDao = container.storyRecapDao,
                                            onDeviceTranslator = container.onDeviceTranslator,
                                            bookChatDao = container.bookChatDao,
                                            appContext = context.applicationContext
                                        )
                                    }
                                }
                            )
                            ReaderScreen(
                                viewModel = readerViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenConvertedBook = { newBookId ->
                                    navController.navigate("reader/$newBookId")
                                }
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}
