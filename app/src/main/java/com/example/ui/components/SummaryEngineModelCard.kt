package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.ByokRestClient
import com.example.data.summary.SummaryEngineSettings
import com.example.data.summary.SummaryModelCatalog
import com.example.viewmodel.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Account / AI Settings → "Summary Engine Model" (v15.1).
 * Persists the Full Book Summary model preset, custom slug, Fast Pass 1, Fast Summary Mode and BDT rate.
 * Everything here only takes effect while an OpenRouter key is saved (the card says so).
 */
@Composable
fun SummaryEngineModelCard(
    openRouterKeySaved: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context) { AppContainer.getInstance(context).summaryEnginePrefs }
    val settings by prefs.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var customDraft by remember(settings.customModelSlug) { mutableStateOf(settings.customModelSlug) }
    var customError by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf<String?>(null) }
    var bdtDraft by remember(settings.bdtPerUsd) { mutableStateOf(formatRate(settings.bdtPerUsd)) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("summary_engine_model_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Summary Engine Model",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = if (openRouterKeySaved) {
                    "ফুল বুক সামারির Pass 2 (গল্প লেখা) এই মডেলে হবে — OpenRouter Key দিয়ে।"
                } else {
                    "এই সেটিংস কাজ করতে একটি OpenRouter API Key লাগবে। Key সেভ না থাকলে সামারি আপনার বর্তমান AI প্রোভাইডারেই চলবে।"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SummaryModelCatalog.presets.forEach { preset ->
                val selected = settings.customModelSlug.isBlank() && settings.selectedModelSlug == preset.slug
                val price = settings.pricingFor(preset.slug)
                Surface(
                    onClick = { prefs.selectPreset(preset.slug) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("summary_model_${preset.slug.replace('/', '_')}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = { prefs.selectPreset(preset.slug) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "${preset.tagline} • ${priceLine(price.inputPerMillionUsd, price.outputPerMillionUsd)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Smart slug safety: Custom / Edit Model ID + live sync
            OutlinedTextField(
                value = customDraft,
                onValueChange = {
                    customDraft = it
                    customError = null
                },
                label = { Text("Custom / Edit Model ID (ঐচ্ছিক)") },
                placeholder = { Text("provider/model-name") },
                singleLine = true,
                isError = customError != null,
                supportingText = {
                    Text(
                        customError
                            ?: "ফাঁকা রাখলে উপরের প্রিসেট ব্যবহার হবে। সক্রিয়: ${settings.effectiveModelSlug()}"
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("summary_custom_model_field")
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val ok = prefs.setCustomModelSlug(customDraft)
                        customError = if (ok) null else "Model ID সঠিক নয় (যেমন: google/gemini-2.5-flash)"
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                ) { Text("প্রয়োগ করুন") }
                Button(
                    onClick = {
                        scope.launch {
                            syncing = true
                            syncStatus = null
                            try {
                                val live = ByokRestClient.fetchOpenRouterModelPricing()
                                val missing = prefs.saveSyncedPricing(live)
                                syncStatus = if (missing.isEmpty()) {
                                    "সিঙ্ক সম্পন্ন — ${live.size}টি মডেলের লাইভ মূল্য ক্যাশ হয়েছে।"
                                } else {
                                    "সিঙ্ক সম্পন্ন। OpenRouter-এ পাওয়া যায়নি: ${missing.joinToString()} — Custom Model ID ব্যবহার করুন।"
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                syncStatus = "সিঙ্ক ব্যর্থ: ${e.localizedMessage?.take(120) ?: "নেটওয়ার্ক সমস্যা"}"
                            } finally {
                                syncing = false
                            }
                        }
                    },
                    enabled = !syncing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .testTag("summary_sync_openrouter_models")
                ) { Text(if (syncing) "সিঙ্ক হচ্ছে..." else "Sync OpenRouter Models") }
            }
            syncStatus?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ToggleRow(
                title = "Fast Pass 1 (Flash Extraction)",
                subtitle = "Pass 1 (গ্লসারি + বিট-শিট) সবসময় Gemini 3.8 Flash-এ — খরচ প্রায় অর্ধেক।",
                checked = settings.fastPass1Enabled,
                onCheckedChange = prefs::setFastPass1Enabled,
                tag = "summary_fast_pass1_switch"
            )
            ToggleRow(
                title = "Fast Summary Mode (Low/Off Thinking)",
                subtitle = "লুকানো reasoning টোকেন কমিয়ে খরচ ও সময় বাঁচায়।",
                checked = settings.fastThinkingEnabled,
                onCheckedChange = prefs::setFastThinkingEnabled,
                tag = "summary_fast_thinking_switch"
            )

            OutlinedTextField(
                value = bdtDraft,
                onValueChange = { raw ->
                    bdtDraft = raw.filter { it.isDigit() || it == '.' }.take(8)
                    bdtDraft.toDoubleOrNull()?.let { prefs.setBdtPerUsd(it) }
                },
                label = { Text("খরচ অনুমানে BDT/USD রেট") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(tag))
    }
}

/**
 * Launch-dialog quick override (3 pills): Budget / Non-Fiction & Everyday / Favorite Novel.
 * Selecting one overrides the model for THIS run only.
 */
@Composable
fun SummaryModelQuickPills(
    settings: SummaryEngineSettings,
    activeSlug: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val favoriteSlug = quickFavoriteSlug(settings)
    val pills = listOf(
        Triple("Free Dual", SummaryModelCatalog.OPENROUTER_FREE_AUTO, "pill_free_dual"),
        Triple("Budget", SummaryModelCatalog.GEMINI_25_FLASH, "pill_budget"),
        Triple("Everyday", SummaryModelCatalog.GEMINI_4_HYDROGEN, "pill_everyday"),
        Triple("Novel", favoriteSlug, "pill_favorite")
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "এই রানের জন্য মডেল (Quick Override)",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pills.forEach { (label, slug, tag) ->
                val selected = activeSlug == slug
                Surface(
                    onClick = { onSelect(slug) },
                    shape = RoundedCornerShape(20.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("summary_quick_$tag")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = SummaryModelCatalog.presetFor(slug)?.label ?: slug.substringAfter('/'),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/** "Favorite Novel" pill: the user's premium choice when they already picked one, else Claude 4 Sonnet. */
internal fun quickFavoriteSlug(settings: SummaryEngineSettings): String {
    val premium = setOf(
        SummaryModelCatalog.GEMINI_4_NEON,
        SummaryModelCatalog.CLAUDE_4_SONNET,
        SummaryModelCatalog.CLAUDE_35_SONNET
    )
    val current = settings.effectiveModelSlug()
    return if (current in premium) current else SummaryModelCatalog.CLAUDE_4_SONNET
}

private fun priceLine(inUsd: Double, outUsd: Double): String =
    String.format(Locale.US, "$%.2f in / $%.2f out per 1M", inUsd, outUsd)

private fun formatRate(rate: Double): String =
    if (rate % 1.0 == 0.0) rate.toInt().toString() else String.format(Locale.US, "%.2f", rate)
