package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.audio.AudiobookSleepTimer
import com.example.data.audio.TtsPlaybackState
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.ReadAlongState

private val HandsFreeBgTop = Color(0xFF060B10)
private val HandsFreeBgBottom = Color(0xFF0A1714)
private val HandsFreeEmerald = Color(0xFF34D399)
private val HandsFreeAmber = Color(0xFFF5C16C)

/**
 * Full-Screen AMOLED Hands-Free / Driving & Bedtime Audiobook Listening Overlay.
 * Built with extra-large >= 56dp–76dp controls and high-contrast 22sp Bangla sentence display.
 */
@Composable
fun HandsFreeAudiobookOverlay(
    bookTitle: String,
    readAlongState: ReadAlongState,
    ttsState: TtsPlaybackState,
    bnFontFamily: String,
    onTogglePlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onToggleAutoAdvance: () -> Unit,
    onCycleSleepTimer: () -> Unit,
    onCycleSpeed: () -> Unit,
    onStopAndClose: () -> Unit,
    onCollapse: () -> Unit,
    onSeekSentence: (Int) -> Unit = {},
    onExportAudio: (() -> Unit)? = null,
    exportingAudio: Boolean = false
) {
    BackHandler { onCollapse() }
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    val total = readAlongState.sentences.size.coerceAtLeast(1)
    val progress = ((readAlongState.activeSentenceIndex + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val activeLine = readAlongState.activeSentenceText.ifBlank {
        readAlongState.statusHint.ifBlank { "অডিওবুক প্রস্তুত হচ্ছে..." }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(HandsFreeBgTop, HandsFreeBgBottom)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .testTag("hands_free_audiobook_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: Mode pill + Book Title + Collapse button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = Color(0xFF0E2A24),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, HandsFreeEmerald.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = HandsFreeEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Hands-Free • ${ttsState.activeEngineLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFA7F3D0),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF16222E))
                        .testTag("hands_free_collapse_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Exit Hands-Free Mode",
                        tint = Color.White
                    )
                }
            }

            // Book title + page progress
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = bookTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "পাতা ${readAlongState.pageIndex + 1} • বাক্য ${readAlongState.activeSentenceIndex + 1} / $total",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = resolvedFont),
                    color = Color(0xFF94A3B8)
                )
            }

            // Ambient Illuminated Active Bangla Sentence Card
            Surface(
                color = Color(0xFF101C26),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.2.dp, HandsFreeEmerald.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(vertical = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = activeLine,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = resolvedFont,
                            fontSize = 22.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = Color(0xFFFEF3C7),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("hands_free_sentence_text")
                    )
                }
            }

            // Interactive Sentence Scrubber + Transport Controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val maxIdx = (readAlongState.sentences.size - 1).coerceAtLeast(0)
                if (maxIdx > 0) {
                    Slider(
                        value = readAlongState.activeSentenceIndex.coerceIn(0, maxIdx).toFloat(),
                        onValueChange = { target ->
                            val idx = target.toInt().coerceIn(0, maxIdx)
                            if (idx != readAlongState.activeSentenceIndex) {
                                onSeekSentence(idx)
                            }
                        },
                        valueRange = 0f..maxIdx.toFloat(),
                        steps = (maxIdx - 1).coerceAtLeast(0),
                        colors = SliderDefaults.colors(
                            thumbColor = HandsFreeEmerald,
                            activeTrackColor = HandsFreeEmerald,
                            inactiveTrackColor = Color(0xFF1E293B)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hands_free_sentence_scrubber")
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(HandsFreeEmerald.copy(alpha = 0.6f))
                    )
                }

                // Giant Driving-Safe Transport Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPrevSentence,
                        enabled = readAlongState.activeSentenceIndex > 0,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF182430))
                            .testTag("hands_free_prev_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous sentence",
                            tint = if (readAlongState.activeSentenceIndex > 0) Color.White else Color(0xFF475569),
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(CircleShape)
                            .background(HandsFreeEmerald)
                            .clickable { onTogglePlayPause() }
                            .testTag("hands_free_play_pause_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (ttsState.loading || readAlongState.preparingTranslation) {
                            CircularProgressIndicator(
                                color = Color(0xFF06201A),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(30.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (readAlongState.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (readAlongState.paused) "Resume" else "Pause",
                                tint = Color(0xFF06201A),
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onNextSentence,
                        enabled = readAlongState.activeSentenceIndex < readAlongState.sentences.lastIndex,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF182430))
                            .testTag("hands_free_next_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next sentence",
                            tint = if (readAlongState.activeSentenceIndex < readAlongState.sentences.lastIndex) Color.White else Color(0xFF475569),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                // Large Easy-Tap Bottom Controls (Sleep Timer, Speed, Auto-Next, Stop)
                val timerActive = readAlongState.sleepTimer != AudiobookSleepTimer.OFF
                val sleepLabel = when (readAlongState.sleepTimer) {
                    AudiobookSleepTimer.OFF -> "Sleep: Off"
                    AudiobookSleepTimer.END_OF_PAGE -> "End of Page"
                    AudiobookSleepTimer.MIN_15, AudiobookSleepTimer.MIN_30 -> {
                        if (readAlongState.sleepRemainingSeconds > 0) formatCountdownSeconds(readAlongState.sleepRemainingSeconds)
                        else readAlongState.sleepTimer.label
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HandsFreeActionTile(
                        icon = Icons.Default.Bedtime,
                        label = sleepLabel,
                        highlighted = timerActive,
                        highlightColor = HandsFreeAmber,
                        onClick = onCycleSleepTimer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hands_free_sleep_btn")
                    )
                    HandsFreeActionTile(
                        icon = Icons.Default.Speed,
                        label = "${String.format(java.util.Locale.US, "%.2g", ttsState.speechRate)}x",
                        highlighted = false,
                        highlightColor = HandsFreeEmerald,
                        onClick = onCycleSpeed,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hands_free_speed_btn")
                    )
                    HandsFreeActionTile(
                        icon = Icons.Default.AutoStories,
                        label = if (readAlongState.autoAdvancePages) "Auto: ON" else "Auto: OFF",
                        highlighted = readAlongState.autoAdvancePages,
                        highlightColor = HandsFreeEmerald,
                        onClick = onToggleAutoAdvance,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hands_free_auto_btn")
                    )
                    if (onExportAudio != null) {
                        HandsFreeActionTile(
                            icon = Icons.Default.Download,
                            label = if (exportingAudio) "Saving…" else "Save WAV",
                            highlighted = exportingAudio,
                            highlightColor = HandsFreeAmber,
                            onClick = { if (!exportingAudio) onExportAudio() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hands_free_export_wav_btn")
                        )
                    }
                }

                Surface(
                    color = Color(0xFF2A1418),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFF7F1D1D)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable { onStopAndClose() }
                        .testTag("hands_free_stop_btn")
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, tint = Color(0xFFFCA5A5), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("অডিওবুক বন্ধ করুন", color = Color(0xFFFECACA), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun HandsFreeActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    highlightColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (highlighted) highlightColor.copy(alpha = 0.16f) else Color(0xFF14202C),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (highlighted) highlightColor.copy(alpha = 0.7f) else Color(0xFF334155)),
        modifier = modifier
            .height(54.dp)
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) highlightColor else Color(0xFFCBD5E1),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) Color.White else Color(0xFFCBD5E1),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
