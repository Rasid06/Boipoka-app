package com.example

import com.example.data.ai.DualApiOrchestrator
import com.example.data.ai.DualIndexedTask
import com.example.data.ai.SmartProvider
import com.example.data.ai.SmartTask
import com.example.data.ai.SmartTaskRouter
import com.example.data.pdf.EpubBookSession
import com.example.data.pdf.EpubContentBlock
import com.example.data.summary.FullBookSummaryEngine
import com.example.data.summary.SummaryEngineSettings
import com.example.data.summary.SummaryModelCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step2PipelineAndQualityTest {

    @Test
    fun smartTaskRouter_preferBuiltInFirst_putsFirebaseAheadOfByok() {
        val defaultPipeline = SmartTaskRouter.resolveFreePipeline(
            task = SmartTask.TRANSLATION,
            hasByokGeminiKey = true,
            firebaseAvailable = true
        )
        assertEquals(SmartProvider.GOOGLE_AI_STUDIO_BYOK, defaultPipeline.first().provider)

        val builtInFirstPipeline = SmartTaskRouter.resolveFreePipeline(
            task = SmartTask.TRANSLATION,
            hasByokGeminiKey = true,
            firebaseAvailable = true,
            preferBuiltInFirst = true
        )
        assertEquals(SmartProvider.FIREBASE_BUILT_IN, builtInFirstPipeline.first().provider)
        assertTrue(builtInFirstPipeline.any { it.provider == SmartProvider.GOOGLE_AI_STUDIO_BYOK })
    }

    @Test
    fun summaryRouting_keepsFreeOpenRouterSlugFreeForPass1AndDefaultSettings() {
        val defaultSettings = SummaryEngineSettings(
            selectedModelSlug = SummaryModelCatalog.DEFAULT_SLUG,
            fastPass1Enabled = true,
            fastThinkingEnabled = true
        )
        assertEquals(
            SummaryModelCatalog.DEEPSEEK_V3_FREE,
            defaultSettings.pass1ModelSlug(SummaryModelCatalog.DEEPSEEK_V3_FREE)
        )
        assertEquals(
            SummaryModelCatalog.OPENROUTER_FREE_AUTO,
            defaultSettings.pass1ModelSlug(SummaryModelCatalog.OPENROUTER_FREE_AUTO)
        )

        val (p1, p2) = FullBookSummaryEngine.buildSummaryRouting(
            settings = defaultSettings,
            overrideSlug = null,
            openRouterKeyAvailable = true,
            byokOpenRouterModelSlug = SummaryModelCatalog.DEEPSEEK_V3_FREE
        )
        assertNotNull(p1)
        assertNotNull(p2)
        assertEquals(SummaryModelCatalog.DEEPSEEK_V3_FREE, p2!!.modelSlug)
        assertEquals(SummaryModelCatalog.DEEPSEEK_V3_FREE, p1!!.modelSlug)
    }

    @Test
    fun compactBeatSheetsForBlueprint_capsOversizedInputAndPreservesFinalBatchHeader() {
        val sheets = (0 until 30).map { idx ->
            val startP = idx * 10 + 1
            val endP = startP + 9
            "[PAGES $startP-$endP BEAT SHEET]\n" + "Key event happened in chapter ${idx + 1}. ".repeat(110)
        }
        val rawLength = sheets.joinToString("\n\n").length
        assertTrue("Expected raw beat sheets > 100k chars, was $rawLength", rawLength > 100_000)

        val compacted = FullBookSummaryEngine.compactBeatSheetsForBlueprint(sheets, maxTotalChars = 68_000)
        assertTrue("Expected compacted length <= 68500, was ${compacted.length}", compacted.length <= 68_500)
        assertTrue(compacted.contains("[PAGES 1-10 BEAT SHEET]"))
        assertTrue(compacted.contains("[PAGES 291-300 BEAT SHEET]"))
    }

    @Test
    fun epubHtmlToRichBlocks_splitsDivChapterIntoSeparateParagraphBlocks() {
        val html = """
            <html><body>
              <div class="chapter">
                <h2>Chapter One</h2>
                <p>First paragraph of the novel with enough length.</p>
                <p>Second paragraph of the novel with enough length.</p>
              </div>
            </body></html>
        """.trimIndent()
        val blocks = EpubBookSession.htmlToRichBlocks(html)
        val paragraphs = blocks.filterIsInstance<EpubContentBlock.Paragraph>()
        assertEquals(2, paragraphs.size)
        assertTrue(paragraphs[0].plainText.startsWith("First paragraph"))
        assertTrue(paragraphs[1].plainText.startsWith("Second paragraph"))
    }

    @Test
    fun dualApiOrchestrator_cancelsSiblingWorkersPromptlyOnFatalError() = runBlocking {
        val orchestrator = DualApiOrchestrator(
            geminiAvailable = true,
            openRouterAvailable = false,
            geminiMaxConcurrency = 3,
            delayFn = {}
        )
        val siblingCancelled = AtomicBoolean(false)
        val started = System.currentTimeMillis()
        var thrown: Throwable? = null
        try {
            orchestrator.executeOrderedBatch(
                tasks = listOf(
                    DualIndexedTask(0, "fatal"),
                    DualIndexedTask(1, "slow1"),
                    DualIndexedTask(2, "slow2")
                )
            ) { _, task ->
                if (task.index == 0) {
                    delay(80L)
                    throw IllegalArgumentException("fatal error")
                } else {
                    try {
                        delay(10_000L)
                    } catch (ce: CancellationException) {
                        siblingCancelled.set(true)
                        throw ce
                    }
                    "late"
                }
            }
        } catch (t: Throwable) {
            thrown = t
        }
        val elapsed = System.currentTimeMillis() - started
        assertNotNull(thrown)
        assertTrue("Expected fatal error to cancel slow siblings promptly, elapsed=${elapsed}ms", elapsed < 4_000L)
        assertTrue("Expected sibling worker to observe CancellationException", siblingCancelled.get())
    }
}
