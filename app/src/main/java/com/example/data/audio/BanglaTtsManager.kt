package com.example.data.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import android.util.LruCache
import com.example.data.ai.BANGLA_VOICE_PERSONAS
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.language.LanguageRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

private const val TAG = "BanglaTtsManager"

enum class AudiobookSleepTimer(val label: String, val durationSeconds: Int) {
    OFF("Off", 0),
    MIN_15("15m", 15 * 60),
    MIN_30("30m", 30 * 60),
    END_OF_PAGE("End of Page", -1);

    fun next(): AudiobookSleepTimer = when (this) {
        OFF -> MIN_15
        MIN_15 -> MIN_30
        MIN_30 -> END_OF_PAGE
        END_OF_PAGE -> OFF
    }
}

@androidx.compose.runtime.Immutable
data class TtsPlaybackState(
    val ready: Boolean = true,
    val loading: Boolean = false,
    val speaking: Boolean = false,
    val paused: Boolean = false,
    val readAlongActive: Boolean = false,
    val activeTag: String = "",
    val activeLanguage: String = "bn",
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val volume: Float = 1.0f,
    val audioQuality: String = "studio", // "studio" | "lite"
    val narrationStyle: String = "storyteller", // "storyteller" | "calm" | "dramatic" | "study"
    val banglaAccent: String = "bn-BD", // "bn-BD" | "bn-IN" | "auto"
    val voiceMode: String = "human_ai", // "human_ai" | "cloud_natural" | "device"
    val voicePersona: String = "Sulafat", // 8 studio personas
    val activeEngineLabel: String = "Gemini AI • সোহিনী",
    val banglaVoiceAvailable: Boolean = true,
    val availableDeviceVoiceCount: Int = 0,
    val currentChunk: Int = 0,
    val totalChunks: Int = 0,
    val activeSentenceIndex: Int = -1,
    val totalSentences: Int = 0,
    val activeSentenceText: String = "",
    val statusNotice: String? = null,
    val errorMessage: String? = null
)

/**
 * BoiPoka Studio v13 Human-First Bengali & Multilingual Speech Engine:
 *   Tier 1: Gemini Flash TTS (gemini-3.1-flash-tts-preview via Firebase AI Logic) with RAM + disk cache
 *   Tier 2: Built-in Android TextToSpeech fallback (best installed Bengali/multilingual voice)
 *
 * Includes full Audio Focus management (AudioFocusRequest on API 26+, legacy AudioManager on API 24-25),
 * speed/pitch/volume controls, and zero unofficial web-scraping endpoints.
 */
class BanglaTtsManager(
    context: Context,
    private val aiRepository: BoiPokaAiRepository? = null
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    private val audioCacheDir = File(appContext.cacheDir, "human_tts_cache").apply { mkdirs() }
    // Byte-bounded 4 MB RAM audio cache storing (extension, bytes) to keep memory footprint lean
    private val memoryAudioCache = object : LruCache<String, Pair<String, ByteArray>>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Pair<String, ByteArray>): Int {
            return value.second.size.coerceAtLeast(1)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var playbackJob: Job? = null
    private var activeMediaPlayer: MediaPlayer? = null

    private val readAlongSentences = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var readAlongStreamComplete: Boolean = true
    private var readAlongSentenceSignal: CompletableDeferred<Unit>? = null
    private var readAlongLangTag: String = "bn"
    private var readAlongTag: String = ""
    private var readAlongCurrentIndex: Int = 0
    private var readAlongOnSentenceChanged: (Int) -> Unit = {}
    private var readAlongOnCompleted: () -> Unit = {}
    private var activeUtteranceAwaiter: ((Boolean) -> Unit)? = null
    private val deviceUtteranceGen = AtomicLong(0L)
    @Volatile
    private var activeDeviceUtterancePrefix: String = ""
    @Volatile
    private var activeReadAlongUtteranceId: String = ""
    @Volatile
    private var ttsInitialized: Boolean = false
    @Volatile
    private var pausedByTransientFocusLoss: Boolean = false
    private val ttsInitDeferred = CompletableDeferred<Boolean>()
    @Volatile
    private var lastAiTtsFailureReason: String? = null
    @Volatile
    private var lastAiTtsUsedByok: Boolean = false

    internal fun resolveAiEngineBadgeLabel(
        personaBanglaName: String,
        languageCode: String = "bn",
        preferLiteModel: Boolean = false,
        usedByok: Boolean = lastAiTtsUsedByok || (aiRepository?.isGeminiByokActiveForTts() == true)
    ): String {
        return when {
            usedByok -> if (languageCode == "bn") "Gemini BYOK • $personaBanglaName" else "Gemini BYOK"
            preferLiteModel -> if (languageCode == "bn") "Gemini Fast • $personaBanglaName" else "Gemini Fast"
            else -> if (languageCode == "bn") "Gemini AI • $personaBanglaName" else "Gemini AI"
        }
    }

    private val _state = MutableStateFlow(TtsPlaybackState())
    val state: StateFlow<TtsPlaybackState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var banglaLocale: Locale = Locale.forLanguageTag("bn-BD")

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByTransientFocusLoss = false
                if (_state.value.readAlongActive) {
                    pauseReadAlong()
                } else if (_state.value.speaking || _state.value.loading) {
                    stop()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_state.value.readAlongActive && !_state.value.paused) {
                    pausedByTransientFocusLoss = true
                    pauseReadAlong()
                } else {
                    try {
                        activeMediaPlayer?.takeIf { it.isPlaying }?.let { mp ->
                            mp.pause()
                            pausedByTransientFocusLoss = true
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to pause MediaPlayer on transient audio focus loss: ${e.message}", e)
                    }
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try {
                    val duckVol = (_state.value.volume * 0.25f).coerceIn(0.05f, 1.0f)
                    activeMediaPlayer?.setVolume(duckVol, duckVol)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to duck MediaPlayer volume: ${e.message}", e)
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try {
                    val vol = _state.value.volume.coerceIn(0.1f, 1.0f)
                    activeMediaPlayer?.setVolume(vol, vol)
                    if (pausedByTransientFocusLoss) {
                        pausedByTransientFocusLoss = false
                        if (_state.value.readAlongActive && _state.value.paused) {
                            resumeReadAlong()
                        } else {
                            activeMediaPlayer?.takeIf { !it.isPlaying }?.start()
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to restore MediaPlayer playback on audio focus gain: ${e.message}", e)
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts
                if (engine != null) {
                    val bdLocale = Locale.forLanguageTag("bn-BD")
                    val inLocale = Locale.forLanguageTag("bn-IN")
                    val bnLocale = Locale.forLanguageTag("bn")

                    val bdAvail = engine.isLanguageAvailable(bdLocale)
                    val inAvail = engine.isLanguageAvailable(inLocale)
                    val bnAvail = engine.isLanguageAvailable(bnLocale)
                    val hasBangla = bdAvail >= TextToSpeech.LANG_AVAILABLE ||
                        inAvail >= TextToSpeech.LANG_AVAILABLE ||
                        bnAvail >= TextToSpeech.LANG_AVAILABLE

                    banglaLocale = when {
                        bdAvail >= TextToSpeech.LANG_AVAILABLE -> bdLocale
                        inAvail >= TextToSpeech.LANG_AVAILABLE -> inLocale
                        else -> bnLocale
                    }

                    val installedCount = runCatching {
                        engine.voices?.count { v ->
                            !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                        } ?: 0
                    }.onFailure { e ->
                        Log.w(TAG, "Failed to enumerate installed device TTS voices: ${e.message}", e)
                    }.getOrDefault(0)

                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId == null) return
                            if (utteranceId.startsWith("ra_")) {
                                if (utteranceId != activeReadAlongUtteranceId) return
                                _state.update { it.copy(loading = false, speaking = true, errorMessage = null) }
                                return
                            }
                            val prefix = activeDeviceUtterancePrefix
                            if (prefix.isEmpty() || !utteranceId.startsWith(prefix)) return
                            val chunkNum = utteranceId.substringAfterLast("_chunk_").toIntOrNull()
                            _state.update {
                                it.copy(
                                    loading = false,
                                    speaking = true,
                                    errorMessage = null,
                                    currentChunk = chunkNum ?: it.currentChunk
                                )
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == null) return
                            if (utteranceId.startsWith("ra_")) {
                                if (utteranceId != activeReadAlongUtteranceId) return
                                activeReadAlongUtteranceId = ""
                                val awaiter = activeUtteranceAwaiter
                                activeUtteranceAwaiter = null
                                awaiter?.invoke(true)
                                return
                            }
                            val prefix = activeDeviceUtterancePrefix
                            if (prefix.isEmpty() || !utteranceId.startsWith(prefix)) return
                            val current = _state.value
                            val chunkNum = utteranceId.substringAfterLast("_chunk_").toIntOrNull()
                            if (chunkNum == null || chunkNum >= current.totalChunks) {
                                activeDeviceUtterancePrefix = ""
                                abandonAudioFocus()
                                _state.update {
                                    it.copy(
                                        loading = false,
                                        speaking = false,
                                        paused = false,
                                        activeTag = "",
                                        currentChunk = 0,
                                        totalChunks = 0
                                    )
                                }
                            }
                        }

                        @Deprecated("Deprecated in Android API")
                        override fun onError(utteranceId: String?) {
                            Log.w(TAG, "Android TTS utterance error (utteranceId=$utteranceId)")
                            if (utteranceId == null) return
                            if (utteranceId.startsWith("ra_")) {
                                if (utteranceId != activeReadAlongUtteranceId) return
                                activeReadAlongUtteranceId = ""
                                val awaiter = activeUtteranceAwaiter
                                activeUtteranceAwaiter = null
                                awaiter?.invoke(false)
                                return
                            }
                            val prefix = activeDeviceUtterancePrefix
                            if (prefix.isEmpty() || !utteranceId.startsWith(prefix)) return
                            activeDeviceUtterancePrefix = ""
                            abandonAudioFocus()
                            _state.update {
                                it.copy(
                                    loading = false,
                                    speaking = false,
                                    paused = false,
                                    activeTag = "",
                                    statusNotice = "অডিও প্লেব্যাক চালু করা যায়নি।",
                                    errorMessage = "অডিও প্লেব্যাক সমস্যা হয়েছে। আবার চেষ্টা করুন বা ডিভাইস ভয়েস নির্বাচন করুন।"
                                )
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            Log.w(TAG, "Android TTS utterance error (utteranceId=$utteranceId, errorCode=$errorCode)")
                            if (utteranceId == null) return
                            if (utteranceId.startsWith("ra_")) {
                                if (utteranceId != activeReadAlongUtteranceId) return
                                activeReadAlongUtteranceId = ""
                                val awaiter = activeUtteranceAwaiter
                                activeUtteranceAwaiter = null
                                awaiter?.invoke(false)
                                return
                            }
                            val prefix = activeDeviceUtterancePrefix
                            if (prefix.isEmpty() || !utteranceId.startsWith(prefix)) return
                            activeDeviceUtterancePrefix = ""
                            abandonAudioFocus()
                            _state.update {
                                it.copy(
                                    loading = false,
                                    speaking = false,
                                    paused = false,
                                    activeTag = "",
                                    statusNotice = "অডিও প্লেব্যাক থেমে গেছে (কোড $errorCode)।",
                                    errorMessage = "অডিও প্লেব্যাক সমস্যা হয়েছে (কোড $errorCode)। আবার চেষ্টা করুন বা অন্য ভয়েস নির্বাচন করুন।"
                                )
                            }
                        }
                    })

                    ttsInitialized = true
                    ttsInitDeferred.complete(true)
                    _state.update {
                        it.copy(
                            ready = true,
                            banglaVoiceAvailable = hasBangla,
                            availableDeviceVoiceCount = installedCount
                        )
                    }
                } else {
                    ttsInitialized = false
                    ttsInitDeferred.complete(false)
                }
            } else {
                Log.w(TAG, "Offline Android TTS unavailable (status=$status); Gemini AI voices remain active.")
                tts = null
                ttsInitialized = false
                ttsInitDeferred.complete(false)
            }
        }
    }

    private suspend fun awaitDeviceTtsReady(): TextToSpeech? {
        if (ttsInitialized) return tts
        val ready = withTimeoutOrNull(2_500L) { ttsInitDeferred.await() } ?: false
        return if (ready) tts else tts?.takeIf { ttsInitialized }
    }

    private fun requestAudioFocus(continuousAudiobook: Boolean = false): Boolean {
        val am = audioManager ?: return true
        val focusGain = if (continuousAudiobook) {
            AudioManager.AUDIOFOCUS_GAIN
        } else {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(focusGain)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    focusGain
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio focus request failed: ${e.message}")
            true
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to abandon audio focus: ${e.message}", e)
        }
    }

    fun configureVoice(voiceMode: String, voicePersona: String) {
        val cleanMode = if (voiceMode in setOf("human_ai", "cloud_natural", "device")) voiceMode else "human_ai"
        val personaObj = BANGLA_VOICE_PERSONAS.firstOrNull { it.id.equals(voicePersona, ignoreCase = true) }
            ?: BANGLA_VOICE_PERSONAS.first()
        val isByokActive = aiRepository?.isGeminiByokActiveForTts() == true
        val label = when (cleanMode) {
            "human_ai" -> resolveAiEngineBadgeLabel(personaObj.banglaName, "bn", preferLiteModel = false, usedByok = isByokActive)
            "cloud_natural" -> resolveAiEngineBadgeLabel(personaObj.banglaName, "bn", preferLiteModel = true, usedByok = isByokActive)
            else -> "Offline Voice"
        }
        _state.update {
            it.copy(
                voiceMode = cleanMode,
                voicePersona = personaObj.id,
                activeEngineLabel = label,
                statusNotice = null
            )
        }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.7f, 1.6f)
        tts?.setSpeechRate(clamped)
        applyMediaPlayerParams(speed = clamped, pitch = _state.value.speechPitch, volume = _state.value.volume)
        _state.update { it.copy(speechRate = clamped) }
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.75f, 1.35f)
        tts?.setPitch(clamped)
        applyMediaPlayerParams(speed = _state.value.speechRate, pitch = clamped, volume = _state.value.volume)
        _state.update { it.copy(speechPitch = clamped) }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0.2f, 1.0f)
        applyMediaPlayerParams(speed = _state.value.speechRate, pitch = _state.value.speechPitch, volume = clamped)
        _state.update { it.copy(volume = clamped) }
    }

    fun setAudioQuality(quality: String) {
        val clean = if (quality in setOf("studio", "lite")) quality else "studio"
        _state.update { it.copy(audioQuality = clean) }
    }

    fun setNarrationStyle(style: String) {
        val clean = if (style in setOf("storyteller", "calm", "dramatic", "study")) style else "storyteller"
        _state.update { it.copy(narrationStyle = clean, statusNotice = null) }
    }

    fun setBanglaAccent(accent: String) {
        val clean = if (accent in setOf("bn-BD", "bn-IN", "auto")) accent else "bn-BD"
        _state.update { it.copy(banglaAccent = clean, statusNotice = null) }
    }

    fun getDiskAudioCacheBytes(): Long {
        return runCatching {
            audioCacheDir.listFiles()?.sumOf { it.length() } ?: 0L
        }.onFailure { e ->
            Log.w(TAG, "Failed to measure TTS disk cache size: ${e.message}", e)
        }.getOrDefault(0L)
    }

    fun clearDiskAudioCache(): Long {
        memoryAudioCache.evictAll()
        var freed = 0L
        runCatching {
            audioCacheDir.listFiles()?.forEach { file ->
                val len = file.length()
                if (file.delete()) freed += len
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to clear TTS disk audio cache: ${e.message}", e)
        }
        return freed
    }

    private fun applyMediaPlayerParams(speed: Float, pitch: Float, volume: Float) {
        try {
            activeMediaPlayer?.let { mp ->
                val safeVol = volume.coerceIn(0.2f, 1.0f)
                mp.setVolume(safeVol, safeVol)
                if (mp.isPlaying) {
                    mp.playbackParams = PlaybackParams()
                        .setSpeed(speed.coerceIn(0.7f, 1.6f))
                        .setPitch(pitch.coerceIn(0.75f, 1.35f))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply MediaPlayer speed/pitch/volume params: ${e.message}", e)
        }
    }

    fun speakBangla(text: String, tag: String) {
        speakForLanguage(text = text, langTag = "bn", tag = tag)
    }

    fun speakEnglish(text: String, tag: String) {
        speakForLanguage(text = text, langTag = "en", tag = tag)
    }

    fun speakForLanguage(text: String, langTag: String, tag: String) {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return

        val canon = LanguageRegistry.canonicalize(langTag)
        val entry = LanguageRegistry.getEntry(canon)
        if (entry != null && !entry.ttsSupported) {
            _state.update {
                it.copy(
                    loading = false,
                    speaking = false,
                    activeTag = "",
                    statusNotice = "Text-to-Speech is not natively available for ${entry.englishName}."
                )
            }
            return
        }

        val current = _state.value
        if ((current.speaking || current.loading) && current.activeTag == tag) {
            stop()
            return
        }

        stop()
        clearError()
        requestAudioFocus()

        val effectiveLang = if (canon in setOf("auto", "mixed", "und")) "en" else canon
        val preferredMode = current.voiceMode
        val persona = current.voicePersona

        if (preferredMode == "device") {
            playbackJob = scope.launch {
                val locale = if (effectiveLang == "bn") banglaLocale else LanguageRegistry.toLocale(effectiveLang)
                _state.update {
                    it.copy(
                        loading = !ttsInitialized,
                        speaking = false,
                        activeTag = tag,
                        activeLanguage = effectiveLang,
                        activeEngineLabel = "Offline Voice",
                        statusNotice = null,
                        errorMessage = null
                    )
                }
                awaitDeviceTtsReady()
                if (isActive) {
                    speakViaDeviceTts(cleaned, tag, locale, effectiveLang)
                }
            }
            return
        }

        playbackJob = scope.launch {
            val personaObj = BANGLA_VOICE_PERSONAS.firstOrNull { it.id == persona } ?: BANGLA_VOICE_PERSONAS.first()
            val preferLite = preferredMode == "cloud_natural" || _state.value.audioQuality == "lite"
            _state.update {
                it.copy(
                    loading = true,
                    speaking = false,
                    activeTag = tag,
                    activeLanguage = effectiveLang,
                    activeEngineLabel = resolveAiEngineBadgeLabel(
                        personaBanglaName = personaObj.banglaName,
                        languageCode = effectiveLang,
                        preferLiteModel = preferLite
                    ),
                    statusNotice = null,
                    errorMessage = null
                )
            }

            // Tier 1: Gemini Flash TTS via Firebase AI Logic / BYOK
            if (aiRepository != null) {
                val aiPlayed = tryPlayHumanAiChunks(
                    text = cleaned,
                    languageCode = effectiveLang,
                    voicePersona = persona,
                    tag = tag,
                    personaBanglaName = personaObj.banglaName,
                    preferLiteModel = preferLite
                )
                if (aiPlayed) {
                    if (isActive) finishPlayback()
                    return@launch
                }
            }

            // Tier 2: Built-in Android TextToSpeech fallback (when offline or AI TTS unavailable)
            if (isActive) {
                awaitDeviceTtsReady()
                if (isActive) {
                    val locale = if (effectiveLang == "bn") banglaLocale else LanguageRegistry.toLocale(effectiveLang)
                    val reason = buildAiFallbackNotice(lastAiTtsFailureReason)
                    speakViaDeviceTts(
                        text = cleaned,
                        tag = tag,
                        locale = locale,
                        languageCode = effectiveLang,
                        fallbackReason = reason
                    )
                }
            }
        }
    }

    private suspend fun tryPlayHumanAiChunks(
        text: String,
        languageCode: String,
        voicePersona: String,
        tag: String,
        personaBanglaName: String,
        preferLiteModel: Boolean
    ): Boolean {
        val repo = aiRepository ?: return false
        val chunks = splitIntoSpeechChunks(text, maxLength = 420)
        if (chunks.isEmpty()) return false
        val qualityTag = if (preferLiteModel) "lite" else "studio"
        val styleTag = _state.value.narrationStyle
        val accentTag = _state.value.banglaAccent
        var nextChunkDeferred: Deferred<File?>? = null
        try {
            for ((index, chunk) in chunks.withIndex()) {
                val cacheKey = hashKey("gemini_tts_pro_v3|$qualityTag|$styleTag|$accentTag|$languageCode|$voicePersona|$chunk")
                val cachedFile = withContext(Dispatchers.IO) { findCachedAudioFile(cacheKey) }
                val cooldownMs = if (cachedFile == null) repo.getTtsCooldownRemainingMs(preferLiteModel) else 0L
                val audioFile = when {
                    cachedFile != null -> {
                        lastAiTtsFailureReason = null
                        cachedFile
                    }
                    nextChunkDeferred != null -> {
                        val prefetched = nextChunkDeferred
                        nextChunkDeferred = null
                        prefetched.await()
                    }
                    cooldownMs > 4_500L -> {
                        val secs = (cooldownMs + 999L) / 1_000L
                        lastAiTtsFailureReason = "AI voice cooling down (${secs}s) — auto-resuming shortly."
                        null
                    }
                    else -> {
                        getOrSynthesizeAiAudioFile(
                            repo = repo,
                            cacheKey = cacheKey,
                            chunk = chunk,
                            languageCode = languageCode,
                            voicePersona = voicePersona,
                            preferLiteModel = preferLiteModel,
                            narrationStyle = styleTag,
                            banglaAccent = accentTag
                        )
                    }
                }

                if (audioFile == null) {
                    if (index == 0) {
                        // First chunk failed: let Android TTS fallback handle the full utterance cleanly
                        return false
                    }
                    // Mid-utterance temporary failure: speak ONLY this chunk with device TTS and
                    // keep looping so subsequent chunks automatically resume Gemini AI after cooldown.
                    val locale = if (languageCode == "bn") banglaLocale else LanguageRegistry.toLocale(languageCode)
                    val notice = buildAiFallbackNotice(lastAiTtsFailureReason)
                    speakSingleSentenceDeviceTts(chunk, locale, languageCode, index, notice = notice)
                    continue
                }

                // Prefetch ONLY the single next chunk while this chunk plays, and only when not cooling down
                if (index + 1 < chunks.size && repo.getTtsCooldownRemainingMs(preferLiteModel) == 0L) {
                    val nextChunk = chunks[index + 1]
                    val nextKey = hashKey("gemini_tts_pro_v3|$qualityTag|$styleTag|$accentTag|$languageCode|$voicePersona|$nextChunk")
                    nextChunkDeferred = scope.async(Dispatchers.IO) {
                        getOrSynthesizeAiAudioFile(
                            repo = repo,
                            cacheKey = nextKey,
                            chunk = nextChunk,
                            languageCode = languageCode,
                            voicePersona = voicePersona,
                            preferLiteModel = preferLiteModel,
                            narrationStyle = styleTag,
                            banglaAccent = accentTag
                        )
                    }
                }

                _state.update {
                    it.copy(
                        loading = false,
                        speaking = true,
                        activeTag = tag,
                        activeEngineLabel = resolveAiEngineBadgeLabel(
                            personaBanglaName = personaBanglaName,
                            languageCode = languageCode,
                            preferLiteModel = preferLiteModel
                        ),
                        currentChunk = index + 1,
                        totalChunks = chunks.size,
                        statusNotice = null
                    )
                }

                val st = _state.value
                val playedOk = playAudioFile(audioFile, st.speechRate, st.speechPitch, st.volume)
                if (!playedOk) {
                    evictCachedAudio(cacheKey, audioFile)
                    val locale = if (languageCode == "bn") banglaLocale else LanguageRegistry.toLocale(languageCode)
                    speakSingleSentenceDeviceTts(chunk, locale, languageCode, index)
                }
            }
            return true
        } finally {
            nextChunkDeferred?.cancel()
        }
    }

    internal fun buildAiFallbackNotice(rawError: String?): String {
        val msg = rawError?.trim().orEmpty()
        if (msg.isBlank()) return "AI voice unavailable — using built-in device TTS."
        val lower = msg.lowercase()
        return when {
            lower.contains("cooling down") || lower.contains("auto-resum") ->
                "$msg (using device TTS meanwhile)"
            lower.contains("app check") || lower.contains("appcheck") || lower.contains("403") ->
                "AI voice blocked by App Check (Settings → Developer Mode → Copy Debug Token) — using built-in device TTS."
            lower.contains("per day") || lower.contains("daily") || lower.contains("rpd") ->
                "AI voice daily quota reached — using built-in device TTS."
            lower.contains("quota") || lower.contains("429") || lower.contains("resource_exhausted") || lower.contains("rate limit") ->
                "AI voice rate limit reached — cooling down and will auto-resume shortly."
            lower.contains("unable to resolve host") || lower.contains("network") || lower.contains("connect") ->
                "No internet connection — using built-in device TTS."
            else ->
                "AI voice unavailable (${msg.take(72)}) — using built-in device TTS."
        }
    }

    private fun hasCachedAudio(cacheKey: String): Boolean {
        if (memoryAudioCache.get(cacheKey) != null) return true
        return listOf("wav", "mp3", "ogg", "m4a").any { ext ->
            val f = File(audioCacheDir, "$cacheKey.$ext")
            f.exists() && f.length() > 64L
        }
    }

    private fun findCachedAudioFile(cacheKey: String): File? {
        val cachedDiskFile = listOf("wav", "mp3", "ogg", "m4a")
            .map { ext -> File(audioCacheDir, "$cacheKey.$ext") }
            .firstOrNull { it.exists() && it.length() > 64L }
        if (cachedDiskFile != null) {
            return cachedDiskFile
        }
        memoryAudioCache.get(cacheKey)?.let { (ext, cachedBytes) ->
            return runCatching {
                val restored = File(audioCacheDir, "$cacheKey.$ext")
                restored.writeBytes(cachedBytes)
                restored
            }.onFailure { e ->
                Log.w(TAG, "Failed to restore cached TTS audio to disk ($cacheKey): ${e.message}", e)
            }.getOrNull()
        }
        return null
    }

    private suspend fun getOrSynthesizeAiAudioFile(
        repo: BoiPokaAiRepository,
        cacheKey: String,
        chunk: String,
        languageCode: String,
        voicePersona: String,
        preferLiteModel: Boolean,
        narrationStyle: String = _state.value.narrationStyle,
        banglaAccent: String = _state.value.banglaAccent
    ): File? = withContext(Dispatchers.IO) {
        findCachedAudioFile(cacheKey)?.let { cached ->
            lastAiTtsFailureReason = null
            lastAiTtsUsedByok = repo.isGeminiByokActiveForTts()
            return@withContext cached
        }

        val synthResult = repo.synthesizeHumanSpeech(
            text = chunk,
            languageCode = languageCode,
            voicePersona = voicePersona,
            preferLiteModel = preferLiteModel,
            narrationStyle = narrationStyle,
            banglaAccent = banglaAccent
        )
        val audio = synthResult.getOrElse { err ->
            lastAiTtsFailureReason = err.message ?: err.javaClass.simpleName
            return@withContext null
        }
        lastAiTtsFailureReason = null
        lastAiTtsUsedByok = audio.usedByok
        val playableBytes = preparePlayableAudioBytes(audio.bytes, audio.mimeType)
        if (playableBytes.size <= 44) {
            lastAiTtsFailureReason = "Empty audio buffer returned"
            return@withContext null
        }

        val ext = extensionForMime(audio.mimeType)
        val outFile = File(audioCacheDir, "$cacheKey.$ext")
        outFile.writeBytes(playableBytes)
        if (playableBytes.size <= 1_500_000) {
            memoryAudioCache.put(cacheKey, ext to playableBytes)
        }
        trimDiskCacheIfNeeded()
        outFile
    }

    private fun evictCachedAudio(cacheKey: String, file: File) {
        memoryAudioCache.remove(cacheKey)
        runCatching {
            if (file.exists()) file.delete()
        }.onFailure { e ->
            Log.w(TAG, "Failed to delete corrupt cached TTS audio file ${file.name}: ${e.message}", e)
        }
    }

    private suspend fun playAudioFile(
        file: File,
        speed: Float,
        pitch: Float,
        volume: Float
    ): Boolean {
        if (!file.exists() || file.length() <= 44L) {
            Log.w(TAG, "Skipping missing/corrupt TTS audio file: ${file.name} (${file.length()} bytes)")
            return false
        }
        return suspendCancellableCoroutine { cont ->
            val resumed = AtomicBoolean(false)
            fun finish(ok: Boolean) {
                if (resumed.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(ok)
                }
            }

            val player = MediaPlayer()
            activeMediaPlayer = player
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                player.setDataSource(file.absolutePath)
                val safeVol = volume.coerceIn(0.2f, 1.0f)
                player.setVolume(safeVol, safeVol)
                player.setOnPreparedListener { mp ->
                    if (resumed.get() || !cont.isActive) {
                        releaseMediaPlayer(mp)
                        return@setOnPreparedListener
                    }
                    val needsParams = kotlin.math.abs(speed - 1.0f) > 0.02f ||
                        kotlin.math.abs(pitch - 1.0f) > 0.02f
                    if (needsParams) {
                        try {
                            mp.playbackParams = PlaybackParams()
                                .setSpeed(speed.coerceIn(0.7f, 1.6f))
                                .setPitch(pitch.coerceIn(0.75f, 1.35f))
                        } catch (e: Exception) {
                            Log.w(TAG, "PlaybackParams unsupported on this device; playing at default speed: ${e.message}", e)
                        }
                    }
                    try {
                        if (!mp.isPlaying) mp.start()
                    } catch (e: Exception) {
                        Log.w(TAG, "MediaPlayer.start() failed: ${e.message}", e)
                        releaseMediaPlayer(mp)
                        finish(false)
                    }
                }
                player.setOnCompletionListener { mp ->
                    releaseMediaPlayer(mp)
                    finish(true)
                }
                player.setOnErrorListener { mp, what, extra ->
                    Log.w(TAG, "MediaPlayer error what=$what extra=$extra; falling back to device TTS.")
                    releaseMediaPlayer(mp)
                    finish(false)
                    true
                }
                cont.invokeOnCancellation {
                    resumed.set(true)
                    releaseMediaPlayer(player)
                }
                player.prepareAsync()
            } catch (e: Exception) {
                Log.w(TAG, "MediaPlayer setup failed: ${e.message}; falling back to device TTS.", e)
                releaseMediaPlayer(player)
                finish(false)
            }
        }
    }

    private fun releaseMediaPlayer(mp: MediaPlayer?) {
        if (mp == null) return
        if (activeMediaPlayer === mp) activeMediaPlayer = null
        try {
            if (mp.isPlaying) mp.stop()
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer.stop() failed during release: ${e.message}", e)
        }
        try {
            mp.reset()
            mp.release()
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer reset/release failed: ${e.message}", e)
        }
    }

    private fun speakViaDeviceTts(
        text: String,
        tag: String,
        locale: Locale,
        languageCode: String,
        fallbackReason: String? = null
    ) {
        val engine = tts
        if (engine == null) {
            abandonAudioFocus()
            _state.update {
                it.copy(
                    loading = false,
                    speaking = false,
                    activeTag = "",
                    statusNotice = "অফলাইন অডিও ইঞ্জিন পাওয়া যায়নি।",
                    errorMessage = "এই ডিভাইসে অফলাইন Text-to-Speech ইঞ্জিন পাওয়া যায়নি।"
                )
            }
            return
        }

        activeDeviceUtterancePrefix = ""
        activeReadAlongUtteranceId = ""
        engine.stop()
        val langResult = engine.setLanguage(locale)

        selectBestDeviceVoice(engine, languageCode, locale)?.let { bestVoice ->
            try {
                engine.voice = bestVoice
            } catch (e: Exception) {
                Log.w(TAG, "Failed to assign preferred device TTS voice ${bestVoice.name}: ${e.message}", e)
            }
        }

        val notice = when {
            langResult < TextToSpeech.LANG_AVAILABLE -> {
                val langName = LanguageRegistry.displayName(languageCode)
                "$langName offline voice not installed — playing best available voice."
            }
            !fallbackReason.isNullOrBlank() -> fallbackReason
            else -> null
        }

        val userPitch = _state.value.speechPitch
        val naturalPitch = if (languageCode == "bn") (userPitch * 0.97f).coerceIn(0.75f, 1.35f) else userPitch
        val naturalRate = if (languageCode == "bn") {
            (_state.value.speechRate * 0.94f).coerceIn(0.65f, 1.6f)
        } else {
            _state.value.speechRate
        }
        engine.setPitch(naturalPitch)
        engine.setSpeechRate(naturalRate)

        val ttsBundle = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, _state.value.volume.coerceIn(0.2f, 1.0f))
        }

        val chunks = splitIntoSpeechChunks(text)
        val prefix = "dev_${deviceUtteranceGen.incrementAndGet()}_"
        activeDeviceUtterancePrefix = prefix
        _state.update {
            it.copy(
                loading = false,
                speaking = true,
                activeTag = tag,
                activeLanguage = languageCode,
                activeEngineLabel = "Offline Voice",
                currentChunk = 1,
                totalChunks = chunks.size,
                statusNotice = notice,
                errorMessage = null
            )
        }

        var failed = false
        for ((index, chunk) in chunks.withIndex()) {
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = "${prefix}chunk_${index + 1}"
            val result = engine.speak(chunk, queueMode, ttsBundle, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                Log.w(TAG, "Android TTS engine.speak returned error ($result) for utteranceId=$utteranceId")
                failed = true
                break
            }
        }
        if (failed) {
            activeDeviceUtterancePrefix = ""
            abandonAudioFocus()
            _state.update {
                it.copy(
                    loading = false,
                    speaking = false,
                    activeTag = "",
                    statusNotice = "অফলাইন ভয়েস চালু করা যায়নি।",
                    errorMessage = "অফলাইন অডিও প্লেব্যাক চালু করা যায়নি। ডিভাইসের Text-to-Speech সেটিংস চেক করুন।"
                )
            }
        }
    }

    private fun selectBestDeviceVoice(
        engine: TextToSpeech,
        languageCode: String,
        preferredLocale: Locale? = null
    ): Voice? {
        return try {
            val allVoices = engine.voices ?: return null
            val targetBase = languageCode.substringBefore('-').lowercase()
            val preferredCountry = preferredLocale?.country?.takeIf { it.isNotBlank() }
                ?: languageCode.substringAfter('-', "").takeIf { it.isNotBlank() }
            val matching = allVoices.filter { v ->
                v.locale.language.equals(targetBase, ignoreCase = true) &&
                    !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }
            if (matching.isEmpty()) return null

            // Prefer local offline voices whenever at least one is installed so English TTS never
            // picks an en-*-network voice that stalls or fails with ERROR_NETWORK / ERROR_NETWORK_TIMEOUT.
            val offlineVoices = matching.filter { v ->
                !v.isNetworkConnectionRequired && !v.name.contains("network", ignoreCase = true)
            }
            val pool = offlineVoices.ifEmpty { matching }
            pool.maxByOrNull { v ->
                scoreDeviceVoice(
                    name = v.name,
                    localeLanguage = v.locale.language,
                    localeCountry = v.locale.country,
                    quality = v.quality,
                    requiresNetwork = v.isNetworkConnectionRequired,
                    targetLanguageCode = languageCode,
                    preferredCountry = preferredCountry
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to select best offline device TTS voice ($languageCode): ${e.message}", e)
            null
        }
    }

    /**
     * Sentence-synchronized Read-Along Audiobook playback across Gemini Flash TTS
     * (gemini-3.1-flash-tts-preview) and Android built-in offline TTS fallback.
     */
    fun startReadAlong(
        sentences: List<String>,
        startIndex: Int = 0,
        langTag: String,
        tag: String,
        onSentenceChanged: (Int) -> Unit = {},
        onAllSentencesCompleted: () -> Unit = {}
    ) {
        val cleaned = sentences.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return

        val canon = LanguageRegistry.canonicalize(langTag)
        val effectiveLang = if (canon in setOf("auto", "mixed", "und")) "en" else canon

        stopInternal(clearReadAlongSession = false)
        requestAudioFocus(continuousAudiobook = true)

        readAlongSentences.clear()
        readAlongSentences.addAll(cleaned)
        readAlongStreamComplete = true
        readAlongSentenceSignal = null
        readAlongLangTag = effectiveLang
        readAlongTag = tag
        readAlongCurrentIndex = startIndex.coerceIn(0, cleaned.lastIndex)
        readAlongOnSentenceChanged = onSentenceChanged
        readAlongOnCompleted = onAllSentencesCompleted

        launchReadAlongFrom(readAlongCurrentIndex)
    }

    /**
     * Starts a live streaming Read-Along session as soon as the FIRST translated Bangla sentence
     * arrives from Gemini, while remaining sentences stream in via [appendLiveReadAlongSentence]
     * and prefetch audio in parallel for near-instant audiobook start.
     */
    fun startLiveReadAlong(
        firstSentence: String,
        langTag: String,
        tag: String,
        onSentenceChanged: (Int) -> Unit = {},
        onAllSentencesCompleted: () -> Unit = {}
    ) {
        val cleanedFirst = firstSentence.trim()
        if (cleanedFirst.isBlank()) return

        val canon = LanguageRegistry.canonicalize(langTag)
        val effectiveLang = if (canon in setOf("auto", "mixed", "und")) "en" else canon

        stopInternal(clearReadAlongSession = false)
        requestAudioFocus(continuousAudiobook = true)

        readAlongSentences.clear()
        readAlongSentences.add(cleanedFirst)
        readAlongStreamComplete = false
        readAlongSentenceSignal = null
        readAlongLangTag = effectiveLang
        readAlongTag = tag
        readAlongCurrentIndex = 0
        readAlongOnSentenceChanged = onSentenceChanged
        readAlongOnCompleted = onAllSentencesCompleted

        launchReadAlongFrom(0)
    }

    fun appendLiveReadAlongSentence(sentence: String) {
        val cleaned = sentence.trim()
        if (cleaned.isBlank()) return
        if (!_state.value.readAlongActive && playbackJob == null) return
        readAlongSentences.add(cleaned)
        val newTotal = readAlongSentences.size
        _state.update {
            it.copy(
                totalSentences = newTotal,
                totalChunks = newTotal
            )
        }
        readAlongSentenceSignal?.complete(Unit)
        readAlongSentenceSignal = null
    }

    fun markLiveReadAlongComplete() {
        readAlongStreamComplete = true
        readAlongSentenceSignal?.complete(Unit)
        readAlongSentenceSignal = null
    }

    fun pauseReadAlong() {
        val cur = _state.value
        if (!cur.readAlongActive || cur.paused) return
        playbackJob?.cancel()
        playbackJob = null
        activeUtteranceAwaiter = null
        activeDeviceUtterancePrefix = ""
        activeReadAlongUtteranceId = ""
        releaseMediaPlayer(activeMediaPlayer)
        tts?.stop()
        abandonAudioFocus()
        _state.update {
            it.copy(
                loading = false,
                speaking = false,
                paused = true
            )
        }
    }

    fun resumeReadAlong() {
        val cur = _state.value
        if (!cur.readAlongActive || !cur.paused || readAlongSentences.isEmpty()) return
        requestAudioFocus(continuousAudiobook = true)
        launchReadAlongFrom(readAlongCurrentIndex.coerceIn(0, readAlongSentences.lastIndex))
    }

    fun skipReadAlongSentence(delta: Int) {
        if (readAlongSentences.isEmpty()) return
        val nextIndex = (readAlongCurrentIndex + delta).coerceIn(0, readAlongSentences.lastIndex)
        seekReadAlongSentence(nextIndex)
    }

    fun seekReadAlongSentence(targetIndex: Int) {
        if (readAlongSentences.isEmpty()) return
        val safeIndex = targetIndex.coerceIn(0, readAlongSentences.lastIndex)
        readAlongCurrentIndex = safeIndex
        if (_state.value.paused) {
            readAlongOnSentenceChanged(safeIndex)
            _state.update {
                it.copy(
                    activeSentenceIndex = safeIndex,
                    totalSentences = readAlongSentences.size,
                    activeSentenceText = readAlongSentences[safeIndex],
                    currentChunk = safeIndex + 1,
                    totalChunks = readAlongSentences.size
                )
            }
        } else {
            launchReadAlongFrom(safeIndex)
        }
    }

    private fun launchReadAlongFrom(startIndex: Int) {
        playbackJob?.cancel()
        activeUtteranceAwaiter = null
        releaseMediaPlayer(activeMediaPlayer)
        tts?.stop()

        clearError()
        if (readAlongSentences.isEmpty()) {
            finishPlayback()
            return
        }
        val effectiveLang = readAlongLangTag
        val tag = readAlongTag
        val preferredMode = _state.value.voiceMode
        val persona = _state.value.voicePersona
        val personaObj = BANGLA_VOICE_PERSONAS.firstOrNull { it.id == persona } ?: BANGLA_VOICE_PERSONAS.first()
        val preferLite = preferredMode == "cloud_natural" || _state.value.audioQuality == "lite"
        val qualityTag = if (preferLite) "lite" else "studio"
        val styleTag = _state.value.narrationStyle
        val accentTag = _state.value.banglaAccent

        playbackJob = scope.launch {
            val prefetchedAudio = mutableMapOf<Int, Deferred<File?>>()

            fun sentenceCacheKey(sentence: String): String =
                hashKey("gemini_tts_pro_v3|$qualityTag|$styleTag|$accentTag|$effectiveLang|$persona|$sentence")

            fun ensurePrefetched(sentenceIdx: Int, allowDuringCooldown: Boolean = false) {
                val repo = aiRepository ?: return
                if (preferredMode == "device") return
                if (sentenceIdx !in readAlongSentences.indices) return
                if (prefetchedAudio.containsKey(sentenceIdx)) return
                val text = readAlongSentences[sentenceIdx]
                if (text.length > 420) return
                val cacheKey = sentenceCacheKey(text)
                // Always allow instant cache hits, but avoid hammering network prefetch during active cooldown
                val hasCached = hasCachedAudio(cacheKey)
                if (!hasCached && !allowDuringCooldown && repo.getTtsCooldownRemainingMs(preferLite) > 4_500L) {
                    return
                }
                prefetchedAudio[sentenceIdx] = scope.async(Dispatchers.IO) {
                    getOrSynthesizeAiAudioFile(
                        repo = repo,
                        cacheKey = cacheKey,
                        chunk = text,
                        languageCode = effectiveLang,
                        voicePersona = persona,
                        preferLiteModel = preferLite,
                        narrationStyle = styleTag,
                        banglaAccent = accentTag
                    )
                }
            }

            try {
                var idx = startIndex.coerceIn(0, readAlongSentences.lastIndex)
                while (isActive) {
                    if (idx >= readAlongSentences.size) {
                        if (readAlongStreamComplete) break
                        // Wait cleanly for the next streamed Bangla sentence to arrive
                        val signal = CompletableDeferred<Unit>()
                        readAlongSentenceSignal = signal
                        _state.update { it.copy(loading = true, speaking = false) }
                        signal.await()
                        continue
                    }

                    val sentence = readAlongSentences[idx]
                    val totalNow = readAlongSentences.size
                    readAlongCurrentIndex = idx
                    readAlongOnSentenceChanged(idx)

                    // Release stale completed/skipped prefetch references during long chapters
                    val staleKeys = prefetchedAudio.keys.filter { it < idx }
                    for (sk in staleKeys) {
                        prefetchedAudio.remove(sk)?.cancel()
                    }

                    val repo = aiRepository
                    val cacheKey = sentenceCacheKey(sentence)
                    val cachedNow = if (preferredMode != "device" && sentence.length <= 420) {
                        withContext(Dispatchers.IO) { findCachedAudioFile(cacheKey) }
                    } else null
                    val cooldownRemainingMs = if (preferredMode != "device" && repo != null && cachedNow == null) {
                        repo.getTtsCooldownRemainingMs(preferLite)
                    } else 0L
                    val skipNetworkForCooldown = cooldownRemainingMs > 4_500L

                    // Synthesize ONLY the current sentence first (no 3-way parallel burst!).
                    // 1-sentence lookahead (idx + 1) starts AFTER idx is ready and begins speaking.
                    if (skipNetworkForCooldown) {
                        prefetchedAudio.remove(idx)?.cancel()
                    } else if (preferredMode != "device" && repo != null && cachedNow == null) {
                        ensurePrefetched(idx, allowDuringCooldown = true)
                    }

                    val alreadyReady = cachedNow != null || prefetchedAudio[idx]?.isCompleted == true
                    val cooldownSecs = ((cooldownRemainingMs.coerceAtLeast(1_000L)) + 999L) / 1_000L
                    _state.update {
                        it.copy(
                            loading = preferredMode != "device" && !alreadyReady && !skipNetworkForCooldown,
                            speaking = preferredMode == "device" || alreadyReady || skipNetworkForCooldown,
                            paused = false,
                            readAlongActive = true,
                            activeTag = tag,
                            activeLanguage = effectiveLang,
                            activeEngineLabel = when {
                                preferredMode == "device" || skipNetworkForCooldown -> "Offline Voice"
                                else -> resolveAiEngineBadgeLabel(
                                    personaBanglaName = personaObj.banglaName,
                                    languageCode = effectiveLang,
                                    preferLiteModel = preferLite
                                )
                            },
                            currentChunk = idx + 1,
                            totalChunks = totalNow,
                            activeSentenceIndex = idx,
                            totalSentences = totalNow,
                            activeSentenceText = sentence,
                            statusNotice = if (skipNetworkForCooldown) {
                                "AI voice cooling down (${cooldownSecs}s) — auto-resuming shortly."
                            } else {
                                null
                            }
                        )
                    }

                    var played = false
                    var fallbackNotice: String? = if (skipNetworkForCooldown) {
                        "AI voice cooling down (${cooldownSecs}s) — auto-resuming shortly."
                    } else {
                        null
                    }

                    if (preferredMode != "device" && repo != null && !skipNetworkForCooldown) {
                        val audioFile = if (cachedNow != null) {
                            prefetchedAudio.remove(idx)?.cancel()
                            lastAiTtsFailureReason = null
                            cachedNow
                        } else {
                            val prefetchedDeferred = prefetchedAudio.remove(idx)
                            if (prefetchedDeferred != null) {
                                prefetchedDeferred.await()
                            } else {
                                null
                            }
                        }

                        if (audioFile != null && isActive) {
                            // Start gapless lookahead prefetch (2 sentences ahead with >= 2 Gemini keys)
                            if (repo.getTtsCooldownRemainingMs(preferLite) == 0L) {
                                ensurePrefetched(idx + 1)
                                if (repo.activeTtsKeyCount() >= 2) {
                                    ensurePrefetched(idx + 2)
                                }
                            }
                            _state.update {
                                it.copy(
                                    loading = false,
                                    speaking = true,
                                    activeEngineLabel = resolveAiEngineBadgeLabel(
                                        personaBanglaName = personaObj.banglaName,
                                        languageCode = effectiveLang,
                                        preferLiteModel = preferLite
                                    ),
                                    statusNotice = null
                                )
                            }
                            val st = _state.value
                            played = playAudioFile(audioFile, st.speechRate, st.speechPitch, st.volume)
                            if (!played) {
                                evictCachedAudio(cacheKey, audioFile)
                            }
                        } else if (sentence.length > 420 && isActive) {
                            played = tryPlaySingleSentenceHumanAi(
                                sentence = sentence,
                                languageCode = effectiveLang,
                                voicePersona = persona,
                                personaBanglaName = personaObj.banglaName,
                                preferLiteModel = preferLite
                            )
                            if (played && repo.getTtsCooldownRemainingMs(preferLite) == 0L) {
                                ensurePrefetched(idx + 1)
                                if (repo.activeTtsKeyCount() >= 2) {
                                    ensurePrefetched(idx + 2)
                                }
                            }
                        } else if (isActive) {
                            fallbackNotice = buildAiFallbackNotice(lastAiTtsFailureReason)
                        }
                    }

                    if (!played && isActive) {
                        val locale = if (effectiveLang == "bn") banglaLocale else LanguageRegistry.toLocale(effectiveLang)
                        val deviceOk = speakSingleSentenceDeviceTts(
                            sentence = sentence,
                            locale = locale,
                            languageCode = effectiveLang,
                            sentenceIndex = idx,
                            notice = if (preferredMode == "device") null else fallbackNotice
                        )
                        if (!deviceOk && isActive) {
                            _state.update {
                                it.copy(
                                    loading = false,
                                    speaking = false,
                                    errorMessage = "অডিও প্লেব্যাক চালু করা যায়নি। ডিভাইসের Text-to-Speech সেটিংস চেক করুন।"
                                )
                            }
                            break
                        }
                    }
                    idx += 1
                }

                if (isActive && _state.value.errorMessage == null) {
                    val callback = readAlongOnCompleted
                    finishPlayback()
                    callback()
                }
            } finally {
                prefetchedAudio.values.forEach { it.cancel() }
                prefetchedAudio.clear()
                readAlongSentenceSignal?.cancel()
                readAlongSentenceSignal = null
            }
        }
    }

    private suspend fun tryPlaySingleSentenceHumanAi(
        sentence: String,
        languageCode: String,
        voicePersona: String,
        personaBanglaName: String,
        preferLiteModel: Boolean
    ): Boolean {
        val repo = aiRepository ?: return false
        val subChunks = splitIntoSpeechChunks(sentence, maxLength = 420)
        if (subChunks.isEmpty()) return false
        val qualityTag = if (preferLiteModel) "lite" else "studio"
        val styleTag = _state.value.narrationStyle
        val accentTag = _state.value.banglaAccent
        for (chunk in subChunks) {
            val cacheKey = hashKey("gemini_tts_pro_v3|$qualityTag|$styleTag|$accentTag|$languageCode|$voicePersona|$chunk")
            val audioFile = getOrSynthesizeAiAudioFile(
                repo = repo,
                cacheKey = cacheKey,
                chunk = chunk,
                languageCode = languageCode,
                voicePersona = voicePersona,
                preferLiteModel = preferLiteModel,
                narrationStyle = styleTag,
                banglaAccent = accentTag
            ) ?: return false
            _state.update {
                it.copy(
                    loading = false,
                    speaking = true,
                    activeEngineLabel = resolveAiEngineBadgeLabel(
                        personaBanglaName = personaBanglaName,
                        languageCode = languageCode,
                        preferLiteModel = preferLiteModel
                    )
                )
            }
            val st = _state.value
            val ok = playAudioFile(audioFile, st.speechRate, st.speechPitch, st.volume)
            if (!ok) {
                evictCachedAudio(cacheKey, audioFile)
                return false
            }
        }
        return true
    }

    private suspend fun speakSingleSentenceDeviceTts(
        sentence: String,
        locale: Locale,
        languageCode: String,
        sentenceIndex: Int,
        notice: String? = null
    ): Boolean {
        val engine = awaitDeviceTtsReady() ?: return false
        activeDeviceUtterancePrefix = ""
        activeReadAlongUtteranceId = ""
        engine.stop()
        engine.setLanguage(locale)
        selectBestDeviceVoice(engine, languageCode, locale)?.let { bestVoice ->
            try {
                engine.voice = bestVoice
            } catch (e: Exception) {
                Log.w(TAG, "Failed to assign read-along device TTS voice ${bestVoice.name}: ${e.message}", e)
            }
        }
        val userPitch = _state.value.speechPitch
        val naturalPitch = if (languageCode == "bn") (userPitch * 0.97f).coerceIn(0.75f, 1.35f) else userPitch
        val naturalRate = if (languageCode == "bn") {
            (_state.value.speechRate * 0.94f).coerceIn(0.65f, 1.6f)
        } else {
            _state.value.speechRate
        }
        engine.setPitch(naturalPitch)
        engine.setSpeechRate(naturalRate)

        val ttsBundle = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, _state.value.volume.coerceIn(0.2f, 1.0f))
        }

        _state.update {
            it.copy(
                loading = false,
                speaking = true,
                activeEngineLabel = "Offline Voice",
                statusNotice = notice ?: it.statusNotice,
                errorMessage = null
            )
        }

        return suspendCancellableCoroutine { cont ->
            val utteranceId = "ra_${System.nanoTime()}_$sentenceIndex"
            activeReadAlongUtteranceId = utteranceId
            activeUtteranceAwaiter = { ok ->
                if (cont.isActive) cont.resume(ok)
            }
            cont.invokeOnCancellation {
                if (activeReadAlongUtteranceId == utteranceId) {
                    activeReadAlongUtteranceId = ""
                    activeUtteranceAwaiter = null
                }
                try {
                    engine.stop()
                } catch (e: Exception) {
                    Log.w(TAG, "Device TTS stop failed on read-along cancellation: ${e.message}", e)
                }
            }
            val result = engine.speak(sentence, TextToSpeech.QUEUE_FLUSH, ttsBundle, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                if (activeReadAlongUtteranceId == utteranceId) {
                    activeReadAlongUtteranceId = ""
                    activeUtteranceAwaiter = null
                }
                _state.update {
                    it.copy(errorMessage = "অফলাইন ভয়েস চালু করা যায়নি।")
                }
                if (cont.isActive) cont.resume(false)
            }
        }
    }

    private fun finishPlayback() {
        abandonAudioFocus()
        _state.update {
            it.copy(
                loading = false,
                speaking = false,
                paused = false,
                readAlongActive = false,
                activeTag = "",
                currentChunk = 0,
                totalChunks = 0,
                activeSentenceIndex = -1,
                totalSentences = 0,
                activeSentenceText = ""
            )
        }
    }

    private fun stopInternal(clearReadAlongSession: Boolean) {
        playbackJob?.cancel()
        playbackJob = null
        readAlongSentenceSignal?.cancel()
        readAlongSentenceSignal = null
        activeUtteranceAwaiter = null
        activeDeviceUtterancePrefix = ""
        activeReadAlongUtteranceId = ""
        releaseMediaPlayer(activeMediaPlayer)
        tts?.stop()
        if (clearReadAlongSession) {
            readAlongSentences.clear()
            readAlongStreamComplete = true
            readAlongCurrentIndex = 0
        }
        finishPlayback()
    }

    fun stop() {
        stopInternal(clearReadAlongSession = true)
    }

    fun shutdown() {
        stop()
        scope.cancel()
        tts?.shutdown()
        tts = null
    }

    private fun trimDiskCacheIfNeeded() {
        try {
            val files = audioCacheDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
            var totalBytes = 0L
            val maxFiles = 200
            val maxTotalBytes = 35L * 1024L * 1024L
            files.forEachIndexed { index, file ->
                totalBytes += file.length()
                if (index >= maxFiles || totalBytes > maxTotalBytes) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to trim disk TTS audio cache: ${e.message}", e)
        }
    }

    /**
     * Releases the 4 MB in-memory audio buffer cache under system memory pressure
     * without affecting active playback or the persistent disk audio cache.
     */
    fun trimMemoryCache() {
        memoryAudioCache.evictAll()
    }

    companion object {
        internal fun scoreDeviceVoice(
            name: String,
            localeLanguage: String,
            localeCountry: String,
            quality: Int,
            requiresNetwork: Boolean,
            targetLanguageCode: String,
            preferredCountry: String? = null
        ): Int {
            val targetBase = targetLanguageCode.substringBefore('-').lowercase()
            val country = localeCountry.uppercase()
            val lowerName = name.lowercase()
            val isNetwork = requiresNetwork || lowerName.contains("network")

            var score = quality
            if (isNetwork) {
                score -= 500
            } else {
                if (lowerName.contains("local") && quality >= Voice.QUALITY_HIGH) {
                    score += 120
                } else if (lowerName.contains("local")) {
                    score += 60
                }
                if (lowerName.contains("neural")) {
                    score += 80
                }
            }

            if (!preferredCountry.isNullOrBlank() && country.equals(preferredCountry, ignoreCase = true)) {
                score += 140
            }
            if (targetBase == "bn") {
                if (country == "BD") score += 120
                if (country == "IN") score += 90
            } else if (targetBase == "en") {
                when (country) {
                    "US" -> score += 120
                    "GB" -> score += 100
                    "AU" -> score += 60
                    "IN" -> score += 50
                }
            }
            return score
        }

        internal fun parseSampleRateFromMime(mimeType: String): Int {
            val match = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE).find(mimeType)
            return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(8000, 48000) ?: 24000
        }

        internal fun extensionForMime(mimeType: String): String {
            val lower = mimeType.lowercase()
            return when {
                lower.contains("mpeg") || lower.contains("mp3") -> "mp3"
                lower.contains("ogg") || lower.contains("opus") -> "ogg"
                lower.contains("mp4") || lower.contains("aac") -> "m4a"
                else -> "wav"
            }
        }

        internal fun preparePlayableAudioBytes(rawBytes: ByteArray, mimeType: String): ByteArray {
            val lower = mimeType.lowercase()
            val alreadyContainer = (rawBytes.size >= 4 &&
                rawBytes[0] == 'R'.code.toByte() &&
                rawBytes[1] == 'I'.code.toByte() &&
                rawBytes[2] == 'F'.code.toByte() &&
                rawBytes[3] == 'F'.code.toByte()) ||
                lower.contains("mpeg") || lower.contains("mp3") ||
                lower.contains("ogg") || lower.contains("wav") || lower.contains("mp4")

            if (alreadyContainer) return rawBytes

            val sampleRate = parseSampleRateFromMime(mimeType)
            val masteredPcm = masterAudiobookPcm(rawBytes, sampleRate = sampleRate)
            return wrapPcmAsWav(masteredPcm, sampleRate = sampleRate, channels = 1, bitsPerSample = 16)
        }

        /**
         * Studio audiobook DSP mastering for raw 16-bit little-endian mono PCM:
         *  1. Gentle RMS loudness leveling with soft-knee peak limiting (consistent, warm volume)
         *  2. Smooth 12ms cosine fade-in & 20ms cosine fade-out (eliminates clicks/pops between sentences)
         *  3. Natural 110ms silent breath tail for relaxed human-paced sentence transitions
         */
        internal fun masterAudiobookPcm(
            pcmData: ByteArray,
            sampleRate: Int = 24000,
            tailPauseMs: Int = 110
        ): ByteArray {
            val sampleCount = pcmData.size / 2
            if (sampleCount < 64) return pcmData

            val samples = FloatArray(sampleCount)
            var sumSq = 0.0
            for (i in 0 until sampleCount) {
                val lo = pcmData[i * 2].toInt() and 0xFF
                val hi = pcmData[i * 2 + 1].toInt()
                val s = ((hi shl 8) or lo).toShort() / 32768f
                samples[i] = s
                sumSq += (s * s).toDouble()
            }

            val rms = kotlin.math.sqrt(sumSq / sampleCount).toFloat()
            val targetRms = 0.16f // Warm broadcast audiobook loudness (~ -16 dBFS)
            val gain = if (rms > 0.008f) {
                (targetRms / rms).coerceIn(0.65f, 2.2f)
            } else {
                1.0f
            }

            val fadeInSamples = ((sampleRate * 12) / 1000).coerceAtMost(sampleCount / 4)
            val fadeOutSamples = ((sampleRate * 20) / 1000).coerceAtMost(sampleCount / 4)
            val tailSamples = ((sampleRate * tailPauseMs.coerceIn(0, 400)) / 1000)

            val out = ByteArray((sampleCount + tailSamples) * 2)
            for (i in 0 until sampleCount) {
                var v = samples[i] * gain
                // Smooth soft-knee peak limiter above 0.85 to preserve natural warmth without harsh clipping
                val absV = kotlin.math.abs(v)
                if (absV > 0.85f) {
                    val sign = if (v >= 0f) 1f else -1f
                    v = sign * (0.85f + 0.12f * kotlin.math.tanh(((absV - 0.85f) / 0.12f).toDouble()).toFloat())
                }
                if (i < fadeInSamples && fadeInSamples > 0) {
                    val env = 0.5f * (1f - kotlin.math.cos(Math.PI * i / fadeInSamples).toFloat())
                    v *= env
                }
                val fromEnd = sampleCount - 1 - i
                if (fromEnd < fadeOutSamples && fadeOutSamples > 0) {
                    val env = 0.5f * (1f - kotlin.math.cos(Math.PI * fromEnd / fadeOutSamples).toFloat())
                    v *= env
                }
                val pcm16 = (v.coerceIn(-0.98f, 0.98f) * 32767f).toInt()
                out[i * 2] = (pcm16 and 0xFF).toByte()
                out[i * 2 + 1] = ((pcm16 shr 8) and 0xFF).toByte()
            }
            // Remaining tailSamples stay 0 (clean silence breath pause)
            return out
        }

        /**
         * Wraps raw little-endian 16-bit PCM bytes (standard Gemini TTS output: audio/L16;rate=24000)
         * into a standard 44-byte RIFF/WAVE container playable natively with speed & pitch control in MediaPlayer.
         */
        internal fun wrapPcmAsWav(
            pcmData: ByteArray,
            sampleRate: Int = 24000,
            channels: Int = 1,
            bitsPerSample: Int = 16
        ): ByteArray {
            val byteRate = sampleRate * channels * (bitsPerSample / 8)
            val blockAlign = channels * (bitsPerSample / 8)
            val dataSize = pcmData.size
            val chunkSize = 36 + dataSize

            val out = ByteArrayOutputStream(44 + dataSize)
            fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
            fun writeIntLE(v: Int) {
                out.write(v and 0xFF)
                out.write((v shr 8) and 0xFF)
                out.write((v shr 16) and 0xFF)
                out.write((v shr 24) and 0xFF)
            }
            fun writeShortLE(v: Int) {
                out.write(v and 0xFF)
                out.write((v shr 8) and 0xFF)
            }

            writeAscii("RIFF")
            writeIntLE(chunkSize)
            writeAscii("WAVE")
            writeAscii("fmt ")
            writeIntLE(16) // PCM subchunk size
            writeShortLE(1) // AudioFormat = 1 (PCM)
            writeShortLE(channels)
            writeIntLE(sampleRate)
            writeIntLE(byteRate)
            writeShortLE(blockAlign)
            writeShortLE(bitsPerSample)
            writeAscii("data")
            writeIntLE(dataSize)
            out.write(pcmData)
            return out.toByteArray()
        }

        internal fun splitIntoCloudChunks(text: String, maxLength: Int = 175): List<String> {
            val clauses = text.split(Regex("(?<=[।.!?\\n,;:])\\s+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }

            if (clauses.isEmpty()) return listOf(text.trim().take(maxLength)).filter { it.isNotBlank() }

            val chunks = mutableListOf<String>()
            val current = StringBuilder()
            for (clause in clauses) {
                if (clause.length > maxLength) {
                    if (current.isNotEmpty()) {
                        chunks.add(current.toString())
                        current.clear()
                    }
                    val words = clause.split(Regex("\\s+"))
                    val sub = StringBuilder()
                    for (w in words) {
                        if (sub.length + w.length + 1 <= maxLength) {
                            if (sub.isNotEmpty()) sub.append(' ')
                            sub.append(w)
                        } else {
                            if (sub.isNotEmpty()) chunks.add(sub.toString())
                            sub.clear()
                            sub.append(w.take(maxLength))
                        }
                    }
                    if (sub.isNotEmpty()) chunks.add(sub.toString())
                } else if (current.length + clause.length + 1 <= maxLength) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(clause)
                } else {
                    if (current.isNotEmpty()) chunks.add(current.toString())
                    current.clear()
                    current.append(clause)
                }
            }
            if (current.isNotEmpty()) chunks.add(current.toString())
            return chunks
        }

        internal fun splitIntoSpeechChunks(text: String, maxLength: Int = 360): List<String> {
            val sentences = text.split(Regex("(?<=[।.!?\\n])\\s+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }

            if (sentences.isEmpty()) return listOf(text.take(maxLength))

            val chunks = mutableListOf<String>()
            val current = StringBuilder()
            for (sentence in sentences) {
                if (current.length + sentence.length + 1 <= maxLength) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(sentence)
                } else {
                    if (current.isNotEmpty()) {
                        chunks.add(current.toString())
                        current.clear()
                    }
                    if (sentence.length <= maxLength) {
                        current.append(sentence)
                    } else {
                        chunks.addAll(splitIntoCloudChunks(sentence, maxLength))
                    }
                }
            }
            if (current.isNotEmpty()) chunks.add(current.toString())
            return chunks
        }

        fun splitIntoReadAlongSentences(text: String): List<String> {
            val cleaned = text.replace("\r\n", "\n").trim()
            if (cleaned.isBlank()) return emptyList()
            val rawSentences = cleaned
                .split(Regex("(?<=[।.!?])\\s+|\\n+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
            return if (rawSentences.isEmpty()) listOf(cleaned) else rawSentences
        }

        private fun hashKey(raw: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return bytes.take(12).joinToString("") { "%02x".format(it) }
        }
    }
}
