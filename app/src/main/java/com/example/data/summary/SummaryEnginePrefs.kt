package com.example.data.summary

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** USD price per 1M tokens. */
data class ModelPricing(
    val inputPerMillionUsd: Double,
    val outputPerMillionUsd: Double
)

data class SummaryModelPreset(
    val slug: String,
    val label: String,
    val tagline: String
)

/**
 * Curated Summary Engine presets (OpenRouter slugs) + offline fallback pricing.
 * Slugs can be changed at any time without an APK rebuild through the "Custom / Edit Model ID"
 * field and the "Sync OpenRouter Models" button.
 */
object SummaryModelCatalog {
    const val CLAUDE_SONNET_55 = "anthropic/claude-sonnet-5.5"
    const val GEMINI_25_FLASH = "google/gemini-2.5-flash"
    const val GEMINI_38_FLASH = "google/gemini-3.8-flash"
    const val GEMINI_4_HYDROGEN = "google/gemini-4-hydrogen"
    const val GEMINI_4_NEON = "google/gemini-4-neon"
    const val CLAUDE_4_SONNET = "anthropic/claude-sonnet-4"
    const val CLAUDE_35_SONNET = "anthropic/claude-3.5-sonnet"
    const val OPENROUTER_FREE_AUTO = "openrouter/free"
    const val DEEPSEEK_V3_FREE = "deepseek/deepseek-chat-v3-0324:free"

    /**
     * Default Summary Engine model: Claude Sonnet 5.5 (best prose + long-context quality). It is only ever
     * called when an OpenRouter key is saved; with only a Google key the router uses Gemini 4 Hydrogen
     * and with no key the Built-in AI is used, so a fresh install never needs an OpenRouter account.
     */
    const val DEFAULT_SLUG = CLAUDE_SONNET_55

    val presets: List<SummaryModelPreset> = listOf(
        SummaryModelPreset(OPENROUTER_FREE_AUTO, "Free Dual Router (:free)", "Free • Map: OR Free + Bangla: Gemini"),
        SummaryModelPreset(DEEPSEEK_V3_FREE, "DeepSeek V3 (:free)", "Free • Parallel Map Extraction"),
        SummaryModelPreset(CLAUDE_SONNET_55, "Claude Sonnet 5.5", "Paid • Default Best Literary Quality"),
        SummaryModelPreset(GEMINI_25_FLASH, "Gemini 2.5 Flash", "Paid • Budget & Ultra-Fast"),
        SummaryModelPreset(GEMINI_4_HYDROGEN, "Gemini 4 Hydrogen", "Paid • Best Balance / Non-Fiction"),
        SummaryModelPreset(GEMINI_4_NEON, "Gemini 4 Neon", "Paid • Premium Literary"),
        SummaryModelPreset(CLAUDE_4_SONNET, "Claude 4 Sonnet", "Paid • Premium Fiction / Prose"),
        SummaryModelPreset(CLAUDE_35_SONNET, "Claude 3.5 Sonnet", "Paid • Classic Literary")
    )

    private val PREMIUM_PRICING = ModelPricing(3.00, 15.00)

    private val fallbackPricingBySlug: Map<String, ModelPricing> = mapOf(
        OPENROUTER_FREE_AUTO to ModelPricing(0.0, 0.0),
        DEEPSEEK_V3_FREE to ModelPricing(0.0, 0.0),
        CLAUDE_SONNET_55 to ModelPricing(2.00, 10.00),
        GEMINI_25_FLASH to ModelPricing(0.30, 2.50),
        // Estimate only until "Sync OpenRouter Models" fetches the live price.
        GEMINI_38_FLASH to ModelPricing(0.30, 2.50),
        GEMINI_4_HYDROGEN to ModelPricing(1.50, 7.50),
        GEMINI_4_NEON to ModelPricing(3.00, 15.00),
        CLAUDE_4_SONNET to ModelPricing(3.00, 15.00),
        CLAUDE_35_SONNET to ModelPricing(3.00, 15.00)
    )

    private val SAFE_SLUG_REGEX = Regex("^[a-zA-Z0-9._:/-]{3,120}$")

    fun presetFor(slug: String): SummaryModelPreset? = presets.firstOrNull { it.slug == slug }

    /** Conservative (premium-tier) price for unknown custom slugs so the estimate never under-reports. */
    fun fallbackPricing(slug: String): ModelPricing = fallbackPricingBySlug[slug] ?: PREMIUM_PRICING

    fun isValidSlug(raw: String): Boolean {
        val s = raw.trim()
        return s.contains('/') && !s.contains("..") && SAFE_SLUG_REGEX.matches(s)
    }
}

data class SummaryEngineSettings(
    val selectedModelSlug: String = SummaryModelCatalog.DEFAULT_SLUG,
    val customModelSlug: String = "",
    /** "Fast Pass 1 (Flash Extraction)" — Pass 1 always uses Gemini 3.8 Flash. Default ON. */
    val fastPass1Enabled: Boolean = true,
    /** "Fast Summary Mode (Low/Off Thinking)". Default ON. */
    val fastThinkingEnabled: Boolean = true,
    val bdtPerUsd: Double = DEFAULT_BDT_PER_USD,
    val syncedPricing: Map<String, ModelPricing> = emptyMap(),
    val lastSyncMillis: Long = 0L
) {
    /** A valid custom slug wins over the preset selection. */
    fun effectiveModelSlug(): String =
        customModelSlug.trim().takeIf { SummaryModelCatalog.isValidSlug(it) } ?: selectedModelSlug

    fun pricingFor(slug: String): ModelPricing =
        syncedPricing[slug] ?: SummaryModelCatalog.fallbackPricing(slug)

    /** Slug used by Pass 1 (glossary + beat sheets). Keeps `:free` OpenRouter slugs free instead of forcing a paid model. */
    fun pass1ModelSlug(pass2Slug: String): String {
        val lower = pass2Slug.trim().lowercase()
        if (lower == "openrouter/free" || lower.endsWith(":free")) return pass2Slug
        return if (fastPass1Enabled) SummaryModelCatalog.GEMINI_38_FLASH else pass2Slug
    }

    companion object {
        const val DEFAULT_BDT_PER_USD = 120.0
    }
}

/**
 * Non-secret Summary Engine preferences (model choice, Fast Pass 1, Fast Summary Mode, BDT rate,
 * synced OpenRouter pricing). Persisted in SharedPreferences so they survive app restarts.
 */
class SummaryEnginePrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<SummaryEngineSettings> = _settings.asStateFlow()

    fun current(): SummaryEngineSettings = _settings.value

    /** Selecting a preset clears any custom override so the preset is exactly what gets sent. */
    fun selectPreset(slug: String) {
        if (SummaryModelCatalog.presetFor(slug) == null) return
        prefs.edit()
            .putString(KEY_SELECTED, slug)
            .putString(KEY_CUSTOM, "")
            .apply()
        refresh()
    }

    /** Blank clears the override. Invalid slugs are ignored (returns false). */
    fun setCustomModelSlug(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty() && !SummaryModelCatalog.isValidSlug(trimmed)) return false
        prefs.edit().putString(KEY_CUSTOM, trimmed).apply()
        refresh()
        return true
    }

    fun setFastPass1Enabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FAST_PASS1, enabled).apply()
        refresh()
    }

    fun setFastThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FAST_THINKING, enabled).apply()
        refresh()
    }

    fun setBdtPerUsd(rate: Double) {
        if (rate.isNaN() || rate < 1.0 || rate > 100_000.0) return
        prefs.edit().putString(KEY_BDT_RATE, rate.toString()).apply()
        refresh()
    }

    /**
     * Stores live OpenRouter pricing, keeping only slugs the UI can ever need
     * (presets + the current selection/custom slug) to keep prefs tiny.
     * Returns the preset slugs that were NOT found in the live list.
     */
    fun saveSyncedPricing(all: Map<String, ModelPricing>, nowMillis: Long = System.currentTimeMillis()): List<String> {
        val cur = _settings.value
        val relevant = (SummaryModelCatalog.presets.map { it.slug } +
            cur.effectiveModelSlug() + cur.selectedModelSlug).toSet()
        val kept = all.filterKeys { it in relevant }
        val json = JSONObject()
        kept.forEach { (slug, p) ->
            json.put(slug, JSONArray().put(p.inputPerMillionUsd).put(p.outputPerMillionUsd))
        }
        prefs.edit()
            .putString(KEY_PRICING, json.toString())
            .putLong(KEY_LAST_SYNC, nowMillis)
            .apply()
        refresh()
        return SummaryModelCatalog.presets.map { it.slug }.filter { it !in all.keys }
    }

    private fun refresh() {
        _settings.value = load()
    }

    private fun load(): SummaryEngineSettings {
        val selectedRaw = prefs.getString(KEY_SELECTED, null).orEmpty()
        val selected = if (SummaryModelCatalog.presetFor(selectedRaw) != null) selectedRaw else SummaryModelCatalog.DEFAULT_SLUG
        val pricing = linkedMapOf<String, ModelPricing>()
        runCatching {
            val obj = JSONObject(prefs.getString(KEY_PRICING, "{}") ?: "{}")
            val keys = obj.keys()
            while (keys.hasNext()) {
                val slug = keys.next()
                val arr = obj.optJSONArray(slug) ?: continue
                pricing[slug] = ModelPricing(arr.optDouble(0, 0.0), arr.optDouble(1, 0.0))
            }
        }
        return SummaryEngineSettings(
            selectedModelSlug = selected,
            customModelSlug = prefs.getString(KEY_CUSTOM, "").orEmpty(),
            fastPass1Enabled = prefs.getBoolean(KEY_FAST_PASS1, true),
            fastThinkingEnabled = prefs.getBoolean(KEY_FAST_THINKING, true),
            bdtPerUsd = prefs.getString(KEY_BDT_RATE, null)?.toDoubleOrNull()
                ?: SummaryEngineSettings.DEFAULT_BDT_PER_USD,
            syncedPricing = pricing,
            lastSyncMillis = prefs.getLong(KEY_LAST_SYNC, 0L)
        )
    }

    private companion object {
        const val PREFS_NAME = "boipoka_summary_engine_prefs_v1"
        const val KEY_SELECTED = "selected_model_slug"
        const val KEY_CUSTOM = "custom_model_slug"
        const val KEY_FAST_PASS1 = "fast_pass1"
        const val KEY_FAST_THINKING = "fast_thinking"
        const val KEY_BDT_RATE = "bdt_per_usd"
        const val KEY_PRICING = "synced_pricing_json"
        const val KEY_LAST_SYNC = "last_sync_millis"
    }
}
