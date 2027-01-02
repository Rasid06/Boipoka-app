package com.example

import android.speech.tts.Voice
import android.util.Base64
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.ai.ByokRestClient
import com.example.data.ai.MODEL_TTS
import com.example.data.ai.MODEL_TTS_LITE
import com.example.data.ai.MODEL_TTS_PREVIEW_FALLBACK
import com.example.data.audio.BanglaTtsManager
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioPlaybackReliabilityTest {

    @Test
    fun buildTtsStyleDirective_usesCleanEnglishPronunciationAndPreservesBengali() {
        val repo = BoiPokaAiRepository()

        val shortEnglish = repo.buildTtsStyleDirective(
            voicePersona = "Sulafat",
            narrationStyle = "storyteller",
            languageCode = "en",
            textLength = 10
        )
        assertFalse(shortEnglish.contains("Bengali", ignoreCase = true))
        assertTrue(shortEnglish.contains("English", ignoreCase = true))
        assertTrue(shortEnglish.contains("pronunciation", ignoreCase = true))

        val longEnglish = repo.buildTtsStyleDirective(
            voicePersona = "Sulafat",
            narrationStyle = "storyteller",
            languageCode = "en",
            textLength = 200
        )
        assertFalse(longEnglish.contains("Bengali", ignoreCase = true))
        assertTrue(longEnglish.contains("native English", ignoreCase = true))

        val bengali = repo.buildTtsStyleDirective(
            voicePersona = "Sulafat",
            narrationStyle = "storyteller",
            languageCode = "bn",
            textLength = 100
        )
        assertTrue(bengali.contains("native Bengali", ignoreCase = true))
    }

    @Test
    fun synthesizeSpeechWithGoogleGemini_sendsVerbatimTextSpeechMetadataAndLanguageCode() {
        val fakePcm = ByteArray(128) { (it % 64).toByte() }
        val encoded = Base64.encodeToString(fakePcm, Base64.NO_WRAP)
        val okJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "inlineData": {
                          "mimeType": "audio/L16;codec=pcm;rate=24000",
                          "data": "$encoded"
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        var capturedBody = ""
        var capturedUrl = ""
        val result = ByokRestClient.synthesizeSpeechWithGoogleGeminiInternal(
            apiKey = "AIzaTestKeyForUnitTest1234",
            text = "ephemeral",
            voiceName = "Sulafat",
            languageCode = "en-US",
            styleDirective = "clear natural English",
            preferLiteModel = false,
            postExecutor = { url, _, body, _ ->
                capturedUrl = url.toString()
                capturedBody = body
                200 to okJson
            }
        )
        assertTrue(capturedUrl.contains(MODEL_TTS))
        assertTrue(result.bytes.contentEquals(fakePcm))

        val json = JSONObject(capturedBody)
        val part = json.getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
        assertEquals("ephemeral", part.getString("text"))
        assertEquals("clear natural English", part.getJSONObject("speechMetadata").getString("style"))

        val speechConfig = json.getJSONObject("generationConfig").getJSONObject("speechConfig")
        assertEquals("en-US", speechConfig.getString("languageCode"))
        assertEquals(
            "Sulafat",
            speechConfig.getJSONObject("voiceConfig").getJSONObject("prebuiltVoiceConfig").getString("voiceName")
        )

        // Fallback to MODEL_TTS_PREVIEW_FALLBACK must omit speechMetadata and languageCode
        val attemptedModels = mutableListOf<String>()
        var previewBody = ""
        ByokRestClient.synthesizeSpeechWithGoogleGeminiInternal(
            apiKey = "AIzaTestKeyForUnitTest1234",
            text = "ephemeral",
            voiceName = "Sulafat",
            languageCode = "en-US",
            styleDirective = "clear natural English",
            preferLiteModel = false,
            postExecutor = { url, _, body, _ ->
                val urlStr = url.toString()
                attemptedModels.add(urlStr)
                when {
                    urlStr.contains(MODEL_TTS_LITE) || urlStr.contains("$MODEL_TTS:") ->
                        400 to """{"error":{"message":"unsupported"}}"""
                    else -> {
                        previewBody = body
                        200 to okJson
                    }
                }
            }
        )
        assertTrue(attemptedModels.last().contains(MODEL_TTS_PREVIEW_FALLBACK))
        val previewJson = JSONObject(previewBody)
        val previewPart = previewJson.getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
        assertEquals("ephemeral", previewPart.getString("text"))
        assertFalse(previewPart.has("speechMetadata"))
        assertFalse(previewJson.getJSONObject("generationConfig").getJSONObject("speechConfig").has("languageCode"))
    }

    @Test
    fun scoreDeviceVoice_prefersOfflineLocalVoicesAndPreferredCountry() {
        val enUsLocal = BanglaTtsManager.scoreDeviceVoice(
            name = "en-us-x-sfg-local",
            localeLanguage = "en",
            localeCountry = "US",
            quality = Voice.QUALITY_HIGH,
            requiresNetwork = false,
            targetLanguageCode = "en",
            preferredCountry = "US"
        )
        val enUsNetwork = BanglaTtsManager.scoreDeviceVoice(
            name = "en-us-x-sfg-network",
            localeLanguage = "en",
            localeCountry = "US",
            quality = Voice.QUALITY_VERY_HIGH,
            requiresNetwork = true,
            targetLanguageCode = "en",
            preferredCountry = "US"
        )
        val enNgLocal = BanglaTtsManager.scoreDeviceVoice(
            name = "en-ng-x-tfn-local",
            localeLanguage = "en",
            localeCountry = "NG",
            quality = Voice.QUALITY_HIGH,
            requiresNetwork = false,
            targetLanguageCode = "en",
            preferredCountry = "US"
        )
        assertTrue(enUsLocal > enUsNetwork)
        assertTrue(enUsLocal > enNgLocal)

        val bnBdLocal = BanglaTtsManager.scoreDeviceVoice(
            name = "bn-bd-x-ban-local",
            localeLanguage = "bn",
            localeCountry = "BD",
            quality = Voice.QUALITY_HIGH,
            requiresNetwork = false,
            targetLanguageCode = "bn",
            preferredCountry = "BD"
        )
        val bnInNetwork = BanglaTtsManager.scoreDeviceVoice(
            name = "bn-in-x-bnx-network",
            localeLanguage = "bn",
            localeCountry = "IN",
            quality = Voice.QUALITY_VERY_HIGH,
            requiresNetwork = true,
            targetLanguageCode = "bn",
            preferredCountry = "BD"
        )
        assertTrue(bnBdLocal > bnInNetwork)
    }
}
