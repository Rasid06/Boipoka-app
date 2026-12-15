package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ai.PageQuizResult
import com.example.data.ai.QuizMcqItem
import com.example.data.ai.QuizShortQaItem
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.AiTaskState

/**
 * AI Chapter / Page Quiz & Exam Prep Studio Tab.
 * Supports Comprehension, Exam (IELTS/BCS/Academic), and Vocabulary quizzes with instant
 * grading, Bangla explanations, score tracking, and expandable Short Exam Q&A cards.
 */
@Composable
fun ReaderQuizTab(
    currentPage: Int,
    bnFontSize: Int,
    bnFontFamily: String,
    quizState: AiTaskState,
    quizResult: PageQuizResult?,
    onGenerateQuiz: (focusMode: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    var selectedFocus by remember { mutableStateOf("comprehension") }
    val selectedAnswers = remember(quizResult) { mutableStateMapOf<Int, Int>() }
    val revealedShorts = remember(quizResult) { mutableStateMapOf<Int, Boolean>() }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("reader_quiz_tab"),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Focus selector & Generator Header Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.tertiary
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Quiz,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AI কুইজ ও পরীক্ষা প্রস্তুতি",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = resolvedFont,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Text(
                                text = "পাতা ${currentPage + 1} থেকে MCQ ও সংক্ষিপ্ত প্রশ্ন-উত্তর তৈরি করুন",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = resolvedFont),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val modes = listOf(
                            "comprehension" to "সাধারণ পাঠ",
                            "exam" to "IELTS / BCS",
                            "vocabulary" to "শব্দভাণ্ডার"
                        )
                        modes.forEach { (id, label) ->
                            FilterChip(
                                selected = selectedFocus == id,
                                onClick = { selectedFocus = id },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("quiz_focus_$id")
                            )
                        }
                    }

                    Button(
                        onClick = { onGenerateQuiz(selectedFocus) },
                        enabled = quizState !is AiTaskState.Loading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("generate_quiz_button")
                    ) {
                        if (quizState is AiTaskState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("কুইজ তৈরি হচ্ছে...")
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (quizResult != null) "নতুন কুইজ তৈরি করুন" else "পাতা ${currentPage + 1}-এর কুইজ তৈরি করুন",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        if (quizState is AiTaskState.Error) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = quizState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        if (quizResult != null) {
            // Live Score Banner
            item {
                val totalMcq = quizResult.mcqs.size.coerceAtLeast(1)
                val answeredCount = selectedAnswers.size
                val correctCount = quizResult.mcqs.indices.count { idx ->
                    selectedAnswers[idx] == quizResult.mcqs[idx].correctIndex
                }
                val progress = answeredCount.toFloat() / totalMcq.toFloat()

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quiz_score_banner")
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = quizResult.titleBangla,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = resolvedFont,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Text(
                                    text = "উত্তর দেওয়া হয়েছে: $answeredCount/$totalMcq • সঠিক: $correctCount",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = resolvedFont),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (answeredCount > 0) {
                                OutlinedButton(
                                    onClick = { selectedAnswers.clear() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("রিসেট", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(50))
                        )
                    }
                }
            }

            // Interactive MCQ Cards
            itemsIndexed(
                items = quizResult.mcqs,
                key = { qIndex, item -> "mcq_${qIndex}_${item.question.hashCode()}" }
            ) { qIndex, item ->
                QuizMcqCard(
                    index = qIndex,
                    item = item,
                    selectedOption = selectedAnswers[qIndex],
                    bnFontSize = bnFontSize,
                    bnFontFamily = bnFontFamily,
                    onSelectOption = { optIdx ->
                        if (!selectedAnswers.containsKey(qIndex)) {
                            selectedAnswers[qIndex] = optIdx
                        }
                    }
                )
            }

            // Short Exam Q&A Section
            if (quizResult.shortQuestions.isNotEmpty()) {
                item {
                    Text(
                        text = "সংক্ষিপ্ত পরীক্ষার প্রশ্ন ও উত্তর (${quizResult.shortQuestions.size})",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = resolvedFont,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                itemsIndexed(
                    items = quizResult.shortQuestions,
                    key = { sIdx, qa -> "short_${sIdx}_${qa.question.hashCode()}" }
                ) { sIdx, qa ->
                    ShortQaCard(
                        index = sIdx,
                        qa = qa,
                        expanded = revealedShorts[sIdx] == true,
                        bnFontSize = bnFontSize,
                        bnFontFamily = bnFontFamily,
                        onToggle = { revealedShorts[sIdx] = !(revealedShorts[sIdx] == true) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QuizMcqCard(
    index: Int,
    item: QuizMcqItem,
    selectedOption: Int?,
    bnFontSize: Int,
    bnFontFamily: String,
    onSelectOption: (Int) -> Unit
) {
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    val answered = selectedOption != null

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("quiz_mcq_card_$index")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "প্রশ্ন ${index + 1}: ${item.question}",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = resolvedFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = bnFontSize.coerceIn(14, 19).sp,
                    lineHeight = (bnFontSize.coerceIn(14, 19) + 7).sp
                )
            )

            item.options.forEachIndexed { optIdx, optionText ->
                val isCorrect = optIdx == item.correctIndex
                val isChosen = selectedOption == optIdx
                val bgColor = when {
                    !answered -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    isCorrect -> Color(0xFF10B981).copy(alpha = 0.22f)
                    isChosen -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                }
                val borderColor = when {
                    !answered -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    isCorrect -> Color(0xFF10B981)
                    isChosen -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                }

                Surface(
                    color = bgColor,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !answered) { onSelectOption(optIdx) }
                        .testTag("quiz_mcq_${index}_opt_$optIdx")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ('A' + optIdx).toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = optionText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = resolvedFont),
                            modifier = Modifier.weight(1f)
                        )
                        if (answered && isCorrect) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Correct answer",
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(18.dp)
                            )
                        } else if (answered && isChosen) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = "Wrong answer",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = answered && item.explanationBangla.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "ব্যাখ্যা: ${item.explanationBangla}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = resolvedFont,
                            lineHeight = 20.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShortQaCard(
    index: Int,
    qa: QuizShortQaItem,
    expanded: Boolean,
    bnFontSize: Int,
    bnFontFamily: String,
    onToggle: () -> Unit
) {
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .testTag("quiz_short_qa_$index")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Q${index + 1}. ${qa.question}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = resolvedFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = bnFontSize.coerceIn(14, 18).sp
                    ),
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Hide answer" else "Show model answer"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = qa.modelAnswerBangla,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = resolvedFont,
                            lineHeight = 22.sp
                        ),
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}
