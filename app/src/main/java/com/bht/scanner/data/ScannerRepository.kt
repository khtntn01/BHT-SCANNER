package com.bht.scanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ScannerRepository(private val context: Context) {

    private val docsDir = File(context.filesDir, "documents").apply { mkdirs() }
    private val signaturesDir = File(context.filesDir, "signatures").apply { mkdirs() }
    private val cameraCacheDir = File(context.cacheDir, "camera").apply { mkdirs() }
    private val metadataFile = File(context.filesDir, "bht_scanner_db.json")
    private val prefs = context.getSharedPreferences("bht_scanner_prefs", Context.MODE_PRIVATE)

    private val _documents = MutableStateFlow<List<ScanDocument>>(emptyList())
    val documents: StateFlow<List<ScanDocument>> = _documents.asStateFlow()

    private val _folders = MutableStateFlow<List<Folder>>(Folder.defaults())
    val folders: StateFlow<List<Folder>> = _folders.asStateFlow()

    private val _signatures = MutableStateFlow<List<SignatureItem>>(emptyList())
    val signatures: StateFlow<List<SignatureItem>> = _signatures.asStateFlow()

    private val _qrHistory = MutableStateFlow<List<QrHistoryItem>>(emptyList())
    val qrHistory: StateFlow<List<QrHistoryItem>> = _qrHistory.asStateFlow()

    private val _scanHistory = MutableStateFlow<List<ExportHistoryItem>>(emptyList())
    val scanHistory: StateFlow<List<ExportHistoryItem>> = _scanHistory.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    init {
        loadAll()
    }

    fun getCameraTempFile(): File {
        val name = "bht_cam_${System.currentTimeMillis()}.jpg"
        return File(cameraCacheDir, name)
    }

    fun createManagedImageFile(prefix: String = "page"): File {
        val name = "${prefix}_${UUID.randomUUID()}.jpg"
        return File(docsDir, name)
    }

    fun createSignatureFile(): File {
        val name = "sig_${UUID.randomUUID()}.png"
        return File(signaturesDir, name)
    }

    fun getDocumentById(id: String): ScanDocument? = _documents.value.find { it.id == id }

    private fun loadSettings(): AppSettings {
        val filterName = prefs.getString("default_filter", ScanFilter.MAGIC_COLOR.name)
        val filter = runCatching { ScanFilter.valueOf(filterName ?: "") }
            .getOrDefault(ScanFilter.MAGIC_COLOR)
        val providerName = prefs.getString("ai_provider", AiProvider.GEMINI.name)
        val provider = runCatching { AiProvider.valueOf(providerName ?: "") }
            .getOrDefault(AiProvider.GEMINI)
        return AppSettings(
            darkMode = prefs.getBoolean("dark_mode", false),
            defaultFilter = filter,
            pinEnabled = prefs.getBoolean("pin_enabled", false),
            pinCode = prefs.getString("pin_code", "") ?: "",
            authorWatermarkDefault = prefs.getBoolean("author_watermark", false),
            autoSaveToGallery = prefs.getBoolean("auto_save_gallery", false),
            autoDetectAndDeskew = prefs.getBoolean("auto_detect_deskew", true),
            aiEnabled = prefs.getBoolean("ai_enabled", false),
            aiProvider = provider,
            aiApiKey = prefs.getString("ai_api_key", "") ?: "",
            aiModel = prefs.getString("ai_model", AiProvider.AUTO_MODEL) ?: AiProvider.AUTO_MODEL,
            useLatestStrongestAi = prefs.getBoolean("use_latest_strongest_ai", true),
            updateCheckUrl = prefs.getString("update_check_url", "")
                ?.ifBlank { AppSettings.DEFAULT_GITHUB_RELEASES_API }
                ?: AppSettings.DEFAULT_GITHUB_RELEASES_API
        )
    }

    fun updateSettings(newSettings: AppSettings) {
        prefs.edit()
            .putBoolean("dark_mode", newSettings.darkMode)
            .putString("default_filter", newSettings.defaultFilter.name)
            .putBoolean("pin_enabled", newSettings.pinEnabled)
            .putString("pin_code", newSettings.pinCode)
            .putBoolean("author_watermark", newSettings.authorWatermarkDefault)
            .putBoolean("auto_save_gallery", newSettings.autoSaveToGallery)
            .putBoolean("auto_detect_deskew", newSettings.autoDetectAndDeskew)
            .putBoolean("ai_enabled", newSettings.aiEnabled)
            .putString("ai_provider", newSettings.aiProvider.name)
            .putString("ai_api_key", newSettings.aiApiKey.trim())
            .putString("ai_model", newSettings.aiModel.trim().ifBlank { AiProvider.AUTO_MODEL })
            .putBoolean("use_latest_strongest_ai", newSettings.useLatestStrongestAi)
            .putString("update_check_url", newSettings.updateCheckUrl.trim())
            .apply()
        _settings.value = newSettings
    }

    private fun loadAll() {
        if (!metadataFile.exists()) {
            _folders.value = Folder.defaults()
            return
        }
        runCatching {
            val root = JSONObject(metadataFile.readText())
            // Folders
            val loadedFolders = mutableListOf<Folder>()
            val foldersArr = root.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until foldersArr.length()) {
                val f = foldersArr.getJSONObject(i)
                loadedFolders.add(
                    Folder(
                        id = f.getString("id"),
                        name = f.getString("name"),
                        isDefault = f.optBoolean("isDefault", false),
                        createdAt = f.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }
            _folders.value = if (loadedFolders.isEmpty()) Folder.defaults() else loadedFolders

            // Documents
            val loadedDocs = mutableListOf<ScanDocument>()
            val docsArr = root.optJSONArray("documents") ?: JSONArray()
            for (i in 0 until docsArr.length()) {
                val d = docsArr.getJSONObject(i)
                val pagesArr = d.optJSONArray("pages") ?: JSONArray()
                val pages = mutableListOf<ScannedPage>()
                for (j in 0 until pagesArr.length()) {
                    val p = pagesArr.getJSONObject(j)
                    val filter = runCatching {
                        ScanFilter.valueOf(p.optString("filter", ScanFilter.MAGIC_COLOR.name))
                    }.getOrDefault(ScanFilter.MAGIC_COLOR)
                    val orig = p.getString("originalPath")
                    val proc = p.getString("processedPath")
                    if (File(proc).exists() || File(orig).exists()) {
                        pages.add(
                            ScannedPage(
                                id = p.getString("id"),
                                originalPath = if (File(orig).exists()) orig else proc,
                                processedPath = if (File(proc).exists()) proc else orig,
                                filter = filter,
                                brightness = p.optDouble("brightness", 0.0).toFloat(),
                                contrast = p.optDouble("contrast", 1.0).toFloat(),
                                saturation = p.optDouble("saturation", 1.0).toFloat(),
                                sharpness = p.optDouble("sharpness", 0.0).toFloat(),
                                warmth = p.optDouble("warmth", 0.0).toFloat(),
                                rotationDeg = p.optInt("rotationDeg", 0),
                                ocrText = p.optString("ocrText", ""),
                                watermarkText = p.optString("watermarkText", ""),
                                createdAt = p.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
                loadedDocs.add(
                    ScanDocument(
                        id = d.getString("id"),
                        title = d.getString("title"),
                        folderId = d.optString("folderId", Folder.ALL_ID),
                        pages = pages,
                        createdAt = d.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = d.optLong("updatedAt", System.currentTimeMillis()),
                        isFavorite = d.optBoolean("isFavorite", false),
                        isTrashed = d.optBoolean("isTrashed", false),
                        trashedAt = d.optLong("trashedAt", 0L),
                        tag = d.optString("tag", "Tài liệu")
                    )
                )
            }
            _documents.value = loadedDocs.sortedByDescending { it.updatedAt }

            // Signatures
            val loadedSigs = mutableListOf<SignatureItem>()
            val sigArr = root.optJSONArray("signatures") ?: JSONArray()
            for (i in 0 until sigArr.length()) {
                val s = sigArr.getJSONObject(i)
                val path = s.getString("filePath")
                if (File(path).exists()) {
                    loadedSigs.add(
                        SignatureItem(
                            id = s.getString("id"),
                            name = s.getString("name"),
                            filePath = path,
                            createdAt = s.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
            _signatures.value = loadedSigs.sortedByDescending { it.createdAt }

            // QR History
            val loadedQr = mutableListOf<QrHistoryItem>()
            val qrArr = root.optJSONArray("qrHistory") ?: JSONArray()
            for (i in 0 until qrArr.length()) {
                val q = qrArr.getJSONObject(i)
                loadedQr.add(
                    QrHistoryItem(
                        id = q.getString("id"),
                        rawValue = q.getString("rawValue"),
                        formatLabel = q.optString("formatLabel", "QR"),
                        timestamp = q.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
            _qrHistory.value = loadedQr.sortedByDescending { it.timestamp }

            // Scan & Export History
            val loadedScanHistory = mutableListOf<ExportHistoryItem>()
            val histArr = root.optJSONArray("scanHistory") ?: JSONArray()
            for (i in 0 until histArr.length()) {
                val h = histArr.getJSONObject(i)
                loadedScanHistory.add(
                    ExportHistoryItem(
                        id = h.getString("id"),
                        docId = h.optString("docId", ""),
                        title = h.getString("title"),
                        actionLabel = h.optString("actionLabel", "Đã scan"),
                        format = h.optString("format", "SCAN"),
                        pageCount = h.optInt("pageCount", 1),
                        fileSizeBytes = h.optLong("fileSizeBytes", 0L),
                        coverPath = h.optString("coverPath", "").ifBlank { null },
                        timestamp = h.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
            _scanHistory.value = loadedScanHistory.sortedByDescending { it.timestamp }
        }
    }

    private fun persist() {
        runCatching {
            val root = JSONObject()

            val foldersArr = JSONArray()
            _folders.value.forEach { f ->
                foldersArr.put(JSONObject().apply {
                    put("id", f.id)
                    put("name", f.name)
                    put("isDefault", f.isDefault)
                    put("createdAt", f.createdAt)
                })
            }
            root.put("folders", foldersArr)

            val docsArr = JSONArray()
            _documents.value.forEach { d ->
                val pagesArr = JSONArray()
                d.pages.forEach { p ->
                    pagesArr.put(JSONObject().apply {
                        put("id", p.id)
                        put("originalPath", p.originalPath)
                        put("processedPath", p.processedPath)
                        put("filter", p.filter.name)
                        put("brightness", p.brightness.toDouble())
                        put("contrast", p.contrast.toDouble())
                        put("saturation", p.saturation.toDouble())
                        put("sharpness", p.sharpness.toDouble())
                        put("warmth", p.warmth.toDouble())
                        put("rotationDeg", p.rotationDeg)
                        put("ocrText", p.ocrText)
                        put("watermarkText", p.watermarkText)
                        put("createdAt", p.createdAt)
                    })
                }
                docsArr.put(JSONObject().apply {
                    put("id", d.id)
                    put("title", d.title)
                    put("folderId", d.folderId)
                    put("pages", pagesArr)
                    put("createdAt", d.createdAt)
                    put("updatedAt", d.updatedAt)
                    put("isFavorite", d.isFavorite)
                    put("isTrashed", d.isTrashed)
                    put("trashedAt", d.trashedAt)
                    put("tag", d.tag)
                })
            }
            root.put("documents", docsArr)

            val sigArr = JSONArray()
            _signatures.value.forEach { s ->
                sigArr.put(JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("filePath", s.filePath)
                    put("createdAt", s.createdAt)
                })
            }
            root.put("signatures", sigArr)

            val qrArr = JSONArray()
            _qrHistory.value.take(50).forEach { q ->
                qrArr.put(JSONObject().apply {
                    put("id", q.id)
                    put("rawValue", q.rawValue)
                    put("formatLabel", q.formatLabel)
                    put("timestamp", q.timestamp)
                })
            }
            root.put("qrHistory", qrArr)

            val histArr = JSONArray()
            _scanHistory.value.take(200).forEach { h ->
                histArr.put(JSONObject().apply {
                    put("id", h.id)
                    put("docId", h.docId)
                    put("title", h.title)
                    put("actionLabel", h.actionLabel)
                    put("format", h.format)
                    put("pageCount", h.pageCount)
                    put("fileSizeBytes", h.fileSizeBytes)
                    put("coverPath", h.coverPath ?: "")
                    put("timestamp", h.timestamp)
                })
            }
            root.put("scanHistory", histArr)

            metadataFile.writeText(root.toString())
        }
    }

    fun defaultDocTitle(prefix: String = "BHT Scan"): String {
        val sdf = SimpleDateFormat("dd-MM-yyyy HH.mm", Locale.getDefault())
        return "$prefix ${sdf.format(Date())}"
    }

    fun addDocument(doc: ScanDocument) {
        _documents.value = (listOf(doc) + _documents.value).sortedByDescending { it.updatedAt }
        recordScanHistory(
            doc = doc,
            actionLabel = if (doc.tag == "CCCD") "Đã scan CCCD 2 mặt" else "Đã scan tài liệu",
            format = "SCAN"
        )
        persist()
    }

    fun recordScanHistory(
        doc: ScanDocument,
        actionLabel: String,
        format: String,
        fileSizeBytes: Long = getDocumentSizeBytes(doc)
    ) {
        val entry = ExportHistoryItem(
            docId = doc.id,
            title = doc.title,
            actionLabel = actionLabel,
            format = format,
            pageCount = doc.pageCount,
            fileSizeBytes = fileSizeBytes,
            coverPath = doc.coverPath
        )
        _scanHistory.value = (listOf(entry) + _scanHistory.value).take(200)
        persist()
    }

    fun deleteHistoryItem(historyId: String) {
        _scanHistory.value = _scanHistory.value.filterNot { it.id == historyId }
        persist()
    }

    fun clearScanHistory() {
        _scanHistory.value = emptyList()
        persist()
    }

    fun updateDocument(doc: ScanDocument) {
        val updated = doc.copy(updatedAt = System.currentTimeMillis())
        _documents.value = _documents.value
            .map { if (it.id == doc.id) updated else it }
            .sortedByDescending { it.updatedAt }
        persist()
    }

    fun addPagesToDocument(docId: String, newPages: List<ScannedPage>) {
        val doc = getDocumentById(docId) ?: return
        updateDocument(doc.copy(pages = doc.pages + newPages))
    }

    fun renameDocument(docId: String, newTitle: String) {
        val doc = getDocumentById(docId) ?: return
        if (newTitle.isNotBlank()) {
            updateDocument(doc.copy(title = newTitle.trim()))
        }
    }

    fun toggleFavorite(docId: String) {
        val doc = getDocumentById(docId) ?: return
        updateDocument(doc.copy(isFavorite = !doc.isFavorite))
    }

    fun moveDocumentToFolder(docId: String, folderId: String) {
        val doc = getDocumentById(docId) ?: return
        updateDocument(doc.copy(folderId = folderId))
    }

    fun moveToTrash(docId: String) {
        val doc = getDocumentById(docId) ?: return
        updateDocument(doc.copy(isTrashed = true, trashedAt = System.currentTimeMillis()))
    }

    fun restoreFromTrash(docId: String) {
        val doc = getDocumentById(docId) ?: return
        updateDocument(doc.copy(isTrashed = false, trashedAt = 0L))
    }

    fun deletePermanently(docId: String) {
        val doc = getDocumentById(docId) ?: return
        doc.pages.forEach { page ->
            runCatching { File(page.originalPath).delete() }
            runCatching { File(page.processedPath).delete() }
        }
        _documents.value = _documents.value.filterNot { it.id == docId }
        persist()
    }

    fun emptyTrash() {
        val trashed = _documents.value.filter { it.isTrashed }
        trashed.forEach { doc ->
            doc.pages.forEach { page ->
                runCatching { File(page.originalPath).delete() }
                runCatching { File(page.processedPath).delete() }
            }
        }
        _documents.value = _documents.value.filterNot { it.isTrashed }
        persist()
    }

    fun deletePage(docId: String, pageId: String) {
        val doc = getDocumentById(docId) ?: return
        val target = doc.pages.find { it.id == pageId }
        val remaining = doc.pages.filterNot { it.id == pageId }
        if (target != null) {
            runCatching { File(target.originalPath).delete() }
            runCatching { File(target.processedPath).delete() }
        }
        updateDocument(doc.copy(pages = remaining))
    }

    fun updatePage(docId: String, updatedPage: ScannedPage) {
        val doc = getDocumentById(docId) ?: return
        updateDocument(doc.copy(pages = doc.pages.map { if (it.id == updatedPage.id) updatedPage else it }))
    }

    fun movePage(docId: String, fromIndex: Int, toIndex: Int) {
        val doc = getDocumentById(docId) ?: return
        if (fromIndex !in doc.pages.indices || toIndex !in doc.pages.indices) return
        val mutable = doc.pages.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        updateDocument(doc.copy(pages = mutable))
    }

    fun createFolder(name: String): Folder? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val folder = Folder(name = trimmed, isDefault = false)
        _folders.value = _folders.value + folder
        persist()
        return folder
    }

    fun deleteFolder(folderId: String) {
        _folders.value = _folders.value.filterNot { it.id == folderId && !it.isDefault }
        _documents.value = _documents.value.map {
            if (it.folderId == folderId) it.copy(folderId = Folder.ALL_ID) else it
        }
        persist()
    }

    suspend fun mergeDocuments(docIds: List<String>, newTitle: String): ScanDocument? =
        withContext(Dispatchers.IO) {
            val selected = docIds.mapNotNull { getDocumentById(it) }
            if (selected.size < 2) return@withContext null
            val mergedPages = mutableListOf<ScannedPage>()
            selected.forEach { doc ->
                doc.pages.forEach { page ->
                    val origFile = File(page.originalPath)
                    val procFile = File(page.processedPath)
                    val newOrig = createManagedImageFile("merged_orig")
                    val newProc = createManagedImageFile("merged_proc")
                    if (origFile.exists()) origFile.copyTo(newOrig, overwrite = true)
                    if (procFile.exists()) procFile.copyTo(newProc, overwrite = true)
                    mergedPages.add(
                        page.copy(
                            id = UUID.randomUUID().toString(),
                            originalPath = if (newOrig.exists()) newOrig.absolutePath else newProc.absolutePath,
                            processedPath = if (newProc.exists()) newProc.absolutePath else newOrig.absolutePath,
                            createdAt = System.currentTimeMillis()
                        )
                    )
                }
            }
            val mergedDoc = ScanDocument(
                title = newTitle.ifBlank { defaultDocTitle("Gộp PDF") },
                pages = mergedPages,
                tag = "Gộp PDF"
            )
            addDocument(mergedDoc)
            mergedDoc
        }

    suspend fun saveSignature(name: String, bitmap: Bitmap): SignatureItem =
        withContext(Dispatchers.IO) {
            val file = createSignatureFile()
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val item = SignatureItem(
                name = name.ifBlank { "Chữ ký ${_signatures.value.size + 1}" },
                filePath = file.absolutePath
            )
            _signatures.value = listOf(item) + _signatures.value
            persist()
            item
        }

    fun deleteSignature(sigId: String) {
        val target = _signatures.value.find { it.id == sigId }
        if (target != null) {
            runCatching { File(target.filePath).delete() }
        }
        _signatures.value = _signatures.value.filterNot { it.id == sigId }
        persist()
    }

    fun addQrHistory(rawValue: String, formatLabel: String) {
        if (rawValue.isBlank()) return
        val existing = _qrHistory.value.filterNot { it.rawValue == rawValue }
        val item = QrHistoryItem(rawValue = rawValue, formatLabel = formatLabel)
        _qrHistory.value = (listOf(item) + existing).take(50)
        persist()
    }

    fun clearQrHistory() {
        _qrHistory.value = emptyList()
        persist()
    }

    fun getStorageUsedBytes(): Long {
        fun dirSize(dir: File): Long =
            dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return dirSize(docsDir) + dirSize(signaturesDir) + dirSize(context.cacheDir)
    }

    fun getCacheSizeBytes(): Long =
        context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearCache() {
        cameraCacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        File(context.cacheDir, "exports").listFiles()?.forEach { runCatching { it.delete() } }
    }

    fun getDocumentSizeBytes(doc: ScanDocument): Long =
        doc.pages.sumOf { File(it.processedPath).length() }
}
