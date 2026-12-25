package com.bht.scanner

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bht.scanner.data.Folder
import com.bht.scanner.data.ScanDocument
import com.bht.scanner.data.ScanFilter
import com.bht.scanner.data.ScanMode
import com.bht.scanner.data.ScannedPage
import com.bht.scanner.data.ScannerRepository
import com.bht.scanner.ui.components.PinLockScreen
import com.bht.scanner.ui.screens.BuyMeCoffeeScreen
import com.bht.scanner.ui.screens.CameraScannerScreen
import com.bht.scanner.ui.screens.CropAndFilterScreen
import com.bht.scanner.ui.screens.DocumentDetailScreen
import com.bht.scanner.ui.screens.HomeScreen
import com.bht.scanner.ui.screens.LicenseLockScreen
import com.bht.scanner.ui.screens.QrScannerScreen
import com.bht.scanner.ui.screens.SettingsScreen
import com.bht.scanner.ui.screens.SignatureScreen
import com.bht.scanner.ui.screens.TrashScreen
import com.bht.scanner.ui.theme.BhtScannerTheme
import com.bht.scanner.util.AndroidLicenseManager
import com.bht.scanner.util.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed class AppScreen {
    data object Home : AppScreen()
    data class Camera(val mode: ScanMode, val targetDocId: String? = null) : AppScreen()
    data class CropBatch(val targetDocId: String? = null, val mode: ScanMode = ScanMode.DOCUMENT) : AppScreen()
    data class EditExistingPage(val docId: String, val page: ScannedPage) : AppScreen()
    data class DocumentDetail(val docId: String, val showCompleteModal: Boolean = false) : AppScreen()
    data object QrScanner : AppScreen()
    data object SignaturePad : AppScreen()
    data object Trash : AppScreen()
    data object Settings : AppScreen()
    data object Coffee : AppScreen()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = ScannerRepository(applicationContext)
        setContent {
            BhtScannerApp(repo)
        }
    }
}

@Composable
private fun BhtScannerApp(repo: ScannerRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val documents by repo.documents.collectAsState()
    val scanHistory by repo.scanHistory.collectAsState()
    val folders by repo.folders.collectAsState()
    val signatures by repo.signatures.collectAsState()
    val qrHistory by repo.qrHistory.collectAsState()
    val settings by repo.settings.collectAsState()

    var licenseStatus by remember {
        mutableStateOf(AndroidLicenseManager.evaluateCurrentStatus(context))
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                licenseStatus = AndroidLicenseManager.evaluateCurrentStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val remote = AndroidLicenseManager.syncWithAuthorServer(context)
        licenseStatus = remote.status
    }

    var isUnlocked by remember(settings.pinEnabled) {
        mutableStateOf(!settings.pinEnabled || settings.pinCode.length != 4)
    }

    val backStack = remember { mutableStateListOf<AppScreen>(AppScreen.Home) }
    val currentScreen = backStack.lastOrNull() ?: AppScreen.Home

    // Batch capture/crop working state
    val batchRawPaths = remember { mutableStateListOf<String>() }
    val batchProcessedPages = remember { mutableStateListOf<ScannedPage>() }
    var batchIndex by remember { mutableIntStateOf(0) }

    fun navigate(screen: AppScreen) {
        backStack.add(screen)
    }

    fun pop() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    BackHandler(enabled = licenseStatus.isAllowed && backStack.size > 1) {
        pop()
    }

    BhtScannerTheme(darkTheme = settings.darkMode) {
        if (!licenseStatus.isAllowed) {
            LicenseLockScreen(
                status = licenseStatus,
                onStatusUpdated = { licenseStatus = it }
            )
            return@BhtScannerTheme
        }

        if (!isUnlocked) {
            PinLockScreen(
                expectedPin = settings.pinCode,
                onUnlocked = { isUnlocked = true }
            )
            return@BhtScannerTheme
        }

        when (val screen = currentScreen) {
            is AppScreen.Home -> {
                HomeScreen(
                    documents = documents,
                    historyItems = scanHistory,
                    folders = folders,
                    settings = settings,
                    licenseStatus = licenseStatus,
                    onLicenseUpdated = { licenseStatus = it },
                    onUpdateSettings = repo::updateSettings,
                    onDeleteHistoryItem = repo::deleteHistoryItem,
                    onClearHistory = repo::clearScanHistory,
                    onRecordHistory = { doc, action, fmt, size ->
                        repo.recordScanHistory(doc, action, fmt, if (size > 0L) size else repo.getDocumentSizeBytes(doc))
                    },
                    onScanDocument = { navigate(AppScreen.Camera(ScanMode.DOCUMENT)) },
                    onScanIdCard = { navigate(AppScreen.Camera(ScanMode.ID_CARD)) },
                    onImportGallery = { uris ->
                        scope.launch {
                            batchRawPaths.clear()
                            batchProcessedPages.clear()
                            batchIndex = 0
                            uris.forEach { uri ->
                                val f = repo.getCameraTempFile()
                                if (ImageProcessor.copyUriToFile(context, uri, f)) {
                                    batchRawPaths.add(f.absolutePath)
                                }
                            }
                            if (batchRawPaths.isNotEmpty()) {
                                navigate(AppScreen.CropBatch(targetDocId = null, mode = ScanMode.DOCUMENT))
                            }
                        }
                    },
                    onOpenDocument = { doc -> navigate(AppScreen.DocumentDetail(doc.id)) },
                    onRenameDocument = repo::renameDocument,
                    onToggleFavorite = repo::toggleFavorite,
                    onMoveToFolder = repo::moveDocumentToFolder,
                    onTrashDocument = { id ->
                        repo.moveToTrash(id)
                        Toast.makeText(context, "Đã chuyển vào thùng rác", Toast.LENGTH_SHORT).show()
                    },
                    onCreateFolder = { name ->
                        repo.createFolder(name)
                        Toast.makeText(context, "Đã tạo thư mục '$name'", Toast.LENGTH_SHORT).show()
                    },
                    onOpenQr = { navigate(AppScreen.QrScanner) },
                    onOpenSignature = { navigate(AppScreen.SignaturePad) },
                    onOpenTrash = { navigate(AppScreen.Trash) },
                    onOpenSettings = { navigate(AppScreen.Settings) },
                    onOpenCoffee = { navigate(AppScreen.Coffee) },
                    onMergeDocuments = repo::mergeDocuments,
                    getDocSize = repo::getDocumentSizeBytes
                )
            }

            is AppScreen.Camera -> {
                CameraScannerScreen(
                    initialMode = screen.mode,
                    onClose = { pop() },
                    onOpenQrScanner = {
                        pop()
                        navigate(AppScreen.QrScanner)
                    },
                    onPhotosReady = { paths, mode ->
                        batchRawPaths.clear()
                        batchRawPaths.addAll(paths)
                        batchProcessedPages.clear()
                        batchIndex = 0
                        pop() // remove Camera
                        navigate(AppScreen.CropBatch(targetDocId = screen.targetDocId, mode = mode))
                    },
                    createTempFile = repo::getCameraTempFile
                )
            }

            is AppScreen.CropBatch -> {
                val path = batchRawPaths.getOrNull(batchIndex)
                if (path == null) {
                    pop()
                } else {
                    CropAndFilterScreen(
                        sourcePath = path,
                        settings = settings,
                        initialFilter = settings.defaultFilter,
                        stepLabel = if (screen.mode == ScanMode.ID_CARD) {
                            if (batchIndex == 0) "CCCD - Mặt trước (${batchIndex + 1}/${batchRawPaths.size})"
                            else "CCCD - Mặt sau (${batchIndex + 1}/${batchRawPaths.size})"
                        } else if (batchRawPaths.size > 1) {
                            "Xác nhận trang ${batchIndex + 1} / ${batchRawPaths.size}"
                        } else "Xác nhận trang 1 / 1",
                        canSkipPage = batchRawPaths.size > 1,
                        onSkipPage = {
                            if (batchIndex + 1 < batchRawPaths.size) {
                                batchIndex++
                            } else if (batchProcessedPages.isNotEmpty()) {
                                scope.launch {
                                    val targetId = screen.targetDocId
                                    pop()
                                    if (targetId != null) {
                                        repo.addPagesToDocument(targetId, batchProcessedPages.toList())
                                        Toast.makeText(context, "Đã thêm ${batchProcessedPages.size} trang!", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val newDoc = ScanDocument(
                                            title = repo.defaultDocTitle("BHT Scan"),
                                            pages = batchProcessedPages.toList()
                                        )
                                        repo.addDocument(newDoc)
                                        navigate(AppScreen.DocumentDetail(newDoc.id, showCompleteModal = true))
                                    }
                                    batchRawPaths.clear()
                                    batchProcessedPages.clear()
                                    batchIndex = 0
                                }
                            } else {
                                pop()
                            }
                        },
                        onCancel = { pop() },
                        onSave = { procPath, origPath, filter, brightness, contrast, saturation, sharpness, warmth ->
                            batchProcessedPages.add(
                                ScannedPage(
                                    originalPath = origPath,
                                    processedPath = procPath,
                                    filter = filter,
                                    brightness = brightness,
                                    contrast = contrast,
                                    saturation = saturation,
                                    sharpness = sharpness,
                                    warmth = warmth
                                )
                            )
                            if (batchIndex + 1 < batchRawPaths.size) {
                                batchIndex++
                            } else {
                                scope.launch {
                                    // If CCCD 2-sided mode and >=2 pages captured, combine front + back onto single A4 sheet!
                                    val finalPages = if (screen.mode == ScanMode.ID_CARD && batchProcessedPages.size >= 2) {
                                        val combinedPath = withContext(Dispatchers.IO) {
                                            val frontBmp = ImageProcessor.decodeSampledBitmapFromFile(batchProcessedPages[0].processedPath, 1600)
                                            val backBmp = ImageProcessor.decodeSampledBitmapFromFile(batchProcessedPages[1].processedPath, 1600)
                                            if (frontBmp != null && backBmp != null) {
                                                val a4 = ImageProcessor.combineIdCardsOnA4(frontBmp, backBmp)
                                                val out = repo.createManagedImageFile("cccd_a4")
                                                ImageProcessor.saveBitmapJpeg(a4, out, 92)
                                                frontBmp.recycle()
                                                backBmp.recycle()
                                                a4.recycle()
                                                out.absolutePath
                                            } else null
                                        }
                                        if (combinedPath != null) {
                                            listOf(
                                                ScannedPage(
                                                    originalPath = combinedPath,
                                                    processedPath = combinedPath,
                                                    filter = ScanFilter.ORIGINAL
                                                )
                                            )
                                        } else batchProcessedPages.toList()
                                    } else {
                                        batchProcessedPages.toList()
                                    }

                                    pop() // remove CropBatch
                                    val targetId = screen.targetDocId
                                    if (targetId != null) {
                                        repo.addPagesToDocument(targetId, finalPages)
                                        Toast.makeText(context, "Đã thêm ${finalPages.size} trang!", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val title = if (screen.mode == ScanMode.ID_CARD)
                                            repo.defaultDocTitle("CCCD")
                                        else repo.defaultDocTitle("BHT Scan")
                                        val folderId = if (screen.mode == ScanMode.ID_CARD) Folder.ID_CARDS_ID else Folder.ALL_ID
                                        val newDoc = ScanDocument(
                                            title = title,
                                            folderId = folderId,
                                            pages = finalPages,
                                            tag = if (screen.mode == ScanMode.ID_CARD) "CCCD" else "Tài liệu"
                                        )
                                        repo.addDocument(newDoc)
                                        navigate(AppScreen.DocumentDetail(newDoc.id, showCompleteModal = true))
                                    }
                                    batchRawPaths.clear()
                                    batchProcessedPages.clear()
                                    batchIndex = 0
                                }
                            }
                        },
                        createOutputFile = repo::createManagedImageFile
                    )
                }
            }

            is AppScreen.EditExistingPage -> {
                CropAndFilterScreen(
                    sourcePath = screen.page.originalPath,
                    settings = settings,
                    initialFilter = screen.page.filter,
                    initialBrightness = screen.page.brightness,
                    initialContrast = screen.page.contrast,
                    initialSaturation = screen.page.saturation,
                    initialSharpness = screen.page.sharpness,
                    initialWarmth = screen.page.warmth,
                    stepLabel = "Chỉnh sửa trang",
                    onCancel = { pop() },
                    onSave = { procPath, origPath, filter, brightness, contrast, saturation, sharpness, warmth ->
                        repo.updatePage(
                            screen.docId,
                            screen.page.copy(
                                originalPath = origPath,
                                processedPath = procPath,
                                filter = filter,
                                brightness = brightness,
                                contrast = contrast,
                                saturation = saturation,
                                sharpness = sharpness,
                                warmth = warmth
                            )
                        )
                        pop()
                        Toast.makeText(context, "Đã cập nhật trang!", Toast.LENGTH_SHORT).show()
                    },
                    createOutputFile = repo::createManagedImageFile
                )
            }

            is AppScreen.DocumentDetail -> {
                val doc = documents.find { it.id == screen.docId }
                if (doc == null) {
                    pop()
                } else {
                    DocumentDetailScreen(
                        document = doc,
                        signatures = signatures,
                        settings = settings,
                        showCompletePromptOnStart = screen.showCompleteModal,
                        onDismissCompletePrompt = {
                            val idx = backStack.indexOfLast { it is AppScreen.DocumentDetail && it.docId == doc.id }
                            if (idx >= 0) backStack[idx] = AppScreen.DocumentDetail(doc.id, showCompleteModal = false)
                        },
                        onBack = { pop() },
                        onRename = { repo.renameDocument(doc.id, it) },
                        onToggleFavorite = { repo.toggleFavorite(doc.id) },
                        onAddPagesFromCamera = {
                            navigate(AppScreen.Camera(ScanMode.DOCUMENT, targetDocId = doc.id))
                        },
                        onAddPagesFromGallery = { uris ->
                            scope.launch {
                                batchRawPaths.clear()
                                batchProcessedPages.clear()
                                batchIndex = 0
                                uris.forEach { uri ->
                                    val f = repo.getCameraTempFile()
                                    if (ImageProcessor.copyUriToFile(context, uri, f)) {
                                        batchRawPaths.add(f.absolutePath)
                                    }
                                }
                                if (batchRawPaths.isNotEmpty()) {
                                    navigate(AppScreen.CropBatch(targetDocId = doc.id, mode = ScanMode.DOCUMENT))
                                }
                            }
                        },
                        onEditPage = { page ->
                            navigate(AppScreen.EditExistingPage(doc.id, page))
                        },
                        onUpdatePage = { updatedPage ->
                            repo.updatePage(doc.id, updatedPage)
                        },
                        onDeletePage = { pageId ->
                            repo.deletePage(doc.id, pageId)
                        },
                        onMovePage = { from, to ->
                            repo.movePage(doc.id, from, to)
                        },
                        onOpenSignaturePad = {
                            navigate(AppScreen.SignaturePad)
                        },
                        onRecordHistory = { action, fmt, size ->
                            repo.recordScanHistory(doc, action, fmt, if (size > 0L) size else repo.getDocumentSizeBytes(doc))
                        },
                        createOutputFile = repo::createManagedImageFile
                    )
                }
            }

            is AppScreen.QrScanner -> {
                QrScannerScreen(
                    history = qrHistory,
                    onBack = { pop() },
                    onResultDetected = repo::addQrHistory,
                    onClearHistory = repo::clearQrHistory
                )
            }

            is AppScreen.SignaturePad -> {
                SignatureScreen(
                    signatures = signatures,
                    onBack = { pop() },
                    onSaveSignature = { name, bmp ->
                        repo.saveSignature(name, bmp)
                    },
                    onDeleteSignature = repo::deleteSignature
                )
            }

            is AppScreen.Trash -> {
                TrashScreen(
                    trashedDocs = documents.filter { it.isTrashed },
                    onBack = { pop() },
                    onRestore = {
                        repo.restoreFromTrash(it)
                        Toast.makeText(context, "Đã khôi phục tài liệu", Toast.LENGTH_SHORT).show()
                    },
                    onDeleteForever = {
                        repo.deletePermanently(it)
                        Toast.makeText(context, "Đã xóa vĩnh viễn", Toast.LENGTH_SHORT).show()
                    },
                    onEmptyTrash = {
                        repo.emptyTrash()
                        Toast.makeText(context, "Đã dọn sạch thùng rác", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            is AppScreen.Settings -> {
                SettingsScreen(
                    settings = settings,
                    licenseStatus = licenseStatus,
                    onLicenseUpdated = { licenseStatus = it },
                    storageUsedBytes = repo.getStorageUsedBytes(),
                    cacheBytes = repo.getCacheSizeBytes(),
                    onBack = { pop() },
                    onUpdateSettings = repo::updateSettings,
                    onClearCache = repo::clearCache,
                    onOpenCoffee = { navigate(AppScreen.Coffee) }
                )
            }

            is AppScreen.Coffee -> {
                BuyMeCoffeeScreen(
                    updateCheckUrl = settings.updateCheckUrl,
                    onUpdateUrlChanged = { newUrl ->
                        repo.updateSettings(settings.copy(updateCheckUrl = newUrl))
                    },
                    showBackButton = true,
                    onBack = { pop() }
                )
            }
        }
    }
}
