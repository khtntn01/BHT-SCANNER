package com.bht.scanner.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.BuildConfig
import com.bht.scanner.data.AiProvider
import com.bht.scanner.data.AppSettings
import com.bht.scanner.data.ScanDocument
import com.bht.scanner.data.ScanFilter
import com.bht.scanner.ui.components.EmptyStateView
import com.bht.scanner.ui.components.LocalBitmapImage
import com.bht.scanner.ui.components.formatDateShort
import com.bht.scanner.ui.theme.BhtCoffeeAmber
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.AiScanAssistant
import com.bht.scanner.util.LicenseAccessState
import com.bht.scanner.util.LicenseStatus
import com.bht.scanner.util.PdfAndShareUtils
import kotlinx.coroutines.launch

@Composable
fun ToolsScreen(
    activeDocuments: List<ScanDocument>,
    trashedCount: Int,
    settings: AppSettings,
    licenseStatus: LicenseStatus,
    onLicenseUpdated: (LicenseStatus) -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onScanDocument: () -> Unit,
    onScanIdCard: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenSignature: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenCoffee: () -> Unit,
    onMergeDocuments: suspend (List<String>, String) -> ScanDocument?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showMergeDialog by remember { mutableStateOf(false) }
    var showAiKeyDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Công cụ tài liệu",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Đầy đủ tiện ích như CS Scanner và các công cụ mở rộng hữu ích.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Prominent License & Trial Card
        ToolCard(
            icon = Icons.Default.VerifiedUser,
            iconColor = BhtTealPrimary,
            title = if (licenseStatus.isLifetime) "Bản quyền: Vĩnh viễn"
            else if (licenseStatus.state == LicenseAccessState.LICENSE_ACTIVE) "Bản quyền còn ${licenseStatus.remainingDays} ngày"
            else "Dùng thử: còn ${licenseStatus.remainingDays} ngày",
            subtitle = "Mã máy: ${licenseStatus.deviceCode} • Nhấn để nhập Key mới hoặc gia hạn",
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            onClick = { showLicenseDialog = true }
        )

        // Prominent AI API Key configuration card (user enters their OWN key)
        ToolCard(
            icon = Icons.Default.Key,
            iconColor = Color(0xFF7B1FA2),
            title = if (settings.hasValidAiKey)
                "AI Scan API Key (Đang bật • ${settings.aiProvider.label})"
            else
                "Nhập API Key để quét AI chất lượng cao",
            subtitle = if (settings.hasValidAiKey)
                if (settings.useLatestStrongestAi)
                    "Đang bật tự chọn model mới & mạnh nhất • Bảo toàn 100% nội dung bản gốc."
                else
                    "Model: ${settings.aiModel} • Chỉ nhận diện khung & OCR nguyên văn, giữ nguyên 100% bản gốc."
            else
                "Tự nhập API Key (Gemini / OpenAI) — mặc định tự chọn model mới & mạnh nhất hiện nay và trong tương lai.",
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            onClick = { showAiKeyDialog = true }
        )

        ToolCard(
            icon = Icons.Default.DocumentScanner,
            iconColor = BhtTealPrimary,
            title = "Quét tài liệu thông minh",
            subtitle = "Tự nhận diện khung, tự cân thẳng khi chụp lệch, xác nhận trước khi cắt.",
            onClick = onScanDocument
        )
        ToolCard(
            icon = Icons.Default.Badge,
            iconColor = Color(0xFF1565C0),
            title = "Quét CCCD / Thẻ ID (2 mặt)",
            subtitle = "Chụp mặt trước & sau, tự động ghép gọn trên 1 trang A4 sẵn sàng in.",
            onClick = onScanIdCard
        )
        ToolCard(
            icon = Icons.Default.MergeType,
            iconColor = Color(0xFF6A1B9A),
            title = "Ghép nhiều tài liệu thành 1 PDF",
            subtitle = "Chọn 2 hoặc nhiều tài liệu đã quét để gộp thành 1 tệp PDF duy nhất.",
            onClick = {
                if (activeDocuments.size < 2) {
                    Toast.makeText(context, "Cần ít nhất 2 tài liệu để ghép!", Toast.LENGTH_SHORT).show()
                } else {
                    showMergeDialog = true
                }
            }
        )
        ToolCard(
            icon = Icons.Default.Draw,
            iconColor = Color(0xFF2E7D32),
            title = "Chữ ký số cá nhân",
            subtitle = "Vẽ & lưu nhiều chữ ký tay để đóng dấu nhanh lên hợp đồng, đơn từ.",
            onClick = onOpenSignature
        )
        ToolCard(
            icon = Icons.Default.QrCodeScanner,
            iconColor = Color(0xFF00838F),
            title = "Quét mã QR / Barcode / VietQR",
            subtitle = "Quét nhanh bằng camera, lưu lịch sử, sao chép hoặc mở liên kết.",
            onClick = onOpenQr
        )
        ToolCard(
            icon = Icons.Default.TextSnippet,
            iconColor = Color(0xFFEF6C00),
            title = "Nhận diện chữ (OCR)",
            subtitle = "Mở bất kỳ tài liệu nào → nhấn OCR để trích xuất văn bản sao chép ngay.",
            onClick = onScanDocument
        )
        ToolCard(
            icon = Icons.Default.DeleteOutline,
            iconColor = Color(0xFF546E7A),
            title = "Thùng rác ($trashedCount)",
            subtitle = "Khôi phục hoặc xóa vĩnh viễn các tài liệu đã xóa tạm thời.",
            onClick = onOpenTrash
        )
        ToolCard(
            icon = Icons.Default.Coffee,
            iconColor = BhtCoffeeAmber,
            title = "Mời tác giả Bùi Hoàng Thuấn ly cafe ☕",
            subtitle = "Ủng hộ nhà phát triển duy trì và nâng cấp BHT SCANNER.",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            onClick = onOpenCoffee
        )

        Spacer(Modifier.height(80.dp))
    }

    if (showLicenseDialog) {
        LicenseActivationDialog(
            status = licenseStatus,
            onDismiss = { showLicenseDialog = false },
            onStatusUpdated = onLicenseUpdated
        )
    }

    if (showAiKeyDialog) {
        AiApiKeyDialog(
            settings = settings,
            onDismiss = { showAiKeyDialog = false },
            onSave = { updated ->
                onUpdateSettings(updated)
                showAiKeyDialog = false
                Toast.makeText(
                    context,
                    if (updated.hasValidAiKey) "Đã lưu API Key ${updated.aiProvider.label}!"
                    else "Đã cập nhật cấu hình AI",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    if (showMergeDialog) {
        val selectedIds = remember { mutableStateListOf<String>() }
        var mergeTitle by remember { mutableStateOf("Tài liệu gộp PDF") }

        AlertDialog(
            onDismissRequest = { showMergeDialog = false },
            title = { Text("Chọn tài liệu để ghép") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = mergeTitle,
                        onValueChange = { mergeTitle = it },
                        label = { Text("Tên tài liệu mới") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    activeDocuments.forEach { doc ->
                        val checked = selectedIds.contains(doc.id)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedIds.remove(doc.id) else selectedIds.add(doc.id)
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selectedIds.add(doc.id) else selectedIds.remove(doc.id)
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(doc.title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text("${doc.pageCount} trang", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMergeDialog = false
                        scope.launch {
                            val result = onMergeDocuments(selectedIds.toList(), mergeTitle)
                            if (result != null) {
                                Toast.makeText(context, "Đã ghép thành '${result.title}'!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = selectedIds.size >= 2
                ) { Text("Ghép (${selectedIds.size})") }
            },
            dismissButton = {
                TextButton(onClick = { showMergeDialog = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
fun AiApiKeyDialog(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (AppSettings) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(settings.aiProvider) }
    var apiKey by remember { mutableStateOf(settings.aiApiKey) }
    var model by remember { mutableStateOf(settings.aiModel.ifBlank { AiProvider.AUTO_MODEL }) }
    var useLatestStrongest by remember { mutableStateOf(settings.useLatestStrongestAi) }
    var aiEnabled by remember { mutableStateOf(settings.aiEnabled) }
    var autoDetect by remember { mutableStateOf(settings.autoDetectAndDeskew) }
    var showKey by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = BhtTealPrimary)
                Spacer(Modifier.width(8.dp))
                Text("Cấu hình AI Scan API Key", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Strict original content guarantee banner
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = BhtTealPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Nguyên tắc bảo toàn bản gốc: AI chỉ hỗ trợ nhận diện tọa độ 4 góc cắt, độ nghiêng và trích xuất OCR nguyên văn. Tuyệt đối KHÔNG chỉnh sửa, vẽ lại hay thay đổi bất kỳ chữ viết, chữ ký, con dấu nào của bản gốc.",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                // Auto detect & deskew switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tự nhận diện khung & cân thẳng", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Chạy ngay trên máy, hoàn toàn miễn phí", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = autoDetect, onCheckedChange = { autoDetect = it })
                }

                // Provider selector
                Text("Nhà cung cấp AI", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiProvider.entries.forEach { p ->
                        FilterChip(
                            selected = provider == p,
                            onClick = {
                                provider = p
                                model = p.defaultModel
                                testStatus = null
                            },
                            label = { Text(p.label, fontSize = 12.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        testStatus = null
                    },
                    label = { Text("API Key cá nhân của bạn") },
                    placeholder = { Text(provider.hint) },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Ẩn/hiện key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                // Direct one-tap link to create an API Key
                val createKeyUrl = if (provider == AiProvider.GEMINI)
                    "https://aistudio.google.com/app/apikey"
                else
                    "https://platform.openai.com/api-keys"
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(createKeyUrl)))
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.OpenInBrowser,
                            contentDescription = null,
                            tint = BhtTealPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (provider == AiProvider.GEMINI)
                                    "Chưa có key? Bấm để tạo API Key Gemini miễn phí"
                                else
                                    "Chưa có key? Bấm để mở trang tạo API Key OpenAI",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = BhtTealPrimary
                            )
                            Text(
                                text = createKeyUrl,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tự động chọn model mới & mạnh nhất", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(
                            "Tự dò các model mới nhất (kể cả model ra mắt trong tương lai) để đạt chất lượng scan tốt nhất",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = useLatestStrongest,
                        onCheckedChange = {
                            useLatestStrongest = it
                            if (it) model = AiProvider.AUTO_MODEL
                        }
                    )
                }

                if (!useLatestStrongest) {
                    OutlinedTextField(
                        value = if (model == AiProvider.AUTO_MODEL) "" else model,
                        onValueChange = { model = it },
                        label = { Text("Tên model thủ công") },
                        placeholder = { Text(provider.fallbackStrongestModels.first()) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bật hỗ trợ AI khi quét & OCR", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Khóa chỉ lưu cục bộ trên điện thoại của bạn", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = aiEnabled,
                        onCheckedChange = { aiEnabled = it }
                    )
                }

                // Test connection button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                isTesting = true
                                testStatus = null
                                val res = AiScanAssistant.testConnection(
                                    provider = provider,
                                    apiKey = apiKey,
                                    model = model,
                                    autoSelectStrongest = useLatestStrongest
                                )
                                isTesting = false
                                testStatus = res.fold(
                                    onSuccess = { true to it },
                                    onFailure = { false to (it.message ?: "Kết nối thất bại") }
                                )
                            }
                        },
                        enabled = !isTesting && apiKey.trim().length >= 10,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Text("Kiểm tra key", fontSize = 12.sp)
                        }
                    }
                    if (apiKey.isNotBlank()) {
                        TextButton(onClick = {
                            apiKey = ""
                            aiEnabled = false
                            testStatus = null
                        }) {
                            Text("Xóa key", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                    }
                }

                testStatus?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = apiKey.trim()
                    onSave(
                        settings.copy(
                            aiProvider = provider,
                            aiApiKey = trimmed,
                            aiModel = if (useLatestStrongest) AiProvider.AUTO_MODEL else model.trim().ifBlank { AiProvider.AUTO_MODEL },
                            useLatestStrongestAi = useLatestStrongest,
                            aiEnabled = aiEnabled && trimmed.length >= 10,
                            autoDetectAndDeskew = autoDetect
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary)
            ) { Text("Lưu cấu hình") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

@Composable
private fun ToolCard(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = iconColor.copy(alpha = 0.14f),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(26.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
fun TrashScreen(
    trashedDocs: List<ScanDocument>,
    onBack: () -> Unit,
    onRestore: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
    onEmptyTrash: () -> Unit
) {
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
                    Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại")
                }
                Text(
                    text = "Thùng rác (${trashedDocs.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (trashedDocs.isNotEmpty()) {
                    TextButton(onClick = onEmptyTrash) {
                        Text("Dọn sạch", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (trashedDocs.isEmpty()) {
            EmptyStateView(
                icon = Icons.Default.DeleteOutline,
                title = "Thùng rác trống",
                subtitle = "Các tài liệu bị xóa sẽ nằm ở đây trước khi bạn xóa vĩnh viễn.",
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(trashedDocs, key = { it.id }) { doc ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LocalBitmapImage(
                                path = doc.coverPath,
                                contentDescription = doc.title,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                maxDim = 200
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(doc.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    "${doc.pageCount} trang • ${formatDateShort(doc.trashedAt)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onRestore(doc.id) }) {
                                Icon(Icons.Default.RestoreFromTrash, contentDescription = "Khôi phục", tint = BhtTealPrimary)
                            }
                            IconButton(onClick = { onDeleteForever(doc.id) }) {
                                Icon(Icons.Default.DeleteForever, contentDescription = "Xóa vĩnh viễn", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    licenseStatus: LicenseStatus,
    onLicenseUpdated: (LicenseStatus) -> Unit,
    storageUsedBytes: Long,
    cacheBytes: Long,
    onBack: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onClearCache: () -> Unit,
    onOpenCoffee: () -> Unit
) {
    val context = LocalContext.current
    var showPinDialog by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }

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
                    Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại")
                }
                Text(
                    text = "Cài đặt",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLicenseDialog = true }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = BhtTealPrimary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(licenseStatus.statusTitle, fontWeight = FontWeight.Bold)
                        Text(
                            "${licenseStatus.statusDetail}\nMã máy: ${licenseStatus.deviceCode}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text("Gia hạn", color = BhtTealPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            SettingSwitchItem(
                icon = Icons.Default.DarkMode,
                title = "Giao diện tối (Dark Mode)",
                subtitle = "Dịu mắt hơn khi quét và đọc tài liệu ban đêm",
                checked = settings.darkMode,
                onCheckedChange = { onUpdateSettings(settings.copy(darkMode = it)) }
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showFilterDialog = true }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = null, tint = BhtTealPrimary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bộ lọc mặc định khi quét", fontWeight = FontWeight.SemiBold)
                        Text(settings.defaultFilter.label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            SettingSwitchItem(
                icon = Icons.Default.Lock,
                title = "Khóa ứng dụng bằng mã PIN",
                subtitle = if (settings.pinEnabled) "Đang bảo vệ tài liệu bằng PIN 4 số" else "Bảo vệ giấy tờ cá nhân như CCCD, hợp đồng",
                checked = settings.pinEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) showPinDialog = true
                    else onUpdateSettings(settings.copy(pinEnabled = false, pinCode = ""))
                }
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Storage, contentDescription = null, tint = BhtTealPrimary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Dung lượng đã sử dụng", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Tổng: ${PdfAndShareUtils.formatBytes(storageUsedBytes)} (Cache: ${PdfAndShareUtils.formatBytes(cacheBytes)})",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = {
                        onClearCache()
                        Toast.makeText(context, "Đã dọn bộ nhớ đệm!", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Dọn")
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Author & Coffee Card
            Card(
                onClick = onOpenCoffee,
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Coffee, contentDescription = null, tint = BhtCoffeeAmber, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mời ly cafe cho tác giả", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(
                            "Bùi Hoàng Thuấn • BIDV 8856390841",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "BHT SCANNER • Phiên bản ${BuildConfig.VERSION_NAME}\nPhát triển bởi Bùi Hoàng Thuấn",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Thiết lập mã PIN 4 số") },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) pin = it },
                    label = { Text("Nhập 4 chữ số") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateSettings(settings.copy(pinEnabled = true, pinCode = pin))
                        showPinDialog = false
                        Toast.makeText(context, "Đã bật khóa PIN!", Toast.LENGTH_SHORT).show()
                    },
                    enabled = pin.length == 4
                ) { Text("Lưu PIN") }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Hủy") }
            }
        )
    }

    if (showLicenseDialog) {
        LicenseActivationDialog(
            status = licenseStatus,
            onDismiss = { showLicenseDialog = false },
            onStatusUpdated = onLicenseUpdated
        )
    }

    if (showFilterDialog) {
        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            title = { Text("Chọn bộ lọc mặc định") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ScanFilter.entries.forEach { f ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdateSettings(settings.copy(defaultFilter = f))
                                    showFilterDialog = false
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                f.label,
                                fontWeight = if (f == settings.defaultFilter) FontWeight.Bold else FontWeight.Normal,
                                color = if (f == settings.defaultFilter) BhtTealPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilterDialog = false }) { Text("Đóng") }
            }
        )
    }
}

@Composable
private fun SettingSwitchItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = BhtTealPrimary)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
