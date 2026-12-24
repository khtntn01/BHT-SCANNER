package com.bht.scanner.ui.screens

import android.graphics.Bitmap
import android.graphics.PointF
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotationAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.data.AppSettings
import com.bht.scanner.data.ScanFilter
import com.bht.scanner.ui.theme.BhtMintAccent
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.AiScanAssistant
import com.bht.scanner.util.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Auto-detects document boundaries & tilt angle, asks the user to confirm each page
 * before cropping, and supports full manual 4-point perspective editing, deskew, rotation,
 * and CS Scanner-style enhancement filters.
 *
 * Strictly preserves 100% of original document content (AI only suggests coordinates & tilt).
 */
@Composable
fun CropAndFilterScreen(
    sourcePath: String,
    settings: AppSettings,
    initialFilter: ScanFilter = ScanFilter.MAGIC_COLOR,
    initialBrightness: Float = 0f,
    initialContrast: Float = 1f,
    initialSaturation: Float = 1f,
    initialSharpness: Float = 0f,
    initialWarmth: Float = 0f,
    stepLabel: String? = null,
    canSkipPage: Boolean = false,
    onSkipPage: (() -> Unit)? = null,
    onCancel: () -> Unit,
    onSave: (
        processedPath: String,
        originalPath: String,
        filter: ScanFilter,
        brightness: Float,
        contrast: Float,
        saturation: Float,
        sharpness: Float,
        warmth: Float
    ) -> Unit,
    createOutputFile: (prefix: String) -> File
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableIntStateOf(0) } // 0 = Confirm & Crop, 1 = Filter
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var croppedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewSourceRef by remember { mutableStateOf<Bitmap?>(null) }
    var previewSrcBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var normalizedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var baseFilteredPreview by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val filterThumbnails = remember { mutableStateMapOf<ScanFilter, Bitmap>() }
    var compareOriginal by remember { mutableStateOf(false) }

    var isProcessing by remember { mutableStateOf(true) }
    var statusBanner by remember { mutableStateOf("Đang tự nhận diện khung nội dung...") }
    var detectedDeskewDeg by remember { mutableFloatStateOf(0f) }
    var aiTopBow by remember { mutableFloatStateOf(0f) }
    var aiBottomBow by remember { mutableFloatStateOf(0f) }
    var aiLeftBow by remember { mutableFloatStateOf(0f) }
    var aiRightBow by remember { mutableFloatStateOf(0f) }
    var autoDetectedQuad by remember { mutableStateOf(false) }
    var userEditedQuad by remember { mutableStateOf(false) }

    var selectedFilter by remember { mutableStateOf(initialFilter) }
    var brightness by remember { mutableFloatStateOf(initialBrightness) }
    var contrast by remember { mutableFloatStateOf(initialContrast) }
    var saturation by remember { mutableFloatStateOf(initialSaturation) }
    var sharpness by remember { mutableFloatStateOf(initialSharpness) }
    var warmth by remember { mutableFloatStateOf(initialWarmth) }
    var showAdjustSliders by remember { mutableStateOf(initialFilter == ScanFilter.CUSTOM) }

    // Normalized 4-point corners: TL, TR, BR, BL
    val corners = remember {
        mutableStateListOf(
            PointF(0.04f, 0.04f),
            PointF(0.96f, 0.04f),
            PointF(0.96f, 0.96f),
            PointF(0.04f, 0.96f)
        )
    }

    fun applyDetection(det: ImageProcessor.DetectionResult) {
        det.corners.forEachIndexed { i, p -> corners[i] = p }
        detectedDeskewDeg = det.deskewAngleDeg
        autoDetectedQuad = det.detected
        userEditedQuad = false
        statusBanner = buildString {
            append(if (det.detected) "Đã tự nhận diện khung (${det.sourceLabel})" else "Kiểm tra lại khung cắt trước khi xác nhận")
            if (!det.detected && abs(det.deskewAngleDeg) >= 0.8f) {
                append(String.format(" • Lệch %.1f° (sẽ tự cân thẳng)", det.deskewAngleDeg))
            }
        }
    }

    LaunchedEffect(sourcePath) {
        stage = 0
        isProcessing = true
        statusBanner = "Đang tự nhận diện khung & độ nghiêng..."
        val loaded = withContext(Dispatchers.IO) {
            ImageProcessor.decodeSampledBitmapFromFile(sourcePath, 3200)
        }
        baseBitmap = loaded
        if (loaded != null && settings.autoDetectAndDeskew) {
            val localDet = withContext(Dispatchers.IO) {
                ImageProcessor.detectDocumentCorners(loaded)
            }
            applyDetection(localDet)

            // If user configured their own AI API key, refine quad coordinates (read-only!)
            if (settings.hasValidAiKey) {
                statusBanner = if (settings.useLatestStrongestAi)
                    "Đang chọn model AI mới & mạnh nhất (${settings.aiProvider.label}) để căn góc..."
                else
                    "Đang nhờ AI (${settings.aiProvider.label}) tinh chỉnh góc khung..."
                val aiRes = AiScanAssistant.detectDocumentQuadWithAi(
                    provider = settings.aiProvider,
                    apiKey = settings.aiApiKey,
                    model = settings.aiModel,
                    autoSelectStrongest = settings.useLatestStrongestAi,
                    bitmap = loaded
                )
                aiRes.onSuccess { quad ->
                    var currentBmp = loaded
                    if (quad.rotationDeg != 0) {
                        val rotated = withContext(Dispatchers.IO) {
                            ImageProcessor.rotateBitmap(currentBmp, quad.rotationDeg.toFloat())
                        }
                        baseBitmap = rotated
                        currentBmp = rotated
                    }
                    quad.corners.forEachIndexed { i, p -> corners[i] = p }
                    detectedDeskewDeg = quad.deskewAngleDeg
                    aiTopBow = quad.topBow
                    aiBottomBow = quad.bottomBow
                    aiLeftBow = quad.leftBow
                    aiRightBow = quad.rightBow
                    autoDetectedQuad = true
                    userEditedQuad = false
                    statusBanner = quad.note +
                        if (abs(quad.deskewAngleDeg) >= 0.8f)
                            String.format(" (nghiêng %.1f°)", quad.deskewAngleDeg)
                        else ""
                }.onFailure {
                    // Gracefully keep local detection result
                    statusBanner += " • (Không gọi được AI, dùng nhận diện trên máy)"
                }
            }
        } else {
            statusBanner = "Xác nhận khung cắt hoặc kéo 4 góc để chỉnh sửa"
        }
        isProcessing = false
    }

    // Prepare preview-sized bitmap, illumination-normalized B&W cache, and live filter thumbnails once after crop
    LaunchedEffect(croppedBitmap, stage) {
        val src = croppedBitmap ?: return@LaunchedEffect
        if (stage != 1) return@LaunchedEffect
        if (previewSourceRef !== src) {
            previewSourceRef = src
            isProcessing = true
            val (scaled, norm) = withContext(Dispatchers.IO) {
                val sc = if (maxOf(src.width, src.height) > 1150) {
                    val ratio = 1150f / maxOf(src.width, src.height)
                    Bitmap.createScaledBitmap(
                        src,
                        (src.width * ratio).toInt().coerceAtLeast(16),
                        (src.height * ratio).toInt().coerceAtLeast(16),
                        true
                    )
                } else src
                val nm = ImageProcessor.normalizeIllumination(sc)
                sc to nm
            }
            previewSrcBitmap = scaled
            normalizedPreviewBitmap = norm
            filterThumbnails.clear()
            isProcessing = false

            // Generate live miniature thumbnails for every filter preset asynchronously
            withContext(Dispatchers.Default) {
                val thumbMax = 108f
                val tScale = thumbMax / maxOf(src.width, src.height).coerceAtLeast(1)
                val tw = (src.width * tScale).toInt().coerceAtLeast(24)
                val th = (src.height * tScale).toInt().coerceAtLeast(24)
                val miniSrc = Bitmap.createScaledBitmap(src, tw, th, true)
                ScanFilter.entries.forEach { preset ->
                    val thumb = ImageProcessor.applyBaseFilter(miniSrc, preset)
                    filterThumbnails[preset] = thumb
                }
                if (miniSrc !== src) miniSrc.recycle()
            }
        }
    }

    // Recompute base preset preview ONLY when selectedFilter or previewSrcBitmap changes
    LaunchedEffect(previewSrcBitmap, selectedFilter, stage) {
        if (stage != 1) return@LaunchedEffect
        val src = previewSrcBitmap ?: return@LaunchedEffect
        val isBw = selectedFilter == ScanFilter.BLACK_WHITE || selectedFilter == ScanFilter.HIGH_CONTRAST_BW
        if (isBw) {
            baseFilteredPreview = null
            return@LaunchedEffect
        }
        isProcessing = true
        baseFilteredPreview = withContext(Dispatchers.Default) {
            ImageProcessor.applyBaseFilter(src, selectedFilter)
        }
        isProcessing = false
    }

    // Instant real-time adjustment updates (<10ms) with ZERO blocking spinner while dragging sliders
    LaunchedEffect(
        previewSrcBitmap,
        normalizedPreviewBitmap,
        baseFilteredPreview,
        selectedFilter,
        brightness,
        contrast,
        saturation,
        sharpness,
        warmth,
        stage
    ) {
        if (stage != 1) return@LaunchedEffect
        val isBw = selectedFilter == ScanFilter.BLACK_WHITE || selectedFilter == ScanFilter.HIGH_CONTRAST_BW
        if (isBw) {
            val norm = normalizedPreviewBitmap ?: return@LaunchedEffect
            previewBitmap = withContext(Dispatchers.Default) {
                ImageProcessor.applyBwFromNormalized(norm, selectedFilter, brightness, contrast, sharpness, warmth)
            }
        } else {
            val base = baseFilteredPreview ?: return@LaunchedEffect
            previewBitmap = withContext(Dispatchers.Default) {
                ImageProcessor.applyCustomAdjustments(base, brightness, contrast, saturation, sharpness, warmth)
            }
        }
    }

    fun performCropAndAdvance() {
        val bmp = baseBitmap ?: return
        scope.launch {
            isProcessing = true
            croppedBitmap = withContext(Dispatchers.IO) {
                val warped = ImageProcessor.perspectiveCropWithCurve(
                    source = bmp,
                    corners = corners.toList(),
                    topBow = aiTopBow,
                    bottomBow = aiBottomBow,
                    leftBow = aiLeftBow,
                    rightBow = aiRightBow,
                    flattenWave = true
                )
                // Perspective crop + curve mesh already straightens tilted & curved pages;
                // only run text-line deskew if frame was left near full-frame/axis-aligned.
                val shouldDeskew = settings.autoDetectAndDeskew && !autoDetectedQuad && !userEditedQuad
                val postAngle = if (shouldDeskew) ImageProcessor.estimateDeskewAngle(warped) else 0f
                if (abs(postAngle) >= 1.2f) {
                    val straightened = ImageProcessor.deskewBitmap(warped, postAngle)
                    warped.recycle()
                    straightened
                } else warped
            }
            stage = 1
            isProcessing = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1415))
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = {
                if (stage == 1) stage = 0 else onCancel()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = Color.White)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(
                    text = if (stage == 0) "Xác nhận khung cắt" else "Bộ lọc tài liệu",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                if (stepLabel != null) {
                    Text(
                        text = stepLabel,
                        color = BhtMintAccent,
                        fontSize = 12.sp
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .padding(3.dp)
            ) {
                IconButton(
                    onClick = { stage = 0 },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (stage == 0) BhtTealPrimary else Color.Transparent)
                ) {
                    Icon(Icons.Default.Crop, contentDescription = "Cắt", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = { if (stage == 0) performCropAndAdvance() },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (stage == 1) BhtTealPrimary else Color.Transparent)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "Bộ lọc", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Confirmation / auto-detection status banner
        Surface(
            color = Color(0xFF133330),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (stage == 0) Icons.Default.AutoFixHigh else Icons.Default.Check,
                    contentDescription = null,
                    tint = BhtMintAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (stage == 0) statusBanner
                    else "Bản gốc được giữ nguyên nội dung • Có thể quay lại chỉnh sửa khung bất kỳ lúc nào",
                    color = Color(0xFFE0F2F1),
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Canvas Preview Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            if (stage == 0 && baseBitmap != null) {
                CropCanvasEditor(
                    bitmap = baseBitmap!!,
                    corners = corners,
                    onCornersEdited = {
                        userEditedQuad = true
                        statusBanner = "Đang chỉnh sửa khung thủ công • Kéo góc để khớp sát tài liệu"
                    }
                )
            } else if (stage == 1 && (previewBitmap != null || croppedBitmap != null)) {
                val displayBmp = if (compareOriginal) croppedBitmap else (previewBitmap ?: croppedBitmap)
                if (displayBmp != null) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            bitmap = displayBmp.asImageBitmap(),
                            contentDescription = "Xem trước bộ lọc",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (compareOriginal) BhtTealPrimary else Color.Black.copy(alpha = 0.58f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clickable { compareOriginal = !compareOriginal }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    Icons.Default.Compare,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (compareOriginal) "Đang xem ảnh gốc" else "So sánh gốc",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            if (isProcessing) {
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = BhtMintAccent)
                        Spacer(Modifier.height(8.dp))
                        Text("Đang xử lý...", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        }

        // Bottom Controls
        Surface(
            color = Color(0xFF172224),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            if (stage == 0) {
                Column(modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CropToolAction(Icons.Default.AutoFixHigh, "Tự nhận diện") {
                            val bmp = baseBitmap ?: return@CropToolAction
                            scope.launch {
                                isProcessing = true
                                val det = withContext(Dispatchers.IO) {
                                    ImageProcessor.detectDocumentCorners(bmp)
                                }
                                applyDetection(det)
                                isProcessing = false
                            }
                        }
                        if (settings.hasValidAiKey) {
                            CropToolAction(Icons.Default.AutoAwesome, "AI căn khung", tint = Color(0xFFFFD54F)) {
                                val bmp = baseBitmap ?: return@CropToolAction
                                scope.launch {
                                    isProcessing = true
                                    val res = AiScanAssistant.detectDocumentQuadWithAi(
                                        settings.aiProvider,
                                        settings.aiApiKey,
                                        settings.aiModel,
                                        settings.useLatestStrongestAi,
                                        bmp
                                    )
                                    res.onSuccess { quad ->
                                        if (quad.rotationDeg != 0) {
                                            baseBitmap = withContext(Dispatchers.IO) {
                                                ImageProcessor.rotateBitmap(bmp, quad.rotationDeg.toFloat())
                                            }
                                        }
                                        quad.corners.forEachIndexed { i, p -> corners[i] = p }
                                        detectedDeskewDeg = quad.deskewAngleDeg
                                        aiTopBow = quad.topBow
                                        aiBottomBow = quad.bottomBow
                                        aiLeftBow = quad.leftBow
                                        aiRightBow = quad.rightBow
                                        autoDetectedQuad = true
                                        userEditedQuad = false
                                        statusBanner = quad.note
                                    }.onFailure { err ->
                                        Toast.makeText(context, "AI lỗi: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                    isProcessing = false
                                }
                            }
                        }
                        CropToolAction(Icons.Default.ScreenRotationAlt, "Cân thẳng") {
                            val bmp = baseBitmap ?: return@CropToolAction
                            scope.launch {
                                isProcessing = true
                                val angle = if (abs(detectedDeskewDeg) >= 0.8f) detectedDeskewDeg
                                else withContext(Dispatchers.IO) { ImageProcessor.estimateDeskewAngle(bmp) }
                                if (abs(angle) >= 0.8f) {
                                    baseBitmap = withContext(Dispatchers.IO) {
                                        ImageProcessor.deskewBitmap(bmp, angle)
                                    }
                                    detectedDeskewDeg = 0f
                                    statusBanner = String.format("Đã tự cân thẳng (%.1f°)", angle)
                                } else {
                                    Toast.makeText(context, "Trang đã tương đối thẳng!", Toast.LENGTH_SHORT).show()
                                }
                                isProcessing = false
                            }
                        }
                        CropToolAction(Icons.Default.CropFree, "Toàn ảnh") {
                            corners[0] = PointF(0f, 0f)
                            corners[1] = PointF(1f, 0f)
                            corners[2] = PointF(1f, 1f)
                            corners[3] = PointF(0f, 1f)
                            statusBanner = "Đã chọn toàn bộ khung ảnh"
                        }
                        CropToolAction(Icons.AutoMirrored.Filled.RotateLeft, "Xoay trái") {
                            baseBitmap?.let { bmp ->
                                scope.launch {
                                    baseBitmap = withContext(Dispatchers.IO) {
                                        ImageProcessor.rotateBitmap(bmp, -90f)
                                    }
                                }
                            }
                        }
                        CropToolAction(Icons.AutoMirrored.Filled.RotateRight, "Xoay phải") {
                            baseBitmap?.let { bmp ->
                                scope.launch {
                                    baseBitmap = withContext(Dispatchers.IO) {
                                        ImageProcessor.rotateBitmap(bmp, 90f)
                                    }
                                }
                            }
                        }
                        CropToolAction(Icons.Default.Flip, "Lật ngang") {
                            baseBitmap?.let { bmp ->
                                scope.launch {
                                    baseBitmap = withContext(Dispatchers.IO) {
                                        ImageProcessor.flipHorizontal(bmp)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (canSkipPage && onSkipPage != null) {
                            OutlinedButton(
                                onClick = onSkipPage,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(50.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = Color(0xFFFFAB91))
                                Spacer(Modifier.width(4.dp))
                                Text("Bỏ qua", color = Color(0xFFFFAB91), fontSize = 13.sp)
                            }
                        }
                        Button(
                            onClick = { performCropAndAdvance() },
                            enabled = !isProcessing && baseBitmap != null,
                            colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Xác nhận & Cắt trang", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp)) {
                    if (showAdjustSliders) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 205.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Tùy chỉnh thông số (${selectedFilter.shortLabel})",
                                    color = BhtMintAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                TextButton(
                                    onClick = {
                                        brightness = 0f
                                        contrast = 1f
                                        saturation = 1f
                                        sharpness = 0f
                                        warmth = 0f
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = null,
                                        tint = BhtMintAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Đặt lại", color = BhtMintAccent, fontSize = 11.sp)
                                }
                            }

                            CompactAdjustSlider(
                                label = "Độ sáng",
                                valueText = if (brightness > 0.5f) "+${brightness.toInt()}" else "${brightness.toInt()}",
                                value = brightness,
                                valueRange = -80f..80f,
                                onValueChange = { brightness = it }
                            )
                            CompactAdjustSlider(
                                label = "Độ tương phản",
                                valueText = String.format("%.2fx", contrast),
                                value = contrast,
                                valueRange = 0.4f..2.4f,
                                onValueChange = { contrast = it }
                            )
                            CompactAdjustSlider(
                                label = "Độ đậm màu",
                                valueText = "${(saturation * 100f).toInt()}%",
                                value = saturation,
                                valueRange = 0f..2.2f,
                                onValueChange = { saturation = it }
                            )
                            CompactAdjustSlider(
                                label = "Độ sắc nét",
                                valueText = String.format("+%.2f", sharpness),
                                value = sharpness,
                                valueRange = 0f..2.0f,
                                onValueChange = { sharpness = it }
                            )
                            CompactAdjustSlider(
                                label = "Nhiệt màu",
                                valueText = when {
                                    warmth > 2f -> "Ấm +${warmth.toInt()}"
                                    warmth < -2f -> "Lạnh ${warmth.toInt()}"
                                    else -> "Chuẩn"
                                },
                                value = warmth,
                                valueRange = -50f..50f,
                                onValueChange = { warmth = it }
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ScanFilter.entries.forEach { filter ->
                            val selected = filter == selectedFilter
                            val thumb = filterThumbnails[filter]
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) BhtTealPrimary else Color.White.copy(alpha = 0.08f),
                                modifier = Modifier
                                    .width(72.dp)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) BhtMintAccent else Color.White.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        selectedFilter = filter
                                        compareOriginal = false
                                        if (filter == ScanFilter.CUSTOM) {
                                            showAdjustSliders = true
                                        }
                                    }
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black.copy(alpha = 0.35f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (thumb != null) {
                                            Image(
                                                bitmap = thumb.asImageBitmap(),
                                                contentDescription = filter.label,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (filter == ScanFilter.CUSTOM) Icons.Default.Tune else Icons.Default.AutoAwesome,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.7f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = filter.shortLabel,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val hasActiveCustom = brightness != 0f || contrast != 1f || saturation != 1f || sharpness > 0.02f || warmth != 0f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = when {
                                showAdjustSliders -> BhtTealPrimary.copy(alpha = 0.55f)
                                hasActiveCustom -> BhtMintAccent.copy(alpha = 0.25f)
                                else -> Color.White.copy(alpha = 0.12f)
                            },
                            modifier = Modifier
                                .height(50.dp)
                                .border(
                                    width = if (hasActiveCustom || showAdjustSliders) 1.dp else 0.dp,
                                    color = if (hasActiveCustom || showAdjustSliders) BhtMintAccent else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { showAdjustSliders = !showAdjustSliders }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = null, tint = Color.White)
                                Spacer(Modifier.width(6.dp))
                                Text("Tùy chỉnh", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }

                        Button(
                            onClick = {
                                val src = croppedBitmap ?: return@Button
                                scope.launch {
                                    isProcessing = true
                                    val (procFile, origFile) = withContext(Dispatchers.IO) {
                                        val orig = createOutputFile("orig")
                                        val proc = createOutputFile("proc")
                                        ImageProcessor.saveBitmapJpeg(src, orig, 95)
                                        val finalFiltered = ImageProcessor.applyFilter(
                                            source = src,
                                            filter = selectedFilter,
                                            brightness = brightness,
                                            contrast = contrast,
                                            saturation = saturation,
                                            sharpness = sharpness,
                                            warmth = warmth
                                        )
                                        ImageProcessor.saveBitmapJpeg(finalFiltered, proc, 95)
                                        finalFiltered.recycle()
                                        proc to orig
                                    }
                                    isProcessing = false
                                    onSave(
                                        procFile.absolutePath,
                                        origFile.absolutePath,
                                        selectedFilter,
                                        brightness,
                                        contrast,
                                        saturation,
                                        sharpness,
                                        warmth
                                    )
                                }
                            },
                            enabled = !isProcessing && croppedBitmap != null,
                            colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Xác nhận & Lưu trang", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CropToolAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint.copy(alpha = 0.9f), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun CropCanvasEditor(
    bitmap: Bitmap,
    corners: MutableList<PointF>,
    onCornersEdited: () -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var activeCorner by remember { mutableIntStateOf(-1) }
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it },
        contentAlignment = Alignment.Center
    ) {
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val containerW = boxSize.width.toFloat().coerceAtLeast(1f)
        val containerH = boxSize.height.toFloat().coerceAtLeast(1f)
        val scale = min(containerW / bw, containerH / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val offsetX = (containerW - drawW) / 2f
        val offsetY = (containerH - drawH) / 2f

        Image(
            bitmap = imageBitmap,
            contentDescription = "Ảnh gốc để cắt",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(drawW, drawH, offsetX, offsetY) {
                    detectDragGestures(
                        onDragStart = { pos ->
                            var best = -1
                            var bestDist = 115f
                            corners.forEachIndexed { idx, p ->
                                val px = offsetX + p.x * drawW
                                val py = offsetY + p.y * drawH
                                val d = hypot(pos.x - px, pos.y - py)
                                if (d < bestDist) {
                                    bestDist = d
                                    best = idx
                                }
                            }
                            activeCorner = best
                        },
                        onDragEnd = { activeCorner = -1 },
                        onDragCancel = { activeCorner = -1 },
                        onDrag = { change, _ ->
                            change.consume()
                            if (activeCorner in 0..3) {
                                val nx = ((change.position.x - offsetX) / drawW).coerceIn(0f, 1f)
                                val ny = ((change.position.y - offsetY) / drawH).coerceIn(0f, 1f)
                                corners[activeCorner] = PointF(nx, ny)
                                onCornersEdited()
                            }
                        }
                    )
                }
        ) {
            val pts = corners.map { Offset(offsetX + it.x * drawW, offsetY + it.y * drawH) }
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                lineTo(pts[1].x, pts[1].y)
                lineTo(pts[2].x, pts[2].y)
                lineTo(pts[3].x, pts[3].y)
                close()
            }
            drawPath(path, BhtMintAccent.copy(alpha = 0.14f))
            drawPath(path, BhtMintAccent, style = Stroke(width = 5f))

            pts.forEachIndexed { idx, p ->
                val isSelected = idx == activeCorner
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = if (isSelected) 30f else 24f,
                    center = p
                )
                drawCircle(
                    color = if (isSelected) Color(0xFFFFD54F) else BhtMintAccent,
                    radius = if (isSelected) 22f else 17f,
                    center = p
                )
                drawCircle(
                    color = Color.White,
                    radius = 8f,
                    center = p
                )
            }

            // Corner Magnifier Loupe (2.5x zoom) when dragging a handle
            if (activeCorner in 0..3) {
                val target = corners[activeCorner]
                val loupeRadius = 86f
                val showOnRight = target.x < 0.5f
                val cx = if (showOnRight) size.width - loupeRadius - 20f else loupeRadius + 20f
                val cy = loupeRadius + 20f

                val srcSize = (min(bitmap.width, bitmap.height) * 0.18f).toInt().coerceIn(60, 260)
                val srcX = (target.x * bitmap.width - srcSize / 2f).toInt()
                    .coerceIn(0, (bitmap.width - srcSize).coerceAtLeast(0))
                val srcY = (target.y * bitmap.height - srcSize / 2f).toInt()
                    .coerceIn(0, (bitmap.height - srcSize).coerceAtLeast(0))

                val loupePath = Path().apply {
                    addOval(
                        androidx.compose.ui.geometry.Rect(
                            cx - loupeRadius, cy - loupeRadius,
                            cx + loupeRadius, cy + loupeRadius
                        )
                    )
                }
                drawCircle(Color.Black.copy(alpha = 0.7f), radius = loupeRadius + 5f, center = Offset(cx, cy))
                drawContext.canvas.save()
                drawContext.canvas.clipPath(loupePath)
                drawImage(
                    image = imageBitmap,
                    srcOffset = IntOffset(srcX, srcY),
                    srcSize = IntSize(
                        min(srcSize, bitmap.width - srcX),
                        min(srcSize, bitmap.height - srcY)
                    ),
                    dstOffset = IntOffset((cx - loupeRadius).toInt(), (cy - loupeRadius).toInt()),
                    dstSize = IntSize((loupeRadius * 2).toInt(), (loupeRadius * 2).toInt())
                )
                drawContext.canvas.restore()
                drawCircle(BhtMintAccent, radius = loupeRadius, center = Offset(cx, cy), style = Stroke(width = 5f))
                // Crosshair inside loupe
                drawLine(Color(0xFFFFD54F), Offset(cx - 20f, cy), Offset(cx + 20f, cy), strokeWidth = 3f)
                drawLine(Color(0xFFFFD54F), Offset(cx, cy - 20f), Offset(cx, cy + 20f), strokeWidth = 3f)
            }
        }
    }
}

@Composable
private fun CompactAdjustSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = Color.White, fontSize = 11.sp)
            Text(valueText, color = BhtMintAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.height(30.dp),
            colors = SliderDefaults.colors(
                thumbColor = BhtMintAccent,
                activeTrackColor = BhtTealPrimary,
                inactiveTrackColor = Color.White.copy(alpha = 0.18f)
            )
        )
    }
}
