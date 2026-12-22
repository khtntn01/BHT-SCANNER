package com.bht.scanner.util

import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Base64
import com.bht.scanner.data.AiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.min

/**
 * Strictly READ-ONLY AI vision helper using the user's OWN API key.
 * NEVER modifies, regenerates, or alters any original content/pixels of the scanned document.
 * AI is used ONLY to return exact 4-corner bounding coordinates, tilt angle, and verbatim OCR text.
 */
object AiScanAssistant {

    data class AiQuadResponse(
        val corners: List<PointF>,
        val rotationDeg: Int = 0,
        val deskewAngleDeg: Float = 0f,
        val note: String = ""
    )

    data class UpdateCheckResult(
        val hasUpdate: Boolean,
        val latestVersion: String,
        val message: String,
        val downloadUrl: String = ""
    )

    private fun encodeBitmapBase64(bitmap: Bitmap, maxDim: Int = 1024): String {
        val scale = min(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height).coerceAtMost(1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    suspend fun testConnection(
        provider: AiProvider,
        apiKey: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.length < 10) return@withContext Result.failure(IllegalArgumentException("API Key không hợp lệ."))
        runCatching {
            val reply = when (provider) {
                AiProvider.GEMINI -> callGemini(
                    apiKey = key,
                    model = model.ifBlank { provider.defaultModel },
                    prompt = "Trả lời ngắn gọn: OK",
                    imageBase64 = null
                )
                AiProvider.OPENAI -> callOpenAi(
                    apiKey = key,
                    model = model.ifBlank { provider.defaultModel },
                    prompt = "Reply simply: OK",
                    imageBase64 = null
                )
            }
            if (reply.isNotBlank()) "Kết nối thành công tới ${provider.label}!" else "Phản hồi rỗng từ máy chủ."
        }
    }

    /**
     * Asks the user's AI model ONLY for the 4 document corner coordinates & rotation/tilt angle.
     * The original image pixels are NEVER generated or edited by AI.
     */
    suspend fun detectDocumentQuadWithAi(
        provider: AiProvider,
        apiKey: String,
        model: String,
        bitmap: Bitmap
    ): Result<AiQuadResponse> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.length < 10) return@withContext Result.failure(IllegalArgumentException("Chưa nhập API Key."))
        runCatching {
            val imgB64 = encodeBitmapBase64(bitmap, 1024)
            val prompt = """
                You are a document boundary detector.
                Analyze the photo and return ONLY raw JSON (no markdown, no explanation) with the 4 corners of the document/page/ID card to crop tightly, plus any 90-degree rotation needed to make text upright, and small deskew angle (-15 to 15).
                Normalized coordinates range from 0.0 to 1.0 (x=left..right, y=top..bottom).
                Order: top-left, top-right, bottom-right, bottom-left.
                JSON format:
                {"corners":[[0.05,0.05],[0.95,0.05],[0.95,0.95],[0.05,0.95]],"rotationDeg":0,"deskewAngle":0.0}
            """.trimIndent()

            val raw = when (provider) {
                AiProvider.GEMINI -> callGemini(key, model.ifBlank { provider.defaultModel }, prompt, imgB64)
                AiProvider.OPENAI -> callOpenAi(key, model.ifBlank { provider.defaultModel }, prompt, imgB64)
            }

            val jsonText = raw
                .substringAfter("{", "")
                .let { if (it.isNotEmpty()) "{$it" else raw }
                .substringBeforeLast("}", "")
                .let { if (it.isNotEmpty()) "$it}" else raw }

            val obj = JSONObject(jsonText)
            val arr = obj.getJSONArray("corners")
            val pts = mutableListOf<PointF>()
            for (i in 0 until 4) {
                val pair = arr.getJSONArray(i)
                val x = pair.getDouble(0).toFloat()
                val y = pair.getDouble(1).toFloat()
                // Support both 0..1 and 0..1000 scales safely
                val nx = (if (x > 1.5f) x / 1000f else x).coerceIn(0f, 1f)
                val ny = (if (y > 1.5f) y / 1000f else y).coerceIn(0f, 1f)
                pts.add(PointF(nx, ny))
            }
            val rot = obj.optInt("rotationDeg", 0).let {
                when (it) {
                    90, -270 -> 90
                    180, -180 -> 180
                    270, -90 -> 270
                    else -> 0
                }
            }
            val deskew = obj.optDouble("deskewAngle", 0.0).toFloat().coerceIn(-15f, 15f)
            AiQuadResponse(pts, rot, deskew, "AI đã nhận diện khung (giữ nguyên 100% nội dung gốc)")
        }
    }

    /**
     * Verbatim read-only OCR using the user's AI API key.
     * Explicitly forbids paraphrasing, altering, correcting, or fabricating any text.
     */
    suspend fun extractExactOcrWithAi(
        provider: AiProvider,
        apiKey: String,
        model: String,
        bitmap: Bitmap
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.length < 10) return@withContext Result.failure(IllegalArgumentException("Chưa nhập API Key."))
        runCatching {
            val imgB64 = encodeBitmapBase64(bitmap, 1600)
            val prompt = """
                Hãy trích xuất NGUYÊN VĂN 100% tất cả chữ viết/số xuất hiện trong ảnh tài liệu này (giữ đúng dấu tiếng Việt, xuống dòng, bảng biểu đơn giản).
                QUY TẮC BẮT BUỘC:
                - TUYỆT ĐỐI KHÔNG chỉnh sửa nội dung bản gốc.
                - KHÔNG tóm tắt, KHÔNG viết lại, KHÔNG sửa chính tả, KHÔNG tự bịa thêm chữ.
                - Chỉ trả về đúng phần văn bản trích xuất được.
            """.trimIndent()

            when (provider) {
                AiProvider.GEMINI -> callGemini(key, model.ifBlank { provider.defaultModel }, prompt, imgB64)
                AiProvider.OPENAI -> callOpenAi(key, model.ifBlank { provider.defaultModel }, prompt, imgB64)
            }.trim()
        }
    }

    suspend fun checkForUpdates(updateUrl: String, currentVersionCode: Int, currentVersionName: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val urlStr = updateUrl.trim().ifBlank {
                com.bht.scanner.data.AppSettings.DEFAULT_GITHUB_RELEASES_API
            }
            val releasesPageUrl = com.bht.scanner.data.AppSettings.GITHUB_RELEASES_URL

            runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "BHT-SCANNER-Android/$currentVersionName")
                    connectTimeout = 9000
                    readTimeout = 9000
                }
                val code = conn.responseCode
                val body = if (code in 200..299) conn.inputStream.bufferedReader().readText() else ""
                conn.disconnect()

                // GitHub repo has no published release yet: try raw version.json on main branch as fallback
                if (code == 404 && urlStr.contains("api.github.com")) {
                    val rawManifestUrl = "https://raw.githubusercontent.com/khtntn01/BHT-SCANNER/main/version.json"
                    val fallbackConn = (URL(rawManifestUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "BHT-SCANNER-Android/$currentVersionName")
                        connectTimeout = 7000
                        readTimeout = 7000
                    }
                    val fbCode = fallbackConn.responseCode
                    val fbBody = if (fbCode in 200..299) fallbackConn.inputStream.bufferedReader().readText() else ""
                    fallbackConn.disconnect()

                    if (fbCode in 200..299 && fbBody.isNotBlank()) {
                        val fbJson = JSONObject(fbBody)
                        val rCode = fbJson.optInt("versionCode", currentVersionCode)
                        val rName = fbJson.optString("versionName", currentVersionName).removePrefix("v")
                        val notes = fbJson.optString("notes", "Bản cập nhật mới trên GitHub.")
                        val dl = fbJson.optString("downloadUrl", releasesPageUrl)
                        val isNewer = rCode > currentVersionCode || compareSemVer(rName, currentVersionName) > 0
                        return@runCatching if (isNewer) {
                            UpdateCheckResult(true, rName, notes, dl)
                        } else {
                            UpdateCheckResult(
                                false,
                                rName,
                                "Bạn đang sử dụng phiên bản mới nhất v$currentVersionName (Build $currentVersionCode).",
                                dl
                            )
                        }
                    }

                    return@runCatching UpdateCheckResult(
                        hasUpdate = false,
                        latestVersion = currentVersionName,
                        message = "Kho GitHub khtntn01/BHT-SCANNER hiện chưa có bản phát hành (Release) hoặc file version.json nào.\n\nPhiên bản đang cài trên máy: v$currentVersionName (Build $currentVersionCode).",
                        downloadUrl = releasesPageUrl
                    )
                }

                if (code !in 200..299 || body.isBlank()) {
                    return@runCatching UpdateCheckResult(
                        hasUpdate = false,
                        latestVersion = currentVersionName,
                        message = "Không thể kết nối GitHub để kiểm tra cập nhật (HTTP $code).",
                        downloadUrl = releasesPageUrl
                    )
                }

                val json = JSONObject(body)

                // Support GitHub Releases API JSON format
                if (json.has("tag_name")) {
                    val tag = json.optString("tag_name", currentVersionName).trim()
                    val cleanRemote = tag.removePrefix("v").removePrefix("V")
                    val notes = json.optString("body", "").ifBlank { "Bản cập nhật mới từ GitHub Releases." }
                    val htmlUrl = json.optString("html_url", releasesPageUrl)
                    var apkUrl = ""
                    val assets = json.optJSONArray("assets") ?: JSONArray()
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "")
                            break
                        }
                    }
                    val isNewer = compareSemVer(cleanRemote, currentVersionName) > 0
                    return@runCatching if (isNewer) {
                        UpdateCheckResult(
                            hasUpdate = true,
                            latestVersion = cleanRemote,
                            message = notes,
                            downloadUrl = apkUrl.ifBlank { htmlUrl }
                        )
                    } else {
                        UpdateCheckResult(
                            hasUpdate = false,
                            latestVersion = cleanRemote,
                            message = "Bạn đang sử dụng phiên bản mới nhất (v$currentVersionName).",
                            downloadUrl = htmlUrl
                        )
                    }
                }

                // Fallback: custom version.json manifest format
                val remoteCode = json.optInt("versionCode", currentVersionCode)
                val remoteName = json.optString("versionName", currentVersionName)
                val notes = json.optString("notes", "Phiên bản mới với nhiều cải tiến.")
                val dl = json.optString("downloadUrl", releasesPageUrl)
                if (remoteCode > currentVersionCode) {
                    UpdateCheckResult(true, remoteName, notes, dl)
                } else {
                    UpdateCheckResult(false, currentVersionName, "Bạn đang dùng bản mới nhất (v$currentVersionName).", dl)
                }
            }.getOrElse { e ->
                UpdateCheckResult(
                    hasUpdate = false,
                    latestVersion = currentVersionName,
                    message = "Lỗi kiểm tra cập nhật: ${e.message ?: "kiểm tra kết nối mạng"}",
                    downloadUrl = releasesPageUrl
                )
            }
        }

    private fun compareSemVer(a: String, b: String): Int {
        val pa = a.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun callGemini(apiKey: String, model: String, prompt: String, imageBase64: String?): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connectTimeout = 15000
            readTimeout = 30000
            doOutput = true
        }
        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            if (!imageBase64.isNullOrBlank()) {
                put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", imageBase64)
                    )
                )
            }
        }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("temperature", 0.0))

        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        val respText = (if (status in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        conn.disconnect()
        if (status !in 200..299) {
            throw IllegalStateException("Gemini lỗi ($status): ${respText.take(180)}")
        }
        val json = JSONObject(respText)
        return json
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .optString("text", "")
    }

    private fun callOpenAi(apiKey: String, model: String, prompt: String, imageBase64: String?): String {
        val url = URL("https://api.openai.com/v1/chat/completions")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $apiKey")
            connectTimeout = 15000
            readTimeout = 30000
            doOutput = true
        }
        val contentArr = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", prompt))
            if (!imageBase64.isNullOrBlank()) {
                put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$imageBase64"))
                )
            }
        }
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.0)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", contentArr)
                )
            )
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        val respText = (if (status in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        conn.disconnect()
        if (status !in 200..299) {
            throw IllegalStateException("OpenAI lỗi ($status): ${respText.take(180)}")
        }
        val json = JSONObject(respText)
        return json
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .optString("content", "")
    }
}
