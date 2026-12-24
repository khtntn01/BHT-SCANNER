package com.bht.scanner.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowCircleLeft
import androidx.compose.material.icons.filled.ArrowCircleRight
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.data.AppSettings
import com.bht.scanner.data.PdfExportOptions
import com.bht.scanner.data.PdfPageSize
import com.bht.scanner.data.PdfQuality
import com.bht.scanner.data.ScanDocument
import com.bht.scanner.data.ScannedPage
import com.bht.scanner.data.SignatureItem
import com.bht.scanner.ui.components.EmptyStateView
import com.bht.scanner.ui.components.LocalBitmapImage
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.AiScanAssistant
import com.bht.scanner.util.ImageProcessor
import com.bht.scanner.util.OcrHelper
import com.bht.scanner.util.PdfAndShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DocumentDetailScreen(
    document: ScanDocument,
    signatures: List<SignatureItem>,
    settings: AppSettings,
    showCompletePromptOnStart: Boolean = false,
    onDismissCompletePrompt: () -> Unit = {},
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddPagesFromCamera: () -> Unit,
    onAddPagesFromGallery: (List<Uri>) -> Unit,
    onEditPage: (ScannedPage) -> Unit,
    onUpdatePage: (ScannedPage) -> Unit,
    onDeletePage: (String) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onOpenSignaturePad: () -> Unit,
    onRecordHistory: (actionLabel: String, format: String, sizeBytes: Long) -> Unit = { _, _, _ -> },
    createOutputFile: (String) -> File
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var refreshTick by remember { mutableIntStateOf(0) }
    var isBusy by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showPdfDialog by remember { mutableStateOf(false) }
    var showOcrDialog by remember { mutableStateOf(false) }
    var ocrDialogText by remember { mutableStateOf("") }
    var showWatermarkDialog by remember { mutableStateOf(false) }
    var showSignaturePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCompleteDialog by remember(showCompletePromptOnStart) { mutableStateOf(showCompletePromptOnStart) }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(15)
    ) { uris ->
        if (uris.isNotEmpty()) onAddPagesFromGallery(uris)
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { document.pages.size.coerceAtLeast(1) }
    )

    val currentPage: ScannedPage? = document.pages.getOrNull(pagerState.currentPage)

    val signaturePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val page = document.pages.getOrNull(pagerState.currentPage)
        if (uri != null && page != null) {
            scope.launch {
                isBusy = true
                val newPath = withContext(Dispatchers.IO) {
                    val pageBmp = ImageProcessor.decodeSampledBitmapFromFile(page.processedPath, 2800)
                        ?: return@withContext null
                    val rawSig = ImageProcessor.decodeSampledBitmapFromUri(context, uri, 1600)
                        ?: run { pageBmp.recycle(); return@withContext null }
                    val cleanSig = ImageProcessor.extractCleanSignatureFromPhoto(rawSig)
                    if (cleanSig !== rawSig) rawSig.recycle()
                    val merged = ImageProcessor.stampSignature(
                        page = pageBmp,
                        signature = cleanSig,
                        centerXRatio = 0.72f,
                        centerYRatio = 0.84f,
                        widthRatio = 0.34f
                    )
                    val out = createOutputFile("signed")
                    ImageProcessor.saveBitmapJpeg(merged, out, 95)
                    pageBmp.recycle()
                    cleanSig.recycle()
                    merged.recycle()
                    out.absolutePath
                }
                if (newPath != null) {
                    onUpdatePage(page.copy(processedPath = newPath))
                    refreshTick++
                    Toast.makeText(context, "Đã tách nền & chèn ảnh chữ ký!", Toast.LENGTH_SHORT).show()
                }
                isBusy = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top App Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại")
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showRenameDialog = true }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = document.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Đổi tên",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (document.pages.isEmpty()) "0 trang"
                        else "Trang ${pagerState.currentPage + 1} / ${document.pages.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (document.isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                        contentDescription = "Yêu thích",
                        tint = if (document.isFavorite) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { showPdfDialog = true },
                    enabled = document.pages.isNotEmpty()
                ) {
                    Icon(
                        Icons.Default.PictureAsPdf,
                        contentDescription = "Xuất PDF",
                        tint = BhtTealPrimary
                    )
                }
            }
        }

        // Main pager area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF1A2224)),
            contentAlignment = Alignment.Center
        ) {
            if (document.pages.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Default.AddAPhoto,
                    title = "Tài liệu chưa có trang nào",
                    subtitle = "Chụp trang mới bằng camera hoặc nhập ảnh từ thư viện.",
                    actionText = "Quét trang mới",
                    onAction = onAddPagesFromCamera
                )
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { pageIndex ->
                    val page = document.pages[pageIndex]
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LocalBitmapImage(
                            path = page.processedPath,
                            contentDescription = "Trang ${pageIndex + 1}",
                            contentScale = ContentScale.Fit,
                            maxDim = 1800,
                            refreshKey = "${page.id}_${page.processedPath}_$refreshTick",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }
                }

                // Move left/right quick pills when multiple pages exist
                if (document.pages.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                val idx = pagerState.currentPage
                                if (idx > 0) {
                                    onMovePage(idx, idx - 1)
                                    scope.launch { pagerState.animateScrollToPage(idx - 1) }
                                }
                            },
                            enabled = pagerState.currentPage > 0,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.ArrowCircleLeft, contentDescription = "Sang trái", tint = Color.White)
                        }
                        Text(
                            text = "Thứ tự ${pagerState.currentPage + 1}/${document.pages.size}",
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        IconButton(
                            onClick = {
                                val idx = pagerState.currentPage
                                if (idx < document.pages.lastIndex) {
                                    onMovePage(idx, idx + 1)
                                    scope.launch { pagerState.animateScrollToPage(idx + 1) }
                                }
                            },
                            enabled = pagerState.currentPage < document.pages.lastIndex,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.ArrowCircleRight, contentDescription = "Sang phải", tint = Color.White)
                        }
                    }
                }
            }

            if (isBusy) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = Color(0xFF1DE9B6))
                        Spacer(Modifier.height(10.dp))
                        Text("Đang xử lý...", color = Color.White, fontSize = 13.sp)
                    }
                }
            }
        }

        // Bottom Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                // Page tool actions row (scrollable)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DetailActionItem(Icons.Default.AddAPhoto, "Thêm trang") {
                        onAddPagesFromCamera()
                    }
                    DetailActionItem(Icons.Default.AddPhotoAlternate, "Nhập ảnh") {
                        galleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                    DetailActionItem(Icons.Default.Crop, "Cắt / Lọc", enabled = currentPage != null) {
                        currentPage?.let(onEditPage)
                    }
                    DetailActionItem(Icons.Default.RotateRight, "Xoay 90°", enabled = currentPage != null) {
                        val page = currentPage ?: return@DetailActionItem
                        scope.launch {
                            isBusy = true
                            val newPath = withContext(Dispatchers.IO) {
                                val bmp = ImageProcessor.decodeSampledBitmapFromFile(page.processedPath, 2000)
                                    ?: return@withContext null
                                val rot = ImageProcessor.rotateBitmap(bmp, 90f)
                                val out = createOutputFile("rot")
                                ImageProcessor.saveBitmapJpeg(rot, out, 90)
                                bmp.recycle()
                                rot.recycle()
                                out.absolutePath
                            }
                            if (newPath != null) {
                                onUpdatePage(page.copy(processedPath = newPath, rotationDeg = (page.rotationDeg + 90) % 360))
                                refreshTick++
                            }
                            isBusy = false
                        }
                    }
                    DetailActionItem(Icons.Default.TextSnippet, "OCR chữ", enabled = currentPage != null) {
                        val page = currentPage ?: return@DetailActionItem
                        scope.launch {
                            isBusy = true
                            val text = if (settings.hasValidAiKey) {
                                val bmp = withContext(Dispatchers.IO) {
                                    ImageProcessor.decodeSampledBitmapFromFile(page.processedPath, 2800)
                                }
                                val aiText = if (bmp != null) {
                                    val res = AiScanAssistant.extractExactOcrWithAi(
                                        settings.aiProvider,
                                        settings.aiApiKey,
                                        settings.aiModel,
                                        settings.useLatestStrongestAi,
                                        bmp
                                    )
                                    bmp.recycle()
                                    res.getOrNull()
                                } else null
                                if (!aiText.isNullOrBlank()) aiText
                                else withContext(Dispatchers.IO) { OcrHelper.extractTextFromFile(page.processedPath) }
                            } else {
                                withContext(Dispatchers.IO) {
                                    OcrHelper.extractTextFromFile(page.processedPath)
                                }
                            }
                            isBusy = false
                            ocrDialogText = text.ifBlank { page.ocrText }
                            if (text.isNotBlank()) {
                                onUpdatePage(page.copy(ocrText = text))
                            }
                            showOcrDialog = true
                        }
                    }
                    DetailActionItem(Icons.Default.Draw, "Chữ ký", enabled = currentPage != null) {
                        showSignaturePicker = true
                    }
                    DetailActionItem(Icons.Default.BrandingWatermark, "Đóng dấu", enabled = currentPage != null) {
                        showWatermarkDialog = true
                    }
                    DetailActionItem(Icons.Default.Download, "Lưu ảnh", enabled = currentPage != null) {
                        val page = currentPage ?: return@DetailActionItem
                        scope.launch {
                            isBusy = true
                            val ok = PdfAndShareUtils.saveImageToGallery(
                                context,
                                page.processedPath,
                                "${document.title}_p${pagerState.currentPage + 1}.jpg"
                            )
                            if (ok) onRecordHistory("Đã lưu ảnh JPG", "JPG", 0L)
                            isBusy = false
                            Toast.makeText(
                                context,
                                if (ok) "Đã lưu ảnh vào thư viện Pictures/BHT Scanner" else "Lưu ảnh thất bại",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    DetailActionItem(Icons.Default.Delete, "Xóa trang", enabled = currentPage != null, tint = MaterialTheme.colorScheme.error) {
                        showDeleteConfirm = true
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Primary export / share bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onRecordHistory("Đã chia sẻ ảnh", "JPG", 0L)
                            PdfAndShareUtils.shareMultipleImages(
                                context,
                                document.pages.map { it.processedPath },
                                "Chia sẻ ảnh tài liệu"
                            )
                        },
                        enabled = document.pages.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chia sẻ ảnh")
                    }
                    Button(
                        onClick = { showPdfDialog = true },
                        enabled = document.pages.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Xuất PDF", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Rename dialog
    if (showRenameDialog) {
        var newName by remember { mutableStateOf(document.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Đổi tên tài liệu") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Tên tài liệu") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRename(newName)
                    showRenameDialog = false
                }) { Text("Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Hủy") }
            }
        )
    }

    // PDF Export Dialog
    if (showPdfDialog) {
        var fileName by remember { mutableStateOf(document.title) }
        var pageSize by remember { mutableStateOf(PdfPageSize.A4) }
        var quality by remember { mutableStateOf(PdfQuality.HIGH) }
        var showPageNumbers by remember { mutableStateOf(true) }
        var watermarkText by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showPdfDialog = false },
            title = { Text("Xuất & Chia sẻ PDF", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("Tên file PDF") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Khổ giấy", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PdfPageSize.entries.forEach { sizeOpt ->
                            FilterChip(
                                selected = pageSize == sizeOpt,
                                onClick = { pageSize = sizeOpt },
                                label = { Text(sizeOpt.label.substringBefore(" "), fontSize = 12.sp) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Chất lượng", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PdfQuality.entries.forEach { qOpt ->
                            FilterChip(
                                selected = quality == qOpt,
                                onClick = { quality = qOpt },
                                label = { Text(qOpt.label.substringBefore(" ("), fontSize = 12.sp) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = watermarkText,
                        onValueChange = { watermarkText = it },
                        label = { Text("Đóng dấu bản quyền (tùy chọn)") },
                        placeholder = { Text("VD: BẢN SAO, BHT SCANNER") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { showPageNumbers = !showPageNumbers }
                    ) {
                        Checkbox(checked = showPageNumbers, onCheckedChange = { showPageNumbers = it })
                        Text("Đánh số trang (Trang 1/${document.pages.size})", fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        showPdfDialog = false
                        scope.launch {
                            isBusy = true
                            val file = PdfAndShareUtils.generatePdf(
                                context,
                                document,
                                PdfExportOptions(fileName, pageSize, quality, showPageNumbers, watermarkText)
                            )
                            val saved = if (file != null) PdfAndShareUtils.savePdfToDownloads(context, file) else false
                            if (saved && file != null) onRecordHistory("Đã tải PDF", "PDF", file.length())
                            isBusy = false
                            Toast.makeText(
                                context,
                                if (saved) "Đã lưu vào Download/BHT Scanner/${file?.name}" else "Xuất PDF thất bại",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }) { Text("Lưu máy") }
                    Button(
                        onClick = {
                            showPdfDialog = false
                            scope.launch {
                                isBusy = true
                                val file = PdfAndShareUtils.generatePdf(
                                    context,
                                    document,
                                    PdfExportOptions(fileName, pageSize, quality, showPageNumbers, watermarkText)
                                )
                                isBusy = false
                                if (file != null) {
                                    onRecordHistory("Đã chia sẻ PDF", "PDF", file.length())
                                    PdfAndShareUtils.shareFile(context, file, "application/pdf", "Chia sẻ PDF")
                                } else {
                                    Toast.makeText(context, "Xuất PDF thất bại", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary)
                    ) { Text("Chia sẻ") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showPdfDialog = false }) { Text("Đóng") }
            }
        )
    }

    // OCR Result Dialog
    if (showOcrDialog) {
        AlertDialog(
            onDismissRequest = { showOcrDialog = false },
            title = { Text("Văn bản trích xuất (OCR)", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = ocrDialogText,
                    onValueChange = { ocrDialogText = it },
                    placeholder = { Text("Không nhận diện được chữ hoặc trang ảnh bị mờ...") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        PdfAndShareUtils.shareText(context, ocrDialogText, "Chia sẻ văn bản OCR")
                    }) { Text("Chia sẻ") }
                    Button(onClick = {
                        PdfAndShareUtils.copyToClipboard(context, "OCR", ocrDialogText, "Đã sao chép văn bản!")
                        currentPage?.let { onUpdatePage(it.copy(ocrText = ocrDialogText)) }
                        showOcrDialog = false
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sao chép")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showOcrDialog = false }) { Text("Đóng") }
            }
        )
    }

    // Watermark Dialog (Add + Remove Watermark)
    if (showWatermarkDialog && currentPage != null) {
        var wmText by remember { mutableStateOf(currentPage.watermarkText.ifBlank { "BẢN SAO" }) }
        AlertDialog(
            onDismissRequest = { showWatermarkDialog = false },
            title = { Text("Dấu bản quyền (Watermark)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = wmText,
                        onValueChange = { wmText = it },
                        label = { Text("Nội dung dấu mờ") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("BẢN SAO", "MẬT", "BHT SCANNER").forEach { preset ->
                            FilterChip(
                                selected = wmText == preset,
                                onClick = { wmText = preset },
                                label = { Text(preset, fontSize = 11.sp) }
                            )
                        }
                    }

                    // Remove Watermark options
                    if (currentPage.watermarkText.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val page = currentPage
                                showWatermarkDialog = false
                                scope.launch {
                                    isBusy = true
                                    val newPath = withContext(Dispatchers.IO) {
                                        val cleanOrig = ImageProcessor.decodeSampledBitmapFromFile(page.originalPath, 2800)
                                            ?: return@withContext null
                                        val reFiltered = ImageProcessor.applyFilter(
                                            cleanOrig,
                                            page.filter,
                                            page.brightness,
                                            page.contrast,
                                            page.saturation,
                                            page.sharpness,
                                            page.warmth
                                        )
                                        val out = createOutputFile("nowm")
                                        ImageProcessor.saveBitmapJpeg(reFiltered, out, 95)
                                        cleanOrig.recycle()
                                        reFiltered.recycle()
                                        out.absolutePath
                                    }
                                    if (newPath != null) {
                                        onUpdatePage(page.copy(processedPath = newPath, watermarkText = ""))
                                        refreshTick++
                                        Toast.makeText(context, "Đã xóa dấu mờ đã thêm!", Toast.LENGTH_SHORT).show()
                                    }
                                    isBusy = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Xóa dấu mờ đã thêm", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val page = currentPage
                            showWatermarkDialog = false
                            scope.launch {
                                isBusy = true
                                val newPath = withContext(Dispatchers.IO) {
                                    val bmp = ImageProcessor.decodeSampledBitmapFromFile(page.processedPath, 2800)
                                        ?: return@withContext null
                                    val cleaned = ImageProcessor.removeLightWatermark(bmp)
                                    val out = createOutputFile("rmwm")
                                    ImageProcessor.saveBitmapJpeg(cleaned, out, 95)
                                    bmp.recycle()
                                    cleaned.recycle()
                                    out.absolutePath
                                }
                                if (newPath != null) {
                                    onUpdatePage(page.copy(processedPath = newPath, watermarkText = ""))
                                    refreshTick++
                                    Toast.makeText(context, "Đã tẩy dấu mờ nhẹ trên ảnh!", Toast.LENGTH_SHORT).show()
                                }
                                isBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Tẩy watermark mờ có sẵn trên ảnh", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val page = currentPage
                    showWatermarkDialog = false
                    scope.launch {
                        isBusy = true
                        val newPath = withContext(Dispatchers.IO) {
                            val bmp = ImageProcessor.decodeSampledBitmapFromFile(page.processedPath, 2800)
                                ?: return@withContext null
                            val stamped = ImageProcessor.applyWatermark(bmp, wmText)
                            val out = createOutputFile("wm")
                            ImageProcessor.saveBitmapJpeg(stamped, out, 95)
                            bmp.recycle()
                            stamped.recycle()
                            out.absolutePath
                        }
                        if (newPath != null) {
                            onUpdatePage(page.copy(processedPath = newPath, watermarkText = wmText))
                            refreshTick++
                        }
                        isBusy = false
                    }
                }) { Text("Đóng dấu") }
            },
            dismissButton = {
                TextButton(onClick = { showWatermarkDialog = false }) { Text("Hủy") }
            }
        )
    }

    // Signature picker dialog
    if (showSignaturePicker && currentPage != null) {
        AlertDialog(
            onDismissRequest = { showSignaturePicker = false },
            title = { Text("Chèn chữ ký vào góc dưới phải") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (signatures.isEmpty()) {
                        Text("Bạn chưa có chữ ký nào. Hãy vẽ chữ ký hoặc chọn ảnh chữ ký từ máy.")
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(signatures) { sig ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.White,
                                    shadowElevation = 2.dp,
                                    modifier = Modifier
                                        .size(width = 130.dp, height = 78.dp)
                                        .clickable {
                                            val page = currentPage
                                            showSignaturePicker = false
                                            scope.launch {
                                                isBusy = true
                                                val newPath = withContext(Dispatchers.IO) {
                                                    val pageBmp = ImageProcessor.decodeSampledBitmapFromFile(page.processedPath, 2800)
                                                        ?: return@withContext null
                                                    val sigBmp = BitmapFactory.decodeFile(sig.filePath)
                                                        ?: return@withContext null
                                                    val merged = ImageProcessor.stampSignature(
                                                        page = pageBmp,
                                                        signature = sigBmp,
                                                        centerXRatio = 0.72f,
                                                        centerYRatio = 0.84f,
                                                        widthRatio = 0.34f
                                                    )
                                                    val out = createOutputFile("signed")
                                                    ImageProcessor.saveBitmapJpeg(merged, out, 95)
                                                    pageBmp.recycle()
                                                    sigBmp.recycle()
                                                    merged.recycle()
                                                    out.absolutePath
                                                }
                                                if (newPath != null) {
                                                    onUpdatePage(page.copy(processedPath = newPath))
                                                    refreshTick++
                                                    Toast.makeText(context, "Đã chèn chữ ký!", Toast.LENGTH_SHORT).show()
                                                }
                                                isBusy = false
                                            }
                                        }
                                ) {
                                    LocalBitmapImage(
                                        path = sig.filePath,
                                        contentDescription = sig.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            showSignaturePicker = false
                            signaturePhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Chèn ảnh chữ ký từ thư viện (tự tách nền)", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showSignaturePicker = false
                    onOpenSignaturePad()
                }) { Text("Vẽ chữ ký mới") }
            },
            dismissButton = {
                TextButton(onClick = { showSignaturePicker = false }) { Text("Đóng") }
            }
        )
    }

    // Delete page confirmation
    if (showDeleteConfirm && currentPage != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Xóa trang này?") },
            text = { Text("Trang ${pagerState.currentPage + 1} sẽ bị xóa khỏi tài liệu.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePage(currentPage.id)
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Xóa") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Hủy") }
            }
        )
    }

    // Scan Complete Modal: immediate Download PDF / Download JPG / Share PDF / Share JPG / Edit
    if (showCompleteDialog && document.pages.isNotEmpty()) {
        var docTitle by remember(document.title) { mutableStateOf(document.title) }
        AlertDialog(
            onDismissRequest = {
                showCompleteDialog = false
                onDismissCompletePrompt()
            },
            title = { Text("Hoàn thành quét tài liệu! ✅", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LocalBitmapImage(
                            path = document.coverPath,
                            contentDescription = docTitle,
                            modifier = Modifier
                                .size(width = 58.dp, height = 74.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            maxDim = 260
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = docTitle,
                                onValueChange = { docTitle = it },
                                label = { Text("Tên file") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${document.pageCount} trang • Giữ nguyên 100% nội dung gốc",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (docTitle != document.title) onRename(docTitle)
                                showCompleteDialog = false
                                onDismissCompletePrompt()
                                scope.launch {
                                    isBusy = true
                                    val pdf = PdfAndShareUtils.generatePdf(
                                        context,
                                        document.copy(title = docTitle),
                                        PdfExportOptions(docTitle)
                                    )
                                    val ok = pdf != null && PdfAndShareUtils.savePdfToDownloads(context, pdf)
                                    if (ok && pdf != null) onRecordHistory("Đã tải PDF", "PDF", pdf.length())
                                    isBusy = false
                                    Toast.makeText(
                                        context,
                                        if (ok) "Đã tải PDF về Download/BHT Scanner/${pdf?.name}"
                                        else "Tải PDF thất bại",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tải PDF", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = {
                                if (docTitle != document.title) onRename(docTitle)
                                showCompleteDialog = false
                                onDismissCompletePrompt()
                                scope.launch {
                                    isBusy = true
                                    val pdf = PdfAndShareUtils.generatePdf(
                                        context,
                                        document.copy(title = docTitle),
                                        PdfExportOptions(docTitle)
                                    )
                                    isBusy = false
                                    if (pdf != null) {
                                        onRecordHistory("Đã chia sẻ PDF", "PDF", pdf.length())
                                        PdfAndShareUtils.shareFile(context, pdf, "application/pdf", "Chia sẻ PDF")
                                    } else {
                                        Toast.makeText(context, "Không tạo được PDF", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Chia sẻ PDF", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (docTitle != document.title) onRename(docTitle)
                                showCompleteDialog = false
                                onDismissCompletePrompt()
                                scope.launch {
                                    isBusy = true
                                    var savedCount = 0
                                    document.pages.forEachIndexed { idx, p ->
                                        if (PdfAndShareUtils.saveImageToGallery(
                                                context,
                                                p.processedPath,
                                                "${docTitle}_p${idx + 1}.jpg"
                                            )
                                        ) savedCount++
                                    }
                                    if (savedCount > 0) onRecordHistory("Đã lưu ảnh JPG", "JPG", 0L)
                                    isBusy = false
                                    Toast.makeText(
                                        context,
                                        "Đã tải $savedCount/${document.pages.size} ảnh vào Pictures/BHT Scanner",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Tải ảnh JPG", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = {
                                if (docTitle != document.title) onRename(docTitle)
                                showCompleteDialog = false
                                onDismissCompletePrompt()
                                onRecordHistory("Đã chia sẻ ảnh", "JPG", 0L)
                                PdfAndShareUtils.shareMultipleImages(
                                    context,
                                    document.pages.map { it.processedPath },
                                    "Chia sẻ ảnh tài liệu"
                                )
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Chia sẻ ảnh", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (docTitle != document.title) onRename(docTitle)
                    showCompleteDialog = false
                    onDismissCompletePrompt()
                }) {
                    Text("Xem & chỉnh sửa từng trang")
                }
            }
        )
    }
}

@Composable
private fun DetailActionItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = if (enabled) tint else tint.copy(alpha = 0.35f)
        )
    }
}
