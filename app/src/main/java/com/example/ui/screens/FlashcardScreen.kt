package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.language.LanguageRegistry
import com.example.data.local.UserStudyPreferences
import com.example.data.local.WordEntryEntity
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.BanglaHeadlineStyle
import com.example.ui.theme.LocalReduceAnimations
import com.example.ui.theme.adaptiveMasteryAmber
import com.example.ui.theme.adaptiveMasteryEmerald
import com.example.viewmodel.FlashcardSessionState
import com.example.viewmodel.FlashcardViewModel
import com.example.viewmodel.ReviewRating
import com.example.viewmodel.StudyDeckMode
import com.example.viewmodel.StudyDrillType

@Composable
fun FlashcardScreen(
    viewModel: FlashcardViewModel,
    modifier: Modifier = Modifier
) {
    val allWords by viewModel.allWords.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val studyPrefs by viewModel.studyPreferences.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val exportAnkiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/tab-separated-values")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportAnkiDeck(context, uri)
    }
    val importAnkiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importAnkiDeck(context, uri)
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(ttsState.errorMessage) {
        ttsState.errorMessage?.let { errMsg ->
            snackbarHostState.showSnackbar(errMsg)
            viewModel.clearTtsError()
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
            when {
                session.sessionCompleted -> {
                    SessionCompletedView(
                        session = session,
                        studyPrefs = studyPrefs,
                        onStudyAgain = { viewModel.startSession(session.deckMode, session.drillType) },
                        onDone = { viewModel.exitSession() }
                    )
                }
                session.sessionActive && session.currentCard != null -> {
                    val activeCard = session.currentCard
                    if (activeCard != null) {
                        if (session.drillType == StudyDrillType.FLIP) {
                            ActiveFlashcardStudyView(
                                session = session,
                                card = activeCard,
                                studyPrefs = studyPrefs,
                                onFlip = { viewModel.toggleReveal() },
                                onRate = { viewModel.rateCurrentCard(it) },
                                onSpeakFront = { viewModel.speakFront(it) },
                                onSpeakBack = { viewModel.speakBackBangla(it) },
                                onShuffle = { viewModel.shuffleCurrentSession() },
                                onExit = { viewModel.exitSession() }
                            )
                        } else {
                            FlashcardInteractiveDrillView(
                                session = session,
                                card = activeCard,
                                allWords = allWords,
                                onRate = { viewModel.rateCurrentCard(it) },
                                onSpeakFront = { viewModel.speakFront(it) },
                                onSpeakBack = { viewModel.speakBackBangla(it) },
                                onShuffle = { viewModel.shuffleCurrentSession() },
                                onExit = { viewModel.exitSession() }
                            )
                        }
                    }
                }
                else -> {
                    FlashcardLobbyView(
                        allWords = allWords,
                        studyPrefs = studyPrefs,
                        selectedMode = session.deckMode,
                        selectedDrillType = session.drillType,
                        onSelectMode = { viewModel.selectDeckMode(it) },
                        onSelectDrillType = { viewModel.selectDrillType(it) },
                        onStartSession = { viewModel.startSession(session.deckMode, session.drillType) },
                        onExportAnki = { exportAnkiLauncher.launch("boipoka_anki_deck.tsv") },
                        onImportAnki = { importAnkiLauncher.launch(arrayOf("text/*", "text/tab-separated-values", "text/csv", "*/*")) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlashcardLobbyView(
    allWords: List<WordEntryEntity>,
    studyPrefs: UserStudyPreferences,
    selectedMode: StudyDeckMode,
    selectedDrillType: StudyDrillType,
    onSelectMode: (StudyDeckMode) -> Unit,
    onSelectDrillType: (StudyDrillType) -> Unit,
    onStartSession: () -> Unit,
    onExportAnki: () -> Unit,
    onImportAnki: () -> Unit
) {
    val emeraldAccent = adaptiveMasteryEmerald()
    val amberAccent = adaptiveMasteryAmber()
    val now = System.currentTimeMillis()
    val dueCount = allWords.count { it.nextReviewAtMillis <= now }
    val masteredCount = allWords.count { it.masteryLevel >= 4 }
    val starredCount = allWords.count { it.starred }
    val goalProgress = (studyPrefs.todayReviewedCount.toFloat() / studyPrefs.dailyGoal.coerceAtLeast(1).toFloat())
        .coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Flashcard Studio",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "স্পেসড রিপিটিশন শব্দ অনুশীলন • Offline SM-2",
                    style = BanglaCaptionStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                color = amberAccent.copy(alpha = 0.18f),
                shape = RoundedCornerShape(50),
                modifier = Modifier.testTag("flashcard_streak_badge")
            ) {
                Text(
                    text = "🔥 ${studyPrefs.studyStreakDays.coerceAtLeast(1)}d Streak",
                    style = MaterialTheme.typography.labelLarge,
                    color = amberAccent,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Daily Streak & Goal Progress Banner
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("flashcard_daily_streak_banner")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Today's SM-2 Study Goal",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${studyPrefs.todayReviewedCount} / ${studyPrefs.dailyGoal} cards",
                        style = MaterialTheme.typography.labelMedium,
                        color = emeraldAccent,
                        modifier = Modifier.testTag("flashcard_daily_goal_progress")
                    )
                }
                LinearProgressIndicator(
                    progress = { goalProgress },
                    color = emeraldAccent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                )
            }
        }

        Card(
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Image(
                    painter = painterResource(id = R.drawable.img_flashcard_study),
                    contentDescription = stringResource(R.string.cd_flashcard_hero),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(118.dp)
                )
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DeckMetric("Due Now", "$dueCount", MaterialTheme.colorScheme.secondary)
                        DeckMetric("Mastered", "$masteredCount", emeraldAccent)
                        DeckMetric("Total Cards", "${allWords.size}", MaterialTheme.colorScheme.primary)
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StudyDeckMode.entries.forEach { mode ->
                            val countSuffix = when (mode) {
                                StudyDeckMode.DUE -> if (dueCount > 0) " ($dueCount)" else ""
                                StudyDeckMode.ALL -> " (${allWords.size})"
                                StudyDeckMode.STARRED -> " ($starredCount)"
                            }
                            FilterChip(
                                selected = selectedMode == mode,
                                onClick = { onSelectMode(mode) },
                                label = { Text("${mode.label}$countSuffix", maxLines = 1, softWrap = false) },
                                modifier = Modifier.testTag("deck_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    // V14 Drill Mode Selector — balanced 2x2 grid (Flip, MCQ Quiz / Listening, Spelling)
                    Text(
                        text = "Study Mode (অনুশীলনের ধরন)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StudyDrillType.entries.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { drill ->
                                    val selected = selectedDrillType == drill
                                    val drillIcon = when (drill) {
                                        StudyDrillType.FLIP -> Icons.Default.Style
                                        StudyDrillType.MCQ_QUIZ -> Icons.Default.Quiz
                                        StudyDrillType.LISTENING -> Icons.Default.Headphones
                                        StudyDrillType.TYPING -> Icons.Default.Keyboard
                                    }
                                    Surface(
                                        onClick = { onSelectDrillType(drill) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        border = BorderStroke(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("drill_type_${drill.name.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = drillIcon,
                                                contentDescription = null,
                                                tint = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = drill.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onStartSession,
                        enabled = allWords.isNotEmpty() && (selectedMode != StudyDeckMode.STARRED || starredCount > 0),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_flashcard_session_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (allWords.isEmpty()) "Save Words in Wordbook First"
                            else "Start ${selectedDrillType.label}"
                        )
                    }

                    // Anki .TSV Export & .TSV/.CSV Import Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onExportAnki,
                            enabled = allWords.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_anki_tsv_button")
                        ) {
                            Text(
                                text = "Export (.tsv)",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onImportAnki,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("import_anki_csv_button")
                        ) {
                            Text(
                                text = "Import TSV",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckMetric(label: String, value: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            color = accent
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ActiveFlashcardStudyView(
    session: FlashcardSessionState,
    card: WordEntryEntity,
    studyPrefs: UserStudyPreferences,
    onFlip: () -> Unit,
    onRate: (ReviewRating) -> Unit,
    onSpeakFront: (WordEntryEntity) -> Unit,
    onSpeakBack: (WordEntryEntity) -> Unit,
    onShuffle: () -> Unit,
    onExit: () -> Unit
) {
    val emeraldAccent = adaptiveMasteryEmerald()
    val amberAccent = adaptiveMasteryAmber()
    val reduceMotion = LocalReduceAnimations.current
    val rotation by animateFloatAsState(
        targetValue = if (session.revealed) 180f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 360),
        label = "flashcard_flip"
    )
    val showFrontSide by remember { derivedStateOf { rotation <= 90f } }
    val total = session.queue.size.coerceAtLeast(1)
    val progress = (session.currentIndex.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Header + Progress
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Card ${session.currentIndex + 1} of $total",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${card.sourceLanguage.substringBefore('-').uppercase()}→${card.targetLanguage.substringBefore('-').uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = amberAccent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "🔥 ${studyPrefs.studyStreakDays.coerceAtLeast(1)}d",
                            style = MaterialTheme.typography.labelSmall,
                            color = amberAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Row {
                    IconButton(
                        onClick = onShuffle,
                        modifier = Modifier.testTag("shuffle_flashcards_button")
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = "Shuffle remaining cards")
                    }
                    IconButton(
                        onClick = onExit,
                        modifier = Modifier.testTag("exit_flashcard_session_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "End study session")
                    }
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                strokeCap = StrokeCap.Round
            )
        }

        // 3D Flipping Flashcard
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (showFrontSide) {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                }
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 20.dp)
                .graphicsLayer {
                    rotationY = rotation
                    cameraDistance = 12f * density
                }
                .clickable(onClick = onFlip)
                .testTag("flashcard_flip_surface")
        ) {
            if (showFrontSide) {
                // Front Side (English)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = card.bookTitle.ifBlank { "Wordbook" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(onClick = { onSpeakFront(card) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Pronounce English word",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (card.partOfSpeech.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = card.partOfSpeech,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = card.word,
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        if (card.pronunciation.isNotBlank()) {
                            Text(
                                text = "/${card.pronunciation}/",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (card.contextSentence.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "\"${card.contextSentence}\"",
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.tap_to_reveal),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else {
                // Back Side (Bangla Literary Meaning) — un-mirror text via rotationY = 180f
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationY = 180f }
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = card.word,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(
                            onClick = { onSpeakBack(card) },
                            modifier = Modifier.testTag("flashcard_speak_bangla_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(R.string.cd_play_audio),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    val isTargetRtl = LanguageRegistry.isRtl(card.targetLanguage)
                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isTargetRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = card.banglaMeaning,
                                style = BanglaHeadlineStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            if (card.literaryNote.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        text = card.literaryNote,
                                        style = BanglaCaptionStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "How well did you recall this?",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Rating Bar or Reveal Button
        if (!session.revealed) {
            Button(
                onClick = onFlip,
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reveal_answer_button")
            ) {
                Text("Show Bangla Meaning")
            }
        } else {
            val againPreview = FlashcardViewModel.nextIntervalPreview(card, ReviewRating.AGAIN)
            val goodPreview = FlashcardViewModel.nextIntervalPreview(card, ReviewRating.GOOD)
            val easyPreview = FlashcardViewModel.nextIntervalPreview(card, ReviewRating.EASY)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("flashcard_sm2_rating_bar"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RatingActionButton(
                    label = "Again",
                    intervalLabel = againPreview,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    onClick = { onRate(ReviewRating.AGAIN) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rate_again_button")
                )
                RatingActionButton(
                    label = "Good",
                    intervalLabel = goodPreview,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = { onRate(ReviewRating.GOOD) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rate_good_button")
                )
                RatingActionButton(
                    label = "Easy",
                    intervalLabel = easyPreview,
                    containerColor = emeraldAccent.copy(alpha = 0.22f),
                    contentColor = emeraldAccent,
                    onClick = { onRate(ReviewRating.EASY) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rate_easy_button")
                )
            }
        }
    }
}

@Composable
private fun RatingActionButton(
    label: String,
    intervalLabel: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 6.dp),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            Text(
                text = intervalLabel,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.8f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SessionCompletedView(
    session: FlashcardSessionState,
    studyPrefs: UserStudyPreferences,
    onStudyAgain: () -> Unit,
    onDone: () -> Unit
) {
    val emeraldAccent = adaptiveMasteryEmerald()
    val accuracy = if (session.reviewedCount > 0) {
        ((session.rememberedCount.toFloat() / session.reviewedCount.toFloat()) * 100).toInt()
    } else 100

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 560.dp)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(emeraldAccent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = emeraldAccent,
                modifier = Modifier.size(44.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.session_complete),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "অভিনন্দন! আপনার অনুশীলন সফলভাবে সম্পন্ন হয়েছে।",
            style = BanglaCaptionStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DeckMetric("Reviewed", "${session.reviewedCount}", MaterialTheme.colorScheme.primary)
                DeckMetric("Recalled", "${session.rememberedCount}", emeraldAccent)
                DeckMetric("Accuracy", "$accuracy%", MaterialTheme.colorScheme.secondary)
            }
        }
        Spacer(Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalButton(
                onClick = onDone,
                modifier = Modifier.weight(1f)
            ) {
                Text("Back to Decks")
            }
            Button(
                onClick = onStudyAgain,
                modifier = Modifier
                    .weight(1f)
                    .testTag("study_again_button")
            ) {
                Text("Study Again")
            }
        }
    }
}
