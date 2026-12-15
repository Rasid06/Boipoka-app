package com.example

import com.example.data.ai.BoiPokaAiRepository
import com.example.data.language.LanguageDetector
import com.example.data.language.OfflineDictionary
import com.example.data.local.GlossaryEntity
import com.example.data.pdf.PdfBookSession
import com.example.data.quality.QualityEngine
import com.example.data.quality.QualitySubscores
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BoiPokaReaderAndAiTest {

    @Test
    fun `bundled pdf is valid and pdf word hit testing selects exact words and passages`() {
        val assetPdf = listOf(
            File("src/main/assets/a_thousand_splendid_suns.pdf"),
            File("app/src/main/assets/a_thousand_splendid_suns.pdf")
        ).firstOrNull { it.exists() }

        assertNotNull("Bundled PDF asset must exist in src/main/assets", assetPdf)
        assertTrue("Bundled PDF must be non-empty", assetPdf!!.length() > 10_000L)

        PDDocument.load(assetPdf).use { doc ->
            assertEquals("Bundled PDF should have 253 pages", 253, doc.numberOfPages)
            val page4 = doc.getPage(3)
            assertTrue("Page 4 mediaBox width should be positive", page4.mediaBox.width > 100f)
            assertTrue("Page 4 mediaBox height should be positive", page4.mediaBox.height > 100f)
        }

        // Verify PdfPageTextLayout hit-testing, touch forgiveness, sentence lookup, and drag range selection
        val words = listOf(
            com.example.data.pdf.PdfWordBox(0, "This", "This", 0.25f, 0.20f, 0.31f, 0.225f, 0),
            com.example.data.pdf.PdfWordBox(1, "book", "book", 0.32f, 0.20f, 0.39f, 0.225f, 0),
            com.example.data.pdf.PdfWordBox(2, "is", "is", 0.40f, 0.20f, 0.43f, 0.225f, 0),
            com.example.data.pdf.PdfWordBox(3, "dedicated", "dedicated", 0.44f, 0.20f, 0.56f, 0.225f, 0),
            com.example.data.pdf.PdfWordBox(4, "to", "to", 0.57f, 0.20f, 0.60f, 0.225f, 0),
            com.example.data.pdf.PdfWordBox(5, "Haris", "Haris", 0.61f, 0.20f, 0.68f, 0.225f, 0),
            com.example.data.pdf.PdfWordBox(6, "and", "and", 0.69f, 0.20f, 0.74f, 0.225f, 0),
            com.example.data.pdf.PdfWordBox(7, "Farah.", "Farah", 0.75f, 0.20f, 0.83f, 0.225f, 0)
        )
        val layout = com.example.data.pdf.PdfPageTextLayout(
            pageIndex = 3,
            words = words,
            sentences = mapOf(0 to "This book is dedicated to Haris and Farah.")
        )

        // Direct tap on "to" must return "to" (never stale "This")
        val hitTo = layout.findWordAt(0.585f, 0.212f)
        assertNotNull(hitTo)
        assertEquals("to", hitTo!!.cleanWord)

        // Slightly forgiving tap just below "dedicated" still hits "dedicated"
        val nearHit = layout.findWordAt(0.50f, 0.234f)
        assertNotNull(nearHit)
        assertEquals("dedicated", nearHit!!.cleanWord)

        // Tap far in empty white margin returns null (allows toggling reader chrome)
        assertNull(layout.findWordAt(0.05f, 0.85f))

        // Sentence lookup and multi-word drag range
        assertEquals("This book is dedicated to Haris and Farah.", layout.sentenceText(hitTo.sentenceIndex))
        assertEquals("dedicated to Haris", layout.rangeText(3, 5))
        assertEquals("dedicated to Haris", layout.rangeText(5, 3))
    }

    @Test
    fun `bangla literary system instruction enforces postpositions and accuracy rules`() {
        val repo = BoiPokaAiRepository()
        val instruction = repo.buildLiterarySystemInstruction()

        assertTrue("Must enforce Bangla postposition উদ্দেশে", instruction.contains("উদ্দেশে"))
        assertTrue("Must enforce Bangla postposition প্রতি", instruction.contains("প্রতি"))
        assertTrue("Must include Bengali grammar rule guidance", instruction.contains("অনুসর্গ"))
        assertTrue("Must preserve poetic loanwords like noor", instruction.contains("চোখের নূর"))
        assertTrue("Must enforce glossary adherence", instruction.contains("Glossary"))
    }

    @Test
    fun `lookup prompt separates single word vs passage and locks glossary`() {
        val repo = BoiPokaAiRepository()
        val glossary = listOf(
            GlossaryEntity(
                id = "g1",
                sourceTerm = "noor",
                targetTerm = "চোখের নূর",
                sourceLanguage = "en",
                targetLanguage = "bn",
                documentId = "book1",
                approved = true,
                locked = true
            )
        )

        val passagePrompt = repo.buildLookupPrompt(
            queryText = "This book is dedicated to Haris and Farah, both the noor of my eyes.",
            contextSentence = "",
            bookTitle = "A Thousand Splendid Suns",
            sourceLanguage = "en",
            targetLanguage = "bn",
            profile = "literary",
            simplify = false,
            glossaryMatches = glossary
        )
        assertTrue("Passage prompt should enforce faithful passage translation", passagePrompt.contains("literary passage/sentence"))
        assertTrue("Passage prompt should include mandatory Bangla postposition rule", passagePrompt.contains("উদ্দেশে"))
        assertTrue("Passage prompt should inject locked glossary term", passagePrompt.contains("চোখের নূর"))

        val wordPrompt = repo.buildLookupPrompt(
            queryText = "to",
            contextSentence = "This book is dedicated to the women of Afghanistan.",
            bookTitle = "A Thousand Splendid Suns",
            sourceLanguage = "en",
            targetLanguage = "bn",
            profile = "literary",
            simplify = true,
            glossaryMatches = emptyList()
        )
        assertTrue("Word prompt should identify single word lookup", wordPrompt.contains("Translate and explain the single word"))
        assertTrue("Word prompt should include surrounding sentence context", wordPrompt.contains("Surrounding sentence context"))
        assertTrue("Simplify flag should activate SIMPLIFY MODE", wordPrompt.contains("SIMPLIFY MODE"))
    }

    @Test
    fun `lookup cache key isolates same word across different sentence contexts`() {
        val repo = BoiPokaAiRepository()

        val keyDedicated = repo.buildLookupCacheKey(
            queryText = "to",
            contextSentence = "This book is dedicated to Haris and Farah.",
            sourceLanguage = "en",
            targetLanguage = "bn",
            profile = "literary",
            simplify = false
        )
        val keyDirection = repo.buildLookupCacheKey(
            queryText = "to",
            contextSentence = "She walked to the village of Gul Daman.",
            sourceLanguage = "en",
            targetLanguage = "bn",
            profile = "literary",
            simplify = false
        )
        val keyDuplicate = repo.buildLookupCacheKey(
            queryText = " TO ",
            contextSentence = "This book is dedicated to Haris and Farah.",
            sourceLanguage = "en",
            targetLanguage = "bn",
            profile = "literary",
            simplify = false
        )

        assertNotEquals("Same word in different sentences must not share cache key", keyDedicated, keyDirection)
        assertEquals("Normalized identical word + context should share cache key", keyDedicated, keyDuplicate)
    }

    @Test
    fun `quota detection and friendly error formatting strip verbose raw messages`() {
        val repo = BoiPokaAiRepository()
        val rawQuotaException = Exception(
            "You exceeded your current quota, please check https://aistudio.google.com/docs/rate-limits. " +
                "Quota exceeded for metric: generate_content_free_tier_requests, limit: 20, model: gemini-3.8-flash"
        )

        assertTrue("Quota exception must be detected", repo.isQuotaError(rawQuotaException))
        assertTrue("429 error must be detected", repo.isQuotaError(Exception("HTTP 429 RESOURCE_EXHAUSTED")))
        assertFalse("Normal network timeout is not a quota error", repo.isQuotaError(Exception("Socket timeout")))

        val friendly = repo.formatFriendlyError(rawQuotaException, "Default error")
        val msg = friendly.message.orEmpty()
        assertTrue("Friendly error should recommend Switch to Instant", msg.contains("Switch to Instant"))
        assertFalse("Friendly error must not expose raw URLs", msg.contains("https://"))
    }

    @Test
    fun `offline dictionary and language detector handle english and bangla accurately`() {
        val toEntry = OfflineDictionary.lookup("to", "en", "bn")
        assertNotNull("Offline dictionary should include 'to'", toEntry)
        assertTrue(toEntry!!.translation.contains("প্রতি"))

        val noorEntry = OfflineDictionary.lookup("noor", "en", "bn")
        assertNotNull("Offline dictionary should include 'noor'", noorEntry)
        assertTrue(noorEntry!!.translation.contains("নূর"))

        val enDetect = LanguageDetector.detect("This book is dedicated to the women of Afghanistan.")
        assertEquals("en", enDetect.language)
        assertEquals("Latn", enDetect.dominantScript)

        val bnDetect = LanguageDetector.detect("এই বইটি আফগানিস্তানের নারীদের উদ্দেশে উৎসর্গীকৃত।")
        assertEquals("bn", bnDetect.language)
        assertEquals("Beng", bnDetect.dominantScript)
    }

    @Test
    fun `quality engine detects missing numbers script mismatches and glossary violations`() {
        val missingNumberNotes = QualityEngine.runDeterministicChecks(
            sourceText = "In 1974 Mariam was 15 years old.",
            translatedText = "সেই বছর মারিয়াম কিশোরী ছিল।",
            targetLanguage = "bn"
        )
        assertTrue("Should flag missing numerals", missingNumberNotes.any { it.contains("Numeric values") })

        val validBanglaNotes = QualityEngine.runDeterministicChecks(
            sourceText = "In 1974 Mariam was 15 years old.",
            translatedText = "১৯৭৪ সালে মারিয়ামের বয়স ছিল ১৫ বছর।",
            targetLanguage = "bn"
        )
        assertTrue("Valid Bangla numerals should pass deterministic checks", validBanglaNotes.isEmpty())

        val wrongScriptNotes = QualityEngine.runDeterministicChecks(
            sourceText = "Hello world from Kabul.",
            translatedText = "Hello world from Kabul.",
            targetLanguage = "bn"
        )
        assertTrue("English output for Bangla target should flag script mismatch", wrongScriptNotes.any { it.contains("script") })

        val lockedGlossary = listOf(
            GlossaryEntity(
                id = "g2",
                sourceTerm = "noor",
                targetTerm = "চোখের নূর",
                sourceLanguage = "en",
                targetLanguage = "bn",
                documentId = "book1",
                approved = true,
                locked = true
            )
        )
        val glossaryNotes = QualityEngine.runDeterministicChecks(
            sourceText = "Both the noor of my eyes.",
            translatedText = "উভয়েই আমার চোখের আলো।",
            targetLanguage = "bn",
            glossaryMatches = lockedGlossary
        )
        assertTrue("Missing locked glossary term should trigger error note", glossaryNotes.any { it.startsWith("[error]") })

        // Verify weighted score withholding when incomplete
        val incompleteScore = QualityEngine.computeWeightedScore(
            QualitySubscores(meaningAccuracy = 90, contextualAccuracy = null)
        )
        assertNull("Incomplete subscores must withhold numeric score", incompleteScore.score)
        assertTrue(incompleteScore.incomplete)
    }

    @Test
    fun `human bangla voice prompt wav wrapping and clause chunking work reliably`() {
        val repo = BoiPokaAiRepository()
        val prompt = repo.buildHumanSpeechPrompt(
            text = "এই বইটি আফগানিস্তানের নারীদের উদ্দেশে উৎসর্গীকৃত।",
            languageCode = "bn",
            voicePersona = "Kore"
        )
        assertTrue("Prompt should request natural native Bengali narration", prompt.contains("natural native Bengali"))
        assertTrue("Prompt should include the exact Bengali text", prompt.contains("উদ্দেশে উৎসর্গীকৃত"))

        assertEquals(24000, com.example.data.audio.BanglaTtsManager.parseSampleRateFromMime("audio/L16;codec=pcm;rate=24000"))
        assertEquals(16000, com.example.data.audio.BanglaTtsManager.parseSampleRateFromMime("audio/pcm; rate=16000"))
        assertEquals(24000, com.example.data.audio.BanglaTtsManager.parseSampleRateFromMime("audio/pcm"))

        val fakePcm = ByteArray(100) { (it % 127).toByte() }
        val wav = com.example.data.audio.BanglaTtsManager.wrapPcmAsWav(fakePcm, sampleRate = 24000)
        assertEquals(144, wav.size)
        assertEquals("RIFF", String(wav.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(wav.copyOfRange(8, 12), Charsets.US_ASCII))

        val longBangla = "এই বইটি হারিস ও ফারাহ—উভয়েই আমার চোখের নূর—এবং আফগানিস্তানের নারীদের উদ্দেশে উৎসর্গীকৃত। " +
            "সন্ধ্যার শান্ত আলোয় বইয়ের প্রতিটি পাতা যেন নতুন এক গল্পের জানালা খুলে দেয়, আর মানুষের স্বাভাবিক কণ্ঠে শুনতে আরও ভালো লাগে।"
        val chunks = com.example.data.audio.BanglaTtsManager.splitIntoCloudChunks(longBangla, maxLength = 120)
        assertTrue("Long Bengali prose should split cleanly into multiple chunks", chunks.size >= 2)
        assertTrue("Every cloud TTS chunk must stay within limit", chunks.all { it.length <= 120 })
    }

    @Test
    fun `performance benchmarks meet realtime responsiveness targets`() {
        // 1. Dense 500-word PDF page hit-testing & drag selection benchmark (1,000 touch queries)
        val denseWords = List(500) { idx ->
            val row = idx / 12
            val col = idx % 12
            val left = 0.08f + col * 0.07f
            val top = 0.06f + row * 0.02f
            com.example.data.pdf.PdfWordBox(
                index = idx,
                rawText = "word$idx",
                cleanWord = "word$idx",
                left = left,
                top = top,
                right = left + 0.055f,
                bottom = top + 0.015f,
                sentenceIndex = idx / 15
            )
        }
        val denseLayout = com.example.data.pdf.PdfPageTextLayout(
            pageIndex = 7,
            words = denseWords,
            sentences = (0..35).associateWith { "Sentence number $it in a dense literary page." }
        )
        val hitStart = System.nanoTime()
        repeat(1000) { i ->
            val x = 0.10f + (i % 10) * 0.07f
            val y = 0.065f + (i % 40) * 0.02f
            denseLayout.findWordAt(x, y)
            denseLayout.findNearestWordForDrag(x, y)
        }
        val hitElapsedMs = (System.nanoTime() - hitStart) / 1_000_000L
        assertTrue("1,000 dense PDF hit-tests should complete under 250ms (took ${hitElapsedMs}ms)", hitElapsedMs < 250L)

        // 2. Offline dictionary & language detector throughput (500 mixed lookups)
        val dictStart = System.nanoTime()
        repeat(500) {
            assertNotNull(OfflineDictionary.lookup("ephemeral", "en", "bn"))
            assertNotNull(OfflineDictionary.lookup("to", "en", "bn"))
            LanguageDetector.detect("This book is dedicated to Haris and Farah.")
            LanguageDetector.detect("এই বইটি আফগানিস্তানের নারীদের উদ্দেশে উৎসর্গীকৃত।")
        }
        val dictElapsedMs = (System.nanoTime() - dictStart) / 1_000_000L
        assertTrue("1,000 dictionary + 1,000 detector ops should complete under 400ms (took ${dictElapsedMs}ms)", dictElapsedMs < 400L)

        // 3. Human Bangla TTS WAV wrapping (1 MB PCM) + 6,000-char chapter chunking benchmark
        val largePcm = ByteArray(1024 * 1024) { (it % 127).toByte() }
        val longChapter = buildString {
            repeat(50) {
                append("সন্ধ্যার শান্ত আলোয় বইয়ের প্রতিটি পাতা যেন নতুন এক গল্পের জানালা খুলে দেয়। ")
            }
        }
        val audioStart = System.nanoTime()
        val wav = com.example.data.audio.BanglaTtsManager.wrapPcmAsWav(largePcm, sampleRate = 24000)
        val speechChunks = com.example.data.audio.BanglaTtsManager.splitIntoSpeechChunks(longChapter, maxLength = 420)
        val audioElapsedMs = (System.nanoTime() - audioStart) / 1_000_000L
        assertEquals(1024 * 1024 + 44, wav.size)
        assertTrue("Speech chunks must stay within 420-char bound", speechChunks.isNotEmpty() && speechChunks.all { it.length <= 420 })
        assertTrue("1MB WAV wrap + chapter chunking should complete under 250ms (took ${audioElapsedMs}ms)", audioElapsedMs < 250L)

        // 4. Extension resolver check for multi-container AI TTS disk cache
        assertEquals("wav", com.example.data.audio.BanglaTtsManager.extensionForMime("audio/L16;codec=pcm;rate=24000"))
        assertEquals("mp3", com.example.data.audio.BanglaTtsManager.extensionForMime("audio/mpeg"))
        assertEquals("ogg", com.example.data.audio.BanglaTtsManager.extensionForMime("audio/ogg"))
        assertEquals("m4a", com.example.data.audio.BanglaTtsManager.extensionForMime("audio/mp4"))
    }
}

