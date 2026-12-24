package com.bht.scanner.util

import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Base64
import com.bht.scanner.data.AiProvider
import com.bht.scanner.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * Strictly READ-ONLY AI vision helper using the user's OWN API key.
 * NEVER modifies, regenerates, or alters any original content/pixels of the scanned document.
 * AI is used ONLY to return exact 4-corner bounding coordinates, tilt angle, and verbatim OCR text.
 *
 * Supports dynamic live model discovery so the app ALWAYS selects the newest, strongest
 * available AI model on the user's API key (including future model generations) by default,
 * with automatic fallback across top ranked models.
 */
object AiScanAssistant {

    data class AiQuadResponse(
        val corners: List<PointF>,
        val rotationDeg: Int = 0,
        val deskewAngleDeg: Float = 0f,
        val topBow: Float = 0f,
        val bottomBow: Float = 0f,
        val leftBow: Float = 0f,
        val rightBow: Float = 0f,
        val note: String = "",
        val modelUsed: String = ""
    )

    data class UpdateCheckResult(
        val hasUpdate: Boolean,
        val latestVersion: String,
        val message: String,
        val downloadUrl: String = ""
    )

    private data class CachedModels(
        val rankedModels: List<String>,
        val fetchedAtMs: Long
    )

    private val modelCache = ConcurrentHashMap<String, CachedModels>()
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours

    private fun encodeBitmapBase64(bitmap: Bitmap, maxDim: Int = 1280): String {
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
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /**
     * Dynamically discovers all vision/content models available on the user's key and ranks them
     * so newest generation + strongest flagship tier (e.g., gemini-3.x-pro / gemini-2.5-pro / gpt-5 / gpt-4.1)
     * is ALWAYS tried first, with clean fallback to the next strongest models.
     */
    suspend fun resolveRankedModels(
        provider: AiProvider,
        apiKey: String,
        configuredModel: String,
        autoSelectStrongest: Boolean,
        forceRefresh: Boolean = false
    ): List<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        val manual = configuredModel.trim()
        val useAuto = autoSelectStrongest || manual.isBlank() || manual.equals(AiProvider.AUTO_MODEL, ignoreCase = true)

        val cacheKey = "${provider.name}_${key.hashCode()}"
        val cached = modelCache[cacheKey]
        val liveRanked = if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.fetchedAtMs < CACHE_TTL_MS) {
            cached.rankedModels
        } else {
            val fetched = runCatching {
                when (provider) {
                    AiProvider.GEMINI -> fetchAndRankGeminiModels(key)
                    AiProvider.OPENAI -> fetchAndRankOpenAiModels(key)
                }
            }.getOrDefault(emptyList())
            if (fetched.isNotEmpty()) {
                modelCache[cacheKey] = CachedModels(fetched, System.currentTimeMillis())
                fetched
            } else {
                provider.fallbackStrongestModels
            }
        }

        if (useAuto) {
            (liveRanked + provider.fallbackStrongestModels).distinct()
        } else {
            (listOf(manual) + liveRanked + provider.fallbackStrongestModels).distinct()
        }
    }

    private fun fetchAndRankGeminiModels(apiKey: String): List<String> {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey&pageSize=100")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
        }
        val status = conn.responseCode
        val body = if (status in 200..299) conn.inputStream.bufferedReader().readText() else ""
        conn.disconnect()
        if (status !in 200..299 || body.isBlank()) return emptyList()

        val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
        val scored = ArrayList<Pair<String, Double>>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val rawName = m.optString("name", "")
            val id = rawName.removePrefix("models/")
            val methods = m.optJSONArray("supportedGenerationMethods")
            var supportsGen = false
            if (methods != null) {
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGen = true
                        break
                    }
                }
            }
            if (!supportsGen) continue
            val score = scoreGeminiModelId(id)
            if (score > 0.0) scored.add(id to score)
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    private fun fetchAndRankOpenAiModels(apiKey: String): List<String> {
        val url = URL("https://api.openai.com/v1/models")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $apiKey")
            connectTimeout = 10000
            readTimeout = 10000
        }
        val status = conn.responseCode
        val body = if (status in 200..299) conn.inputStream.bufferedReader().readText() else ""
        conn.disconnect()
        if (status !in 200..299 || body.isBlank()) return emptyList()

        val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
        val scored = ArrayList<Pair<String, Double>>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val id = m.optString("id", "")
            val created = m.optLong("created", 0L)
            val score = scoreOpenAiModelId(id, created)
            if (score > 0.0) scored.add(id to score)
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    /**
     * Future-proof capability & recency scoring for Google Gemini models.
     * Higher generation (3.5 > 3.0 > 2.5 > 2.0) and stronger tier (ultra > pro > base > flash > lite) win.
     */
    internal fun scoreGeminiModelId(modelId: String): Double {
        val id = modelId.lowercase()
        if (!id.startsWith("gemini-")) return -1.0
        val blocked = listOf(
            "embedding", "aqa", "imagen", "veo", "lyria", "tts", "audio",
            "robotics", "computer-use", "bisect", "1.0", "pro-vision", "exp-03-25"
        )
        if (blocked.any { id.contains(it) }) return -1.0

        val verMatch = Regex("""gemini-(\d+(?:\.\d+)?)""").find(id)
        val version = verMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 1.5
        if (version < 2.0) return -1.0 // Skip obsolete 1.x models when modern 2.x/3.x+ exist

        val tierScore = when {
            id.contains("ultra") -> 420.0
            id.contains("pro") -> 320.0
            id.contains("thinking") -> 240.0
            id.contains("lite") || id.contains("8b") || id.contains("nano") -> 90.0
            id.contains("flash") -> 200.0
            else -> 260.0 // Flagship base e.g. gemini-3
        }
        val stabilityScore = when {
            !id.contains("preview") && !id.contains("exp") -> 30.0
            id.contains("preview") -> 18.0
            else -> 8.0
        }
        // Latest dated tag tiebreaker (e.g. -05-06 or -002)
        val dateTie = Regex("""-(\d{2})(\d{2})""").find(id)?.let {
            (it.groupValues[1].toIntOrNull() ?: 0) * 0.1 + (it.groupValues[2].toIntOrNull() ?: 0) * 0.001
        } ?: 0.0

        return version * 1000.0 + tierScore + stabilityScore + dateTie
    }

    /**
     * Future-proof capability & recency scoring for OpenAI vision/multimodal models.
     * Supports gpt-4o, gpt-4.1, gpt-4.5, o3, o4, gpt-5, gpt-6, etc. automatically.
     */
    internal fun scoreOpenAiModelId(modelId: String, createdUnixSec: Long = 0L): Double {
        val id = modelId.lowercase()
        val blocked = listOf(
            "audio", "realtime", "tts", "transcribe", "search", "instruct",
            "dall-e", "whisper", "embedding", "moderation", "codex", "babbage", "davinci", "3.5"
        )
        if (blocked.any { id.contains(it) }) return -1.0

        val baseGen: Double = when {
            id.startsWith("gpt-") -> {
                val verMatch = Regex("""gpt-(\d+(?:\.\d+)?)""").find(id)
                val v = verMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                if (v < 4.0) return -1.0
                if (id.startsWith("gpt-4o")) 4.08 else v
            }
            id.matches(Regex("""^o\d+.*""")) -> {
                val verMatch = Regex("""^o(\d+)""").find(id)
                val v = verMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                if (v < 3.0) return -1.0 // o1 lacked general vision reliability in older tiers
                v + 1.2 // o3 (~4.2), o4 (~5.2), etc.
            }
            else -> return -1.0
        }

        val tierScore = when {
            id.contains("-pro") -> 350.0
            id.contains("-nano") -> 60.0
            id.contains("-mini") -> 140.0
            else -> 280.0
        }
        val cleanAliasBonus = if (!Regex("""-\d{4}-\d{2}-\d{2}""").containsMatchIn(id)) 12.0 else 0.0
        val recencyBonus = (createdUnixSec / 1_000_000_000.0) * 5.0
        return baseGen * 1000.0 + tierScore + cleanAliasBonus + recencyBonus
    }

    suspend fun testConnection(
        provider: AiProvider,
        apiKey: String,
        model: String,
        autoSelectStrongest: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.length < 10) return@withContext Result.failure(IllegalArgumentException("API Key không hợp lệ."))
        val candidates = resolveRankedModels(provider, key, model, autoSelectStrongest, forceRefresh = true)
        var lastError: Throwable? = null
        for (candidate in candidates.take(3)) {
            val res = runCatching {
                val reply = when (provider) {
                    AiProvider.GEMINI -> callGemini(key, candidate, "Reply OK", null)
                    AiProvider.OPENAI -> callOpenAi(key, candidate, "Reply OK", null)
                }
                if (reply.isBlank()) error("Phản hồi rỗng.")
                candidate
            }
            if (res.isSuccess) {
                val chosen = res.getOrThrow()
                return@withContext Result.success("Kết nối thành công! Đang chọn model mạnh nhất: $chosen")
            }
            lastError = res.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("Không thể kết nối tới ${provider.label}"))
    }

    /**
     * Asks the strongest available AI model ONLY for the 4 document corner coordinates & rotation/tilt angle.
     * The original image pixels are NEVER generated or edited by AI.
     */
    suspend fun detectDocumentQuadWithAi(
        provider: AiProvider,
        apiKey: String,
        model: String,
        autoSelectStrongest: Boolean,
        bitmap: Bitmap
    ): Result<AiQuadResponse> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.length < 10) return@withContext Result.failure(IllegalArgumentException("Chưa nhập API Key."))
        val imgB64 = encodeBitmapBase64(bitmap, 1280)
        val prompt = """
            You are a professional document scanner & page-dewarping analyzer.
            Analyze this photo and return ONLY raw JSON (no markdown, no explanation) with:
            - "corners": 4 outer corners [top-left, top-right, bottom-right, bottom-left], normalized 0.0 to 1.0.
            - "rotationDeg": 0, 90, 180, or 270 clockwise degrees needed so text is upright.
            - "deskewAngle": fine residual tilt (-15.0 to 15.0).
            - "topBow", "bottomBow", "leftBow", "rightBow": normalized curvature (-0.10 to +0.10) of each edge's midpoint caused by paper curl / book spine bend (0.0 if flat; +topBow means top middle bows down; -topBow means top middle arches up; +leftBow means left middle bows right).
            Example: {"corners":[[0.08,0.06],[0.92,0.07],[0.91,0.93],[0.09,0.92]],"rotationDeg":0,"deskewAngle":0.0,"topBow":-0.03,"bottomBow":-0.02,"leftBow":0.0,"rightBow":0.0}
        """.trimIndent()

        val candidates = resolveRankedModels(provider, key, model, autoSelectStrongest)
        var lastError: Throwable? = null
        for (candidate in candidates.take(3)) {
            val res = runCatching {
                val raw = when (provider) {
                    AiProvider.GEMINI -> callGemini(key, candidate, prompt, imgB64)
                    AiProvider.OPENAI -> callOpenAi(key, candidate, prompt, imgB64)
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
                val topBow = obj.optDouble("topBow", 0.0).toFloat().coerceIn(-0.10f, 0.10f)
                val bottomBow = obj.optDouble("bottomBow", 0.0).toFloat().coerceIn(-0.10f, 0.10f)
                val leftBow = obj.optDouble("leftBow", 0.0).toFloat().coerceIn(-0.10f, 0.10f)
                val rightBow = obj.optDouble("rightBow", 0.0).toFloat().coerceIn(-0.10f, 0.10f)
                val hasCurve = kotlin.math.abs(topBow) >= 0.005f || kotlin.math.abs(bottomBow) >= 0.005f ||
                    kotlin.math.abs(leftBow) >= 0.005f || kotlin.math.abs(rightBow) >= 0.005f
                AiQuadResponse(
                    corners = pts,
                    rotationDeg = rot,
                    deskewAngleDeg = deskew,
                    topBow = topBow,
                    bottomBow = bottomBow,
                    leftBow = leftBow,
                    rightBow = rightBow,
                    note = if (hasCurve)
                        "AI ($candidate) đã căn góc & phân tích làm phẳng giấy cong • Giữ 100% nội dung gốc"
                    else
                        "AI ($candidate) đã căn khung chuẩn • Giữ nguyên 100% nội dung gốc",
                    modelUsed = candidate
                )
            }
            if (res.isSuccess) return@withContext res
            lastError = res.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("AI không phản hồi."))
    }

    /**
     * Verbatim read-only OCR using the strongest available AI model on the user's API key.
     * Explicitly forbids paraphrasing, altering, correcting, or fabricating any text.
     */
    suspend fun extractExactOcrWithAi(
        provider: AiProvider,
        apiKey: String,
        model: String,
        autoSelectStrongest: Boolean,
        bitmap: Bitmap
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.length < 10) return@withContext Result.failure(IllegalArgumentException("Chưa nhập API Key."))
        val imgB64 = encodeBitmapBase64(bitmap, 1800)
        val prompt = """
            Hãy trích xuất NGUYÊN VĂN 100% tất cả chữ viết và con số xuất hiện trong ảnh tài liệu này (giữ đúng dấu tiếng Việt, xuống dòng, bố cục).
            QUY TẮC BẮT BUỘC:
            - TUYỆT ĐỐI KHÔNG chỉnh sửa nội dung bản gốc.
            - KHÔNG tóm tắt, KHÔNG viết lại, KHÔNG tự ý sửa chính tả, KHÔNG bịa thêm chữ.
            - Chỉ trả về đúng phần văn bản trích xuất được.
        """.trimIndent()

        val candidates = resolveRankedModels(provider, key, model, autoSelectStrongest)
        var lastError: Throwable? = null
        for (candidate in candidates.take(3)) {
            val res = runCatching {
                when (provider) {
                    AiProvider.GEMINI -> callGemini(key, candidate, prompt, imgB64)
                    AiProvider.OPENAI -> callOpenAi(key, candidate, prompt, imgB64)
                }.trim()
            }
            if (res.isSuccess && res.getOrNull()?.isNotBlank() == true) {
                return@withContext res
            }
            lastError = res.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("OCR AI thất bại."))
    }

    suspend fun checkForUpdates(updateUrl: String, currentVersionCode: Int, currentVersionName: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val urlStr = updateUrl.trim().ifBlank {
                AppSettings.DEFAULT_GITHUB_RELEASES_API
            }
            val releasesPageUrl = AppSettings.GITHUB_RELEASES_URL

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
            readTimeout = 35000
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
            throw IllegalStateException("Gemini ($model) lỗi $status: ${respText.take(180)}")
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
            readTimeout = 35000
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
            throw IllegalStateException("OpenAI ($model) lỗi $status: ${respText.take(180)}")
        }
        val json = JSONObject(respText)
        return json
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .optString("content", "")
    }
}
