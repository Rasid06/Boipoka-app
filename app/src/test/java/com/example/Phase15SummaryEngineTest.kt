package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ByokRestClient
import com.example.data.summary.BlueprintSection
import com.example.data.summary.BookBlueprint
import com.example.data.summary.BookDna
import com.example.data.summary.BookPrimaryGenre
import com.example.data.summary.FullBookSummaryEngine
import com.example.data.summary.MajorTwistClue
import com.example.data.summary.ModelPricing
import com.example.data.summary.Pass1AdaptiveConcurrency
import com.example.data.summary.SummaryCostEstimator
import com.example.data.summary.SummaryDepthPreset
import com.example.data.summary.SummaryEnginePrefs
import com.example.data.summary.SummaryEngineSettings
import com.example.data.summary.SummaryLanguageConfig
import com.example.data.summary.SummaryModelCatalog
import com.example.data.summary.SummarySectionOutput
import com.example.data.summary.SummaryStorage
import com.example.data.summary.runAdaptiveParallel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** v15.1 — Smart Summary Engine, prompt caching, live cost estimator & cache-primed parallel Pass 2. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase15SummaryEngineTest {

    private val flash = ModelPricing(0.30, 2.50)
    private val hydrogen = ModelPricing(1.50, 7.50)
    private val premium = ModelPricing(3.00, 15.00)

    // ---------- 1. Cache-priming execution order + cache_control on the static prefix ----------

    @Test
    fun cachePriming_chapterOneFinishesBeforeParallelDispatch_andResultsStayComplete() = runBlocking {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val controller = Pass1AdaptiveConcurrency(
            minConcurrency = 1, maxConcurrency = 3, successesToScaleUp = 2, startConcurrency = 3
        )
        val failure = runAdaptiveParallel(
            indices = (0..6).toList(),
            controller = controller,
            primeFirst = true
        ) { idx ->
            events.add("start:$idx")
            delay(if (idx == 0) 150L else 40L)
            events.add("end:$idx")
        }
        assertNull(failure)
        val snapshot = events.toList()
        val endOfFirst = snapshot.indexOf("end:0")
        assertTrue(endOfFirst >= 0)
        (1..6).forEach { i ->
            assertTrue("chapter $i started before chapter 1 finished", snapshot.indexOf("start:$i") > endOfFirst)
        }
        assertEquals(7, snapshot.count { it.startsWith("end:") })
    }

    @Test
    fun parallelRunner_neverExceedsConcurrencyCap_andActuallyRunsInParallel() = runBlocking {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val controller = Pass1AdaptiveConcurrency(
            minConcurrency = 1, maxConcurrency = 3, successesToScaleUp = 2, startConcurrency = 3
        )
        val failure = runAdaptiveParallel(
            indices = (0..9).toList(),
            controller = controller,
            primeFirst = false
        ) {
            val now = active.incrementAndGet()
            peak.updateAndGet { maxOf(it, now) }
            delay(60L)
            active.decrementAndGet()
        }
        assertNull(failure)
        assertTrue("peak=${peak.get()}", peak.get() in 2..3)
    }

    @Test
    fun parallelRunner_failureKeepsFinishedSiblings_stopsNewWork_andDropsToSafeConcurrency() = runBlocking {
        val finished = Collections.synchronizedSet(mutableSetOf<Int>())
        val started = Collections.synchronizedSet(mutableSetOf<Int>())
        val controller = Pass1AdaptiveConcurrency(
            minConcurrency = 1, maxConcurrency = 3, successesToScaleUp = 3, startConcurrency = 3
        )
        val failure = runAdaptiveParallel(
            indices = (0..11).toList(),
            controller = controller,
            primeFirst = false
        ) { idx ->
            started.add(idx)
            delay(50L)
            if (idx == 3) throw IllegalStateException("boom-3")
            finished.add(idx)
        }
        assertTrue(failure is IllegalStateException)
        assertEquals(1, controller.currentConcurrency)
        assertTrue("later chapters must not start after a failure", started.size < 12)
        assertFalse(finished.contains(3))
        assertTrue(finished.isNotEmpty())
    }

    @Test
    fun cacheControl_isAttachedToStaticSystemPrefix_only_whenRequested() {
        val withCache = ByokRestClient.buildOpenRouterRequestPayload(
            modelId = "anthropic/claude-sonnet-4",
            systemInstruction = "STATIC_PREFIX",
            prompt = "dynamic section text",
            temperature = 0.5f,
            maxOutputTokens = 1000,
            cacheSystemPrefix = true
        )
        val sysMsg = withCache.getJSONArray("messages").getJSONObject(0)
        assertEquals("system", sysMsg.getString("role"))
        val block = sysMsg.getJSONArray("content").getJSONObject(0)
        assertEquals("STATIC_PREFIX", block.getString("text"))
        assertEquals("ephemeral", block.getJSONObject("cache_control").getString("type"))
        // The dynamic user prompt must stay a plain string (never cached).
        val userMsg = withCache.getJSONArray("messages").getJSONObject(1)
        assertEquals("dynamic section text", userMsg.getString("content"))

        val noCache = ByokRestClient.buildOpenRouterRequestPayload(
            modelId = "anthropic/claude-sonnet-4",
            systemInstruction = "STATIC_PREFIX",
            prompt = "dynamic section text",
            temperature = 0.5f,
            maxOutputTokens = 1000
        )
        assertEquals("STATIC_PREFIX", noCache.getJSONArray("messages").getJSONObject(0).getString("content"))
    }

    @Test
    fun routing_pass2UsesCachedPrefix_pass1UsesFlashWhenFastPass1() {
        val settings = SummaryEngineSettings(
            selectedModelSlug = SummaryModelCatalog.CLAUDE_4_SONNET,
            fastPass1Enabled = true,
            fastThinkingEnabled = true
        )
        val (p1, p2) = FullBookSummaryEngine.buildSummaryRouting(settings, overrideSlug = null, openRouterKeyAvailable = true)
        assertNotNull(p1)
        assertNotNull(p2)
        assertEquals(SummaryModelCatalog.GEMINI_38_FLASH, p1!!.modelSlug)
        assertFalse(p1.cacheStaticPrefix)
        assertEquals(SummaryModelCatalog.CLAUDE_4_SONNET, p2!!.modelSlug)
        assertTrue(p2.cacheStaticPrefix)

        val none = FullBookSummaryEngine.buildSummaryRouting(settings, null, openRouterKeyAvailable = false)
        assertNull(none.first)
        assertNull(none.second)

        val quick = FullBookSummaryEngine.buildSummaryRouting(settings, SummaryModelCatalog.GEMINI_4_HYDROGEN, true)
        assertEquals(SummaryModelCatalog.GEMINI_4_HYDROGEN, quick.second!!.modelSlug)

        val slowPass1 = FullBookSummaryEngine.buildSummaryRouting(settings.copy(fastPass1Enabled = false), null, true)
        assertEquals(SummaryModelCatalog.CLAUDE_4_SONNET, slowPass1.first!!.modelSlug)
    }

    // ---------- 2. Cost estimator math ----------

    private fun est(
        pages: Int = 250,
        depth: SummaryDepthPreset = SummaryDepthPreset.NOVEL_EDITION,
        lang: String = "bn",
        p2: ModelPricing = hydrogen,
        p1: ModelPricing = flash,
        fastPass1: Boolean = true,
        caching: Boolean = true,
        bdt: Double = 120.0
    ) = SummaryCostEstimator.estimate(
        totalPages = pages,
        depth = depth,
        targetLanguage = lang,
        pass2Pricing = p2,
        pass1Pricing = p1,
        fastPass1 = fastPass1,
        promptCaching = caching,
        bdtPerUsd = bdt
    )

    @Test
    fun costEstimator_isReasonable_forTypicalNovel_andFormatsUsdBdtAndTime() {
        val e = est()
        assertTrue("usd=${e.usd}", e.usd in 0.30..0.70)
        assertTrue("minutes=${e.minutes}", e.minutes in 3..8)
        assertEquals(e.usd * 120.0, e.bdt, 1e-9)
        val line = SummaryCostEstimator.formatLine(e)
        assertTrue(line, line.startsWith("Est. Cost: ~$"))
        assertTrue(line, line.contains("\u09F3"))
        assertTrue(line, line.contains("Est. Time: ~${e.minutes} min"))
    }

    @Test
    fun costEstimator_updatesAcrossDepthModelFastPass1Caching_andScriptFactor() {
        val quick = est(depth = SummaryDepthPreset.QUICK)
        val novel = est(depth = SummaryDepthPreset.NOVEL_EDITION)
        val deep = est(depth = SummaryDepthPreset.DEEP)
        assertTrue(quick.usd < novel.usd && novel.usd < deep.usd)

        assertTrue(est(p2 = flash).usd < est(p2 = hydrogen).usd)
        assertTrue(est(p2 = hydrogen).usd < est(p2 = premium).usd)

        // Prompt caching lowers input cost on every multi-chapter run.
        assertTrue(est(p2 = premium, caching = true).usd < est(p2 = premium, caching = false).usd)

        // Fast Pass 1 (Flash for Pass 1) is cheaper than running Pass 1 on a premium model.
        val fastOn = est(p2 = premium, p1 = flash, fastPass1 = true)
        val fastOff = est(p2 = premium, p1 = premium, fastPass1 = false)
        assertTrue(fastOn.usd < fastOff.usd)

        // Bengali / non-Latin scripts cost ~1.4x more output tokens than English.
        assertEquals(1.4, SummaryCostEstimator.scriptFactorFor("bn"), 1e-9)
        assertEquals(1.0, SummaryCostEstimator.scriptFactorFor("en"), 1e-9)
        assertTrue(est(lang = "bn").outputTokens > est(lang = "en").outputTokens)

        // BDT rate is configurable.
        assertEquals(est(bdt = 100.0).usd * 100.0, est(bdt = 100.0).bdt, 1e-9)
        assertTrue(est(bdt = 130.0).bdt > est(bdt = 110.0).bdt)

        // Longer books cost more and need more sections.
        assertTrue(est(pages = 500).usd > est(pages = 250).usd)
    }

    @Test
    fun openRouterPricingParser_convertsPerTokenToPerMillion() {
        val body = """
            {"data":[
              {"id":"google/gemini-2.5-flash","pricing":{"prompt":"0.0000003","completion":"0.0000025"}},
              {"id":"anthropic/claude-sonnet-4","pricing":{"prompt":"0.000003","completion":"0.000015"}},
              {"id":"weird/variable","pricing":{"prompt":"-1","completion":"-1"}}
            ]}
        """.trimIndent()
        val parsed = ByokRestClient.parseOpenRouterPricing(body)
        assertEquals(0.30, parsed.getValue("google/gemini-2.5-flash").inputPerMillionUsd, 1e-9)
        assertEquals(2.50, parsed.getValue("google/gemini-2.5-flash").outputPerMillionUsd, 1e-9)
        assertEquals(15.0, parsed.getValue("anthropic/claude-sonnet-4").outputPerMillionUsd, 1e-9)
        assertFalse(parsed.containsKey("weird/variable"))
    }

    // ---------- 3. Thinking-budget payload flag ----------

    @Test
    fun fastSummaryMode_appliesLowReasoningFlag_forNonAnthropicModels_only() {
        fun payload(model: String, low: Boolean) = ByokRestClient.buildOpenRouterRequestPayload(
            modelId = model,
            systemInstruction = "sys",
            prompt = "p",
            temperature = 0.4f,
            maxOutputTokens = 800,
            lowReasoning = low
        )
        val on = payload("google/gemini-2.5-flash", true)
        assertEquals("low", on.getJSONObject("reasoning").getString("effort"))
        assertTrue(on.getJSONObject("reasoning").getBoolean("exclude"))

        assertFalse(payload("google/gemini-2.5-flash", false).has("reasoning"))
        // Anthropic models only think when reasoning is explicitly requested: never opt them in.
        assertFalse(payload("anthropic/claude-sonnet-4", true).has("reasoning"))

        val settings = SummaryEngineSettings(fastThinkingEnabled = true)
        val (p1, p2) = FullBookSummaryEngine.buildSummaryRouting(settings, null, true)
        assertTrue(p1!!.fastThinking)
        assertTrue(p2!!.fastThinking)
        val off = FullBookSummaryEngine.buildSummaryRouting(settings.copy(fastThinkingEnabled = false), null, true)
        assertFalse(off.second!!.fastThinking)
    }

    // ---------- 4. Pass 2 prompt isolation ----------

    private fun isolationBlueprint(): BookBlueprint {
        val s1 = BlueprintSection(
            sectionId = 1, startPage = 1, endPage = 12, importanceWeight = 3, tone = "calm",
            mustKeepMoments = listOf("[Page 5] EVENT_ALPHA", "[Page 150] FUTURE_DEATH_LEAK"),
            endingRecap = "RECAP_ONE_ENDS_AT_PAGE_12."
        )
        val s2 = BlueprintSection(
            sectionId = 2, startPage = 13, endPage = 24, importanceWeight = 4, tone = "tense",
            mustKeepMoments = listOf("[Page 18] EVENT_BETA"),
            endingRecap = "RECAP_TWO."
        )
        val s3 = BlueprintSection(
            sectionId = 3, startPage = 25, endPage = 36, importanceWeight = 5, tone = "climactic",
            mustKeepMoments = listOf("[Page 30] EVENT_GAMMA_FUTURE"),
            endingRecap = "RECAP_THREE."
        )
        return BookBlueprint(
            bookId = "iso_book",
            bookTitle = "Isolation",
            totalPages = 36,
            sourceLanguage = "en",
            bookDna = BookDna(primaryGenre = BookPrimaryGenre.LITERARY_DRAMA, emotionalPalette = listOf("grief")),
            majorTwists = listOf(
                MajorTwistClue(revealPage = 200, cluePages = listOf(18), clueToPreserve = "CLUE_SHOVEL_IN_SHED")
            ),
            sections = listOf(s1, s2, s3)
        )
    }

    private fun sectionPrompt(
        bp: BookBlueprint,
        idx: Int,
        previousEnding: String,
        includeGlossary: Boolean
    ): String = FullBookSummaryEngine.buildPass2SectionPrompt(
        bookTitle = bp.bookTitle,
        author = "Tester",
        blueprint = bp,
        section = bp.sections[idx],
        sectionNumber = idx + 1,
        totalSections = bp.sections.size,
        targetUnits = 400,
        profile = SummaryLanguageConfig.scriptProfileFor("en"),
        targetLanguage = "en",
        rollingMemory = "",
        activeClues = bp.majorTwists,
        lockedGlossary = mapOf("Rasheed" to "Roshid"),
        sectionRawText = "[Page ${bp.sections[idx].startPage}]\nslice",
        previousSectionEnding = previousEnding,
        includeGlossary = includeGlossary
    )

    @Test
    fun pass2Prompt_isScopedToThisSection_andUsesOnlyPass1PreviousEndingRecap() {
        val bp = isolationBlueprint()

        val first = sectionPrompt(bp, 0, previousEnding = "", includeGlossary = false)
        assertTrue(first.contains("EVENT_ALPHA"))
        assertFalse(first.contains("FUTURE_DEATH_LEAK"))
        assertFalse(first.contains("CLUE_SHOVEL_IN_SHED"))
        assertTrue(first.contains("OPENING section"))

        val second = sectionPrompt(bp, 1, previousEnding = bp.sections[0].endingRecap, includeGlossary = false)
        assertTrue(second.contains("EVENT_BETA"))
        assertTrue(second.contains("CLUE_SHOVEL_IN_SHED"))
        assertTrue(second.contains("PREVIOUS SECTION ENDING"))
        assertTrue(second.contains("RECAP_ONE_ENDS_AT_PAGE_12"))
        assertFalse(second.contains("EVENT_ALPHA"))
        assertFalse(second.contains("EVENT_GAMMA_FUTURE"))
        assertFalse(second.contains("RECAP_THREE"))
        assertTrue(second.contains("STRICT PAGE BOUNDARY"))
        // Glossary lives ONCE in the static system prefix, not in every chapter prompt.
        assertFalse(second.contains("Roshid"))
        assertTrue(sectionPrompt(bp, 1, "", includeGlossary = true).contains("Roshid"))
    }

    @Test
    fun pass2SystemPrompt_isStaticCacheFriendlyPrefix_withGlossaryAndAuthorVoice() {
        val profile = SummaryLanguageConfig.scriptProfileFor("en")
        val glossary = mapOf("Rasheed" to "Roshid", "Tariq" to "Tarik")
        val a = FullBookSummaryEngine.buildPass2SystemPrompt(
            genre = BookPrimaryGenre.LITERARY_DRAMA, targetLanguage = "en", profile = profile,
            lockedGlossary = glossary, bookToneHint = "tragic | lyrical"
        )
        val b = FullBookSummaryEngine.buildPass2SystemPrompt(
            genre = BookPrimaryGenre.LITERARY_DRAMA, targetLanguage = "en", profile = profile,
            lockedGlossary = glossary, bookToneHint = "tragic | lyrical"
        )
        assertEquals("static prefix must be byte-identical across chapters", a, b)
        assertTrue(a.contains("Rasheed -> Roshid"))
        assertTrue(a.contains("Tariq -> Tarik"))
        assertTrue(a.contains("tragic | lyrical"))
        assertTrue(a.contains("CHARACTER DIALOGUE"))

        val nonFiction = FullBookSummaryEngine.buildPass2SystemPrompt(
            genre = BookPrimaryGenre.NON_FICTION, targetLanguage = "en", profile = profile
        )
        assertTrue(nonFiction.contains("KEY TAKEAWAY"))
        assertFalse(nonFiction.contains("CHARACTER DIALOGUE"))
    }

    @Test
    fun blueprintStorage_roundTripsEndingRecap_andParksOutOfOrderSections() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val storage = SummaryStorage(ctx)
        val bp = isolationBlueprint()
        val restored = storage.deserializeBlueprint(storage.serializeBlueprint(bp))
        assertEquals("RECAP_ONE_ENDS_AT_PAGE_12.", restored.sections[0].endingRecap)
        assertEquals("RECAP_THREE.", restored.sections[2].endingRecap)
        assertEquals(4, restored.schemaVersion)

        val key = "iso_book::en::novel::v4"
        storage.deleteSummary(key)
        val sec = SummarySectionOutput(
            sectionId = 4, startPage = 37, endPage = 48, title = "T", story = "Story body", memory = "Mem"
        )
        storage.savePendingSection(key, 3, sec)
        val loaded = storage.loadPendingSections(key)
        assertEquals("Story body", loaded.getValue(3).story)
        storage.clearPendingSectionsBelow(key, 4)
        assertTrue(storage.loadPendingSections(key).isEmpty())
    }

    // ---------- 5. Model selection persistence ----------

    @Test
    fun modelSelection_survivesRestart_andExactSlugIsSentToOpenRouter() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("boipoka_summary_engine_prefs_v1", Context.MODE_PRIVATE).edit().clear().commit()

        val first = SummaryEnginePrefs(ctx)
        assertEquals(SummaryModelCatalog.DEFAULT_SLUG, first.current().effectiveModelSlug())
        assertTrue(first.current().fastPass1Enabled)
        assertTrue(first.current().fastThinkingEnabled)

        first.selectPreset(SummaryModelCatalog.CLAUDE_4_SONNET)
        first.setFastPass1Enabled(false)
        first.setBdtPerUsd(125.0)

        val restarted = SummaryEnginePrefs(ctx)   // simulates an app restart
        val s = restarted.current()
        assertEquals(SummaryModelCatalog.CLAUDE_4_SONNET, s.effectiveModelSlug())
        assertFalse(s.fastPass1Enabled)
        assertEquals(125.0, s.bdtPerUsd, 1e-9)

        val (_, pass2) = FullBookSummaryEngine.buildSummaryRouting(s, null, true)
        val payload = ByokRestClient.buildOpenRouterRequestPayload(
            modelId = pass2!!.modelSlug,
            systemInstruction = "sys",
            prompt = "p",
            temperature = 0.5f,
            maxOutputTokens = 500,
            cacheSystemPrefix = pass2.cacheStaticPrefix,
            lowReasoning = pass2.fastThinking
        )
        assertEquals("anthropic/claude-sonnet-4", payload.getString("model"))

        // Custom slug overrides presets; invalid slugs are rejected; selecting a preset clears the override.
        assertTrue(restarted.setCustomModelSlug("openai/gpt-custom-1"))
        assertEquals("openai/gpt-custom-1", SummaryEnginePrefs(ctx).current().effectiveModelSlug())
        assertFalse(restarted.setCustomModelSlug("not a slug!!"))
        restarted.selectPreset(SummaryModelCatalog.GEMINI_4_HYDROGEN)
        assertEquals(SummaryModelCatalog.GEMINI_4_HYDROGEN, SummaryEnginePrefs(ctx).current().effectiveModelSlug())
    }

    @Test
    fun syncedPricing_isCachedLocally_andReportsMissingPresetSlugs() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("boipoka_summary_engine_prefs_v1", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = SummaryEnginePrefs(ctx)
        val missing = prefs.saveSyncedPricing(
            mapOf(
                SummaryModelCatalog.GEMINI_25_FLASH to ModelPricing(0.35, 2.60),
                SummaryModelCatalog.CLAUDE_4_SONNET to ModelPricing(3.0, 15.0),
                "some/unrelated-model" to ModelPricing(9.0, 9.0)
            )
        )
        assertTrue(missing.contains(SummaryModelCatalog.GEMINI_4_NEON))
        assertFalse(missing.contains(SummaryModelCatalog.GEMINI_25_FLASH))
        val reloaded = SummaryEnginePrefs(ctx).current()
        assertEquals(0.35, reloaded.pricingFor(SummaryModelCatalog.GEMINI_25_FLASH).inputPerMillionUsd, 1e-9)
        assertFalse(reloaded.syncedPricing.containsKey("some/unrelated-model"))
        // Unsynced slugs fall back to built-in pricing.
        assertEquals(1.50, reloaded.pricingFor(SummaryModelCatalog.GEMINI_4_HYDROGEN).inputPerMillionUsd, 1e-9)
    }

    @Test
    fun bookWise15PageCap_preventsSectionFloorInflation_andTrimsSectionProseCleanly() {
        val bnProfile = SummaryLanguageConfig.scriptProfileFor("bn")
        val enProfile = SummaryLanguageConfig.scriptProfileFor("en")
        for (pages in listOf(50, 250, 500, 800, 2000)) {
            for (depth in SummaryDepthPreset.entries) {
                val plan = SummaryLanguageConfig.buildBudgetPlan(pages, "bn", depth)
                assertTrue(
                    "targetPages=${plan.targetPages} exceeded 15 for ${pages}p/$depth",
                    plan.targetPages <= SummaryLanguageConfig.MAX_SUMMARY_PAGES
                )
                val weights = List(plan.estimatedSections) { (it % 5) + 1 }
                val budgets = SummaryLanguageConfig.allocateSectionBudgets(weights, plan.totalTargetUnits, bnProfile)
                assertTrue(
                    "Sum of section budgets (${budgets.sum()}) exceeded 15-page max (${15 * bnProfile.unitsPerPage}) for ${pages}p/$depth",
                    budgets.sum() <= SummaryLanguageConfig.MAX_SUMMARY_PAGES * bnProfile.unitsPerPage
                )
            }
        }

        val longBangla = (1..30).joinToString(" ") { idx -> "এটি বাক্য নম্বর $idx এবং গল্পের একটি গুরুত্বপূর্ণ অংশ।" }
        val trimmed = FullBookSummaryEngine.enforceSectionUnitCap(longBangla, targetUnits = 45, profile = bnProfile)
        val counted = SummaryLanguageConfig.countNarrativeUnits(trimmed, bnProfile)
        assertTrue("Expected <= 45 words after cap, got $counted", counted <= 45)
        assertTrue("Expected sentence-boundary ending with ।, got: $trimmed", trimmed.endsWith("।"))

        // Settings search catalog discovers the new PDF Page Flip animation option
        val flipMatches = com.example.ui.screens.SettingsV13Catalog.search("page flip", developerModeEnabled = false)
        assertTrue(flipMatches.any { it.id == "pdf_page_flip_animation" })
        val banglaFlipMatches = com.example.ui.screens.SettingsV13Catalog.search("পাতা উল্টানো", developerModeEnabled = false)
        assertTrue(banglaFlipMatches.any { it.id == "pdf_page_flip_animation" })
        assertTrue(enProfile.unitsPerPage == 350)
    }
}
