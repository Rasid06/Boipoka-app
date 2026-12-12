package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.resolveBanglaBodyStyle
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.AiTaskState
import com.example.viewmodel.BookChatMessage

/**
 * Phase 5: "Ask Your Book" AI Companion Tab + Daily AI Quota Indicator.
 * Answers questions grounded in the current book's extracted pages, cached translations,
 * and saved highlights/notes with clickable [Page N] jump chips.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskYourBookTab(
    bookTitle: String,
    currentPage: Int,
    totalPages: Int,
    messages: List<BookChatMessage>,
    askBookState: AiTaskState,
    dailyAiCallsUsed: Int,
    dailyAiLimit: Int,
    sessionCacheHits: Int,
    bnFontSize: Int = 16,
    bnLineHeightMultiplier: Float = 1.6f,
    bnFontFamily: String = "sans",
    onAskQuestion: (String) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onSpeakAnswer: (String, String) -> Unit,
    onClearChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draftQuestion by remember { mutableStateOf("") }
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    val bodyStyle = com.example.ui.theme.LocalBanglaReadingConfig.current.toBodyTextStyle(
        overrideFontSizeSp = bnFontSize,
        overrideLineHeightMultiplier = bnLineHeightMultiplier,
        overrideFontFamilyKey = bnFontFamily
    )

    val safeLimit = dailyAiLimit.coerceAtLeast(1)
    val quotaProgress = (dailyAiCallsUsed.toFloat() / safeLimit.toFloat()).coerceIn(0f, 1f)
    val isQuotaNearLimit = dailyAiCallsUsed >= (safeLimit * 0.85f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("ask_book_tab"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Daily AI Quota Indicator Card
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                1.dp,
                if (isQuotaNearLimit) MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("daily_ai_quota_indicator")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            tint = if (isQuotaNearLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Daily AI Quota: $dailyAiCallsUsed / $safeLimit",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("daily_ai_quota_text")
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OfflinePin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "$sessionCacheHits cached (0 quota)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { quotaProgress },
                    color = if (isQuotaNearLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                )
            }
        }

        // Scrollable conversation area
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Ask Your Book • বইকে জিজ্ঞাসা",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = resolvedFont,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        Text(
                            text = "\"$bookTitle\" (Page ${currentPage + 1}/$totalPages) নিয়ে যেকোনো প্রশ্ন করুন — AI বইয়ের পাতা ও আপনার নোট থেকে [Page N] সূত্রসহ উত্তর দেবে।",
                            style = BanglaCaptionStyle.copy(fontFamily = resolvedFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val starterPrompts = listOf(
                            "এই পৃষ্ঠার মূল ভাব কী?",
                            "চরিত্র ও প্রেক্ষাপট ব্যাখ্যা করো",
                            "এখন পর্যন্ত সংক্ষিপ্ত সারমর্ম দাও"
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            starterPrompts.forEachIndexed { idx, promptText ->
                                AssistChip(
                                    onClick = { onAskQuestion(promptText) },
                                    label = {
                                        Text(
                                            text = promptText,
                                            style = BanglaCaptionStyle.copy(fontFamily = resolvedFont),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("ask_book_starter_$idx")
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Book Companion (${messages.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = onClearChat,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("ask_book_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Clear book chat",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                messages.forEach { msg ->
                    val isUser = msg.isUser
                    Surface(
                        color = if (isUser) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ask_book_message_${msg.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isUser) "আপনি" else "বইপোকা AI",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = resolvedFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary
                                )
                                if (!isUser) {
                                    IconButton(
                                        onClick = { onSpeakAnswer(msg.text, "ask_${msg.id}") },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = "Listen to AI answer",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = msg.text,
                                style = if (isUser) {
                                    MaterialTheme.typography.bodyMedium.copy(fontFamily = resolvedFont)
                                } else {
                                    bodyStyle
                                },
                                color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            )

                            // Clickable [Page N] citation jump chips!
                            if (!isUser && msg.referencedPages.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    msg.referencedPages.forEach { pageOneBased ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(50),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                            modifier = Modifier
                                                .clickable { onJumpToPage((pageOneBased - 1).coerceAtLeast(0)) }
                                                .testTag("citation_page_chip_$pageOneBased")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = "Page $pageOneBased",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Follow-up suggestions
                            if (!isUser && msg.followUpSuggestions.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    msg.followUpSuggestions.forEach { followUp ->
                                        AssistChip(
                                            onClick = { onAskQuestion(followUp) },
                                            label = {
                                                Text(
                                                    text = followUp,
                                                    style = BanglaCaptionStyle.copy(fontFamily = resolvedFont),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (askBookState is AiTaskState.Loading) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "বইয়ের পাতা বিশ্লেষণ করে উত্তর তৈরি হচ্ছে...",
                            style = BanglaCaptionStyle.copy(fontFamily = resolvedFont),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (askBookState is AiTaskState.Error) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = askBookState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Input Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draftQuestion,
                onValueChange = { draftQuestion = it },
                placeholder = {
                    Text(
                        text = "বইটি সম্পর্কে প্রশ্ন লিখুন...",
                        style = BanglaCaptionStyle.copy(fontFamily = resolvedFont),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("ask_book_input")
            )
            Button(
                onClick = {
                    val q = draftQuestion.trim()
                    if (q.isNotBlank()) {
                        draftQuestion = ""
                        onAskQuestion(q)
                    }
                },
                enabled = draftQuestion.isNotBlank() && askBookState !is AiTaskState.Loading,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                modifier = Modifier.testTag("ask_book_send_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send question",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
