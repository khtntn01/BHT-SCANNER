package com.bht.scanner.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.BuildConfig
import com.bht.scanner.R
import com.bht.scanner.data.AppSettings
import com.bht.scanner.ui.theme.BhtCoffeeAmber
import com.bht.scanner.ui.theme.BhtCoffeeBrown
import com.bht.scanner.ui.theme.BhtCoffeeGold
import com.bht.scanner.ui.theme.BhtTealDark
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.AiScanAssistant
import com.bht.scanner.util.PdfAndShareUtils
import kotlinx.coroutines.launch

@Composable
fun BuyMeCoffeeScreen(
    updateCheckUrl: String = "",
    onUpdateUrlChanged: (String) -> Unit = {},
    showBackButton: Boolean = true,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val accountName = "BUI HOANG THUAN"
    val accountNumber = "8856390841"
    val bankName = "BIDV - PGD Sông Công"
    val transferMemo = "Moi tac gia Bui Hoang Thuan ly cafe"

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<AiScanAssistant.UpdateCheckResult?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }
    var showUpdateUrlDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        // Warm gradient header banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF4E342E), Color(0xFF6D4C41), BhtCoffeeAmber)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp)
        ) {
            if (showBackButton) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Quay lại",
                        tint = Color.White
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (showBackButton) 16.dp else 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.2f),
                    modifier = Modifier.size(68.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Coffee,
                            contentDescription = null,
                            tint = Color(0xFFFFECB3),
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Mời tác giả ly cafe",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Bùi Hoàng Thuấn • Tác giả BHT SCANNER",
                    color = Color(0xFFFFECB3),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Cảm ơn bạn đã tin dùng BHT SCANNER! Nếu ứng dụng giúp công việc và học tập của bạn thuận tiện hơn, hãy mời tác giả một ly cà phê để tiếp thêm động lực cập nhật nhiều tính năng hữu ích mới nhé.",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // VietQR Image Card (Exact uploaded QR image)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "QUÉT MÃ VIETQR ĐỂ ỦNG HỘ",
                        color = BhtTealDark,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        letterSpacing = 0.8.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Image(
                        painter = painterResource(id = R.drawable.vietqr_bui_hoang_thuan),
                        contentDescription = "Mã VietQR ủng hộ tác giả Bùi Hoàng Thuấn",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .aspectRatio(0.94f)
                            .clip(RoundedCornerShape(16.dp))
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val ok = PdfAndShareUtils.saveDrawableToGallery(
                                        context,
                                        R.drawable.vietqr_bui_hoang_thuan,
                                        "VietQR_Bui_Hoang_Thuan.jpg"
                                    )
                                    Toast.makeText(
                                        context,
                                        if (ok) "Đã lưu mã VietQR vào Pictures/BHT Scanner!" else "Lưu thất bại",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lưu mã QR", fontSize = 13.sp)
                        }
                        Button(
                            onClick = {
                                PdfAndShareUtils.shareDrawableImage(
                                    context,
                                    R.drawable.vietqr_bui_hoang_thuan,
                                    "VietQR_Bui_Hoang_Thuan.jpg",
                                    "Ủng hộ ly cafe cho tác giả Bùi Hoàng Thuấn (BHT SCANNER)\nBIDV: $accountNumber - $accountName"
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = BhtCoffeeAmber),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Chia sẻ QR", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Bank details copy card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Thông tin chuyển khoản",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = BhtCoffeeBrown
                    )
                    Spacer(Modifier.height(10.dp))

                    BankInfoRow(
                        icon = Icons.Default.Person,
                        label = "Chủ tài khoản",
                        value = accountName,
                        onCopy = {
                            PdfAndShareUtils.copyToClipboard(context, "Chủ TK", accountName, "Đã sao chép tên chủ tài khoản!")
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    BankInfoRow(
                        icon = Icons.Default.AccountBalance,
                        label = "Ngân hàng",
                        value = bankName,
                        onCopy = {
                            PdfAndShareUtils.copyToClipboard(context, "Ngân hàng", bankName, "Đã sao chép tên ngân hàng!")
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    BankInfoRow(
                        icon = Icons.Default.ContentCopy,
                        label = "Số tài khoản",
                        value = accountNumber,
                        valueColor = BhtTealPrimary,
                        onCopy = {
                            PdfAndShareUtils.copyToClipboard(context, "Số tài khoản", accountNumber, "Đã sao chép STK: $accountNumber")
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    BankInfoRow(
                        icon = Icons.Default.Coffee,
                        label = "Nội dung chuyển khoản",
                        value = transferMemo,
                        onCopy = {
                            PdfAndShareUtils.copyToClipboard(context, "Nội dung CK", transferMemo, "Đã sao chép nội dung chuyển khoản!")
                        }
                    )
                }
            }

            // App Update Menu inside Buy Me a Coffee screen
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.SystemUpdate,
                                    contentDescription = null,
                                    tint = BhtTealPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Cập nhật ứng dụng",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    isCheckingUpdate = true
                                    updateResult = AiScanAssistant.checkForUpdates(
                                        updateUrl = updateCheckUrl,
                                        currentVersionCode = BuildConfig.VERSION_CODE,
                                        currentVersionName = BuildConfig.VERSION_NAME
                                    )
                                    isCheckingUpdate = false
                                    showUpdateDialog = true
                                }
                            },
                            enabled = !isCheckingUpdate,
                            colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isCheckingUpdate) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(17.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Kiểm tra cập nhật", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = { showChangelogDialog = true },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Có gì mới", fontSize = 12.sp)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Nguồn: github.com/khtntn01/BHT-SCANNER",
                            fontSize = 11.sp,
                            color = BhtTealPrimary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(AppSettings.GITHUB_RELEASES_URL))
                                        )
                                    }
                                }
                                .padding(vertical = 4.dp)
                        )
                        Text(
                            text = "Đổi URL",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showUpdateUrlDialog = true }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Thank you footer
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFE53935),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Trân trọng cảm ơn sự đồng hành của bạn!",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(Modifier.height(if (showBackButton) 16.dp else 80.dp))
        }
    }

    if (showUpdateDialog && updateResult != null) {
        val res = updateResult!!
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = {
                Text(
                    if (res.hasUpdate) "Có bản cập nhật mới v${res.latestVersion}!" else "Trạng thái cập nhật",
                    fontWeight = FontWeight.Bold
                )
            },
            text = { Text(res.message) },
            confirmButton = {
                if (res.hasUpdate && res.downloadUrl.isNotBlank()) {
                    Button(onClick = {
                        showUpdateDialog = false
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(res.downloadUrl)))
                        }
                    }) { Text("Tải APK bản mới") }
                } else {
                    Button(onClick = { showUpdateDialog = false }) { Text("Đóng") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showUpdateDialog = false
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(AppSettings.GITHUB_RELEASES_URL))
                        )
                    }
                }) { Text("Mở GitHub") }
            }
        )
    }

    if (showChangelogDialog) {
        AlertDialog(
            onDismissRequest = { showChangelogDialog = false },
            title = { Text("Có gì mới trong v${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "• Nâng cấp thuật toán tự nhận diện 4 góc cạnh tài liệu (Connected-Component + Sobel + RANSAC), nhận diện khung trực tiếp trên CameraX và thêm kính lúp phóng đại góc khi chỉnh tay.\n" +
                        "• Thêm menu Lịch sử lưu toàn bộ file đã scan, tải PDF/JPG và chia sẻ theo thời gian.\n" +
                        "• Kết nối trực tiếp GitHub Releases (khtntn01/BHT-SCANNER) để kiểm tra & tải file APK cập nhật.\n" +
                        "• Tự nhập API Key (Google Gemini / OpenAI) trong menu Công cụ — giữ nguyên 100% nội dung gốc."
                )
            },
            confirmButton = {
                Button(onClick = { showChangelogDialog = false }) { Text("Đã hiểu") }
            }
        )
    }

    if (showUpdateUrlDialog) {
        var tempUrl by remember { mutableStateOf(updateCheckUrl) }
        AlertDialog(
            onDismissRequest = { showUpdateUrlDialog = false },
            title = { Text("Cấu hình URL kiểm tra cập nhật") },
            text = {
                Column {
                    Text(
                        "Nhập đường dẫn JSON phiên bản (chứa versionCode, versionName, notes, downloadUrl):",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tempUrl,
                        onValueChange = { tempUrl = it },
                        placeholder = { Text("https://.../version.json") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateUrlChanged(tempUrl.trim())
                    showUpdateUrlDialog = false
                    Toast.makeText(context, "Đã lưu URL kiểm tra cập nhật", Toast.LENGTH_SHORT).show()
                }) { Text("Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateUrlDialog = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun BankInfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCopy),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = BhtCoffeeAmber,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = valueColor)
        }
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = BhtCoffeeGold.copy(alpha = 0.16f)
        ) {
            Text(
                text = "Sao chép",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = BhtCoffeeBrown,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
