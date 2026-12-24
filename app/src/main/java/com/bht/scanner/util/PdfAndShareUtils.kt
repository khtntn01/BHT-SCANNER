package com.bht.scanner.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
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
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.bht.scanner.data.PdfExportOptions
import com.bht.scanner.data.PdfPageSize
import com.bht.scanner.data.ScanDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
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

    enum class ApkCompatibility {
        COMPATIBLE,
        SIGNATURE_MISMATCH,
        DOWNGRADE,
        INVALID_APK
    }

    sealed class ApkDownloadResult {
        data class Success(val file: File) : ApkDownloadResult()
        data class Error(val message: String) : ApkDownloadResult()
    }

    suspend fun downloadApkWithProgress(
        context: Context,
        downloadUrl: String,
        fileName: String = "BHT-SCANNER-update.apk",
        onProgress: (Int) -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        if (downloadUrl.isBlank()) {
            return@withContext ApkDownloadResult.Error("Không tìm thấy đường dẫn tải tệp APK.")
        }
        runCatching {
            val exportDir = getExportDir(context)
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val finalFile = File(exportDir, safeName)
            val partFile = File(exportDir, "$safeName.part")
            if (partFile.exists()) partFile.delete()

            var currentUrl = downloadUrl
            var connection: HttpURLConnection? = null
            var redirects = 0
            while (redirects < 8) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 20000
                    readTimeout = 35000
                    setRequestProperty("User-Agent", "BHT-Scanner-Android-Updater")
                    setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        return@withContext ApkDownloadResult.Error("Liên kết chuyển hướng tải APK bị trống (HTTP $code).")
                    }
                    currentUrl = URL(URL(currentUrl), location).toExternalForm()
                    redirects++
                } else {
                    connection = conn
                    break
                }
            }

            val conn = connection
                ?: return@withContext ApkDownloadResult.Error("Quá nhiều chuyển hướng khi tải bản cập nhật.")

            try {
                if (conn.responseCode !in 200..299) {
                    return@withContext ApkDownloadResult.Error("Máy chủ trả về mã lỗi HTTP ${conn.responseCode}.")
                }
                val contentType = conn.contentType?.lowercase().orEmpty()
                if (contentType.contains("text/html")) {
                    return@withContext ApkDownloadResult.Error("Đường dẫn trả về trang web thay vì file .apk trực tiếp.")
                }

                val totalBytes = conn.contentLengthLong
                var downloadedBytes = 0L
                var lastPct = -1
                val buffer = ByteArray(16 * 1024)

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            } else if (lastPct != -1) {
                                lastPct = -1
                                withContext(Dispatchers.Main) { onProgress(-1) }
                            }
                        }
                    }
                }

                if (!partFile.exists() || partFile.length() < 500_000L) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Error("Tệp APK tải về không hợp lệ hoặc bị gián đoạn.")
                }

                // Verify ZIP/APK magic bytes ("PK")
                val header = ByteArray(2)
                FileInputStream(partFile).use { it.read(header) }
                if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Error("Định dạng file tải về không phải APK hợp lệ.")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                withContext(Dispatchers.Main) { onProgress(100) }
                ApkDownloadResult.Success(finalFile)
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            ApkDownloadResult.Error(err.localizedMessage ?: "Lỗi mạng khi tải bản cập nhật APK.")
        }
    }

    fun checkApkCompatibility(context: Context, apkFile: File): ApkCompatibility {
        if (!apkFile.exists()) return ApkCompatibility.INVALID_APK
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archivePkg: PackageInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            }
        }.getOrNull() ?: return ApkCompatibility.INVALID_APK

        val installedPkg: PackageInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, flags)
            }
        }.getOrNull() ?: return ApkCompatibility.COMPATIBLE

        val archiveVersion = PackageInfoCompat.getLongVersionCode(archivePkg)
        val installedVersion = PackageInfoCompat.getLongVersionCode(installedPkg)
        if (archiveVersion < installedVersion) {
            return ApkCompatibility.DOWNGRADE
        }

        val archiveCerts = extractCertDigests(archivePkg)
        val installedCerts = extractCertDigests(installedPkg)
        if (archiveCerts.isEmpty() || installedCerts.isEmpty()) {
            return ApkCompatibility.COMPATIBLE
        }

        return if (archiveCerts.intersect(installedCerts).isNotEmpty()) {
            ApkCompatibility.COMPATIBLE
        } else {
            ApkCompatibility.SIGNATURE_MISMATCH
        }
    }

    private fun extractCertDigests(pkg: PackageInfo): Set<String> {
        val sigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pkg.signingInfo
            if (info != null) {
                if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
            } else {
                null
            }
        } else {
            @Suppress("DEPRECATION")
            pkg.signatures
        }
        if (sigs.isNullOrEmpty()) return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    suspend fun saveApkToDownloads(context: Context, apkFile: File, displayName: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!apkFile.exists()) return@withContext false
            runCatching {
                val safeName = if (displayName.endsWith(".apk", true)) displayName else "$displayName.apk"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BHT Scanner")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        apkFile.inputStream().use { it.copyTo(out) }
                    }
                    true
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "BHT Scanner"
                    ).apply { mkdirs() }
                    apkFile.copyTo(File(dir, safeName), overwrite = true)
                    true
                }
            }.getOrDefault(false)
        }

    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun requestUninstallCurrentApp(context: Context) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
