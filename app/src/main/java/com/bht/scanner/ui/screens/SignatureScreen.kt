package com.bht.scanner.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.data.SignatureItem
import com.bht.scanner.ui.components.LocalBitmapImage
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class DrawStroke(
    val points: List<Offset>,
    val color: Color,
    val width: Float
)

@Composable
fun SignatureScreen(
    signatures: List<SignatureItem>,
    onBack: () -> Unit,
    onSaveSignature: suspend (name: String, bitmap: Bitmap) -> Unit,
    onDeleteSignature: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val strokes = remember { mutableStateListOf<DrawStroke>() }
    var currentPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var selectedColor by remember { mutableStateOf(Color(0xFF0F294A)) }
    var strokeWidth by remember { mutableFloatStateOf(7f) }
    var sigName by remember { mutableStateOf("") }
    var canvasSize by remember { mutableStateOf(IntSize(800, 400)) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val cleaned = withContext(Dispatchers.IO) {
                    val raw = ImageProcessor.decodeSampledBitmapFromUri(context, uri, 1600)
                        ?: return@withContext null
                    val cutout = ImageProcessor.extractCleanSignatureFromPhoto(raw)
                    if (cutout !== raw) raw.recycle()
                    cutout
                }
                if (cleaned != null) {
                    onSaveSignature(sigName.ifBlank { "Ảnh chữ ký" }, cleaned)
                    cleaned.recycle()
                    sigName = ""
                    Toast.makeText(context, "Đã tách nền trắng & lưu ảnh chữ ký!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Không thể đọc ảnh chữ ký", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                }
                Text(
                    text = "Chữ ký số cá nhân",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Ký tên vào khung trắng bên dưới để lưu và chèn lên tài liệu PDF/ảnh:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Drawing pad
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .border(2.dp, BhtTealPrimary.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(selectedColor, strokeWidth) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                currentPoints = listOf(offset)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                currentPoints = currentPoints + change.position
                            },
                            onDragEnd = {
                                if (currentPoints.isNotEmpty()) {
                                    strokes.add(DrawStroke(currentPoints, selectedColor, strokeWidth))
                                    currentPoints = emptyList()
                                }
                            },
                            onDragCancel = { currentPoints = emptyList() }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    fun drawStroke(s: DrawStroke) {
                        if (s.points.size < 2) return
                        val p = Path().apply {
                            moveTo(s.points.first().x, s.points.first().y)
                            s.points.drop(1).forEach { lineTo(it.x, it.y) }
                        }
                        drawPath(
                            p,
                            color = s.color,
                            style = Stroke(
                                width = s.width,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                    strokes.forEach(::drawStroke)
                    if (currentPoints.size >= 2) {
                        drawStroke(DrawStroke(currentPoints, selectedColor, strokeWidth))
                    }
                }
                if (strokes.isEmpty() && currentPoints.isEmpty()) {
                    Text(
                        text = "Ký tại đây...",
                        color = Color.LightGray,
                        fontSize = 18.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            // Color & Stroke Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Mực:", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    listOf(Color.Black, Color(0xFF0F294A), Color(0xFFB71C1C)).forEach { color ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selectedColor == color) 3.dp else 1.dp,
                                    color = if (selectedColor == color) BhtTealPrimary else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = color }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(150.dp)) {
                    Text("Nét", fontSize = 12.sp)
                    Slider(
                        value = strokeWidth,
                        onValueChange = { strokeWidth = it },
                        valueRange = 3f..16f
                    )
                }
            }

            OutlinedTextField(
                value = sigName,
                onValueChange = { sigName = it },
                label = { Text("Tên chữ ký (tùy chọn)") },
                placeholder = { Text("VD: Chữ ký chính, Bùi Hoàng Thuấn") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { strokes.clear() },
                    modifier = Modifier.weight(0.8f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Xóa", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chèn ảnh chữ ký", fontSize = 12.sp)
                }
                Button(
                    onClick = {
                        if (strokes.isEmpty()) {
                            Toast.makeText(context, "Hãy ký tên trước khi lưu", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val bmp = Bitmap.createBitmap(
                            canvasSize.width.coerceAtLeast(300),
                            canvasSize.height.coerceAtLeast(150),
                            Bitmap.Config.ARGB_8888
                        )
                        val c = android.graphics.Canvas(bmp)
                        strokes.forEach { s ->
                            if (s.points.size < 2) return@forEach
                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = s.color.toArgb()
                                style = Paint.Style.STROKE
                                this.strokeWidth = s.width
                                strokeCap = Paint.Cap.ROUND
                                strokeJoin = Paint.Join.ROUND
                            }
                            val path = AndroidPath().apply {
                                moveTo(s.points.first().x, s.points.first().y)
                                s.points.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                            c.drawPath(path, paint)
                        }
                        scope.launch {
                            onSaveSignature(sigName, bmp)
                            bmp.recycle()
                            strokes.clear()
                            sigName = ""
                            Toast.makeText(context, "Đã lưu chữ ký!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary),
                    modifier = Modifier.weight(1.1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Lưu chữ ký", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "Thư viện chữ ký đã lưu (${signatures.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            if (signatures.isEmpty()) {
                Text(
                    text = "Chưa có chữ ký nào được lưu.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(signatures, key = { it.id }) { sig ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            shadowElevation = 2.dp,
                            modifier = Modifier.size(width = 160.dp, height = 100.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                LocalBitmapImage(
                                    path = sig.filePath,
                                    contentDescription = sig.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp)
                                )
                                Text(
                                    text = sig.name,
                                    fontSize = 10.sp,
                                    color = Color.DarkGray,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                )
                                IconButton(
                                    onClick = { onDeleteSignature(sig.id) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Xóa",
                                        tint = Color.Red.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
