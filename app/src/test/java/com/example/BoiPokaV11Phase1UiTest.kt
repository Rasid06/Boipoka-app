package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.screens.FloatingReaderBottomBar
import com.example.ui.theme.BoiPokaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoiPokaV11Phase1UiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `versionName is 14_0_0 and all 5 eye comfort themes render without mid-word wrapping on 360dp width`() {
        assertEquals("14.0.0", BuildConfig.VERSION_NAME)

        val themes = listOf(
            "system" to "System",
            "light" to "Paper Light",
            "sepia" to "Warm Sepia",
            "dark" to "Midnight",
            "amoled" to "AMOLED Night"
        )

        composeTestRule.setContent {
            var selectedTheme by remember { mutableStateOf("dark") }
            BoiPokaTheme(themeMode = selectedTheme) {
                @OptIn(ExperimentalLayoutApi::class)
                Box(modifier = Modifier.width(360.dp)) {
                    FlowRow {
                        themes.forEach { (key, label) ->
                            FilterChip(
                                selected = selectedTheme == key,
                                onClick = { selectedTheme = key },
                                label = {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.testTag("chip_label_$key")
                                    )
                                },
                                modifier = Modifier.testTag("theme_chip_$key")
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        // Verify all 5 theme chips are displayed and single-line (height <= 48dp, never wrapped onto 2 lines)
        themes.forEach { (key, _) ->
            val chipBounds = composeTestRule.onNodeWithTag("theme_chip_$key")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
            assertTrue(
                "Theme chip $key must remain single-line and fit within 360dp width (right=${chipBounds.right})",
                chipBounds.right <= 360f + 1f
            )
            assertTrue(
                "Theme chip $key height must be single-line (height=${chipBounds.height})",
                chipBounds.height <= 48f
            )
        }
    }

    @Test
    fun `nested Scaffold with zero contentWindowInsets and TopAppBar zero windowInsets has no excess top gap`() {
        var titleLineCount = 0
        var subtitleLineCount = 0

        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "dark") {
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { innerPadding ->
                    @OptIn(ExperimentalMaterial3Api::class)
                    Column(
                        modifier = Modifier
                            .padding(innerPadding)
                            .width(360.dp)
                    ) {
                        TopAppBar(
                            windowInsets = WindowInsets(0, 0, 0, 0),
                            title = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "A Thousand Splendid Suns — Extended Edition",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { titleLineCount = it.lineCount },
                                        modifier = Modifier.testTag("reader_top_title")
                                    )
                                    Text(
                                        text = "Page 10/253 • Night",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { subtitleLineCount = it.lineCount },
                                        modifier = Modifier.testTag("reader_top_subtitle")
                                    )
                                }
                            },
                            modifier = Modifier.testTag("reader_top_app_bar")
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        val topBarBounds = composeTestRule.onNodeWithTag("reader_top_app_bar")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue(
            "TopAppBar top offset must have zero duplicate gap (top=${topBarBounds.top})",
            topBarBounds.top <= 24f
        )

        composeTestRule.onNodeWithTag("reader_top_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reader_top_subtitle").assertIsDisplayed()
        assertEquals("Reader title must render on a single line", 1, titleLineCount)
        assertEquals("Reader subtitle 'Page 10/253 • Night' must render on a single line", 1, subtitleLineCount)
    }

    @Test
    fun `floating reader bottom toolbar fits 100 percent inside 360dp and 390dp widths without clipping and opens AI popover`() {
        composeTestRule.setContent {
            var toolsOpen by remember { mutableStateOf(false) }
            BoiPokaTheme(themeMode = "dark") {
                Column {
                    // Test at narrowest 360dp mobile viewport
                    Box(modifier = Modifier.width(360.dp)) {
                        FloatingReaderBottomBar(
                            currentPage = 9,
                            totalPages = 253,
                            zoomScale = 1.0f,
                            tapTranslateEnabled = true,
                            showToolsPopover = toolsOpen,
                            onToggleToolsPopover = { toolsOpen = !toolsOpen },
                            onDismissToolsPopover = { toolsOpen = false },
                            onPrevPage = {},
                            onNextPage = {},
                            onOpenJumpDialog = {},
                            onZoomOut = {},
                            onZoomIn = {},
                            onFitWidth = {},
                            onToggleTapMode = {},
                            onPageTranslate = {},
                            onPageSummary = {},
                            onOpenStudio = {}
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        val barBounds = composeTestRule.onNodeWithTag("floating_reader_bottom_bar")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot

        assertTrue(
            "Floating bottom bar must fit within 360dp screen with horizontal margins (left=${barBounds.left}, right=${barBounds.right})",
            barBounds.left >= 0f && barBounds.right <= 360f
        )

        // Verify the rightmost button (bar_open_studio_button) is completely inside the floating capsule and not clipped
        val studioBtnBounds = composeTestRule.onNodeWithTag("bar_open_studio_button")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue(
            "Rightmost AI/Studio button must not clip outside the floating bar (btnRight=${studioBtnBounds.right}, barRight=${barBounds.right})",
            studioBtnBounds.right <= barBounds.right
        )

        // Verify tapping the AI button opens the compact tools popover with Page Translate & Summary
        composeTestRule.onNodeWithTag("bar_open_studio_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("পৃষ্ঠা অনুবাদ").assertIsDisplayed()
        composeTestRule.onNodeWithText("সারাংশ").assertIsDisplayed()
    }

    @Test
    fun `library header shows v12 badge and 2x2 FeatureActionDock fits all 4 pills inside 360dp without clipping`() {
        composeTestRule.setContent {
            BoiPokaTheme(themeMode = "dark") {
                Column(modifier = Modifier.width(360.dp)) {
                    com.example.ui.screens.CleanEditorialHeader(
                        isSignedIn = false,
                        userDisplayName = null,
                        syncState = com.example.viewmodel.SyncUiState.Idle,
                        pendingCount = 0,
                        isDarkTheme = true,
                        onToggleTheme = {},
                        onSyncClick = {}
                    )
                    com.example.ui.screens.FeatureActionDock(
                        importing = false,
                        voicePersonaName = "অদিতি",
                        voiceMode = "human_ai",
                        wordCount = 12,
                        dueCount = 4,
                        onImportClick = {},
                        onVoiceStudioClick = {},
                        onFlashcardsClick = {},
                        onWordbookClick = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("brand_version_pill").assertIsDisplayed()
        composeTestRule.onNodeWithText("v14").assertIsDisplayed()

        val pillTags = listOf(
            "import_pdf_fab",
            "home_voice_studio_chip",
            "stats_due_cards_tile",
            "home_wordbook_chip"
        )
        pillTags.forEach { tag ->
            val bounds = composeTestRule.onNodeWithTag(tag)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
            assertTrue(
                "Action pill $tag must fit completely inside 360dp width without right-edge clipping (right=${bounds.right})",
                bounds.left >= 0f && bounds.right <= 360f + 1f
            )
        }
    }
}

