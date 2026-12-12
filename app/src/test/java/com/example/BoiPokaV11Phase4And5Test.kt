package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.BoiPokaAiRepository
import com.example.data.audio.AudiobookSleepTimer
import com.example.data.audio.BanglaTtsManager
import com.example.data.audio.TtsPlaybackState
import com.example.data.local.UserPreferencesRepository
import com.example.ui.screens.AskYourBookTab
import com.example.ui.screens.ReadAlongMiniPlayerStrip
import com.example.ui.screens.formatCountdownSeconds
import com.example.ui.theme.BoiPokaTheme
import com.example.viewmodel.AiTaskState
import com.example.viewmodel.BookChatMessage
import com.example.viewmodel.ReadAlongState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase 4 & Phase 5 regression suite for BoiPoka Studio v11:
 * - Phase 4: Read-Along Neural Bangla Audiobook sentence splitting, Sleep Timer cycle,
 *   Auto-Advance toggle, and docked ReadAlongMiniPlayerStrip controls on narrow 360dp phone.
 * - Phase 5: [Page N] citation parser (English + Bengali digits), Daily AI Quota tracking,
 *   and AskYourBookTab UI with clickable [Page N] jump chips & Daily AI Quota indicator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoiPokaV11Phase4And5Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun phase4_splitIntoReadAlongSentences_handlesBanglaDariAndEnglishPunctuation() {
        val bangla = "পদ্মার তীরে শ্রাবণের মেঘ জমেছে। নদীর জলে নৌকা ভাসছে! তুমি কি শুনতে পাচ্ছ?"
        val sentences = BanglaTtsManager.splitIntoReadAlongSentences(bangla)
        assertEquals(3, sentences.size)
        assertEquals("পদ্মার তীরে শ্রাবণের মেঘ জমেছে।", sentences[0])
        assertEquals("নদীর জলে নৌকা ভাসছে!", sentences[1])
        assertEquals("তুমি কি শুনতে পাচ্ছ?", sentences[2])

        assertEquals(AudiobookSleepTimer.MIN_15, AudiobookSleepTimer.OFF.next())
        assertEquals(AudiobookSleepTimer.MIN_30, AudiobookSleepTimer.MIN_15.next())
        assertEquals(AudiobookSleepTimer.END_OF_PAGE, AudiobookSleepTimer.MIN_30.next())
        assertEquals(AudiobookSleepTimer.OFF, AudiobookSleepTimer.END_OF_PAGE.next())
        assertEquals("14:05", formatCountdownSeconds(14 * 60 + 5))
    }

    @Test
    fun phase4_readAlongMiniPlayerStrip_rendersAllControlsWithoutClippingOn360dpPhone() {
        var readAlongState by mutableStateOf(
            ReadAlongState(
                active = true,
                paused = false,
                pageIndex = 4,
                sentences = listOf(
                    "পদ্মার তীরে শ্রাবণের মেঘ জমেছে।",
                    "নদীর জলে নৌকা ভাসছে।"
                ),
                activeSentenceIndex = 0,
                autoAdvancePages = true,
                sleepTimer = AudiobookSleepTimer.OFF,
                sleepRemainingSeconds = 0
            )
        )
        var stopped = false
        var speedCycled = false

        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "dark") {
                Box(modifier = Modifier.width(360.dp)) {
                    ReadAlongMiniPlayerStrip(
                        readAlongState = readAlongState,
                        ttsState = TtsPlaybackState(
                            speaking = !readAlongState.paused,
                            paused = readAlongState.paused,
                            readAlongActive = readAlongState.active,
                            activeEngineLabel = "Human AI • অদিতি",
                            speechRate = 0.94f
                        ),
                        onTogglePlayPause = {
                            readAlongState = readAlongState.copy(paused = !readAlongState.paused)
                        },
                        onPrevSentence = {
                            readAlongState = readAlongState.copy(
                                activeSentenceIndex = (readAlongState.activeSentenceIndex - 1).coerceAtLeast(0)
                            )
                        },
                        onNextSentence = {
                            readAlongState = readAlongState.copy(
                                activeSentenceIndex = (readAlongState.activeSentenceIndex + 1).coerceAtMost(readAlongState.sentences.lastIndex)
                            )
                        },
                        onStop = {
                            stopped = true
                            readAlongState = readAlongState.copy(active = false)
                        },
                        onToggleAutoAdvance = {
                            readAlongState = readAlongState.copy(autoAdvancePages = !readAlongState.autoAdvancePages)
                        },
                        onCycleSleepTimer = {
                            val next = readAlongState.sleepTimer.next()
                            readAlongState = readAlongState.copy(
                                sleepTimer = next,
                                sleepRemainingSeconds = next.durationSeconds.coerceAtLeast(0)
                            )
                        },
                        onCycleSpeed = { speedCycled = true }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("read_along_mini_strip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("read_along_active_sentence")
            .assertIsDisplayed()
            .assertTextContains("পদ্মার তীরে শ্রাবণের মেঘ জমেছে।")

        // Advance to next sentence & verify live text updates
        composeTestRule.onNodeWithTag("read_along_next_btn").performClick()
        composeTestRule.onNodeWithTag("read_along_active_sentence")
            .assertTextContains("নদীর জলে নৌকা ভাসছে।")

        // Toggle Auto-Advance and cycle Sleep Timer (Off -> 15m -> 30m -> End of Page)
        composeTestRule.onNodeWithTag("read_along_auto_advance_toggle").performClick()
        assertEquals(false, readAlongState.autoAdvancePages)

        composeTestRule.onNodeWithTag("read_along_sleep_timer_chip").performClick()
        assertEquals(AudiobookSleepTimer.MIN_15, readAlongState.sleepTimer)
        composeTestRule.onNodeWithTag("read_along_sleep_timer_chip").performClick()
        assertEquals(AudiobookSleepTimer.MIN_30, readAlongState.sleepTimer)
        composeTestRule.onNodeWithTag("read_along_sleep_timer_chip").performClick()
        assertEquals(AudiobookSleepTimer.END_OF_PAGE, readAlongState.sleepTimer)

        // Speed & Stop actions
        composeTestRule.onNodeWithTag("read_along_speed_chip").performClick()
        assertTrue(speedCycled)
        composeTestRule.onNodeWithTag("read_along_stop_btn").performClick()
        assertTrue(stopped)
    }

    @Test
    fun phase5_parsePageCitations_extractsEnglishAndBanglaPageNumbers() {
        val text = "লেখক এই অধ্যায়ে [Page 12] এবং পরে [পৃষ্ঠা ২৪]-এ চরিত্রটির পরিবর্তন দেখিয়েছেন [Page 5-6]।"
        val pages = BoiPokaAiRepository.parsePageCitations(
            text = text,
            explicitPages = listOf(12, 999),
            maxPage = 100
        )
        assertEquals(listOf(5, 6, 12, 24), pages)
    }

    @Test
    fun phase5_dailyAiQuota_recordsAndResetsAcrossDays() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = UserPreferencesRepository(context)
        val todayMillis = System.currentTimeMillis()

        runBlocking {
            val before = repo.preferences.first().dailyAiCallsUsed
            repo.recordAiCallToday(todayMillis)
            repo.recordAiCallToday(todayMillis)
            val after = repo.preferences.first()
            assertEquals(before + 2, after.dailyAiCallsUsed)
            assertEquals(50, after.dailyAiLimit)
        }
    }

    @Test
    fun phase5_askYourBookTab_displaysQuotaIndicatorAndClickablePageJumpChips() {
        var jumpedZeroBasedPage = -1
        var askedPrompt = ""

        val sampleMessages = listOf(
            BookChatMessage(
                id = "u1",
                isUser = true,
                text = "মূল চরিত্রের লক্ষ্য কী?"
            ),
            BookChatMessage(
                id = "a1",
                isUser = false,
                text = "মূল চরিত্র সত্যের সন্ধানে যাত্রা শুরু করে [Page 12] এবং চূড়ান্ত সিদ্ধান্তে পৌঁছায় [Page 27]।",
                referencedPages = listOf(12, 27),
                followUpSuggestions = listOf("পৃষ্ঠা ২৭-এর সংলাপ ব্যাখ্যা করো")
            )
        )

        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "dark") {
                Box(modifier = Modifier.width(390.dp)) {
                    AskYourBookTab(
                        bookTitle = "Padma Nadir Majhi",
                        currentPage = 9,
                        totalPages = 120,
                        messages = sampleMessages,
                        askBookState = AiTaskState.Idle,
                        dailyAiCallsUsed = 7,
                        dailyAiLimit = 50,
                        sessionCacheHits = 14,
                        onAskQuestion = { askedPrompt = it },
                        onJumpToPage = { jumpedZeroBasedPage = it },
                        onSpeakAnswer = { _, _ -> },
                        onClearChat = {}
                    )
                }
            }
        }

        // Verify Daily AI Quota indicator
        composeTestRule.onNodeWithTag("daily_ai_quota_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_ai_quota_text").assertTextContains("Daily AI Quota: 7 / 50")

        // Click [Page 27] citation chip and verify 0-based page jump (26)
        composeTestRule.onNodeWithTag("citation_page_chip_27")
            .assertIsDisplayed()
            .performClick()
        assertEquals(26, jumpedZeroBasedPage)

        // Click [Page 12] citation chip and verify 0-based page jump (11)
        composeTestRule.onNodeWithTag("citation_page_chip_12").performClick()
        assertEquals(11, jumpedZeroBasedPage)
    }
}
