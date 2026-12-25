package com.bht.scanner.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.R
import com.bht.scanner.ui.theme.BhtCoffeeAmber
import com.bht.scanner.ui.theme.BhtCoffeeBrown
import com.bht.scanner.ui.theme.BhtTealDeep
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.AndroidLicenseManager
import com.bht.scanner.util.LicenseAccessState
import com.bht.scanner.util.LicenseStatus
import com.bht.scanner.util.PdfAndShareUtils
import kotlinx.coroutines.launch

/**
 * Shared key activation, remote author renewal check, and device ID copy widget
 * used inside both [LicenseLockScreen] and [LicenseActivationDialog].
 */
@Composable
fun LicenseActivationPanel(
    status: LicenseStatus,
    onStatusUpdated: (LicenseStatus) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var keyInput by remember { mutableStateOf("") }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }
    var isSyncingRemote by remember { mutableStateOf(false) }
    var showQrRenewalDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Stable Hardware-Bound Device ID
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    PdfAndShareUtils.copyToClipboard(
                        context,
                        "Mã thiết bị",
                        status.deviceCode,
                        "Đã sao chép Mã thiết bị: ${status.deviceCode}"
                    )
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Mã thiết bị của máy (cố định khi gỡ cài lại)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = status.deviceCode,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = BhtTealPrimary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = BhtTealPrimary.copy(alpha = 0.14f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = "Sao chép",
                            tint = BhtTealPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Chép mã", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BhtTealPrimary)
                    }
                }
            }
        }

        // License key input field
        OutlinedTextField(
            value = keyInput,
            onValueChange = {
                keyInput = it
                feedbackMsg = null
            },
            label = { Text("Nhập Key bản quyền mới") },
            placeholder = { Text("BHT1....") },
            leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
            maxLines = 3,
            modifier = Modifier.fillMaxWidth()
        )

        if (!feedbackMsg.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (feedbackIsError) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = feedbackMsg!!,
                    fontSize = 12.sp,
                    color = if (feedbackIsError) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Button(
            onClick = {
                val res = AndroidLicenseManager.activateKey(context, keyInput)
                feedbackIsError = !res.success
                feedbackMsg = res.message
                onStatusUpdated(res.status)
            },
            enabled = keyInput.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = BhtTealPrimary),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Kích hoạt Key bản quyền", fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            onClick = {
                scope.launch {
                    isSyncingRemote = true
                    val sync = AndroidLicenseManager.syncWithAuthorServer(context)
                    isSyncingRemote = false
                    feedbackIsError = !sync.status.isAllowed || !sync.fetched
                    feedbackMsg = sync.message
                    onStatusUpdated(sync.status)
                }
            },
            enabled = !isSyncingRemote,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
        ) {
            if (isSyncingRemote) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            } else {
                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text("Kiểm tra gia hạn từ tác giả", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }

        // Author contact / VietQR renewal card
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showQrRenewalDialog = true }
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Coffee,
                    contentDescription = null,
                    tint = BhtCoffeeAmber,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Gia hạn qua tác giả Bùi Hoàng Thuấn",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = BhtCoffeeBrown
                    )
                    Text(
                        "Gửi Mã thiết bị ${status.deviceCode} hoặc bấm để mở VietQR BIDV (8856390841)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }

    if (showQrRenewalDialog) {
        AlertDialog(
            onDismissRequest = { showQrRenewalDialog = false },
            title = { Text("Liên hệ & Gia hạn bản quyền", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Chủ TK: BUI HOANG THUAN\nBIDV - PGD Sông Công: 8856390841\nNội dung: Gia han ${status.deviceCode}",
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Image(
                        painter = painterResource(id = R.drawable.vietqr_bui_hoang_thuan),
                        contentDescription = "VietQR tác giả Bùi Hoàng Thuấn",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .aspectRatio(0.94f)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    PdfAndShareUtils.copyToClipboard(
                        context,
                        "Nội dung gia hạn",
                        "Gia han BHT SCANNER - Ma may: ${status.deviceCode}",
                        "Đã chép thông tin gửi tác giả!"
                    )
                }) { Text("Chép mã máy") }
            },
            dismissButton = {
                TextButton(onClick = { showQrRenewalDialog = false }) { Text("Đóng") }
            }
        )
    }
}

/**
 * Full-screen mandatory block displayed whenever the trial or license key has expired
 * or system clock tampering is detected. Blocks all app features until activated or renewed.
 */
@Composable
fun LicenseLockScreen(
    status: LicenseStatus,
    onStatusUpdated: (LicenseStatus) -> Unit
) {
    // Consume Android Back button strictly so user cannot bypass lock screen
    BackHandler(enabled = true) { }

    val isClockError = status.state == LicenseAccessState.CLOCK_TAMPERED

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E2A28), Color(0xFF132225), Color(0xFF0B1315))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = if (isClockError) Color(0xFFFFB300).copy(alpha = 0.2f) else Color(0xFFE53935).copy(alpha = 0.22f),
            modifier = Modifier.size(76.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isClockError) Icons.Default.Warning else Icons.Default.Lock,
                    contentDescription = null,
                    tint = if (isClockError) Color(0xFFFFD54F) else Color(0xFFFF8A80),
                    modifier = Modifier.size(38.dp)
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Text(
            text = "BHT SCANNER ĐÃ TẠM KHÓA",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(8.dp))

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color.White.copy(alpha = 0.08f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = status.statusTitle,
                    color = Color(0xFFFFAB91),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = status.statusDetail,
                    color = Color(0xFFE0F2F1),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Mở khóa / Gia hạn bản quyền",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = BhtTealDeep
                )
                Spacer(Modifier.height(10.dp))
                LicenseActivationPanel(
                    status = status,
                    onStatusUpdated = onStatusUpdated
                )
            }
        }
    }
}

/**
 * Dialog opened inside Settings, Tools, or Home banner to view current trial/license status
 * and enter or renew a license key proactively before expiration.
 */
@Composable
fun LicenseActivationDialog(
    status: LicenseStatus,
    onDismiss: () -> Unit,
    onStatusUpdated: (LicenseStatus) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Bản quyền & Dùng thử",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = status.statusTitle,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = status.statusDetail,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                LicenseActivationPanel(
                    status = status,
                    onStatusUpdated = onStatusUpdated
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}
