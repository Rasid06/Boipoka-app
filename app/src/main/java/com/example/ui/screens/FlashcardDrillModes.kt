package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.WordEntryEntity
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.BanglaHeadlineStyle
import com.example.ui.theme.MasteryEmerald
import com.example.viewmodel.FlashcardSessionState
import com.example.viewmodel.ReviewRating
import com.example.viewmodel.StudyDrillType

@Composable
internal fun FlashcardInteractiveDrillView(
    session: FlashcardSessionState,
    card: WordEntryEntity,
    allWords: List<WordEntryEntity>,
    onRate: (ReviewRating) -> Unit,
    onSpeakFront: (WordEntryEntity) -> Unit,
    onSpeakBack: (WordEntryEntity) -> Unit,
    onShuffle: () -> Unit,
    onExit: () -> Unit
) {
    val total = session.queue.size.coerceAtLeast(1)
    val progress = (session.currentIndex.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    // Auto-pronounce in Listening Drill when card advances
    LaunchedEffect(card.id, session.drillType) {
        if (session.drillType == StudyDrillType.LISTENING) {
            onSpeakFront(card)
        }
    }

    val options = remember(card.id, allWords.size) {
        val distractors = allWords
            .filter { it.id != card.id && it.banglaMeaning.isNotBlank() && !it.banglaMeaning.equals(card.banglaMeaning, ignoreCase = true) }
            .shuffled()
            .take(3)
            .map { it.banglaMeaning }
        (listOf(card.banglaMeaning) + distractors).distinct().shuffled()
    }

    var selectedOption by remember(card.id) { mutableStateOf<String?>(null) }
    var typedAnswer by remember(card.id) { mutableStateOf("") }
    var typingSubmitted by remember(card.id) { mutableStateOf(false) }

    val typingCorrect = remember(typedAnswer, card.word) {
        normalizeSpelling(typedAnswer) == normalizeSpelling(card.word)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + Progress
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when (session.drillType) {
                            StudyDrillType.MCQ_QUIZ -> Icons.Default.Quiz
                            StudyDrillType.LISTENING -> Icons.Default.Headphones
                            else -> Icons.Default.Keyboard
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "${session.drillType.label} • ${session.currentIndex + 1}/$total",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row {
                    IconButton(onClick = onShuffle) {
                        Icon(Icons.Default.Shuffle, contentDescription = "Shuffle")
                    }
                    IconButton(onClick = onExit) {
                        Icon(Icons.Default.Close, contentDescription = "Exit session")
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

        when (session.drillType) {
            StudyDrillType.MCQ_QUIZ, StudyDrillType.LISTENING -> {
                val isListening = session.drillType == StudyDrillType.LISTENING
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isListening) {
                            Text(
                                text = "শব্দটি মনোযোগ দিয়ে শুনুন এবং সঠিক বাংলা অর্থ বাছুন",
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { onSpeakFront(card) },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.testTag("listening_drill_play_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("আবার শুনুন (Pronounce)")
                            }
                            if (selectedOption != null) {
                                Text(
                                    text = card.word,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            Text(
                                text = "সঠিক বাংলা অর্থ কোনটি?",
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = card.word,
                                style = MaterialTheme.typography.displaySmall,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (card.pronunciation.isNotBlank()) {
                                Text(
                                    text = "/${card.pronunciation}/",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { onSpeakFront(card) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("উচ্চারণ শুনুন")
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    options.forEachIndexed { idx, optionText ->
                        val isCorrectOption = optionText == card.banglaMeaning
                        val isPicked = selectedOption == optionText
                        val bgColor = when {
                            selectedOption == null -> MaterialTheme.colorScheme.surfaceContainerLow
                            isCorrectOption -> MasteryEmerald.copy(alpha = 0.22f)
                            isPicked && !isCorrectOption -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f)
                        }
                        val borderColor = when {
                            selectedOption == null -> MaterialTheme.colorScheme.outlineVariant
                            isCorrectOption -> MasteryEmerald
                            isPicked && !isCorrectOption -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        }
                        Surface(
                            onClick = {
                                if (selectedOption == null) {
                                    selectedOption = optionText
                                    onSpeakBack(card)
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = bgColor,
                            border = BorderStroke(1.2.dp, borderColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drill_mcq_option_$idx")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = optionText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                if (selectedOption != null && isCorrectOption) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "Correct",
                                        tint = MasteryEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedOption != null) {
                    val wasCorrect = selectedOption == card.banglaMeaning
                    Button(
                        onClick = { onRate(if (wasCorrect) ReviewRating.GOOD else ReviewRating.AGAIN) },
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drill_next_card_button")
                    ) {
                        Text(if (wasCorrect) "সঠিক! পরের কার্ড →" else "আবার অনুশীলনে থাকবে • পরের কার্ড →")
                    }
                }
            }

            StudyDrillType.TYPING -> {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "নিচের অর্থটির ইংরেজি শব্দ বানান করে লিখুন",
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = card.banglaMeaning,
                            style = BanglaHeadlineStyle,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val hintText = if (card.word.length >= 2) {
                            "ইঙ্গিত: ${card.word.first()}${"_".repeat((card.word.length - 2).coerceAtLeast(1))}${card.word.last()} (${card.word.length} অক্ষর)"
                        } else {
                            "ইঙ্গিত: ${card.word.length} অক্ষর"
                        }
                        Text(
                            text = hintText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                OutlinedTextField(
                    value = typedAnswer,
                    onValueChange = { if (!typingSubmitted) typedAnswer = it },
                    label = { Text("Type English word...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (typedAnswer.isNotBlank()) typingSubmitted = true
                    }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("typing_drill_input")
                )

                if (!typingSubmitted) {
                    Button(
                        onClick = { typingSubmitted = true },
                        enabled = typedAnswer.isNotBlank(),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("typing_drill_check_button")
                    ) {
                        Text("উত্তর যাচাই করুন")
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (typingCorrect) MasteryEmerald.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (typingCorrect) "চমৎকার! বানান একদম সঠিক।" else "সঠিক বানান: ${card.word}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (typingCorrect) MasteryEmerald else MaterialTheme.colorScheme.onErrorContainer
                            )
                            if (card.pronunciation.isNotBlank()) {
                                Text(
                                    text = "/${card.pronunciation}/",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { onRate(if (typingCorrect) ReviewRating.EASY else ReviewRating.AGAIN) },
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("typing_drill_next_button")
                    ) {
                        Text("পরের কার্ড →")
                    }
                }
            }

            StudyDrillType.FLIP -> Unit
        }
    }
}

internal fun normalizeSpelling(raw: String): String =
    java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC)
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}]"), "")
        .trim()
