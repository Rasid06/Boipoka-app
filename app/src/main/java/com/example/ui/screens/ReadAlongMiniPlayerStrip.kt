package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.audio.AudiobookSleepTimer
import com.example.data.audio.TtsPlaybackState
import com.example.ui.theme.LocalReduceAnimations
import com.example.ui.theme.resolveBanglaFontFamily
import com.example.viewmodel.ReadAlongState

private val MiniPlayerBg = Color(0xF510161E)
private val MiniPlayerBorder = Color(0xFF214E43)
private val MiniPlayerEmerald = Color(0xFF34D399)
private val MiniPlayerEmeraldBg = Color(0xFF0E2A24)
private val MiniPlayerAmber = Color(0xFFF5C16C)

fun formatCountdownSeconds(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%d:%02d".format(mins, secs)
}

/**
 * Phase 4: Docked Read-Along Neural Bangla Audiobook Mini Player Strip.
 * Designed to fit cleanly on narrow phones (360dp–412dp) with zero horizontal clipping.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadAlongMiniPlayerStrip(
    readAlongState: ReadAlongState,
    ttsState: TtsPlaybackState,
    bnFontFamily: String = "sans",
    onTogglePlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onStop: () -> Unit,
    onToggleAutoAdvance: () -> Unit,
    onCycleSleepTimer: () -> Unit,
    onCycleSpeed: () -> Unit,
    onOpenHandsFree: () -> Unit = {},
    onSeekSentence: (Int) -> Unit = {},
    onExportAudio: (() -> Unit)? = null,
    exportingAudio: Boolean = false,
    modifier: Modifier = Modifier
) {
    val resolvedFont = resolveBanglaFontFamily(bnFontFamily)
    val reduceAnimations = LocalReduceAnimations.current

    AnimatedVisibility(
        visible = readAlongState.active,
        enter = if (reduceAnimations) EnterTransition.None else fadeIn() + slideInVertically { it / 2 },
        exit = if (reduceAnimations) ExitTransition.None else fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        Surface(
            color = MiniPlayerBg,
            contentColor = Color(0xFFF1F5F9),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MiniPlayerBorder),
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("read_along_mini_strip")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Row 1: Narrator Badge + Sentence Progress + Playback Controls + Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = MiniPlayerEmeraldBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MiniPlayerBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Headphones,
                                contentDescription = null,
                                tint = MiniPlayerEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${ttsState.activeEngineLabel} • পাতা ${readAlongState.pageIndex + 1} (${readAlongState.activeSentenceIndex + 1}/${readAlongState.sentences.size.coerceAtLeast(1)})",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = resolvedFont,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = Color(0xFFA7F3D0),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("read_along_progress_label")
                            )
                        }
                    }

                    // Prev Sentence
                    IconButton(
                        onClick = onPrevSentence,
                        enabled = readAlongState.activeSentenceIndex > 0,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("read_along_prev_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous sentence",
                            tint = if (readAlongState.activeSentenceIndex > 0) Color.White else Color(0xFF475569),
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    // Play / Pause primary circle
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MiniPlayerEmerald)
                            .clickable { onTogglePlayPause() }
                            .testTag("read_along_play_pause_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (ttsState.loading || readAlongState.preparingTranslation) {
                            CircularProgressIndicator(
                                color = Color(0xFF06201A),
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (readAlongState.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (readAlongState.paused) "Resume audiobook" else "Pause audiobook",
                                tint = Color(0xFF06201A),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Next Sentence
                    IconButton(
                        onClick = onNextSentence,
                        enabled = readAlongState.activeSentenceIndex < readAlongState.sentences.lastIndex,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("read_along_next_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next sentence",
                            tint = if (readAlongState.activeSentenceIndex < readAlongState.sentences.lastIndex) Color.White else Color(0xFF475569),
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    // Stop / Close
                    IconButton(
                        onClick = onStop,
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("read_along_stop_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Stop read-along audiobook",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // Active highlighted sentence ticker (or fast Bangla translation preparing hint)
                val activeText = readAlongState.activeSentenceText.ifBlank { readAlongState.statusHint }
                if (activeText.isNotBlank()) {
                    Surface(
                        color = Color(0xFF16222E),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MiniPlayerAmber.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = activeText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = resolvedFont,
                                fontWeight = FontWeight.Medium
                            ),
                            color = Color(0xFFFEF3C7),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("read_along_active_sentence")
                        )
                    }
                }

                // Interactive Sentence Scrubber (or thin progress bar when only 1 sentence)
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
                        colors = SliderDefaults.colors(
                            thumbColor = MiniPlayerEmerald,
                            activeTrackColor = MiniPlayerEmerald,
                            inactiveTrackColor = Color(0xFF1E293B)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .testTag("read_along_sentence_scrubber")
                    )
                } else {
                    val total = readAlongState.sentences.size.coerceAtLeast(1)
                    val progress = ((readAlongState.activeSentenceIndex + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        color = MiniPlayerEmerald,
                        trackColor = Color(0xFF1E293B),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }

                // Row 2: Non-wrapping compact control chips (Auto-Advance, Sleep Timer, Speed)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Auto-Advance Pages Toggle
                    Surface(
                        color = if (readAlongState.autoAdvancePages) MiniPlayerEmeraldBg else Color(0xFF18222F),
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(
                            1.dp,
                            if (readAlongState.autoAdvancePages) MiniPlayerEmerald.copy(alpha = 0.7f) else Color(0xFF334155)
                        ),
                        modifier = Modifier
                            .clickable { onToggleAutoAdvance() }
                            .testTag("read_along_auto_advance_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoStories,
                                contentDescription = null,
                                tint = if (readAlongState.autoAdvancePages) MiniPlayerEmerald else Color(0xFF94A3B8),
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (readAlongState.autoAdvancePages) "Auto-Next: ON" else "Auto-Next: OFF",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (readAlongState.autoAdvancePages) Color(0xFFA7F3D0) else Color(0xFFCBD5E1),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Sleep Timer Selector Chip (Off / 15m / 30m / End of Page)
                    val timerActive = readAlongState.sleepTimer != AudiobookSleepTimer.OFF
                    val sleepLabel = when (readAlongState.sleepTimer) {
                        AudiobookSleepTimer.OFF -> "Sleep: Off"
                        AudiobookSleepTimer.END_OF_PAGE -> "Sleep: End of Page"
                        AudiobookSleepTimer.MIN_15, AudiobookSleepTimer.MIN_30 -> {
                            if (readAlongState.sleepRemainingSeconds > 0) {
                                "Sleep: ${formatCountdownSeconds(readAlongState.sleepRemainingSeconds)}"
                            } else {
                                "Sleep: ${readAlongState.sleepTimer.label}"
                            }
                        }
                    }
                    Surface(
                        color = if (timerActive) Color(0xFF2B2112) else Color(0xFF18222F),
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(
                            1.dp,
                            if (timerActive) MiniPlayerAmber.copy(alpha = 0.75f) else Color(0xFF334155)
                        ),
                        modifier = Modifier
                            .clickable { onCycleSleepTimer() }
                            .testTag("read_along_sleep_timer_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = null,
                                tint = if (timerActive) MiniPlayerAmber else Color(0xFF94A3B8),
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = sleepLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (timerActive) Color(0xFFFDE68A) else Color(0xFFCBD5E1),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Speed Chip (0.85x / 0.94x / 1.0x / 1.25x / 1.5x)
                    Surface(
                        color = Color(0xFF18222F),
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, Color(0xFF334155)),
                        modifier = Modifier
                            .clickable { onCycleSpeed() }
                            .testTag("read_along_speed_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${String.format(java.util.Locale.US, "%.2g", ttsState.speechRate)}x",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFFE2E8F0),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Hands-Free Full-Screen Audiobook Mode Chip
                    Surface(
                        color = MiniPlayerEmeraldBg,
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, MiniPlayerEmerald.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .clickable { onOpenHandsFree() }
                            .testTag("read_along_hands_free_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Headphones,
                                contentDescription = null,
                                tint = MiniPlayerEmerald,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Hands-Free",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color(0xFFA7F3D0),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (onExportAudio != null) {
                        Surface(
                            color = if (exportingAudio) Color(0xFF2B2112) else Color(0xFF18222F),
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(
                                1.dp,
                                if (exportingAudio) MiniPlayerAmber.copy(alpha = 0.75f) else Color(0xFF334155)
                            ),
                            modifier = Modifier
                                .clickable(enabled = !exportingAudio) { onExportAudio() }
                                .testTag("read_along_export_wav_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (exportingAudio) {
                                    CircularProgressIndicator(
                                        color = MiniPlayerAmber,
                                        strokeWidth = 1.6.dp,
                                        modifier = Modifier.size(12.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Save Offline WAV Audiobook",
                                        tint = MiniPlayerAmber,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                Text(
                                    text = if (exportingAudio) "Saving…" else "Save WAV",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFFFDE68A),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
