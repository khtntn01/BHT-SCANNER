package com.bht.scanner.data

import java.util.UUID

enum class ScanFilter(val label: String, val shortLabel: String) {
    ORIGINAL("Ảnh gốc", "Gốc"),
    MAGIC_COLOR("Sáng rõ HD", "Sáng rõ"),
    VIVID_COLOR("Màu rực rỡ", "Rực rỡ"),
    SOFT_TONE("Dịu mắt", "Dịu mắt"),
    WHITEBOARD("Bảng trắng", "Bảng trắng"),
    BLACK_WHITE("Trắng đen", "Đen trắng"),
    HIGH_CONTRAST_BW("B&W Đậm nét", "B&W Đậm"),
    GRAYSCALE("Thang xám HD", "Xám"),
    SHARP_ECO("Tiết kiệm mực", "Tiết kiệm"),
    WARM_SEPIA("Giấy cổ ấm", "Giấy ấm"),
    INVERT("Đảo màu", "Đảo màu"),
    CUSTOM("Tùy chỉnh", "Tùy chỉnh")
}

enum class ScanMode(val label: String, val hint: String) {
    DOCUMENT("Tài liệu", "Căn chỉnh tài liệu trong khung hình rồi chụp"),
    ID_CARD("CCCD / Thẻ ID", "Chụp mặt trước & mặt sau để ghép trên 1 trang A4"),
    BOOK("Sách / Báo", "Giữ máy thẳng song song với trang sách"),
    WHITEBOARD("Bảng trắng", "Tự động tăng sáng & tương phản chữ viết"),
    QR_CODE("Mã QR", "Đưa mã QR hoặc mã vạch vào giữa khung")
}

enum class PdfPageSize(val label: String, val widthPt: Int, val heightPt: Int) {
    A4("A4 (210×297 mm)", 595, 842),
    A5("A5 (148×210 mm)", 420, 595),
    LETTER("Letter (8.5×11 in)", 612, 792),
    FIT_IMAGE("Vừa kích thước ảnh", 0, 0)
}

enum class PdfQuality(val label: String, val jpegQuality: Int, val maxDimension: Int) {
    HIGH("Cao (rõ nét)", 95, 2800),
    MEDIUM("Trung bình (cân bằng)", 82, 2000),
    LOW("Nhỏ gọn (tiết kiệm MB)", 65, 1400)
}

data class ScannedPage(
    val id: String = UUID.randomUUID().toString(),
    val originalPath: String,
    val processedPath: String,
    val filter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val brightness: Float = 0f,     // -80..80
    val contrast: Float = 1f,       // 0.4..2.4
    val saturation: Float = 1f,     // 0.0..2.2
    val sharpness: Float = 0f,      // 0.0..2.0
    val warmth: Float = 0f,         // -50..50
    val rotationDeg: Int = 0,
    val ocrText: String = "",
    val watermarkText: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class ScanDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val folderId: String = Folder.ALL_ID,
    val pages: List<ScannedPage> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long = 0L,
    val tag: String = "Tài liệu"
) {
    val pageCount: Int get() = pages.size
    val coverPath: String? get() = pages.firstOrNull()?.processedPath
}

data class Folder(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val ALL_ID = "all"
        const val ID_CARDS_ID = "id_cards"
        const val CONTRACTS_ID = "contracts"
        const val INVOICES_ID = "invoices"
        const val STUDY_ID = "study"

        fun defaults(): List<Folder> = listOf(
            Folder(ID_CARDS_ID, "CCCD / Giấy tờ", isDefault = true),
            Folder(CONTRACTS_ID, "Hợp đồng", isDefault = true),
            Folder(INVOICES_ID, "Hóa đơn", isDefault = true),
            Folder(STUDY_ID, "Học tập", isDefault = true)
        )
    }
}

data class SignatureItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val filePath: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class QrHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val rawValue: String,
    val formatLabel: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class PdfExportOptions(
    val fileName: String,
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val quality: PdfQuality = PdfQuality.HIGH,
    val showPageNumbers: Boolean = true,
    val watermarkText: String = "",
    val watermarkAlpha: Float = 0.2f
)

enum class AiProvider(val label: String, val fallbackStrongestModels: List<String>, val hint: String) {
    GEMINI(
        label = "Google Gemini",
        fallbackStrongestModels = listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.0-flash"),
        hint = "Lấy API key tại aistudio.google.com"
    ),
    OPENAI(
        label = "OpenAI",
        fallbackStrongestModels = listOf("gpt-4.1", "gpt-4o", "o3"),
        hint = "Lấy API key tại platform.openai.com"
    );

    val defaultModel: String get() = AUTO_MODEL

    companion object {
        const val AUTO_MODEL = "auto"
    }
}

data class ExportHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val docId: String,
    val title: String,
    val actionLabel: String,   // "Đã scan", "Đã tải PDF", "Đã chia sẻ PDF", "Đã lưu JPG", "Đã chia sẻ ảnh"
    val format: String = "SCAN", // "SCAN", "PDF", "JPG"
    val pageCount: Int = 1,
    val fileSizeBytes: Long = 0L,
    val coverPath: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class AppSettings(
    val darkMode: Boolean = false,
    val defaultFilter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val pinEnabled: Boolean = false,
    val pinCode: String = "",
    val authorWatermarkDefault: Boolean = false,
    val autoSaveToGallery: Boolean = false,
    val autoDetectAndDeskew: Boolean = true,
    val aiEnabled: Boolean = false,
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val aiApiKey: String = "",
    val aiModel: String = AiProvider.AUTO_MODEL,
    val useLatestStrongestAi: Boolean = true,
    val updateCheckUrl: String = DEFAULT_GITHUB_RELEASES_API
) {
    val hasValidAiKey: Boolean get() = aiEnabled && aiApiKey.trim().length >= 10

    companion object {
        const val GITHUB_REPO_URL = "https://github.com/khtntn01/BHT-SCANNER"
        const val GITHUB_RELEASES_URL = "https://github.com/khtntn01/BHT-SCANNER/releases"
        const val DEFAULT_GITHUB_RELEASES_API = "https://api.github.com/repos/khtntn01/BHT-SCANNER/releases/latest"
    }
}
