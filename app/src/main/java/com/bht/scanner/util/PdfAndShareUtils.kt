package com.bht.scanner.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.bht.scanner.data.PdfExportOptions
import com.bht.scanner.data.PdfPageSize
import com.bht.scanner.data.ScanDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

object PdfAndShareUtils {

    private fun getExportDir(context: Context): File =
        File(context.cacheDir, "exports").apply { mkdirs() }

    suspend fun generatePdf(
        context: Context,
        document: ScanDocument,
        options: PdfExportOptions
    ): File? = withContext(Dispatchers.IO) {
        if (document.pages.isEmpty()) return@withContext null
        runCatching {
            val safeName = options.fileName
                .trim()
                .replace(Regex("[^a-zA-Z0-9\\u00C0-\\u024F\\u1E00-\\u1EFF _-]"), "_")
                .ifBlank { "BHT_Scan" }
            val pdfFile = File(getExportDir(context), "$safeName.pdf")
            val pdf = PdfDocument()

            document.pages.forEachIndexed { index, page ->
                var bmp = ImageProcessor.decodeSampledBitmapFromFile(
                    page.processedPath,
                    options.quality.maxDimension
                ) ?: return@forEachIndexed

                if (options.watermarkText.isNotBlank()) {
                    val wm = ImageProcessor.applyWatermark(bmp, options.watermarkText, options.watermarkAlpha)
                    if (wm != bmp) bmp.recycle()
                    bmp = wm
                }

                val (pageW, pageH) = when (options.pageSize) {
                    PdfPageSize.FIT_IMAGE -> {
                        val maxSide = 842f
                        val scale = min(maxSide / bmp.width, maxSide / bmp.height)
                        (bmp.width * scale).toInt().coerceAtLeast(100) to (bmp.height * scale).toInt().coerceAtLeast(100)
                    }
                    else -> {
                        if (bmp.width > bmp.height) {
                            options.pageSize.heightPt to options.pageSize.widthPt
                        } else {
                            options.pageSize.widthPt to options.pageSize.heightPt
                        }
                    }
                }

                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create()
                val pdfPage = pdf.startPage(pageInfo)
                val canvas: Canvas = pdfPage.canvas
                canvas.drawColor(Color.WHITE)

                val margin = if (options.pageSize == PdfPageSize.FIT_IMAGE) 0f else 18f
                val bottomReserve = if (options.showPageNumbers && options.pageSize != PdfPageSize.FIT_IMAGE) 22f else 0f
                val availW = pageW - margin * 2
                val availH = pageH - margin * 2 - bottomReserve
                val scale = min(availW / bmp.width, availH / bmp.height)
                val drawW = bmp.width * scale
                val drawH = bmp.height * scale
                val left = (pageW - drawW) / 2f
                val top = margin + (availH - drawH) / 2f

                canvas.drawBitmap(
                    bmp,
                    null,
                    RectF(left, top, left + drawW, top + drawH),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )

                if (options.showPageNumbers) {
                    val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.GRAY
                        textSize = 10f
                        textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText(
                        "Trang ${index + 1} / ${document.pages.size}",
                        pageW / 2f,
                        pageH - 10f,
                        numPaint
                    )
                }

                pdf.finishPage(pdfPage)
                bmp.recycle()
            }

            FileOutputStream(pdfFile).use { out ->
                pdf.writeTo(out)
            }
            pdf.close()
            pdfFile
        }.getOrNull()
    }

    suspend fun savePdfToDownloads(context: Context, pdfFile: File): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, pdfFile.name)
                        put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BHT Scanner")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        pdfFile.inputStream().use { it.copyTo(out) }
                    }
                    true
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "BHT Scanner"
                    ).apply { mkdirs() }
                    pdfFile.copyTo(File(dir, pdfFile.name), overwrite = true)
                    true
                }
            }.getOrDefault(false)
        }

    suspend fun saveImageToGallery(
        context: Context,
        imagePath: String,
        displayName: String
    ): Boolean = withContext(Dispatchers.IO) {
        val bmp = BitmapFactory.decodeFile(imagePath) ?: return@withContext false
        val result = saveBitmapToGallery(context, bmp, displayName)
        bmp.recycle()
        result
    }

    suspend fun saveDrawableToGallery(
        context: Context,
        drawableResId: Int,
        displayName: String
    ): Boolean = withContext(Dispatchers.IO) {
        val bmp = BitmapFactory.decodeResource(context.resources, drawableResId)
            ?: return@withContext false
        val result = saveBitmapToGallery(context, bmp, displayName)
        bmp.recycle()
        result
    }

    private fun saveBitmapToGallery(context: Context, bmp: Bitmap, displayName: String): Boolean =
        runCatching {
            val safeName = if (displayName.endsWith(".jpg", true)) displayName else "$displayName.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/BHT Scanner")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun shareMultipleImages(context: Context, imagePaths: List<String>, chooserTitle: String) {
        val uris = ArrayList<Uri>()
        imagePaths.forEach { path ->
            val file = File(path)
            if (file.exists()) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                uris.add(uri)
            }
        }
        if (uris.isEmpty()) return
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun shareDrawableImage(context: Context, drawableResId: Int, fileName: String, text: String = "") {
        val bmp = BitmapFactory.decodeResource(context.resources, drawableResId) ?: return
        val file = File(getExportDir(context), fileName)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        bmp.recycle()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ mã VietQR"))
    }

    fun shareText(context: Context, text: String, title: String = "Chia sẻ văn bản") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun copyToClipboard(context: Context, label: String, text: String, toastMessage: String = "Đã sao chép!") {
        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format("%.2f MB", mb)
    }
}
