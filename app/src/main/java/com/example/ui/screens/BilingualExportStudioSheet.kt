package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.PageAiCacheEntity
import com.example.data.local.WordEntryEntity
import com.example.data.pdf.BilingualExportStudio
import com.example.ui.theme.BanglaCaptionStyle
import com.example.ui.theme.MasteryAmber
import com.example.ui.theme.MasteryEmerald
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BilingualExportStudioContent(
    title: String,
    words: List<WordEntryEntity>,
    pageCaches: List<PageAiCacheEntity> = emptyList(),
    onNotice: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val highlightCount = remember(words) { words.count { it.highlightColor.isNotBlank() } }
    val noteCount = remember(words) { words.count { it.personalNote.isNotBlank() } }
    val translatedPageCount = remember(pageCaches) {
        pageCaches.count { it.banglaTranslation.isNotBlank() || it.summaryBangla.isNotBlank() }
    }

    var activeExportType by remember { mutableStateOf("markdown") } // "pdf" | "markdown" | "anki"
    var previewText by remember(title, words, pageCaches) {
        mutableStateOf(
            BilingualExportStudio.buildHighlightsAndNotesMarkdown(title, words, pageCaches)
        )
    }
    var generatedPdfPath by remember { mutableStateOf("") }
    var generatingPdf by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Summary Metrics Pill Row
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ExportMetricPill(label = "${words.size} Words", color = MaterialTheme.colorScheme.primary)
            ExportMetricPill(label = "$highlightCount Highlights", color = MasteryEmerald)
            ExportMetricPill(label = "$noteCount Notes", color = MasteryAmber)
            if (translatedPageCount > 0) {
                ExportMetricPill(label = "$translatedPageCount Pages", color = MaterialTheme.colorScheme.secondary)
            }
        }

        // 3 Bilingual Export Format Buttons
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 1. Side-by-Side Bilingual PDF
            Button(
                onClick = {
                    activeExportType = "pdf"
                    generatingPdf = true
                    scope.launch {
                        val pdfFile = BilingualExportStudio.generateSideBySideBilingualPdf(
                            context = context,
                            title = title,
                            words = words,
                            pageCaches = pageCaches
                        )
                        generatingPdf = false
                        generatedPdfPath = pdfFile.absolutePath
                        val rows = BilingualExportStudio.buildBilingualRows(words, pageCaches)
                        previewText = buildString {
                            appendLine("Generated Side-by-Side Bilingual PDF (${pdfFile.length() / 1024} KB)")
                            appendLine("Path: ${pdfFile.name}")
                            appendLine("Bilingual Rows: ${rows.size}")
                            appendLine("----------------------------------------")
                            rows.take(5).forEach { r ->
                                appendLine("[${r.pageLabel}]")
                                appendLine("LEFT (Source):  ${r.sourceText.replace("\n", " ")}")
                                appendLine("RIGHT (Bangla): ${r.targetText.replace("\n", " ")}")
                                if (r.contextOrNote.isNotBlank()) {
                                    appendLine("NOTE/BADGE:     ${r.contextOrNote}")
                                }
                                appendLine()
                            }
                        }.trim()
                        onNotice("Generated Side-by-Side Bilingual PDF: ${pdfFile.name}")
                    }
                },
                enabled = !generatingPdf,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_bilingual_pdf_button")
            ) {
                if (generatingPdf) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Side-by-Side Bilingual PDF (দ্বিভাষিক PDF)",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }

            // 2. Highlights & Notes Markdown (.md)
            FilledTonalButton(
                onClick = {
                    activeExportType = "markdown"
                    val md = BilingualExportStudio.buildHighlightsAndNotesMarkdown(title, words, pageCaches)
                    previewText = md
                    clipboard.setText(AnnotatedString(md))
                    onNotice("Copied Highlights & Notes Markdown (.md) to clipboard")
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_markdown_button")
            ) {
                Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Highlights & Notes Markdown (.md)",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }

            // 3. Anki Flashcard Deck (.csv)
            OutlinedButton(
                onClick = {
                    activeExportType = "anki"
                    val csv = BilingualExportStudio.buildAnkiCsvExport(words)
                    previewText = csv
                    clipboard.setText(AnnotatedString(csv))
                    onNotice("Copied Anki Spaced-Repetition CSV (${words.size} cards)")
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_anki_csv_button")
            ) {
                Icon(Icons.Default.Style, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Anki Spaced-Repetition Deck (.csv)",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }

        // Live Preview & Copy/Share Box
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("export_studio_preview_box")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (activeExportType) {
                            "pdf" -> "Bilingual PDF Preview"
                            "anki" -> "Anki CSV Preview"
                            else -> "Markdown Notebook Preview"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(previewText))
                                onNotice("Copied export content to clipboard")
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("export_studio_copy_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(
                            onClick = {
                                runCatching {
                                    val mime = if (activeExportType == "anki") "text/csv" else "text/markdown"
                                    val subject = when (activeExportType) {
                                        "pdf" -> "${title}_Bilingual_Summary.txt"
                                        "anki" -> "${title}_Anki_Deck.csv"
                                        else -> "${title}_Highlights_Notes.md"
                                    }
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = mime
                                        putExtra(Intent.EXTRA_SUBJECT, subject)
                                        putExtra(Intent.EXTRA_TEXT, previewText)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share BoiPoka Study Export"))
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("export_studio_share_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (generatedPdfPath.isNotBlank()) {
                    Text(
                        text = "Saved PDF: $generatedPdfPath",
                        style = BanglaCaptionStyle,
                        color = MasteryEmerald,
                        modifier = Modifier.testTag("export_generated_pdf_path")
                    )
                }

                SelectionContainer {
                    Text(
                        text = previewText.take(1800),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 90.dp, max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .testTag("export_studio_preview_text")
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportMetricPill(
    label: String,
    color: androidx.compose.ui.graphics.Color
) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun BilingualExportStudioDialog(
    title: String,
    words: List<WordEntryEntity>,
    pageCaches: List<PageAiCacheEntity> = emptyList(),
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Default.FileDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Bilingual Export Studio",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "দ্বিভাষিক PDF • Highlights Markdown • Anki CSV",
                        style = BanglaCaptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            BilingualExportStudioContent(
                title = title,
                words = words,
                pageCaches = pageCaches,
                onNotice = onNotice
            )
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("export_studio_close_button")
            ) {
                Text("Done")
            }
        },
        modifier = Modifier.testTag("bilingual_export_studio_dialog")
    )
}
