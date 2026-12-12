package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.language.LanguageDetectionResult
import com.example.data.language.LanguageEntry
import com.example.data.language.LanguageRegistry

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguagePickerDialog(
    sourceLanguage: String,
    sourceVariant: String,
    targetLanguage: String,
    targetVariant: String,
    detectedLanguage: LanguageDetectionResult?,
    onSelectSource: (String, String) -> Unit,
    onSelectTarget: (String, String) -> Unit,
    onSwapLanguages: () -> Unit,
    onReDetect: () -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember { mutableIntStateOf(1) } // 0 = Source, 1 = Target
    var searchQuery by remember { mutableStateOf("") }
    val filtered = remember(searchQuery) { LanguageRegistry.filter(searchQuery) }

    val selectedId = if (activeTab == 0) sourceLanguage else targetLanguage
    val selectedVariant = if (activeTab == 0) sourceVariant else targetVariant
    val selectedEntry = remember(selectedId) { LanguageRegistry.getEntry(selectedId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("24-Language Studio", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${LanguageRegistry.shortPillCode(LanguageRegistry.resolveSelectionTag(sourceLanguage, sourceVariant))} → ${LanguageRegistry.shortPillCode(LanguageRegistry.resolveSelectionTag(targetLanguage, targetVariant))}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onSwapLanguages,
                    modifier = Modifier.testTag("lang_swap_button")
                ) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = "Swap source and target languages")
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                TabRow(selectedTabIndex = activeTab) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        text = { Text("Source") },
                        modifier = Modifier.testTag("lang_tab_source")
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        text = { Text("Target") },
                        modifier = Modifier.testTag("lang_tab_target")
                    )
                }

                if (activeTab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val detText = detectedLanguage?.let { det ->
                            if (det.uncertain) "Detected: Uncertain"
                            else "Detected: ${LanguageRegistry.displayName(det.language)} (${(det.confidence * 100).toInt()}%)"
                        } ?: "Auto Detect active"
                        Text(
                            text = detText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onReDetect,
                            modifier = Modifier.testTag("lang_redetect_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Re-detect", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search 24 languages (e.g. Bangla, Arabic, Japanese)...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lang_search_input")
                )

                // Variant chips for multi-variant languages (Chinese, Serbo-Croatian, Berber, Quechua)
                if (selectedEntry != null && selectedEntry.variants.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${selectedEntry.englishName} Variant",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            selectedEntry.variants.forEach { variant ->
                                val activeVar = selectedVariant.ifBlank { selectedEntry.defaultVariant }
                                FilterChip(
                                    selected = activeVar.equals(variant.tag, ignoreCase = true),
                                    onClick = {
                                        if (activeTab == 0) onSelectSource(selectedEntry.id, variant.tag)
                                        else onSelectTarget(selectedEntry.id, variant.tag)
                                    },
                                    label = { Text(variant.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (activeTab == 0 && searchQuery.isBlank()) {
                        item(key = "auto_detect") {
                            LanguageRowItem(
                                title = "Auto Detect (11 Scripts • 24 Languages)",
                                subtitle = "Automatically detect source script and language",
                                tagBadge = "AUTO",
                                isRtl = false,
                                selected = sourceLanguage == LanguageRegistry.AUTO,
                                onClick = { onSelectSource(LanguageRegistry.AUTO, "") }
                            )
                        }
                    }

                    items(filtered, key = { it.id }) { entry ->
                        val isSelected = selectedId == entry.id ||
                            LanguageRegistry.getEntry(selectedId)?.id == entry.id
                        LanguageRowItem(
                            title = entry.englishName,
                            subtitle = entry.nativeName,
                            tagBadge = entry.canonicalTag.uppercase(),
                            isRtl = entry.isRtl,
                            selected = isSelected,
                            onClick = {
                                if (activeTab == 0) onSelectSource(entry.id, entry.defaultVariant)
                                else onSelectTarget(entry.id, entry.defaultVariant)
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("lang_picker_done_button")
            ) {
                Text("Done")
            }
        }
    )
}

@Composable
private fun LanguageRowItem(
    title: String,
    subtitle: String,
    tagBadge: String,
    isRtl: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isRtl) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "RTL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = tagBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (selected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
}
