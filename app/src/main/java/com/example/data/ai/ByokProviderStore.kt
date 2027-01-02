package com.example.data.ai

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class AiProviderMode(
    val id: String,
    val titleEn: String,
    val titleBn: String,
    val subtitleBn: String,
    val badge: String
) {
    BUILT_IN(
        id = "built_in",
        titleEn = "Built-in Default AI",
        titleBn = "বিল্ট-ইন ডিফল্ট AI",
        subtitleBn = "কোনো API Key লাগবে না • অ্যাপের বিল্ট-ইন Gemini + অফলাইন সাপোর্ট",
        badge = "Default"
    ),
    GOOGLE_GEMINI(
        id = "google_gemini",
        titleEn = "My Google Gemini Key",
        titleBn = "নিজের Google Gemini Key",
        subtitleBn = "ফ্রি AI Studio কী (কার্ড লাগে না) • বাংলা বইয়ের জন্য সেরা + নিজস্ব ফ্রি কোটা",
        badge = "Gemini BYOK"
    ),
    OPENROUTER(
        id = "openrouter",
        titleEn = "My OpenRouter Key",
        titleBn = "নিজের OpenRouter Key",
        subtitleBn = "ফ্রি ও মাল্টি-মডেল (:free প্রিসেট • Gemini / DeepSeek / Llama / Claude)",
        badge = "OpenRouter"
    );

    companion object {
        fun fromId(raw: String?): AiProviderMode =
            entries.firstOrNull { it.id == raw } ?: BUILT_IN
    }
}

data class ByokModelPreset(
    val id: String,
    val label: String,
    val badge: String,
    val isPaid: Boolean = false
)

data class ByokConfig(
    val mode: AiProviderMode = AiProviderMode.BUILT_IN,
    val hasGeminiKey: Boolean = false,
    val maskedGeminiKey: String = "",
    val geminiKeySlots: List<String> = List(ByokProviderStore.MAX_GEMINI_KEYS) { "" },
    val geminiModelId: String = ByokProviderStore.DEFAULT_GEMINI_BYOK_MODEL,
    val hasOpenRouterKey: Boolean = false,
    val maskedOpenRouterKey: String = "",
    val openRouterModelId: String = ByokProviderStore.DEFAULT_OPENROUTER_BYOK_MODEL,
    val autoFallbackToBuiltIn: Boolean = true,
    /**
     * Task-based automatic model routing (Summary / Translation / PDF Converter pick the best model from
     * whichever keys are saved, and fail over between models and providers). ON by default.
     */
    val autoTaskRouting: Boolean = true
) {
    val geminiKeyCount: Int
        get() = geminiKeySlots.count { it.isNotBlank() }.coerceAtLeast(if (hasGeminiKey) 1 else 0)

    val isCustomProviderActive: Boolean
        get() = when (mode) {
            AiProviderMode.BUILT_IN -> false
            AiProviderMode.GOOGLE_GEMINI -> hasGeminiKey
            AiProviderMode.OPENROUTER -> hasOpenRouterKey
        }

    val activeBadgeLabel: String
        get() = when {
            geminiKeyCount >= 2 && hasOpenRouterKey && autoTaskRouting -> "${geminiKeyCount}× Gemini + OR"
            geminiKeyCount >= 2 -> "${geminiKeyCount}× Gemini Turbo"
            hasGeminiKey && hasOpenRouterKey && autoTaskRouting -> "Dual Turbo (Gemini + OR)"
            mode == AiProviderMode.GOOGLE_GEMINI && hasGeminiKey -> "Gemini BYOK"
            mode == AiProviderMode.OPENROUTER && hasOpenRouterKey -> "OpenRouter BYOK"
            else -> "Built-in AI"
        }

    val isDualApiReady: Boolean
        get() = hasGeminiKey && hasOpenRouterKey
}

/**
 * Hardware-backed Android Keystore (AES-256-GCM) local vault for optional user-supplied
 * BYOK (Bring Your Own Key) credentials.
 *
 * Security guarantees:
 * - Keys are NEVER logged, NEVER included in APK/BuildConfig, and NEVER synced to Firestore.
 * - Stored strictly on-device in private app SharedPreferences encrypted with AndroidKeyStore AES-GCM.
 * - Falls back safely to in-memory storage if AndroidKeyStore is unavailable in JVM unit tests.
 */
class ByokProviderStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val keystoreLock = Any()

    // In-memory cache only for unit tests when AndroidKeyStore isn't available
    private val memoryGeminiKeys = arrayOfNulls<String>(MAX_GEMINI_KEYS)
    private var memoryOpenRouterKey: String? = null

    private sealed interface DecryptResult {
        data class Success(val value: String) : DecryptResult
        data object Corrupt : DecryptResult
        data object TransientError : DecryptResult
    }

    private val _config = MutableStateFlow(loadConfigSnapshot())
    val config: StateFlow<ByokConfig> = _config.asStateFlow()

    fun currentConfig(): ByokConfig = _config.value

    fun setProviderMode(mode: AiProviderMode) {
        prefs.edit().putString(KEY_PROVIDER_MODE, mode.id).apply()
        _config.update { it.copy(mode = mode) }
    }

    fun setAutoTaskRouting(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_TASK_ROUTING, enabled).apply()
        _config.update { it.copy(autoTaskRouting = enabled) }
    }

    fun setAutoFallbackToBuiltIn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_FALLBACK, enabled).apply()
        _config.update { it.copy(autoFallbackToBuiltIn = enabled) }
    }

    fun setGeminiModelId(modelId: String) {
        val migrated = migrateRetiredModelId(modelId, AiProviderMode.GOOGLE_GEMINI)
        val safe = sanitizeModelId(migrated, DEFAULT_GEMINI_BYOK_MODEL)
        prefs.edit().putString(KEY_GEMINI_MODEL, safe).apply()
        _config.update { it.copy(geminiModelId = safe) }
    }

    fun setOpenRouterModelId(modelId: String) {
        val migrated = migrateRetiredModelId(modelId, AiProviderMode.OPENROUTER)
        val safe = sanitizeModelId(migrated, DEFAULT_OPENROUTER_BYOK_MODEL)
        prefs.edit().putString(KEY_OPENROUTER_MODEL, safe).apply()
        _config.update { it.copy(openRouterModelId = safe) }
    }

    fun saveGeminiApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearGeminiApiKey()
            return
        }
        saveGeminiApiKeyAtSlot(0, trimmed)
    }

    /**
     * Saves a Google Gemini API key into one of the 4 encrypted multi-key slots (`slotIndex` in `0..3`)
     * for parallel multi-key PDF conversion & failover.
     */
    fun saveGeminiApiKeyAtSlot(slotIndex: Int, rawKey: String) {
        val slot = slotIndex.coerceIn(0, MAX_GEMINI_KEYS - 1)
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearGeminiApiKeyAtSlot(slot)
            return
        }
        val encKeyPref = geminiEncPrefKey(slot)
        val maskedKeyPref = geminiMaskedPrefKey(slot)
        val encrypted = encryptSecret(trimmed)
        synchronized(keystoreLock) {
            if (encrypted != null) {
                memoryGeminiKeys[slot] = null
                prefs.edit()
                    .putString(encKeyPref, encrypted)
                    .putString(maskedKeyPref, maskApiKey(trimmed))
                    .apply()
            } else {
                // JVM test environment without AndroidKeyStore: keep strictly in memory (never plaintext on disk)
                memoryGeminiKeys[slot] = trimmed
                prefs.edit()
                    .remove(encKeyPref)
                    .putString(maskedKeyPref, maskApiKey(trimmed))
                    .apply()
            }
        }
        refreshSnapshot()
    }

    fun clearGeminiApiKeyAtSlot(slotIndex: Int) {
        val slot = slotIndex.coerceIn(0, MAX_GEMINI_KEYS - 1)
        synchronized(keystoreLock) {
            memoryGeminiKeys[slot] = null
        }
        prefs.edit()
            .remove(geminiEncPrefKey(slot))
            .remove(geminiMaskedPrefKey(slot))
            .apply()
        if (getDecryptedGeminiKeys().isEmpty() &&
            AiProviderMode.fromId(prefs.getString(KEY_PROVIDER_MODE, null)) == AiProviderMode.GOOGLE_GEMINI
        ) {
            prefs.edit().putString(KEY_PROVIDER_MODE, AiProviderMode.BUILT_IN.id).apply()
        }
        refreshSnapshot()
    }

    fun clearGeminiApiKey() {
        val editor = prefs.edit()
        synchronized(keystoreLock) {
            for (slot in 0 until MAX_GEMINI_KEYS) {
                memoryGeminiKeys[slot] = null
                editor.remove(geminiEncPrefKey(slot))
                editor.remove(geminiMaskedPrefKey(slot))
            }
        }
        if (AiProviderMode.fromId(prefs.getString(KEY_PROVIDER_MODE, null)) == AiProviderMode.GOOGLE_GEMINI) {
            editor.putString(KEY_PROVIDER_MODE, AiProviderMode.BUILT_IN.id)
        }
        editor.apply()
        refreshSnapshot()
    }

    fun saveOpenRouterApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearOpenRouterApiKey()
            return
        }
        val encrypted = encryptSecret(trimmed)
        synchronized(keystoreLock) {
            if (encrypted != null) {
                memoryOpenRouterKey = null
                prefs.edit()
                    .putString(KEY_OPENROUTER_SECRET_ENC, encrypted)
                    .putString(KEY_OPENROUTER_MASKED, maskApiKey(trimmed))
                    .apply()
            } else {
                memoryOpenRouterKey = trimmed
                prefs.edit()
                    .remove(KEY_OPENROUTER_SECRET_ENC)
                    .putString(KEY_OPENROUTER_MASKED, maskApiKey(trimmed))
                    .apply()
            }
        }
        refreshSnapshot()
    }

    fun clearOpenRouterApiKey() {
        synchronized(keystoreLock) {
            memoryOpenRouterKey = null
        }
        prefs.edit()
            .remove(KEY_OPENROUTER_SECRET_ENC)
            .remove(KEY_OPENROUTER_MASKED)
            .apply()
        if (AiProviderMode.fromId(prefs.getString(KEY_PROVIDER_MODE, null)) == AiProviderMode.OPENROUTER) {
            prefs.edit().putString(KEY_PROVIDER_MODE, AiProviderMode.BUILT_IN.id).apply()
        }
        refreshSnapshot()
    }

    fun clearAllKeysAndReset() {
        synchronized(keystoreLock) {
            for (slot in 0 until MAX_GEMINI_KEYS) {
                memoryGeminiKeys[slot] = null
            }
            memoryOpenRouterKey = null
        }
        prefs.edit().clear().apply()
        refreshSnapshot()
    }

    internal fun getDecryptedGeminiKeyAtSlot(slotIndex: Int): String {
        val slot = slotIndex.coerceIn(0, MAX_GEMINI_KEYS - 1)
        synchronized(keystoreLock) {
            memoryGeminiKeys[slot]?.let { if (it.isNotBlank()) return it }
        }
        val enc = prefs.getString(geminiEncPrefKey(slot), null) ?: return ""
        return (decryptSecretResult(enc) as? DecryptResult.Success)?.value.orEmpty()
    }

    /** Returns all unique non-blank decrypted Google Gemini API keys across slots 0..3. */
    internal fun getDecryptedGeminiKeys(): List<String> {
        val seen = linkedSetOf<String>()
        for (slot in 0 until MAX_GEMINI_KEYS) {
            val k = getDecryptedGeminiKeyAtSlot(slot).trim()
            if (k.isNotBlank()) seen.add(k)
        }
        return seen.toList()
    }

    internal fun getDecryptedGeminiKey(): String = getDecryptedGeminiKeys().firstOrNull().orEmpty()

    internal fun getDecryptedOpenRouterKey(): String {
        synchronized(keystoreLock) {
            memoryOpenRouterKey?.let { if (it.isNotBlank()) return it }
        }
        val enc = prefs.getString(KEY_OPENROUTER_SECRET_ENC, null) ?: return ""
        return (decryptSecretResult(enc) as? DecryptResult.Success)?.value.orEmpty()
    }

    private fun refreshSnapshot() {
        _config.value = loadConfigSnapshot()
    }

    private fun loadConfigSnapshot(): ByokConfig {
        var mode = AiProviderMode.fromId(prefs.getString(KEY_PROVIDER_MODE, AiProviderMode.BUILT_IN.id))

        val maskedSlots = MutableList(MAX_GEMINI_KEYS) { "" }
        var clearedCorruptGeminiKey = false
        for (slot in 0 until MAX_GEMINI_KEYS) {
            val memKey = synchronized(keystoreLock) { memoryGeminiKeys[slot] }
            val encKeyPref = geminiEncPrefKey(slot)
            val maskedKeyPref = geminiMaskedPrefKey(slot)
            val gemEnc = prefs.getString(encKeyPref, null)
            val slotValid = when {
                !memKey.isNullOrBlank() -> true
                !gemEnc.isNullOrBlank() -> {
                    when (val res = decryptSecretResult(gemEnc)) {
                        is DecryptResult.Success -> res.value.isNotBlank()
                        DecryptResult.TransientError -> true // Preserve ciphertext on transient Keystore hiccup
                        DecryptResult.Corrupt -> {
                            // Self-heal genuinely corrupt ciphertext after Keystore reset or backup restore
                            prefs.edit().remove(encKeyPref).remove(maskedKeyPref).apply()
                            clearedCorruptGeminiKey = true
                            false
                        }
                    }
                }
                else -> false
            }
            if (slotValid) {
                maskedSlots[slot] = prefs.getString(maskedKeyPref, "••••") ?: "••••"
            }
        }
        val hasGem = maskedSlots.any { it.isNotBlank() }
        if (!hasGem && clearedCorruptGeminiKey && mode == AiProviderMode.GOOGLE_GEMINI) {
            mode = AiProviderMode.BUILT_IN
            prefs.edit().putString(KEY_PROVIDER_MODE, AiProviderMode.BUILT_IN.id).apply()
        }
        val primaryMaskedGem = maskedSlots.firstOrNull { it.isNotBlank() }.orEmpty()

        val memOrKey = synchronized(keystoreLock) { memoryOpenRouterKey }
        val orEnc = prefs.getString(KEY_OPENROUTER_SECRET_ENC, null)
        val hasOr = when {
            !memOrKey.isNullOrBlank() -> true
            !orEnc.isNullOrBlank() -> {
                when (val res = decryptSecretResult(orEnc)) {
                    is DecryptResult.Success -> res.value.isNotBlank()
                    DecryptResult.TransientError -> true // Preserve ciphertext on transient Keystore hiccup
                    DecryptResult.Corrupt -> {
                        prefs.edit().remove(KEY_OPENROUTER_SECRET_ENC).remove(KEY_OPENROUTER_MASKED).apply()
                        if (mode == AiProviderMode.OPENROUTER) {
                            mode = AiProviderMode.BUILT_IN
                            prefs.edit().putString(KEY_PROVIDER_MODE, AiProviderMode.BUILT_IN.id).apply()
                        }
                        false
                    }
                }
            }
            else -> false
        }

        val rawSavedGeminiModel = prefs.getString(KEY_GEMINI_MODEL, null)
        val migratedGeminiModel = sanitizeModelId(
            migrateRetiredModelId(rawSavedGeminiModel ?: DEFAULT_GEMINI_BYOK_MODEL, AiProviderMode.GOOGLE_GEMINI),
            DEFAULT_GEMINI_BYOK_MODEL
        )
        if (rawSavedGeminiModel != null && rawSavedGeminiModel != migratedGeminiModel) {
            prefs.edit().putString(KEY_GEMINI_MODEL, migratedGeminiModel).apply()
        }

        val rawSavedOpenRouterModel = prefs.getString(KEY_OPENROUTER_MODEL, null)
        val migratedOpenRouterModel = sanitizeModelId(
            migrateRetiredModelId(rawSavedOpenRouterModel ?: DEFAULT_OPENROUTER_BYOK_MODEL, AiProviderMode.OPENROUTER),
            DEFAULT_OPENROUTER_BYOK_MODEL
        )
        if (rawSavedOpenRouterModel != null && rawSavedOpenRouterModel != migratedOpenRouterModel) {
            prefs.edit().putString(KEY_OPENROUTER_MODEL, migratedOpenRouterModel).apply()
        }

        return ByokConfig(
            mode = mode,
            hasGeminiKey = hasGem,
            maskedGeminiKey = primaryMaskedGem,
            geminiKeySlots = maskedSlots.toList(),
            geminiModelId = migratedGeminiModel,
            hasOpenRouterKey = hasOr,
            maskedOpenRouterKey = if (hasOr) prefs.getString(KEY_OPENROUTER_MASKED, "••••") ?: "••••" else "",
            openRouterModelId = migratedOpenRouterModel,
            autoFallbackToBuiltIn = prefs.getBoolean(KEY_AUTO_FALLBACK, true),
            autoTaskRouting = prefs.getBoolean(KEY_AUTO_TASK_ROUTING, true)
        )
    }

    private fun getOrCreateAesKey(): SecretKey? = synchronized(keystoreLock) {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return@runCatching existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }.getOrNull()
    }

    private fun encryptSecret(plain: String): String? = runCatching {
        val key = getOrCreateAesKey() ?: return null
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        "$ivB64:$ctB64"
    }.getOrNull()

    private fun decryptSecretResult(payload: String): DecryptResult {
        val parts = payload.split(':')
        if (parts.size != 2) return DecryptResult.Corrupt
        val iv: ByteArray
        val ct: ByteArray
        try {
            iv = Base64.decode(parts[0], Base64.NO_WRAP)
            ct = Base64.decode(parts[1], Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return DecryptResult.Corrupt
        }
        if (iv.size < 12 || ct.isEmpty()) return DecryptResult.Corrupt
        return try {
            val key = getOrCreateAesKey() ?: return DecryptResult.TransientError
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            DecryptResult.Success(String(cipher.doFinal(ct), Charsets.UTF_8))
        } catch (_: AEADBadTagException) {
            DecryptResult.Corrupt
        } catch (_: BadPaddingException) {
            DecryptResult.Corrupt
        } catch (_: IllegalArgumentException) {
            DecryptResult.Corrupt
        } catch (_: Throwable) {
            DecryptResult.TransientError
        }
    }

    companion object {
        private const val PREFS_NAME = "boipoka_byok_vault_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "boipoka_byok_aes_gcm_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_PROVIDER_MODE = "provider_mode"
        private const val KEY_AUTO_FALLBACK = "auto_fallback_builtin"
        private const val KEY_AUTO_TASK_ROUTING = "auto_task_routing"
        private const val KEY_GEMINI_SECRET_ENC = "gemini_key_enc"
        private const val KEY_GEMINI_MASKED = "gemini_key_masked"
        private const val KEY_GEMINI_MODEL = "gemini_model_id"
        const val MAX_GEMINI_KEYS = 4

        private fun geminiEncPrefKey(slot: Int): String =
            if (slot == 0) KEY_GEMINI_SECRET_ENC else "${KEY_GEMINI_SECRET_ENC}_$slot"

        private fun geminiMaskedPrefKey(slot: Int): String =
            if (slot == 0) KEY_GEMINI_MASKED else "${KEY_GEMINI_MASKED}_$slot"
        private const val KEY_OPENROUTER_SECRET_ENC = "openrouter_key_enc"
        private const val KEY_OPENROUTER_MASKED = "openrouter_key_masked"
        private const val KEY_OPENROUTER_MODEL = "openrouter_model_id"

        const val DEFAULT_GEMINI_BYOK_MODEL = AiModelConstants.DEFAULT_GEMINI_BYOK_MODEL
        const val DEFAULT_OPENROUTER_BYOK_MODEL = AiModelConstants.DEFAULT_OPENROUTER_BYOK_MODEL

        const val GEMINI_KEY_GUIDE_URL = "https://aistudio.google.com/apikey"
        const val OPENROUTER_KEY_GUIDE_URL = "https://openrouter.ai/keys"

        private val SAFE_MODEL_ID_REGEX = Regex("^[a-zA-Z0-9._:/-]{2,120}$")

        // gemini-4-hydrogen is intentionally NOT offered here: it has 0 free-tier quota on Google AI Studio
        // (HTTP 429). It is served for free through Firebase Built-in AI instead (see SmartTaskRouter).
        val GEMINI_MODEL_PRESETS = listOf(
            ByokModelPreset(AiModelConstants.BYOK_FREE_FLASH, "Gemini 3.8 Flash", "Free Tier"),
            ByokModelPreset(AiModelConstants.BYOK_FREE_FLASH_LITE, "Gemini 3.5 Flash-Lite", "Ultra Fast")
        )

        val OPENROUTER_FREE_MODEL_PRESETS = listOf(
            ByokModelPreset(AiModelConstants.DEFAULT_OPENROUTER_BYOK_MODEL, "Auto Free Router", "Always Works", isPaid = false),
            ByokModelPreset(AiModelConstants.MODEL_OPENROUTER_DEEPSEEK_FREE, "DeepSeek V3", "Free", isPaid = false),
            ByokModelPreset("qwen/qwen-2.5-72b-instruct:free", "Qwen 2.5 72B", "Free", isPaid = false),
            ByokModelPreset(AiModelConstants.MODEL_OPENROUTER_LLAMA_FREE, "Llama 3.3 70B", "Free", isPaid = false),
            ByokModelPreset("google/gemma-3-27b-it:free", "Gemma 3 27B", "Free", isPaid = false)
        )

        val OPENROUTER_PAID_MODEL_PRESETS = listOf(
            ByokModelPreset("anthropic/claude-sonnet-5.5", "Claude Sonnet 5.5", "Paid • Literary", isPaid = true),
            ByokModelPreset("google/gemini-2.5-flash", "Gemini 2.5 Flash", "Paid • Fast", isPaid = true),
            ByokModelPreset("google/gemini-4-hydrogen", "Gemini 4 Hydrogen", "Paid • Balanced", isPaid = true),
            ByokModelPreset("google/gemini-4-neon", "Gemini 4 Neon", "Paid • Premium", isPaid = true),
            ByokModelPreset("anthropic/claude-sonnet-4", "Claude 4 Sonnet", "Paid • Prose", isPaid = true),
            ByokModelPreset("deepseek/deepseek-chat-v3-0324", "DeepSeek V3 (Paid)", "Paid • Low Cost", isPaid = true)
        )

        val OPENROUTER_ALL_MODEL_PRESETS: List<ByokModelPreset> =
            OPENROUTER_FREE_MODEL_PRESETS + OPENROUTER_PAID_MODEL_PRESETS

        /**
         * Transparently upgrades retired/deprecated Gemini & OpenRouter model IDs saved in
         * SharedPreferences so existing users never hit HTTP 404 Model Not Found errors.
         */
        internal fun migrateRetiredModelId(rawModelId: String, mode: AiProviderMode): String {
            val trimmed = rawModelId.trim()
            if (trimmed.isEmpty()) {
                return when (mode) {
                    AiProviderMode.GOOGLE_GEMINI -> DEFAULT_GEMINI_BYOK_MODEL
                    AiProviderMode.OPENROUTER -> DEFAULT_OPENROUTER_BYOK_MODEL
                    AiProviderMode.BUILT_IN -> ""
                }
            }
            val lower = trimmed.lowercase()
            return when (mode) {
                AiProviderMode.GOOGLE_GEMINI -> {
                    val bare = lower.removePrefix("models/")
                    when {
                        bare.startsWith("gemini-2.5-flash-lite") -> AiModelConstants.BYOK_FREE_FLASH_LITE
                        // Firebase-only models (helium/hydrogen) have no AI Studio free quota -> always use free Flash on a BYOK key.
                        AiModelConstants.isFirebaseOnlyBuiltInModel(bare) -> DEFAULT_GEMINI_BYOK_MODEL
                        bare.startsWith("gemini-2.0") ||
                            bare.startsWith("gemini-2.5") ||
                            bare.startsWith("gemini-1.5") ||
                            bare == "gemini-pro" ||
                            bare == "gemini-4-argon" -> DEFAULT_GEMINI_BYOK_MODEL
                        else -> trimmed
                    }
                }
                AiProviderMode.OPENROUTER -> {
                    when {
                        lower == "google/gemini-2.0-flash-exp:free" ||
                            lower.startsWith("google/gemini-2.0-") ||
                            lower.startsWith("google/gemini-1.5-") -> DEFAULT_OPENROUTER_BYOK_MODEL
                        else -> trimmed
                    }
                }
                AiProviderMode.BUILT_IN -> trimmed
            }
        }

        internal fun maskApiKey(raw: String): String {
            val clean = raw.trim()
            if (clean.length <= 8) return "••••••"
            return "${clean.take(4)}••••••${clean.takeLast(4)}"
        }

        internal fun sanitizeModelId(raw: String, fallback: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.contains("..") || !SAFE_MODEL_ID_REGEX.matches(trimmed)) {
                return fallback
            }
            return trimmed
        }
    }
}
