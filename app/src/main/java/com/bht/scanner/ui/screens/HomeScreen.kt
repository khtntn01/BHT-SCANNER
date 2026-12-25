package com.bht.scanner.ui.screens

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.data.AppSettings
import com.bht.scanner.data.ExportHistoryItem
import com.bht.scanner.data.Folder
import com.bht.scanner.data.PdfExportOptions
import com.bht.scanner.data.ScanDocument
import com.bht.scanner.ui.components.EmptyStateView
import com.bht.scanner.ui.components.LocalBitmapImage
import com.bht.scanner.ui.components.formatDateShort
import com.bht.scanner.ui.theme.BhtCoffeeAmber
import com.bht.scanner.ui.theme.BhtTealDark
import com.bht.scanner.ui.theme.BhtTealDeep
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.LicenseAccessState
import com.bht.scanner.util.LicenseStatus
import com.bht.scanner.util.PdfAndShareUtils
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    documents: List<ScanDocument>,
    historyItems: List<ExportHistoryItem>,
    folders: List<Folder>,
    settings: AppSettings,
    licenseStatus: LicenseStatus,
    onLicenseUpdated: (LicenseStatus) -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onDeleteHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRecordHistory: (doc: ScanDocument, actionLabel: String, format: String, sizeBytes: Long) -> Unit,
    onScanDocument: () -> Unit,
    onScanIdCard: () -> Unit,
    onImportGallery: (List<Uri>) -> Unit,
    onOpenDocument: (ScanDocument) -> Unit,
    onRenameDocument: (String, String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onMoveToFolder: (String, String) -> Unit,
    onTrashDocument: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onOpenQr: () -> Unit,
    onOpenSignature: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCoffee: () -> Unit,
    onMergeDocuments: suspend (List<String>, String) -> ScanDocument?,
    getDocSize: (ScanDocument) -> Long
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Home, 1=History, 2=Tools, 3=Coffee
    var selectedFolderId by remember { mutableStateOf(Folder.ALL_ID) }
    var onlyFavorites by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isGridView by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var docToRename by remember { mutableStateOf<ScanDocument?>(null) }
    var docToMove by remember { mutableStateOf<ScanDocument?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isNotEmpty()) onImportGallery(uris)
    }

    val activeDocs = remember(documents) { documents.filterNot { it.isTrashed } }
    val trashedCount = remember(documents) { documents.count { it.isTrashed } }

    val filteredDocs = remember(activeDocs, selectedFolderId, onlyFavorites, searchQuery) {
        activeDocs.filter { doc ->
            val matchFolder = selectedFolderId == Folder.ALL_ID || doc.folderId == selectedFolderId
            val matchFav = !onlyFavorites || doc.isFavorite
            val matchQuery = searchQuery.isBlank() ||
                doc.title.contains(searchQuery, ignoreCase = true) ||
                doc.tag.contains(searchQuery, ignoreCase = true) ||
                doc.pages.any { it.ocrText.contains(searchQuery, ignoreCase = true) }
            matchFolder && matchFav && matchQuery
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(300.dp)) {
                // Drawer Brand Header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(listOf(BhtTealDeep, BhtTealPrimary))
                        )
                        .padding(horizontal = 20.dp, vertical = 28.dp)
                ) {
                    Column {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.2f),
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.DocumentScanner,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "BHT SCANNER",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tác giả: Bùi Hoàng Thuấn",
                            color = Color(0xFFB2DFDB),
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                NavigationDrawerItem(
                    label = { Text("Tất cả tài liệu (${activeDocs.size})") },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    selected = selectedTab == 0 && !onlyFavorites && selectedFolderId == Folder.ALL_ID,
                    onClick = {
                        selectedTab = 0
                        onlyFavorites = false
                        selectedFolderId = Folder.ALL_ID
                        scope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                NavigationDrawerItem(
                    label = { Text("Tài liệu yêu thích") },
                    icon = { Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFFB300)) },
                    selected = selectedTab == 0 && onlyFavorites,
                    onClick = {
                        selectedTab = 0
                        onlyFavorites = true
                        scope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                NavigationDrawerItem(
                    label = { Text("Lịch sử đã scan (${historyItems.size})") },
                    icon = { Icon(Icons.Default.History, contentDescription = null, tint = BhtTealPrimary) },
                    selected = selectedTab == 1,
                    onClick = {
                        selectedTab = 1
                        scope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                NavigationDrawerItem(
                    label = { Text("Chữ ký số cá nhân") },
                    icon = { Icon(Icons.Default.Draw, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenSignature()
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                NavigationDrawerItem(
                    label = { Text("Quét mã QR / Barcode") },
                    icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenQr()
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                NavigationDrawerItem(
                    label = { Text("Thùng rác ($trashedCount)") },
                    icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenTrash()
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                NavigationDrawerItem(
                    label = { Text("Cài đặt") },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenSettings()
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                NavigationDrawerItem(
                    label = {
                        Text(
                            if (licenseStatus.isLifetime) "Bản quyền (Vĩnh viễn)"
                            else if (licenseStatus.state == LicenseAccessState.TRIAL_ACTIVE) "Dùng thử: còn ${licenseStatus.remainingDays} ngày"
                            else "Bản quyền: còn ${licenseStatus.remainingDays} ngày"
                        )
                    },
                    icon = { Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = BhtTealPrimary) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        showLicenseDialog = true
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp, horizontal = 16.dp))

                // Prominent Buy Me a Coffee Card inside Drawer
                Card(
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenCoffee()
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = BhtCoffeeAmber,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Coffee, contentDescription = null, tint = Color.White)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Mời ly cafe ☕",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "Ủng hộ Bùi Hoàng Thuấn",
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                if (selectedTab != 3) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Menu, contentDescription = "Menu")
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "BHT ",
                                    color = BhtTealPrimary,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 20.sp
                                )
                                Text(
                                    text = "SCANNER",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 19.sp
                                )
                            }
                            if (selectedTab == 0) {
                                IconButton(onClick = { isGridView = !isGridView }) {
                                    Icon(
                                        if (isGridView) Icons.Default.ViewList else Icons.Default.GridView,
                                        contentDescription = "Chế độ hiển thị"
                                    )
                                }
                            }
                            // Quick Coffee Shortcut right in Top Bar
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clickable { onOpenCoffee() }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Coffee,
                                        contentDescription = "Mời ly cafe",
                                        tint = BhtCoffeeAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "Cafe",
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text("Tài liệu") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.History, contentDescription = null) },
                        label = { Text("Lịch sử") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Build, contentDescription = null) },
                        label = { Text("Công cụ") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = {
                            Icon(
                                Icons.Default.Coffee,
                                contentDescription = null,
                                tint = if (selectedTab == 3) BhtCoffeeAmber else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        label = { Text("Mời cafe") }
                    )
                }
            },
            floatingActionButton = {
                if (selectedTab == 0) {
                    FloatingActionButton(
                        onClick = onScanDocument,
                        containerColor = BhtTealPrimary,
                        contentColor = Color.White,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Quét tài liệu")
                            Spacer(Modifier.width(6.dp))
                            Text("Quét ngay", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    0 -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (licenseStatus.state == LicenseAccessState.TRIAL_ACTIVE || (!licenseStatus.isLifetime && licenseStatus.remainingDays <= 5)) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (licenseStatus.remainingDays <= 2) Color(0xFFFFECB3) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 4.dp)
                                        .clickable { showLicenseDialog = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.VerifiedUser,
                                            contentDescription = null,
                                            tint = BhtTealPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "${licenseStatus.statusTitle}: còn ${licenseStatus.remainingDays} ngày (${licenseStatus.expiryDisplayText}) • Nhấn để nhập Key",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF004D40)
                                        )
                                    }
                                }
                            }

                            // Search Bar
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Tìm tài liệu, nhãn, nội dung OCR...") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "Xóa")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            )

                            // CS Scanner-style Quick Action Grid
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 14.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                QuickActionTile(Icons.Default.DocumentScanner, "Quét tài liệu", BhtTealPrimary, onScanDocument)
                                QuickActionTile(Icons.Default.Badge, "CCCD 2 mặt", Color(0xFF1565C0), onScanIdCard)
                                QuickActionTile(Icons.Default.PhotoLibrary, "Nhập ảnh", Color(0xFF00838F)) {
                                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                QuickActionTile(Icons.Default.Draw, "Chữ ký", Color(0xFF2E7D32), onOpenSignature)
                                QuickActionTile(Icons.Default.QrCodeScanner, "Quét QR", Color(0xFF6A1B9A), onOpenQr)
                                QuickActionTile(Icons.Default.History, "Lịch sử", Color(0xFF00695C)) { selectedTab = 1 }
                                QuickActionTile(Icons.Default.MergeType, "Ghép PDF", Color(0xFFEF6C00)) { selectedTab = 2 }
                                QuickActionTile(Icons.Default.Coffee, "Mời cafe", BhtCoffeeAmber, onOpenCoffee)
                            }

                            // Folders filter chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = selectedFolderId == Folder.ALL_ID && !onlyFavorites,
                                    onClick = {
                                        selectedFolderId = Folder.ALL_ID
                                        onlyFavorites = false
                                    },
                                    label = { Text("Tất cả") }
                                )
                                FilterChip(
                                    selected = onlyFavorites,
                                    onClick = { onlyFavorites = !onlyFavorites },
                                    leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("Gắn sao") }
                                )
                                folders.forEach { folder ->
                                    FilterChip(
                                        selected = selectedFolderId == folder.id,
                                        onClick = {
                                            selectedFolderId = if (selectedFolderId == folder.id) Folder.ALL_ID else folder.id
                                            onlyFavorites = false
                                        },
                                        leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text(folder.name) }
                                    )
                                }
                                FilterChip(
                                    selected = false,
                                    onClick = { showCreateFolderDialog = true },
                                    leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("Thêm") }
                                )
                            }

                            // Documents List / Grid
                            if (filteredDocs.isEmpty()) {
                                EmptyStateView(
                                    icon = Icons.Default.DocumentScanner,
                                    title = if (searchQuery.isNotBlank()) "Không tìm thấy tài liệu" else "Chưa có tài liệu nào",
                                    subtitle = if (searchQuery.isNotBlank())
                                        "Thử tìm với từ khóa khác."
                                    else
                                        "Nhấn \"Quét ngay\" hoặc chọn ảnh từ thư viện để tạo bản scan đầu tiên.",
                                    actionText = if (searchQuery.isBlank()) "Quét tài liệu đầu tiên" else null,
                                    onAction = if (searchQuery.isBlank()) onScanDocument else null,
                                    modifier = Modifier.weight(1f)
                                )
                            } else if (isGridView) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 92.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    items(filteredDocs, key = { it.id }) { doc ->
                                        DocumentGridCard(
                                            doc = doc,
                                            sizeText = PdfAndShareUtils.formatBytes(getDocSize(doc)),
                                            onClick = { onOpenDocument(doc) },
                                            onToggleFavorite = { onToggleFavorite(doc.id) },
                                            onRename = { docToRename = doc },
                                            onMove = { docToMove = doc },
                                            onSharePdf = {
                                                scope.launch {
                                                    val pdf = PdfAndShareUtils.generatePdf(
                                                        context, doc, PdfExportOptions(doc.title)
                                                    )
                                                    if (pdf != null) PdfAndShareUtils.shareFile(context, pdf, "application/pdf", "Chia sẻ PDF")
                                                    else Toast.makeText(context, "Không tạo được PDF", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            onTrash = { onTrashDocument(doc.id) }
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 92.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    items(filteredDocs, key = { it.id }) { doc ->
                                        DocumentListCard(
                                            doc = doc,
                                            sizeText = PdfAndShareUtils.formatBytes(getDocSize(doc)),
                                            onClick = { onOpenDocument(doc) },
                                            onToggleFavorite = { onToggleFavorite(doc.id) },
                                            onRename = { docToRename = doc },
                                            onMove = { docToMove = doc },
                                            onSharePdf = {
                                                scope.launch {
                                                    val pdf = PdfAndShareUtils.generatePdf(
                                                        context, doc, PdfExportOptions(doc.title)
                                                    )
                                                    if (pdf != null) PdfAndShareUtils.shareFile(context, pdf, "application/pdf", "Chia sẻ PDF")
                                                    else Toast.makeText(context, "Không tạo được PDF", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            onTrash = { onTrashDocument(doc.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> HistoryScreen(
                        historyItems = historyItems,
                        documents = documents,
                        onOpenDocument = onOpenDocument,
                        onDeleteHistoryItem = onDeleteHistoryItem,
                        onClearHistory = onClearHistory,
                        onRecordHistory = onRecordHistory,
                        onScanDocument = onScanDocument
                    )

                    2 -> ToolsScreen(
                        activeDocuments = activeDocs,
                        trashedCount = trashedCount,
                        settings = settings,
                        licenseStatus = licenseStatus,
                        onLicenseUpdated = onLicenseUpdated,
                        onUpdateSettings = onUpdateSettings,
                        onScanDocument = onScanDocument,
                        onScanIdCard = onScanIdCard,
                        onOpenQr = onOpenQr,
                        onOpenSignature = onOpenSignature,
                        onOpenTrash = onOpenTrash,
                        onOpenCoffee = onOpenCoffee,
                        onMergeDocuments = onMergeDocuments
                    )

                    3 -> BuyMeCoffeeScreen(
                        updateCheckUrl = settings.updateCheckUrl,
                        onUpdateUrlChanged = { newUrl ->
                            onUpdateSettings(settings.copy(updateCheckUrl = newUrl))
                        },
                        showBackButton = false
                    )
                }
            }
        }
    }

    // Create Folder Dialog
    if (showLicenseDialog) {
        LicenseActivationDialog(
            status = licenseStatus,
            onDismiss = { showLicenseDialog = false },
            onStatusUpdated = onLicenseUpdated
        )
    }

    if (showCreateFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("Tạo thư mục mới") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên thư mục") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateFolder(name)
                        showCreateFolderDialog = false
                    },
                    enabled = name.isNotBlank()
                ) { Text("Tạo") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("Hủy") }
            }
        )
    }

    // Rename Dialog
    docToRename?.let { doc ->
        var title by remember { mutableStateOf(doc.title) }
        AlertDialog(
            onDismissRequest = { docToRename = null },
            title = { Text("Đổi tên tài liệu") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên mới") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRenameDocument(doc.id, title)
                    docToRename = null
                }) { Text("Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { docToRename = null }) { Text("Hủy") }
            }
        )
    }

    // Move to Folder Dialog
    docToMove?.let { doc ->
        AlertDialog(
            onDismissRequest = { docToMove = null },
            title = { Text("Chuyển vào thư mục") },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onMoveToFolder(doc.id, Folder.ALL_ID)
                                docToMove = null
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Home, contentDescription = null, tint = BhtTealPrimary)
                        Spacer(Modifier.width(10.dp))
                        Text("Không thuộc thư mục")
                    }
                    folders.forEach { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onMoveToFolder(doc.id, folder.id)
                                    docToMove = null
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null, tint = BhtTealPrimary)
                            Spacer(Modifier.width(10.dp))
                            Text(folder.name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { docToMove = null }) { Text("Đóng") }
            }
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = color.copy(alpha = 0.14f),
            modifier = Modifier.size(50.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DocumentListCard(
    doc: ScanDocument,
    sizeText: String,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onSharePdf: () -> Unit,
    onTrash: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LocalBitmapImage(
                path = doc.coverPath,
                contentDescription = doc.title,
                modifier = Modifier
                    .size(width = 58.dp, height = 74.dp)
                    .clip(RoundedCornerShape(10.dp)),
                maxDim = 260
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = formatDateShort(doc.updatedAt),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${doc.pageCount} trang",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = sizeText,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (doc.isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                    contentDescription = "Gắn sao",
                    tint = if (doc.isFavorite) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Tùy chọn")
                }
                DocOverflowMenu(
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    onSharePdf = onSharePdf,
                    onRename = onRename,
                    onMove = onMove,
                    onTrash = onTrash
                )
            }
        }
    }
}

@Composable
private fun DocumentGridCard(
    doc: ScanDocument,
    sizeText: String,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onSharePdf: () -> Unit,
    onTrash: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.82f)
            ) {
                LocalBitmapImage(
                    path = doc.coverPath,
                    contentDescription = doc.title,
                    modifier = Modifier.fillMaxSize(),
                    maxDim = 360
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.6f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "${doc.pageCount} trang",
                        color = Color.White,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        if (doc.isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                        contentDescription = "Gắn sao",
                        tint = if (doc.isFavorite) Color(0xFFFFB300) else Color.White
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = doc.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = sizeText,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Tùy chọn", modifier = Modifier.size(18.dp))
                    }
                    DocOverflowMenu(
                        expanded = menuExpanded,
                        onDismiss = { menuExpanded = false },
                        onSharePdf = onSharePdf,
                        onRename = onRename,
                        onMove = onMove,
                        onTrash = onTrash
                    )
                }
            }
        }
    }
}

@Composable
private fun DocOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSharePdf: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onTrash: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Chia sẻ PDF") },
            leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null) },
            onClick = { onDismiss(); onSharePdf() }
        )
        DropdownMenuItem(
            text = { Text("Đổi tên") },
            leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
            onClick = { onDismiss(); onRename() }
        )
        DropdownMenuItem(
            text = { Text("Chuyển thư mục") },
            leadingIcon = { Icon(Icons.Default.DriveFileMove, contentDescription = null) },
            onClick = { onDismiss(); onMove() }
        )
        DropdownMenuItem(
            text = { Text("Chuyển vào thùng rác", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onTrash() }
        )
    }
}
