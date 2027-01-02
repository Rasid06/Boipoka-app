package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.ai.BookScanResult
import com.example.data.ai.SuggestedWord
import com.example.data.audio.TtsPlaybackState
import com.example.ui.theme.BanglaCaptionStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface BookScanUiState {
    data object Idle : BookScanUiState
    data object Scanning : BookScanUiState
    data class Success(val result: BookScanResult) : BookScanUiState
    data class Error(val message: String) : BookScanUiState
}

/**
 * Printed Book & Study Note Camera Scanner Sheet.
 * - Uses zero-permission Android Photo Picker (`PickVisualMedia`) for gallery photos.
 * - Requests runtime `CAMERA` permission only when the user taps Camera Scan.
 * - Uses Gemini Vision OCR + Bangla translation + Vocabulary extraction + TTS + Wordbook save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookScannerSheet(
    scanState: BookScanUiState,
    previewBitmap: Bitmap?,
    ttsState: TtsPlaybackState,
    onBitmapCaptured: (Bitmap) -> Unit,
    onSpeakBangla: (String) -> Unit,
    onStopAudio: () -> Unit,
    onSaveWord: (SuggestedWord) -> Unit,
    onClearResult: () -> Unit,
    onSaveBatchAsPdf: (title: String, pages: List<Bitmap>) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var cameraTempUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }
    var savedWordKeys by remember(scanState) { mutableStateOf(setOf<String>()) }
    var copyFeedback by remember { mutableStateOf<String?>(null) }
    var batchPages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var batchBookTitle by remember { mutableStateOf("Scanned Study Book") }
    var batchAddMode by remember { mutableStateOf(false) }

    fun loadAndSubmitUri(uri: Uri, deleteTempCacheFile: Boolean = false) {
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try {
                    decodeDownsampledBitmap(context, uri, maxDim = 1400)
                } finally {
                    if (deleteTempCacheFile) {
                        val lastSeg = uri.lastPathSegment
                        if (!lastSeg.isNullOrBlank()) {
                            runCatching {
                                val scanFile = java.io.File(java.io.File(context.cacheDir, "camera_scans"), lastSeg)
                                if (scanFile.exists()) scanFile.delete()
                            }
                        }
                    }
                }
            }
            if (bmp != null) {
                permissionNotice = null
                if (batchAddMode) {
                    batchPages = batchPages + bmp
                } else {
                    onBitmapCaptured(bmp)
                }
            } else {
                permissionNotice = "ছবিটি পড়া যায়নি। অনুগ্রহ করে অন্য একটি স্পষ্ট ছবি দিন।"
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            loadAndSubmitUri(uri)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val target = cameraTempUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (success && target != null) {
            loadAndSubmitUri(target, deleteTempCacheFile = true)
        }
        cameraTempUriString = null
    }

    fun launchCameraCapture() {
        val uri = createTempCameraUri(context)
        if (uri == null) {
            permissionNotice = "ক্যামেরা ফাইল তৈরি করা যায়নি। গ্যালারি থেকে ছবি নির্বাচন করুন।"
            return
        }
        cameraTempUriString = uri.toString()
        runCatching {
            takePictureLauncher.launch(uri)
        }.onFailure {
            cameraTempUriString = null
            permissionNotice = "ক্যামেরা অ্যাপ চালু করা যায়নি। গ্যালারি থেকে ছবি নির্বাচন করুন।"
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted: Boolean ->
        if (granted) {
            permissionNotice = null
            launchCameraCapture()
        } else {
            permissionNotice = "ক্যামেরা অনুমতি পাওয়া যায়নি। আপনি চাইলে গ্যালারি থেকে ছবি নির্বাচন করতে পারেন।"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("book_scanner_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.tertiary
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "বই ক্যামেরা স্ক্যানার",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "ছাপা বই বা নোটের ছবি তুললেই বাংলা অনুবাদ ও শব্দার্থ",
                            style = BanglaCaptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("scanner_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close scanner")
                }
            }

            // Dual Action Row: Camera Scan + Zero-Permission Photo Picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            launchCameraCapture()
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("scanner_camera_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ক্যামেরা স্ক্যান", fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("scanner_gallery_button")
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("গ্যালারি ছবি", fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }

            // V14 Multi-Page Batch Camera-to-PDF Book Mode Selector & Queue
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (batchAddMode || batchPages.isNotEmpty()) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scanner_batch_pdf_card")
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "মাল্টি-পেজ PDF বই তৈরি (${batchPages.size} পাতা)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (batchAddMode) {
                                    "এখন ক্যামেরা বা গ্যালারি থেকে একের পর এক পাতা যোগ করুন"
                                } else {
                                    "একাধিক পাতা স্ক্যান করে সরাসরি লাইব্রেরিতে PDF বই বানান"
                                },
                                style = BanglaCaptionStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { batchAddMode = !batchAddMode },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("scanner_toggle_batch_mode")
                        ) {
                            Icon(
                                imageVector = if (batchAddMode) Icons.Default.CheckCircle else Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (batchAddMode) "চালু" else "ব্যাচ মোড", maxLines = 1)
                        }
                    }

                    if (previewBitmap != null && !previewBitmap.isRecycled && batchPages.none { it === previewBitmap }) {
                        OutlinedButton(
                            onClick = { batchPages = batchPages + previewBitmap },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanner_add_preview_to_batch")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("বর্তমান পাতাটি ব্যাচে যোগ করুন")
                        }
                    }

                    if (batchPages.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            batchPages.forEachIndexed { idx, bmp ->
                                Box(
                                    modifier = Modifier
                                        .size(width = 62.dp, height = 84.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                ) {
                                    if (!bmp.isRecycled) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Batch page ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize()
                                        )
                                    }
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(4.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(3.dp)
                                    ) {
                                        Text(
                                            text = "P${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                    Surface(
                                        onClick = { batchPages = batchPages.filterIndexed { i, _ -> i != idx } },
                                        color = MaterialTheme.colorScheme.error,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(2.dp)
                                            .size(20.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Remove page",
                                                tint = MaterialTheme.colorScheme.onError,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = batchBookTitle,
                            onValueChange = { batchBookTitle = it },
                            label = { Text("নতুন PDF বইয়ের নাম") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanner_batch_title_input")
                        )

                        Button(
                            onClick = { onSaveBatchAsPdf(batchBookTitle, batchPages) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanner_save_batch_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${batchPages.size} পাতার PDF বই লাইব্রেরিতে সেভ করুন")
                        }
                    }
                }
            }

            permissionNotice?.let { notice ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Photo Preview
            if (previewBitmap != null && !previewBitmap.isRecycled) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Scanned book page preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                    )
                }
            }

            when (scanState) {
                BookScanUiState.Idle -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "কিভাবে ব্যবহার করবেন",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "১. ছাপা বই, পত্রিকা বা ক্লাস নোটের স্পষ্ট ছবি তুলুন বা গ্যালারি থেকে বেছে নিন।\n২. Gemini Vision AI লেখা পড়ে সাবলীল বাংলা অনুবাদ ও কঠিন শব্দের তালিকা তৈরি করবে।\n৩. যেকোনো শব্দ এক ট্যাপে আপনার Wordbook ও Flashcard-এ সেভ করুন।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }

                BookScanUiState.Scanning -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "পাতাটি স্ক্যান ও বাংলায় অনুবাদ হচ্ছে...",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "OCR টেক্সট, অনুবাদ এবং গুরুত্বপূর্ণ শব্দ বিশ্লেষণ চলছে",
                                    style = BanglaCaptionStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                is BookScanUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = scanState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            OutlinedButton(onClick = onClearResult) {
                                Text("আবার চেষ্টা করুন")
                            }
                        }
                    }
                }

                is BookScanUiState.Success -> {
                    val res = scanState.result
                    val isPlayingScan = ttsState.speaking && ttsState.activeTag == "scanner_bn_audio"

                    // Bangla Translation Result Card
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scanner_result_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "বাংলা অনুবাদ",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.clickable {
                                            if (isPlayingScan) onStopAudio() else onSpeakBangla(res.banglaTranslation)
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isPlayingScan) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                                contentDescription = "Listen Bangla translation",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = if (isPlayingScan) "থামান" else "শুনুন",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.clickable {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("BoiPoka Scan", res.banglaTranslation))
                                            copyFeedback = "অনুবাদ কপি করা হয়েছে"
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = "Copy translation",
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text("কপি", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }

                            Text(
                                text = res.banglaTranslation,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp)
                            )

                            if (res.literaryNotes.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "নোট: ${res.literaryNotes}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            copyFeedback?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Extracted OCR Text preview
                    if (res.extractedText.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "স্ক্যান করা মূল লেখা (OCR)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = res.extractedText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Hard Vocabulary cards with 1-tap Save to Wordbook
                    if (res.keyVocabulary.isNotEmpty()) {
                        Text(
                            text = "গুরুত্বপূর্ণ শব্দাবলি (${res.keyVocabulary.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        res.keyVocabulary.forEach { vocab ->
                            val saved = vocab.word.lowercase() in savedWordKeys
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = vocab.word,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (vocab.partOfSpeech.isNotBlank()) {
                                                Text(
                                                    text = "(${vocab.partOfSpeech})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Text(
                                            text = vocab.banglaMeaning,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (vocab.literaryNote.isNotBlank()) {
                                            Text(
                                                text = vocab.literaryNote,
                                                style = BanglaCaptionStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            if (!saved) {
                                                savedWordKeys = savedWordKeys + vocab.word.lowercase()
                                                onSaveWord(vocab)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (saved) Icons.Default.CheckCircle else Icons.Default.BookmarkAdd,
                                            contentDescription = if (saved) "Saved to Wordbook" else "Save to Wordbook",
                                            tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun createTempCameraUri(context: Context): Uri? {
    return try {
        val dir = File(context.cacheDir, "camera_scans").apply { mkdirs() }
        val file = File(dir, "scan_${System.currentTimeMillis()}.jpg")
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } catch (_: Exception) {
        null
    }
}

private fun decodeDownsampledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    return try {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null
        var sample = 1
        while (origW / sample > maxDim * 2 || origH / sample > maxDim * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    } catch (_: Exception) {
        null
    }
}
