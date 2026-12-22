package com.bht.scanner.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bht.scanner.data.ExportHistoryItem
import com.bht.scanner.data.PdfExportOptions
import com.bht.scanner.data.ScanDocument
import com.bht.scanner.ui.components.EmptyStateView
import com.bht.scanner.ui.components.LocalBitmapImage
import com.bht.scanner.ui.components.formatDateShort
import com.bht.scanner.ui.theme.BhtTealPrimary
import com.bht.scanner.util.PdfAndShareUtils
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(
    historyItems: List<ExportHistoryItem>,
    documents: List<ScanDocument>,
    onOpenDocument: (ScanDocument) -> Unit,
    onDeleteHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRecordHistory: (doc: ScanDocument, actionLabel: String, format: String, sizeBytes: Long) -> Unit,
    onScanDocument: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var filterTab by remember { mutableIntStateOf(0) } // 0=Tất cả, 1=Hôm nay, 2=Tuần này, 3=Đã xuất PDF/JPG
    var showClearConfirm by remember { mutableStateOf(false) }

    val now = System.currentTimeMillis()
    val oneDayMs = 24L * 60 * 60 * 1000
    val oneWeekMs = 7L * oneDayMs

    val filtered = remember(historyItems, searchQuery, filterTab) {
        historyItems.filter { item ->
            val matchQuery = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.actionLabel.contains(searchQuery, ignoreCase = true)
            val matchFilter = when (filterTab) {
                1 -> now - item.timestamp <= oneDayMs
                2 -> now - item.timestamp <= oneWeekMs
                3 -> item.format == "PDF" || item.format == "JPG"
                else -> true
            }
            matchQuery && matchFilter
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lịch sử quét & xuất file",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${historyItems.size} hoạt động đã lưu gần đây",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (historyItems.isNotEmpty()) {
                IconButton(onClick = { showClearConfirm = true }) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = "Xóa lịch sử",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Tìm file trong lịch sử...") },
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
                .padding(horizontal = 14.dp, vertical = 6.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = filterTab == 0, onClick = { filterTab = 0 }, label = { Text("Tất cả") })
            FilterChip(selected = filterTab == 1, onClick = { filterTab = 1 }, label = { Text("Hôm nay") })
            FilterChip(selected = filterTab == 2, onClick = { filterTab = 2 }, label = { Text("7 ngày qua") })
            FilterChip(selected = filterTab == 3, onClick = { filterTab = 3 }, label = { Text("Đã xuất file") })
        }

        if (filtered.isEmpty()) {
            EmptyStateView(
                icon = Icons.Default.History,
                title = if (searchQuery.isNotBlank()) "Không tìm thấy trong lịch sử" else "Chưa có lịch sử scan",
                subtitle = if (searchQuery.isNotBlank())
                    "Thử từ khóa hoặc bộ lọc thời gian khác."
                else
                    "Tất cả tài liệu bạn quét, tải PDF/JPG hoặc chia sẻ sẽ được tự động lưu lại tại đây.",
                actionText = if (searchQuery.isBlank() && filterTab == 0) "Quét tài liệu ngay" else null,
                onAction = if (searchQuery.isBlank() && filterTab == 0) onScanDocument else null,
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val linkedDoc = documents.find { it.id == item.docId && !it.isTrashed }
                    val badgeColor = when (item.format) {
                        "PDF" -> Color(0xFFD32F2F)
                        "JPG" -> Color(0xFF1565C0)
                        else -> BhtTealPrimary
                    }

                    Card(
                        onClick = {
                            if (linkedDoc != null) {
                                onOpenDocument(linkedDoc)
                            } else {
                                Toast.makeText(
                                    context,
                                    "Tài liệu gốc đã được xóa hoặc nằm trong Thùng rác",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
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
                                path = linkedDoc?.coverPath ?: item.coverPath,
                                contentDescription = item.title,
                                modifier = Modifier
                                    .size(width = 52.dp, height = 66.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                maxDim = 220
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = formatDateShort(item.timestamp),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(5.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = badgeColor.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = item.actionLabel,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "${item.pageCount} trang • ${PdfAndShareUtils.formatBytes(item.fileSizeBytes)}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (linkedDoc != null) {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val pdf = PdfAndShareUtils.generatePdf(
                                                context,
                                                linkedDoc,
                                                PdfExportOptions(linkedDoc.title)
                                            )
                                            val ok = pdf != null && PdfAndShareUtils.savePdfToDownloads(context, pdf)
                                            if (ok && pdf != null) {
                                                onRecordHistory(linkedDoc, "Đã tải PDF", "PDF", pdf.length())
                                            }
                                            Toast.makeText(
                                                context,
                                                if (ok) "Đã tải PDF về Download/BHT Scanner/${pdf?.name}"
                                                else "Tải PDF thất bại",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = "Tải PDF", tint = BhtTealPrimary, modifier = Modifier.size(19.dp))
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val pdf = PdfAndShareUtils.generatePdf(
                                                context,
                                                linkedDoc,
                                                PdfExportOptions(linkedDoc.title)
                                            )
                                            if (pdf != null) {
                                                onRecordHistory(linkedDoc, "Đã chia sẻ PDF", "PDF", pdf.length())
                                                PdfAndShareUtils.shareFile(context, pdf, "application/pdf", "Chia sẻ PDF")
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = "Chia sẻ PDF", tint = Color(0xFF1565C0), modifier = Modifier.size(19.dp))
                                }
                            } else {
                                IconButton(
                                    onClick = { onDeleteHistoryItem(item.id) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa dòng lịch sử", modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Xóa toàn bộ lịch sử?") },
            text = { Text("Chỉ xóa danh sách lịch sử hiển thị. Các tài liệu gốc trong mục Tài liệu vẫn được giữ nguyên an toàn.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearHistory()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Xóa lịch sử") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Hủy") }
            }
        )
    }
}
