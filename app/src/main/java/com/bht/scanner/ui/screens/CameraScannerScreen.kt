package com.bht.scanner.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.PointF
import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bht.scanner.data.ScanMode
import com.bht.scanner.ui.components.LocalBitmapImage
import com.bht.scanner.ui.theme.BhtMintAccent
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.ImageProcessor
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

@Composable
fun CameraScannerScreen(
    initialMode: ScanMode = ScanMode.DOCUMENT,
    onClose: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onPhotosReady: (paths: List<String>, mode: ScanMode) -> Unit,
    createTempFile: () -> File
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var currentMode by remember { mutableStateOf(initialMode) }
    var flashOn by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(true) }
    var isCapturing by remember { mutableStateOf(false) }
    val capturedPaths = remember { mutableStateListOf<String>() }

    // Live document boundary overlay
    var liveQuad by remember { mutableStateOf<List<PointF>?>(null) }
    val lastAnalyzeMs = remember { AtomicLong(0L) }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            captureExecutor.shutdown()
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(flashOn, camera) {
        camera?.cameraControl?.enableTorch(flashOn)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val imported = mutableListOf<String>()
                uris.forEach { uri ->
                    val dest = createTempFile()
                    if (ImageProcessor.copyUriToFile(context, uri, dest)) {
                        imported.add(dest.absolutePath)
                    }
                }
                if (imported.isNotEmpty()) {
                    onPhotosReady(imported, currentMode)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasCameraPermission) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener({
                        val provider = providerFuture.get()
                        previewView.post {
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                .setJpegQuality(95)
                                .build()
                            imageCapture = capture

                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                val now = System.currentTimeMillis()
                                if (now - lastAnalyzeMs.get() >= 300L) {
                                    lastAnalyzeMs.set(now)
                                    runCatching {
                                        val rawBmp = imageProxy.toBitmap()
                                        val rot = imageProxy.imageInfo.rotationDegrees.toFloat()
                                        val upright = if (rot != 0f) {
                                            ImageProcessor.rotateBitmap(rawBmp, rot).also {
                                                if (it !== rawBmp) rawBmp.recycle()
                                            }
                                        } else rawBmp
                                        val res = ImageProcessor.detectDocumentCorners(
                                            source = upright,
                                            targetMax = 180,
                                            computeDeskew = false
                                        )
                                        upright.recycle()
                                        ContextCompat.getMainExecutor(ctx).execute {
                                            liveQuad = if (res.detected) res.corners else null
                                        }
                                    }
                                }
                                imageProxy.close()
                            }

                            runCatching {
                                provider.unbindAll()
                                val vp = previewView.viewPort
                                camera = if (vp != null) {
                                    val group = UseCaseGroup.Builder()
                                        .addUseCase(preview)
                                        .addUseCase(capture)
                                        .addUseCase(analysis)
                                        .setViewPort(vp)
                                        .build()
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        group
                                    )
                                } else {
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        capture,
                                        analysis
                                    )
                                }
                            }
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )

            // Overlay guide grid, CCCD frame, and real-time detected document quad
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                if (showGrid && currentMode != ScanMode.ID_CARD) {
                    val gridColor = Color.White.copy(alpha = 0.20f)
                    drawLine(gridColor, Offset(w / 3f, h * 0.12f), Offset(w / 3f, h * 0.78f), 1.5f)
                    drawLine(gridColor, Offset(2 * w / 3f, h * 0.12f), Offset(2 * w / 3f, h * 0.78f), 1.5f)
                    drawLine(gridColor, Offset(0f, h * 0.34f), Offset(w, h * 0.34f), 1.5f)
                    drawLine(gridColor, Offset(0f, h * 0.56f), Offset(w, h * 0.56f), 1.5f)
                }

                val quad = liveQuad
                if (quad != null && quad.size == 4) {
                    val pts = quad.map { Offset(it.x * w, it.y * h) }
                    val path = Path().apply {
                        moveTo(pts[0].x, pts[0].y)
                        lineTo(pts[1].x, pts[1].y)
                        lineTo(pts[2].x, pts[2].y)
                        lineTo(pts[3].x, pts[3].y)
                        close()
                    }
                    drawPath(path, BhtMintAccent.copy(alpha = 0.16f))
                    drawPath(path, BhtMintAccent, style = Stroke(width = 6f))
                    pts.forEach { p ->
                        drawCircle(Color.White, radius = 10f, center = p)
                        drawCircle(BhtMintAccent, radius = 6f, center = p)
                    }
                } else if (currentMode == ScanMode.ID_CARD) {
                    val cardW = w * 0.86f
                    val cardH = cardW / 1.586f
                    val left = (w - cardW) / 2f
                    val top = (h - cardH) / 2f - h * 0.04f

                    drawRect(Color.Black.copy(alpha = 0.50f), Offset.Zero, Size(w, top))
                    drawRect(Color.Black.copy(alpha = 0.50f), Offset(0f, top + cardH), Size(w, h - top - cardH))
                    drawRect(Color.Black.copy(alpha = 0.50f), Offset(0f, top), Size(left, cardH))
                    drawRect(Color.Black.copy(alpha = 0.50f), Offset(left + cardW, top), Size(left, cardH))

                    drawRoundRect(
                        color = BhtMintAccent,
                        topLeft = Offset(left, top),
                        size = Size(cardW, cardH),
                        cornerRadius = CornerRadius(24f, 24f),
                        style = Stroke(width = 5f)
                    )
                } else {
                    val padX = w * 0.08f
                    val topY = h * 0.15f
                    val bottomY = h * 0.75f
                    val stroke = Stroke(
                        width = 3.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.55f),
                        topLeft = Offset(padX, topY),
                        size = Size(w - padX * 2, bottomY - topY),
                        cornerRadius = CornerRadius(18f, 18f),
                        style = stroke
                    )
                }
            }
        } else {
            // Permission fallback UI
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    tint = BhtMintAccent,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Cần quyền truy cập Máy ảnh",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Cho phép BHT SCANNER sử dụng camera để quét tài liệu, CCCD và mã QR. Bạn cũng có thể chọn ảnh từ thư viện.",
                    color = Color.White.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary)
                ) {
                    Text("Cấp quyền Camera")
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray)
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Chọn ảnh từ thư viện")
                }
            }
        }

        // Top toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
            ) {
                Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color.White)
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(alpha = 0.55f)
            ) {
                Text(
                    text = when {
                        currentMode == ScanMode.ID_CARD && capturedPaths.isEmpty() -> "Bước 1/2: Chụp MẶT TRƯỚC"
                        currentMode == ScanMode.ID_CARD && capturedPaths.size == 1 -> "Bước 2/2: Chụp MẶT SAU"
                        capturedPaths.isNotEmpty() -> "Đã chụp ${capturedPaths.size} trang"
                        liveQuad != null -> "Đã nhận diện khung ✓"
                        else -> currentMode.label
                    },
                    color = BhtMintAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = { showGrid = !showGrid },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(
                        if (showGrid) Icons.Default.GridOn else Icons.Default.GridOff,
                        contentDescription = "Lưới căn",
                        tint = if (showGrid) BhtMintAccent else Color.White
                    )
                }
                IconButton(
                    onClick = { flashOn = !flashOn },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(
                        if (flashOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = "Đèn flash",
                        tint = if (flashOn) Color(0xFFFFD54F) else Color.White
                    )
                }
            }
        }

        // Bottom controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .navigationBarsPadding()
                .padding(top = 10.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (liveQuad != null) "Đã khóa góc tài liệu — nhấn nút chụp!" else currentMode.hint,
                color = if (liveQuad != null) BhtMintAccent else Color.White.copy(alpha = 0.8f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))

            // Mode strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ScanMode.entries.forEach { mode ->
                    val selected = mode == currentMode
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) BhtTealPrimary else Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.clickable {
                            if (mode == ScanMode.QR_CODE) {
                                onOpenQrScanner()
                            } else {
                                currentMode = mode
                            }
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            if (mode == ScanMode.ID_CARD) {
                                Icon(
                                    Icons.Default.Badge,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                            } else if (mode == ScanMode.QR_CODE) {
                                Icon(
                                    Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = mode.label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Shutter row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .padding(8.dp)
                ) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = "Nhập ảnh",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                    Text("Thư viện", color = Color.White, fontSize = 11.sp)
                }

                // Shutter button
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isCapturing) Color.Gray else BhtMintAccent)
                        .clickable(enabled = hasCameraPermission && !isCapturing && imageCapture != null) {
                            val capture = imageCapture ?: return@clickable
                            isCapturing = true
                            val tempFile = createTempFile()
                            val opts = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                            capture.takePicture(
                                opts,
                                captureExecutor,
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                        ContextCompat.getMainExecutor(context).execute {
                                            isCapturing = false
                                            capturedPaths.add(tempFile.absolutePath)
                                            if (currentMode == ScanMode.ID_CARD && capturedPaths.size >= 2) {
                                                onPhotosReady(capturedPaths.toList(), currentMode)
                                            }
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        ContextCompat.getMainExecutor(context).execute {
                                            isCapturing = false
                                            Toast.makeText(
                                                context,
                                                "Chụp ảnh thất bại: ${exception.message}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isCapturing) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    } else {
                        Icon(
                            Icons.Default.CameraAlt,
                            contentDescription = "Chụp",
                            tint = Color(0xFF003630),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Done / Thumbnail preview
                if (capturedPaths.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clickable {
                                onPhotosReady(capturedPaths.toList(), currentMode)
                            }
                    ) {
                        LocalBitmapImage(
                            path = capturedPaths.last(),
                            contentDescription = "Xem lại",
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(2.dp, BhtMintAccent, RoundedCornerShape(10.dp)),
                            maxDim = 240
                        )
                        Surface(
                            shape = CircleShape,
                            color = BhtTealPrimary,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(22.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${capturedPaths.size}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = BhtTealPrimary,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(10.dp)
                                )
                                Text("Xong", color = Color.White, fontSize = 9.sp)
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(54.dp))
                }
            }
        }
    }
}
