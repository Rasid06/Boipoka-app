package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.AiProviderMode
import com.example.data.ai.BuiltInAiAvailability
import com.example.data.ai.ByokConfig
import com.example.data.ai.ByokModelPreset
import com.example.data.ai.ByokProviderStore
import com.example.data.ai.ByokRestClient
import com.example.data.ai.ByokTestResult
import com.example.data.ai.builtInAiAvailabilityFlow
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.MasteryAmber
import com.example.ui.theme.MasteryEmerald
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ByokProviderConfigPanel(
    config: ByokConfig,
    testing: Boolean,
    testResult: ByokTestResult?,
    onSelectMode: (AiProviderMode) -> Unit,
    onSaveGeminiKey: (String) -> Unit,
    onClearGeminiKey: () -> Unit,
    onSelectGeminiModel: (String) -> Unit,
    onSaveOpenRouterKey: (String) -> Unit,
    onClearOpenRouterKey: () -> Unit,
    onSelectOpenRouterModel: (String) -> Unit,
    onToggleAutoFallback: (Boolean) -> Unit,
    onTestConnection: (mode: AiProviderMode, candidateKey: String, modelId: String) -> Unit,
    liveGeminiModels: List<ByokModelPreset> = emptyList(),
    liveOpenRouterModels: List<ByokModelPreset> = emptyList(),
    fetchingModels: Boolean = false,
    modelsStatusMessage: String? = null,
    onRefreshLiveModels: ((mode: AiProviderMode, candidateKey: String) -> Unit)? = null,
    builtInAiAvailabilityOverride: BuiltInAiAvailability? = null,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    val observedAvailability by builtInAiAvailabilityFlow.collectAsStateWithLifecycle()
    val builtInAvailability = builtInAiAvailabilityOverride ?: observedAvailability

    var geminiKeyDraft by remember { mutableStateOf("") }
    var openRouterKeyDraft by remember { mutableStateOf("") }
    var showKeyText by remember { mutableStateOf(false) }
    val activeModelForMode = when (config.mode) {
        AiProviderMode.GOOGLE_GEMINI -> config.geminiModelId
        AiProviderMode.OPENROUTER -> config.openRouterModelId
        AiProviderMode.BUILT_IN -> ""
    }
    var customModelDraft by remember(config.mode) { mutableStateOf(activeModelForMode) }
    LaunchedEffect(config.mode, activeModelForMode) {
        if (customModelDraft.trim() != activeModelForMode) {
            customModelDraft = activeModelForMode
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("byok_provider_panel")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Active Badge (stacked so subtitle always spans full card width)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                if (config.isCustomProviderActive) {
                                    MasteryEmerald.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (config.isCustomProviderActive) Icons.Default.Key else Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = if (config.isCustomProviderActive) MasteryEmerald else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "AI প্রোভাইডার ও ফ্রি API Key (BYOK)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2
                        )
                        Surface(
                            color = if (config.isCustomProviderActive) {
                                MasteryEmerald.copy(alpha = 0.15f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = config.activeBadgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (config.isCustomProviderActive) MasteryEmerald else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                                    .testTag("byok_active_badge")
                            )
                        }
                    }
                }
                Text(
                    text = "ঐচ্ছিক • নিজের ফ্রি কী দিলে আলাদা কোটা পাবেন",
                    style = BanglaCaptionStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!builtInAvailability.available) {
                Surface(
                    color = MasteryAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MasteryAmber.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("builtin_ai_unavailable_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Built-in AI এই বিল্ডে সক্রিয় নয়",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = builtInAvailability.reasonBangla.ifBlank {
                                "এই বিল্ডে Built-in AI কনফিগারেশন নেই। নিচে আপনার নিজের ফ্রি Google Gemini API Key যোগ করলে সব AI ফিচার সাথে সাথেই চালু হবে।"
                            },
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { onSelectMode(AiProviderMode.GOOGLE_GEMINI) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("builtin_unavailable_use_gemini_button")
                            ) {
                                Text("নিজের ফ্রি Gemini Key দিন", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 3-Mode Provider Selector (hides Built-in AI when Firebase/App Check is unavailable)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val visibleModes = if (builtInAvailability.available) {
                    AiProviderMode.entries
                } else {
                    AiProviderMode.entries.filter { it != AiProviderMode.BUILT_IN }
                }
                visibleModes.forEach { mode ->
                    val selected = config.mode == mode
                    val hasSavedKeyForMode = when (mode) {
                        AiProviderMode.GOOGLE_GEMINI -> config.hasGeminiKey
                        AiProviderMode.OPENROUTER -> config.hasOpenRouterKey
                        AiProviderMode.BUILT_IN -> builtInAvailability.available
                    }
                    Surface(
                        onClick = { onSelectMode(mode) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("byok_mode_${mode.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectMode(mode) }
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = mode.titleBn,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (mode != AiProviderMode.BUILT_IN && hasSavedKeyForMode) {
                                        Surface(
                                            color = MasteryEmerald.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = "Key ✓",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MasteryEmerald,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = mode.subtitleBn,
                                    style = BanglaCaptionStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }

            // Dual-API Parallel Turbo status banner whenever BOTH Gemini & OpenRouter keys are saved!
            if (config.isDualApiReady) {
                Surface(
                    color = MasteryEmerald.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MasteryEmerald.copy(alpha = 0.42f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("byok_dual_turbo_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MasteryEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "⚡ Dual-API Parallel Turbo সক্রিয়: Gemini + OpenRouter (Free ও Paid) একসাথে ২× দ্রুত সামারি ও PDF কনভার্ট করবে",
                            style = BanglaCaptionStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = MasteryEmerald
                        )
                    }
                }
            }

            // Custom Key Configuration Card when Google Gemini or OpenRouter is selected
            if (config.mode != AiProviderMode.BUILT_IN) {
                var openRouterTierFilter by remember { mutableStateOf("all") } // "all" | "free" | "paid"
                val isGemini = config.mode == AiProviderMode.GOOGLE_GEMINI
                val hasKey = if (isGemini) config.hasGeminiKey else config.hasOpenRouterKey
                val maskedKey = if (isGemini) config.maskedGeminiKey else config.maskedOpenRouterKey
                val keyDraft = if (isGemini) geminiKeyDraft else openRouterKeyDraft
                val livePresets = if (isGemini) liveGeminiModels else liveOpenRouterModels
                val allPresetsForMode = if (livePresets.isNotEmpty()) {
                    livePresets
                } else if (isGemini) {
                    ByokProviderStore.GEMINI_MODEL_PRESETS
                } else {
                    ByokProviderStore.OPENROUTER_ALL_MODEL_PRESETS
                }
                val presets = if (isGemini) {
                    allPresetsForMode
                } else {
                    when (openRouterTierFilter) {
                        "free" -> allPresetsForMode.filter { !it.isPaid }
                        "paid" -> allPresetsForMode.filter { it.isPaid }
                        else -> allPresetsForMode
                    }
                }
                val guideUrl = if (isGemini) {
                    ByokProviderStore.GEMINI_KEY_GUIDE_URL
                } else {
                    ByokProviderStore.OPENROUTER_KEY_GUIDE_URL
                }
                val activeModel = if (isGemini) config.geminiModelId else config.openRouterModelId

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // Encrypted saved status banner
                if (hasKey) {
                    Surface(
                        color = MasteryEmerald.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MasteryEmerald.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MasteryEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "এনক্রিপ্টেড কী সেভ আছে: $maskedKey",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MasteryEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    if (isGemini) {
                                        geminiKeyDraft = ""
                                        onClearGeminiKey()
                                    } else {
                                        openRouterKeyDraft = ""
                                        onClearOpenRouterKey()
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(40.dp)
                                    .testTag("byok_clear_key_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete saved API key",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // API Key Input Field (Masked)
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = {
                        if (isGemini) geminiKeyDraft = it else openRouterKeyDraft = it
                    },
                    label = {
                        Text(
                            text = if (hasKey) {
                                "নতুন ${if (isGemini) "Gemini" else "OpenRouter"} Key (বদলাতে চাইলে)"
                            } else {
                                "${if (isGemini) "Google Gemini" else "OpenRouter"} API Key পেস্ট করুন"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = {
                        Text(
                            text = if (isGemini) "AIza..." else "sk-or-v1-...",
                            maxLines = 1
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKeyText) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = { showKeyText = !showKeyText },
                            modifier = Modifier.testTag("byok_toggle_visibility")
                        ) {
                            Icon(
                                imageVector = if (showKeyText) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKeyText) "Hide API key" else "Show API key"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("byok_api_key_input")
                )

                // Curated / Live Model Presets + Custom Model ID
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isGemini) "মডেল বাছাই করুন" else "ফ্রি ও পেইড মডেল বাছাই করুন",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (onRefreshLiveModels != null) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                onClick = { onRefreshLiveModels(config.mode, keyDraft) },
                                enabled = !fetchingModels,
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("byok_refresh_live_models_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (fetchingModels) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(13.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Text(
                                            text = "লোড হচ্ছে...",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "Refresh live supported models",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "লাইভ মডেল রিফ্রেশ",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!modelsStatusMessage.isNullOrBlank()) {
                        Text(
                            text = modelsStatusMessage,
                            style = BanglaCaptionStyle,
                            color = if (modelsStatusMessage.startsWith("✓")) {
                                MasteryEmerald
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.testTag("byok_live_models_status")
                        )
                    }

                    if (!isGemini) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                "all" to "সব (Free + Paid)",
                                "free" to "ফ্রি (:free)",
                                "paid" to "পেইড (Paid)"
                            ).forEach { (filterKey, filterLabel) ->
                                FilterChip(
                                    selected = openRouterTierFilter == filterKey,
                                    onClick = { openRouterTierFilter = filterKey },
                                    label = {
                                        Text(
                                            text = filterLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    },
                                    modifier = Modifier.testTag("byok_or_filter_$filterKey")
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { preset ->
                            FilterChip(
                                selected = activeModel.equals(preset.id, ignoreCase = true),
                                onClick = {
                                    customModelDraft = preset.id
                                    if (isGemini) onSelectGeminiModel(preset.id) else onSelectOpenRouterModel(preset.id)
                                },
                                label = {
                                    Text(
                                        text = "${preset.label} • ${preset.badge}",
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("byok_model_chip_${preset.id}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = customModelDraft,
                        onValueChange = {
                            customModelDraft = it
                            val trimmed = it.trim()
                            if (trimmed.length >= 3) {
                                if (isGemini) onSelectGeminiModel(trimmed) else onSelectOpenRouterModel(trimmed)
                            }
                        },
                        label = { Text("কাস্টম মডেল ID (ঐচ্ছিক)", maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("byok_custom_model_input")
                    )
                }

                // Smart Auto-Fallback Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "স্মার্ট অটো-ফলব্যাক (Built-in AI)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "নিজের কী-তে কোটা (HTTP 429) শেষ হলে বা এরর হলে অটোমেটিক ফ্রি বিল্ট-ইন AI (gemini-4-hydrogen) ব্যবহার করবে",
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.autoFallbackToBuiltIn,
                        onCheckedChange = onToggleAutoFallback,
                        modifier = Modifier.testTag("byok_auto_fallback_switch")
                    )
                }

                // Save Key & Test Key Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val trimmed = keyDraft.trim()
                            if (trimmed.isNotEmpty()) {
                                if (isGemini) {
                                    onSaveGeminiKey(trimmed)
                                    geminiKeyDraft = ""
                                } else {
                                    onSaveOpenRouterKey(trimmed)
                                    openRouterKeyDraft = ""
                                }
                            }
                        },
                        enabled = keyDraft.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("byok_save_key_button")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "সেভ করুন",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            onTestConnection(config.mode, keyDraft, customModelDraft.ifBlank { activeModel })
                        },
                        enabled = !testing && (keyDraft.isNotBlank() || hasKey),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("byok_test_key_button")
                    ) {
                        if (testing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "টেস্ট হচ্ছে...",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Test Key",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Test Result Banner
                if (testResult != null) {
                    val color = if (testResult.success) MasteryEmerald else MaterialTheme.colorScheme.error
                    Surface(
                        color = color.copy(alpha = 0.13f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("byok_test_result_banner")
                    ) {
                        Text(
                            text = testResult.messageBangla,
                            style = BanglaCaptionStyle.copy(fontWeight = FontWeight.Medium),
                            color = color,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                // 30-second Free Key Guide + Direct Link
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isGemini) {
                                "🔒 ফ্রি কী গাইড: Google AI Studio থেকে ৩০ সেকেন্ডে বিনামূল্যে (কার্ড ছাড়াই) Gemini API Key নিন। কী শুধু আপনার ফোনে এনক্রিপ্টেড থাকে।"
                            } else {
                                "🔒 ফ্রি কী গাইড: OpenRouter অ্যাকাউন্ট খুলে ফ্রি API Key তৈরি করুন এবং ':free' মডেল বাছাই করুন। কী শুধু আপনার ফোনে এনক্রিপ্টেড থাকে।"
                            },
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { runCatching { uriHandler.openUri(guideUrl) } },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("byok_get_free_key_link")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isGemini) "ফ্রি Google Gemini Key নিন" else "ফ্রি OpenRouter Key নিন",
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

/**
 * Compact modal dialog allowing users to configure or switch their optional BYOK API key
 * directly from inside the Bangla PDF Converter (e.g. before a 500-page job or on quota pause).
 */
@Composable
fun ByokQuickSetupDialog(
    store: ByokProviderStore,
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit = {}
) {
    val config by store.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ByokTestResult?>(null) }
    var liveGeminiModels by remember { mutableStateOf<List<ByokModelPreset>>(emptyList()) }
    var liveOpenRouterModels by remember { mutableStateOf<List<ByokModelPreset>>(emptyList()) }
    var fetchingModels by remember { mutableStateOf(false) }
    var modelsStatusMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "ফ্রি API Key (BYOK) সেটআপ",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                ByokProviderConfigPanel(
                    config = config,
                    testing = testing,
                    testResult = testResult,
                    onSelectMode = {
                        store.setProviderMode(it)
                        testResult = null
                        modelsStatusMessage = null
                    },
                    onSaveGeminiKey = { key ->
                        store.saveGeminiApiKey(key)
                        store.setProviderMode(AiProviderMode.GOOGLE_GEMINI)
                        testResult = null
                        onNotice("✓ Google Gemini BYOK Key সেভ ও সক্রিয় হয়েছে")
                    },
                    onClearGeminiKey = {
                        store.clearGeminiApiKey()
                        testResult = null
                    },
                    onSelectGeminiModel = store::setGeminiModelId,
                    onSaveOpenRouterKey = { key ->
                        store.saveOpenRouterApiKey(key)
                        store.setProviderMode(AiProviderMode.OPENROUTER)
                        testResult = null
                        onNotice("✓ OpenRouter BYOK Key সেভ ও সক্রিয় হয়েছে")
                    },
                    onClearOpenRouterKey = {
                        store.clearOpenRouterApiKey()
                        testResult = null
                    },
                    onSelectOpenRouterModel = store::setOpenRouterModelId,
                    onToggleAutoFallback = store::setAutoFallbackToBuiltIn,
                    onTestConnection = { mode, draft, modelId ->
                        if (testing) return@ByokProviderConfigPanel
                        val key = draft.trim().ifEmpty {
                            when (mode) {
                                AiProviderMode.GOOGLE_GEMINI -> store.getDecryptedGeminiKey()
                                AiProviderMode.OPENROUTER -> store.getDecryptedOpenRouterKey()
                                AiProviderMode.BUILT_IN -> ""
                            }
                        }
                        scope.launch {
                            testing = true
                            testResult = null
                            try {
                                testResult = ByokRestClient.testConnection(mode, key, modelId)
                            } finally {
                                testing = false
                            }
                        }
                    },
                    liveGeminiModels = liveGeminiModels,
                    liveOpenRouterModels = liveOpenRouterModels,
                    fetchingModels = fetchingModels,
                    modelsStatusMessage = modelsStatusMessage,
                    onRefreshLiveModels = { mode, draft ->
                        if (fetchingModels) return@ByokProviderConfigPanel
                        val key = draft.trim().ifEmpty {
                            when (mode) {
                                AiProviderMode.GOOGLE_GEMINI -> store.getDecryptedGeminiKey()
                                AiProviderMode.OPENROUTER -> store.getDecryptedOpenRouterKey()
                                AiProviderMode.BUILT_IN -> ""
                            }
                        }
                        scope.launch {
                            fetchingModels = true
                            modelsStatusMessage = null
                            try {
                                val fetched = ByokRestClient.fetchAvailableModels(mode, key)
                                if (fetched.isNotEmpty()) {
                                    if (mode == AiProviderMode.GOOGLE_GEMINI) {
                                        liveGeminiModels = fetched
                                    } else if (mode == AiProviderMode.OPENROUTER) {
                                        liveOpenRouterModels = fetched
                                    }
                                    modelsStatusMessage = "✓ ${fetched.size}টি সাপোর্টেড লাইভ মডেল পাওয়া গেছে"
                                } else {
                                    modelsStatusMessage = "কোনো লাইভ মডেল পাওয়া যায়নি—ডিফল্ট প্রিসেট দেখানো হচ্ছে।"
                                }
                            } catch (e: Exception) {
                                modelsStatusMessage = "✗ ${e.message ?: "লাইভ মডেল লোড করা যায়নি।"}"
                            } finally {
                                fetchingModels = false
                            }
                        }
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("byok_dialog_done_button")
            ) {
                Text("সম্পন্ন")
            }
        }
    )
}
