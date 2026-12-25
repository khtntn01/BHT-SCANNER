package com.bht.scanner.util

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin + JCE base64 encoder/decoder safe for Android API 24+ and pure JVM unit tests.
 */
object LicenseBase64 {
    private const val URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encodeUrlNoPad(data: ByteArray): String {
        val sb = StringBuilder((data.size * 4 + 2) / 3)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val has1 = i + 1 < data.size
            val b1 = if (has1) (data[i + 1].toInt() and 0xFF) else 0
            val has2 = i + 2 < data.size
            val b2 = if (has2) (data[i + 2].toInt() and 0xFF) else 0

            sb.append(URL_ALPHABET[b0 ushr 2])
            sb.append(URL_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (has1) {
                sb.append(URL_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            }
            if (has2) {
                sb.append(URL_ALPHABET[b2 and 0x3F])
            }
            i += 3
        }
        return sb.toString()
    }

    fun decodeAny(input: String): ByteArray? {
        val clean = input.trim()
            .replace("\r", "")
            .replace("\n", "")
            .replace(" ", "")
            .trimEnd('=')
        if (clean.isEmpty() || clean.length % 4 == 1) return null

        val out = ByteArray((clean.length * 3) / 4)
        var outPos = 0
        var buf = 0
        var bits = 0

        for (ch in clean) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> return null
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outPos++] = ((buf ushr bits) and 0xFF).toByte()
            }
        }
        return if (outPos == out.size) out else out.copyOf(outPos)
    }
}

enum class LicenseAccessState {
    TRIAL_ACTIVE,
    TRIAL_EXPIRED,
    LICENSE_ACTIVE,
    LICENSE_EXPIRED,
    CLOCK_TAMPERED
}

data class LicensePayload(
    val devicePattern: String,
    val expiryToken: String, // "PERM" or "yyyyMMdd"
    val isLifetime: Boolean,
    val expiryEndMillis: Long,
    val expiryDisplayText: String
)

sealed class KeyVerifyResult {
    data class Valid(val payload: LicensePayload) : KeyVerifyResult()
    data class Expired(val payload: LicensePayload) : KeyVerifyResult()
    data class WrongDevice(val targetDevice: String, val actualDevice: String) : KeyVerifyResult()
    data object InvalidSignature : KeyVerifyResult()
    data object Malformed : KeyVerifyResult()
}

data class TrialAnchorRecord(
    val deviceCode: String,
    val trialStartMs: Long,
    val maxSeenMs: Long,
    val trialExhausted: Boolean,
    val activeKey: String,
    val updatedAtMs: Long
)

data class LicenseStatus(
    val deviceCode: String,
    val state: LicenseAccessState,
    val isAllowed: Boolean,
    val trialStartMs: Long,
    val maxSeenMs: Long,
    val remainingDays: Int,
    val remainingHours: Int,
    val isLifetime: Boolean,
    val expiryDisplayText: String,
    val activeKey: String,
    val statusTitle: String,
    val statusDetail: String
)

/**
 * Pure Kotlin + JCE license verifier and anti-tamper evaluator (zero Android framework dependency).
 */
object LicenseEngine {
    const val TRIAL_DAYS = 7
    const val TRIAL_DURATION_MS = TRIAL_DAYS * 24L * 3600L * 1000L
    const val CLOCK_ROLLBACK_TOLERANCE_MS = 6L * 3600L * 1000L
    const val DEFAULT_REMOTE_LICENSE_URL = "https://raw.githubusercontent.com/khtntn01/BHT-SCANNER/main/licenses.json"

    // P-256 ECDSA Public Key matching author's local signing key (safe to publish; cannot forge keys)
    const val AUTHOR_PUBLIC_KEY_SPKI_B64 =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEWImk8u1L17VxQl0snTucVMjRtG7GY6z6Dd4bmyJ+eMRvFlRgj7zFXKGmaEg+UNpDZCX2Amha0bzP3ZwZ+jeXYg=="

    private const val ANCHOR_SALT = "BHT_SCANNER_TRIAL_GUARD_V1_8856390841"

    fun parsePublicKey(spkiB64: String = AUTHOR_PUBLIC_KEY_SPKI_B64): PublicKey {
        val bytes = LicenseBase64.decodeAny(spkiB64)
            ?: throw IllegalArgumentException("Invalid public key Base64")
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    fun formatDateDdMmYyyy(millis: Long): String {
        val fmt = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        return fmt.format(Date(millis))
    }

    private fun parseYyyyMmDdEndOfDay(token: String): Long? {
        if (!token.matches(Regex("\\d{8}"))) return null
        val y = token.substring(0, 4).toInt()
        val m = token.substring(4, 6).toInt() - 1
        val d = token.substring(6, 8).toInt()
        if (m !in 0..11 || d !in 1..31) return null
        val cal = Calendar.getInstance().apply {
            isLenient = false
            set(y, m, d, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return runCatching { cal.timeInMillis }.getOrNull()
    }

    fun verifyLicenseKey(
        rawKey: String,
        deviceCode: String,
        nowMs: Long = System.currentTimeMillis(),
        maxSeenMs: Long = nowMs,
        publicKey: PublicKey = parsePublicKey()
    ): KeyVerifyResult {
        val normalized = rawKey.trim().replace(Regex("\\s+"), "")
        val parts = normalized.split(".")
        if (parts.size != 3 || parts[0] != "BHT1") {
            return KeyVerifyResult.Malformed
        }

        val payloadBytes = LicenseBase64.decodeAny(parts[1]) ?: return KeyVerifyResult.Malformed
        val sigBytes = LicenseBase64.decodeAny(parts[2]) ?: return KeyVerifyResult.Malformed

        val signatureValid = runCatching {
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(publicKey)
            sig.update(payloadBytes)
            sig.verify(sigBytes)
        }.getOrDefault(false)

        if (!signatureValid) {
            return KeyVerifyResult.InvalidSignature
        }

        val payloadStr = String(payloadBytes, Charsets.UTF_8)
        val fields = payloadStr.split("|")
        if (fields.size != 3 || fields[0] != "BHT1") {
            return KeyVerifyResult.Malformed
        }

        val targetDevice = fields[1].trim().uppercase(Locale.ROOT)
        val normalizedCurrent = deviceCode.trim().uppercase(Locale.ROOT)
        if (targetDevice != "ALL" && targetDevice != normalizedCurrent) {
            return KeyVerifyResult.WrongDevice(targetDevice, normalizedCurrent)
        }

        val expToken = fields[2].trim().uppercase(Locale.ROOT)
        val isPerm = expToken == "PERM"
        val endMillis = if (isPerm) {
            Long.MAX_VALUE
        } else {
            parseYyyyMmDdEndOfDay(expToken) ?: return KeyVerifyResult.Malformed
        }
        val display = if (isPerm) {
            "Vĩnh viễn"
        } else {
            "${expToken.substring(6, 8)}/${expToken.substring(4, 6)}/${expToken.substring(0, 4)}"
        }
        val payload = LicensePayload(
            devicePattern = targetDevice,
            expiryToken = expToken,
            isLifetime = isPerm,
            expiryEndMillis = endMillis,
            expiryDisplayText = display
        )

        val effectiveNow = max(nowMs, maxSeenMs)
        return if (!isPerm && effectiveNow > endMillis) {
            KeyVerifyResult.Expired(payload)
        } else {
            KeyVerifyResult.Valid(payload)
        }
    }

    private fun computeAnchorMac(body: String, deviceCode: String): String {
        val secret = "$ANCHOR_SALT|$deviceCode".toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        val digest = mac.doFinal(body.toByteArray(Charsets.UTF_8))
        return LicenseBase64.encodeUrlNoPad(digest)
    }

    fun encodeAnchor(record: TrialAnchorRecord): String {
        val safeKey = LicenseBase64.encodeUrlNoPad(record.activeKey.toByteArray(Charsets.UTF_8))
        val body = "${record.deviceCode}|${record.trialStartMs}|${record.maxSeenMs}|${if (record.trialExhausted) 1 else 0}|$safeKey|${record.updatedAtMs}"
        val tag = computeAnchorMac(body, record.deviceCode)
        return "BHTG1.$body.$tag"
    }

    fun decodeAnchor(encoded: String, expectedDeviceCode: String): TrialAnchorRecord? {
        val clean = encoded.trim()
        if (!clean.startsWith("BHTG1.")) return null
        val rest = clean.removePrefix("BHTG1.")
        val lastDot = rest.lastIndexOf('.')
        if (lastDot <= 0) return null
        val body = rest.substring(0, lastDot)
        val tag = rest.substring(lastDot + 1)

        val parts = body.split("|")
        if (parts.size != 6) return null
        val dev = parts[0]
        if (!dev.equals(expectedDeviceCode, ignoreCase = true)) return null
        if (computeAnchorMac(body, dev) != tag) return null

        val trialStart = parts[1].toLongOrNull() ?: return null
        val maxSeen = parts[2].toLongOrNull() ?: return null
        val exhausted = parts[3] == "1"
        val keyBytes = if (parts[4].isEmpty()) ByteArray(0) else (LicenseBase64.decodeAny(parts[4]) ?: return null)
        val activeKey = String(keyBytes, Charsets.UTF_8)
        val updatedAt = parts[5].toLongOrNull() ?: return null

        return TrialAnchorRecord(
            deviceCode = dev,
            trialStartMs = trialStart,
            maxSeenMs = maxSeen,
            trialExhausted = exhausted,
            activeKey = activeKey,
            updatedAtMs = updatedAt
        )
    }

    /**
     * Authoritative license evaluation merging all surviving local anchors, install time,
     * remote author keys/blocks, and clock rollback detection.
     */
    fun evaluateAccess(
        deviceCode: String,
        anchors: List<TrialAnchorRecord>,
        packageFirstInstallTimeMs: Long,
        remoteBlocked: Boolean = false,
        remoteKey: String? = null,
        pendingKey: String? = null,
        nowMs: Long = System.currentTimeMillis(),
        publicKey: PublicKey = parsePublicKey()
    ): Pair<LicenseStatus, TrialAnchorRecord> {
        val validAnchors = anchors.filter { it.deviceCode.equals(deviceCode, ignoreCase = true) }
        val earliestAnchorStart = validAnchors.mapNotNull { it.trialStartMs.takeIf { ts -> ts > 0L } }.minOrNull()
        val highestAnchorClock = validAnchors.maxOfOrNull { it.maxSeenMs } ?: 0L
        val anyExhausted = remoteBlocked || validAnchors.any { it.trialExhausted }

        val effectiveMaxSeen = max(nowMs, highestAnchorClock)
        val clockTampered = highestAnchorClock > nowMs + CLOCK_ROLLBACK_TOLERANCE_MS

        // Never allow packageFirstInstallTime from a reinstall to reset an earlier recorded trialStart!
        val installBound = if (packageFirstInstallTimeMs in 1L..nowMs) packageFirstInstallTimeMs else nowMs
        val trialStart = when {
            earliestAnchorStart != null -> min(earliestAnchorStart, installBound)
            else -> installBound
        }

        // Collect all unique non-blank key candidates
        val candidateKeys = linkedSetOf<String>().apply {
            pendingKey?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            remoteKey?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            validAnchors.mapNotNull { it.activeKey.trim().takeIf { k -> k.isNotEmpty() } }.forEach(::add)
        }

        var bestValidKey: String? = null
        var bestValidPayload: LicensePayload? = null
        var latestExpiredKey: String? = null
        var latestExpiredPayload: LicensePayload? = null

        for (candidate in candidateKeys) {
            when (val res = verifyLicenseKey(candidate, deviceCode, nowMs, effectiveMaxSeen, publicKey)) {
                is KeyVerifyResult.Valid -> {
                    if (bestValidPayload == null ||
                        (!bestValidPayload!!.isLifetime && (res.payload.isLifetime || res.payload.expiryEndMillis > bestValidPayload!!.expiryEndMillis))
                    ) {
                        bestValidPayload = res.payload
                        bestValidKey = candidate
                    }
                }
                is KeyVerifyResult.Expired -> {
                    if (latestExpiredPayload == null || res.payload.expiryEndMillis > latestExpiredPayload!!.expiryEndMillis) {
                        latestExpiredPayload = res.payload
                        latestExpiredKey = candidate
                    }
                }
                else -> Unit
            }
        }

        // 1. Active Lifetime or Unexpired Key (with clock tamper guard for timed keys)
        if (bestValidPayload != null && bestValidKey != null) {
            if (clockTampered && !bestValidPayload.isLifetime) {
                val rec = TrialAnchorRecord(deviceCode, trialStart, highestAnchorClock, anyExhausted, bestValidKey, nowMs)
                return LicenseStatus(
                    deviceCode = deviceCode,
                    state = LicenseAccessState.CLOCK_TAMPERED,
                    isAllowed = false,
                    trialStartMs = trialStart,
                    maxSeenMs = highestAnchorClock,
                    remainingDays = 0,
                    remainingHours = 0,
                    isLifetime = false,
                    expiryDisplayText = bestValidPayload.expiryDisplayText,
                    activeKey = bestValidKey,
                    statusTitle = "Phát hiện đồng hồ hệ thống bị chỉnh lùi",
                    statusDetail = "Vui lòng bật lại ngày giờ tự động theo mạng hoặc nhập Key vĩnh viễn để tiếp tục sử dụng."
                ) to rec
            }

            val remMs = if (bestValidPayload.isLifetime) Long.MAX_VALUE else (bestValidPayload.expiryEndMillis - effectiveMaxSeen).coerceAtLeast(0L)
            val remDays = if (bestValidPayload.isLifetime) 9999 else ((remMs + 86_399_999L) / 86_400_000L).toInt()
            val remHours = if (bestValidPayload.isLifetime) 9999 else (remMs / 3_600_000L).toInt()

            val rec = TrialAnchorRecord(deviceCode, trialStart, effectiveMaxSeen, anyExhausted, bestValidKey, nowMs)
            return LicenseStatus(
                deviceCode = deviceCode,
                state = LicenseAccessState.LICENSE_ACTIVE,
                isAllowed = true,
                trialStartMs = trialStart,
                maxSeenMs = effectiveMaxSeen,
                remainingDays = remDays,
                remainingHours = remHours,
                isLifetime = bestValidPayload.isLifetime,
                expiryDisplayText = bestValidPayload.expiryDisplayText,
                activeKey = bestValidKey,
                statusTitle = if (bestValidPayload.isLifetime) "Bản quyền Vĩnh viễn" else "Bản quyền đang hoạt động",
                statusDetail = if (bestValidPayload.isLifetime)
                    "Đã kích hoạt trọn đời cho thiết bị $deviceCode"
                else
                    "Hiệu lực đến ${bestValidPayload.expiryDisplayText} (còn $remDays ngày)"
            ) to rec
        }

        // 2. Clock rollback during trial
        if (clockTampered) {
            val rec = TrialAnchorRecord(deviceCode, trialStart, highestAnchorClock, anyExhausted, latestExpiredKey.orEmpty(), nowMs)
            return LicenseStatus(
                deviceCode = deviceCode,
                state = LicenseAccessState.CLOCK_TAMPERED,
                isAllowed = false,
                trialStartMs = trialStart,
                maxSeenMs = highestAnchorClock,
                remainingDays = 0,
                remainingHours = 0,
                isLifetime = false,
                expiryDisplayText = latestExpiredPayload?.expiryDisplayText ?: formatDateDdMmYyyy(trialStart + TRIAL_DURATION_MS),
                activeKey = latestExpiredKey.orEmpty(),
                statusTitle = "Phát hiện thời gian máy bị thay đổi",
                statusDetail = "Đồng hồ hệ thống bị chỉnh lùi so với mốc đã ghi nhận. Hãy đặt lại ngày giờ tự động hoặc nhập Key mới."
            ) to rec
        }

        // 3. Previously active key has expired -> hard lock permanently (no fallback to fresh trial!)
        if (latestExpiredPayload != null && latestExpiredKey != null) {
            val rec = TrialAnchorRecord(deviceCode, trialStart, effectiveMaxSeen, true, latestExpiredKey, nowMs)
            return LicenseStatus(
                deviceCode = deviceCode,
                state = LicenseAccessState.LICENSE_EXPIRED,
                isAllowed = false,
                trialStartMs = trialStart,
                maxSeenMs = effectiveMaxSeen,
                remainingDays = 0,
                remainingHours = 0,
                isLifetime = false,
                expiryDisplayText = latestExpiredPayload.expiryDisplayText,
                activeKey = latestExpiredKey,
                statusTitle = "Key bản quyền đã hết hạn (${latestExpiredPayload.expiryDisplayText})",
                statusDetail = "Vui lòng nhập Key bản quyền mới hoặc liên hệ tác giả Bùi Hoàng Thuấn để gia hạn tiếp tục sử dụng."
            ) to rec
        }

        // 4. Trial evaluation (permanently exhausted once expired or remoteBlocked; survives uninstall via anchors)
        val trialEndMs = trialStart + TRIAL_DURATION_MS
        val elapsedMs = (effectiveMaxSeen - trialStart).coerceAtLeast(0L)
        if (anyExhausted || elapsedMs >= TRIAL_DURATION_MS) {
            val rec = TrialAnchorRecord(deviceCode, trialStart, effectiveMaxSeen, true, "", nowMs)
            return LicenseStatus(
                deviceCode = deviceCode,
                state = LicenseAccessState.TRIAL_EXPIRED,
                isAllowed = false,
                trialStartMs = trialStart,
                maxSeenMs = effectiveMaxSeen,
                remainingDays = 0,
                remainingHours = 0,
                isLifetime = false,
                expiryDisplayText = formatDateDdMmYyyy(trialEndMs),
                activeKey = "",
                statusTitle = "Đã hết thời gian dùng thử $TRIAL_DAYS ngày",
                statusDetail = "Thiết bị ($deviceCode) đã sử dụng hết lượt dùng thử (gỡ đi cài lại vẫn không được cấp thêm). Vui lòng nhập Key hoặc liên hệ tác giả gia hạn."
            ) to rec
        }

        // 5. Active initial trial
        val remTrialMs = (trialEndMs - effectiveMaxSeen).coerceAtLeast(0L)
        val remTrialDays = ((remTrialMs + 86_399_999L) / 86_400_000L).toInt().coerceIn(1, TRIAL_DAYS)
        val remTrialHours = (remTrialMs / 3_600_000L).toInt().coerceAtLeast(1)
        val rec = TrialAnchorRecord(deviceCode, trialStart, effectiveMaxSeen, false, "", nowMs)

        return LicenseStatus(
            deviceCode = deviceCode,
            state = LicenseAccessState.TRIAL_ACTIVE,
            isAllowed = true,
            trialStartMs = trialStart,
            maxSeenMs = effectiveMaxSeen,
            remainingDays = remTrialDays,
            remainingHours = remTrialHours,
            isLifetime = false,
            expiryDisplayText = formatDateDdMmYyyy(trialEndMs),
            activeKey = "",
            statusTitle = "Đang dùng thử miễn phí",
            statusDetail = "Còn $remTrialDays ngày dùng thử (hết hạn ${formatDateDdMmYyyy(trialEndMs)})"
        ) to rec
    }
}

/**
 * Android hardware-bound Device ID, multi-anchor trial persistence (survives app reinstall where OS allows + Auto Backup),
 * and author remote license/extension fetcher.
 */
object AndroidLicenseManager {
    private const val PREF_NAME = "bht_license_prefs"
    private const val PREF_ANCHOR_KEY = "signed_anchor_record"
    private const val PREF_REMOTE_BLOCKED = "remote_trial_blocked"
    private const val PREF_REMOTE_KEY = "remote_extension_key"
    private const val INTERNAL_GUARD_NAME = "bht_trial_guard.dat"
    private const val MEDIASTORE_DOC_NAME = "bht_license_guard.dat"
    private val WIDEVINE_UUID = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)

    data class ActivationResult(
        val success: Boolean,
        val status: LicenseStatus,
        val message: String
    )

    data class RemoteSyncResult(
        val fetched: Boolean,
        val status: LicenseStatus,
        val message: String
    )

    /**
     * Generates a stable hardware-scoped Device ID ("BHT-XXXX-XXXX-XXXX") that does NOT reset
     * across uninstall & reinstall on the same device with the same APK signing key.
     */
    fun getStableDeviceCode(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()

        val widevineHex = runCatching {
            val drm = MediaDrm(WIDEVINE_UUID)
            try {
                val idBytes = drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID)
                idBytes.joinToString("") { "%02x".format(it) }
            } finally {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    drm.close()
                } else {
                    @Suppress("DEPRECATION")
                    drm.release()
                }
            }
        }.getOrNull().orEmpty()

        val rawSeed = listOf(
            androidId.ifBlank { "no_aid" },
            widevineHex.ifBlank { Build.FINGERPRINT },
            Build.BOARD,
            Build.BRAND,
            Build.MODEL
        ).joinToString("|")

        val digest = MessageDigest.getInstance("SHA-256").digest(rawSeed.toByteArray(Charsets.UTF_8))
        val hex12 = digest.take(6).joinToString("") { "%02X".format(it) }
        return "BHT-${hex12.substring(0, 4)}-${hex12.substring(4, 8)}-${hex12.substring(8, 12)}"
    }

    private fun getPackageFirstInstallTime(context: Context): Long = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    }.getOrDefault(0L)

    private fun getLegacyExternalGuardFiles(): List<File> = buildList {
        runCatching {
            @Suppress("DEPRECATION")
            val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            add(File(docs, "BHT Scanner/.bht_license_guard"))
            add(File(docs, ".BHTScanner_guard"))
        }
        runCatching {
            @Suppress("DEPRECATION")
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            add(File(dl, "BHT Scanner/.bht_license_guard"))
        }
    }

    private fun readMediaStoreAnchor(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val collection = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(MediaStore.Files.FileColumns._ID)
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
            val args = arrayOf(MEDIASTORE_DOC_NAME)
            context.contentResolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val text = runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                    if (!text.isNullOrBlank()) return@runCatching text
                }
            }
            null
        }.getOrNull()
    }

    private fun writeMediaStoreAnchor(context: Context, encoded: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val collection = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(MediaStore.Files.FileColumns._ID)
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
            val args = arrayOf(MEDIASTORE_DOC_NAME)

            var existingUri: android.net.Uri? = null
            context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    existingUri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                }
            }

            if (existingUri != null) {
                val wrote = runCatching {
                    context.contentResolver.openOutputStream(existingUri!!, "wt")?.use { out ->
                        out.write(encoded.toByteArray(Charsets.UTF_8))
                    }
                    true
                }.getOrDefault(false)
                if (wrote) return@runCatching
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, MEDIASTORE_DOC_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/BHT Scanner")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(collection, values) ?: return@runCatching
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(encoded.toByteArray(Charsets.UTF_8))
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
    }

    private fun readAllAnchors(context: Context, deviceCode: String): List<TrialAnchorRecord> {
        val rawStrings = mutableListOf<String>()
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.getString(PREF_ANCHOR_KEY, null)?.let { rawStrings.add(it) }

        val internalFile = File(context.filesDir, INTERNAL_GUARD_NAME)
        if (internalFile.exists()) {
            runCatching { internalFile.readText() }.getOrNull()?.let { rawStrings.add(it) }
        }

        getLegacyExternalGuardFiles().forEach { f ->
            if (f.exists()) {
                runCatching { f.readText() }.getOrNull()?.let { rawStrings.add(it) }
            }
        }

        readMediaStoreAnchor(context)?.let { rawStrings.add(it) }

        return rawStrings.mapNotNull { LicenseEngine.decodeAnchor(it, deviceCode) }
    }

    private fun persistAnchorEverywhere(context: Context, record: TrialAnchorRecord) {
        val encoded = LicenseEngine.encodeAnchor(record)
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(PREF_ANCHOR_KEY, encoded).apply()

        runCatching {
            File(context.filesDir, INTERNAL_GUARD_NAME).writeText(encoded)
        }

        getLegacyExternalGuardFiles().forEach { f ->
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(encoded)
            }
        }

        writeMediaStoreAnchor(context, encoded)
    }

    fun evaluateCurrentStatus(context: Context): LicenseStatus {
        val deviceCode = getStableDeviceCode(context)
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val remoteBlocked = prefs.getBoolean(PREF_REMOTE_BLOCKED, false)
        val remoteKey = prefs.getString(PREF_REMOTE_KEY, null)
        val anchors = readAllAnchors(context, deviceCode)

        val (status, mergedRecord) = LicenseEngine.evaluateAccess(
            deviceCode = deviceCode,
            anchors = anchors,
            packageFirstInstallTimeMs = getPackageFirstInstallTime(context),
            remoteBlocked = remoteBlocked,
            remoteKey = remoteKey,
            nowMs = System.currentTimeMillis()
        )

        persistAnchorEverywhere(context, mergedRecord)
        return status
    }

    fun activateKey(context: Context, rawKey: String): ActivationResult {
        val deviceCode = getStableDeviceCode(context)
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val anchors = readAllAnchors(context, deviceCode)
        val maxSeen = max(System.currentTimeMillis(), anchors.maxOfOrNull { it.maxSeenMs } ?: 0L)

        return when (val verify = LicenseEngine.verifyLicenseKey(rawKey, deviceCode, System.currentTimeMillis(), maxSeen)) {
            is KeyVerifyResult.Valid -> {
                val cleanKey = rawKey.trim().replace(Regex("\\s+"), "")
                val (newStatus, merged) = LicenseEngine.evaluateAccess(
                    deviceCode = deviceCode,
                    anchors = anchors,
                    packageFirstInstallTimeMs = getPackageFirstInstallTime(context),
                    remoteBlocked = prefs.getBoolean(PREF_REMOTE_BLOCKED, false),
                    remoteKey = cleanKey,
                    pendingKey = cleanKey,
                    nowMs = System.currentTimeMillis()
                )
                persistAnchorEverywhere(context, merged)
                ActivationResult(
                    success = newStatus.isAllowed,
                    status = newStatus,
                    message = if (verify.payload.isLifetime)
                        "Kích hoạt bản quyền Vĩnh viễn thành công!"
                    else
                        "Kích hoạt bản quyền đến ${verify.payload.expiryDisplayText} thành công!"
                )
            }
            is KeyVerifyResult.Expired -> {
                val current = evaluateCurrentStatus(context)
                ActivationResult(
                    false,
                    current,
                    "Key này đã hết hạn vào ${verify.payload.expiryDisplayText}. Vui lòng dùng key mới."
                )
            }
            is KeyVerifyResult.WrongDevice -> {
                val current = evaluateCurrentStatus(context)
                ActivationResult(
                    false,
                    current,
                    "Key chỉ cấp cho thiết bị ${verify.targetDevice}, không khớp máy hiện tại (${verify.actualDevice})."
                )
            }
            KeyVerifyResult.InvalidSignature -> {
                val current = evaluateCurrentStatus(context)
                ActivationResult(false, current, "Chữ ký Key bản quyền không hợp lệ.")
            }
            KeyVerifyResult.Malformed -> {
                val current = evaluateCurrentStatus(context)
                ActivationResult(false, current, "Định dạng Key không đúng (phải bắt đầu bằng BHT1.).")
            }
        }
    }

    /**
     * Checks remote author JSON ([LicenseEngine.DEFAULT_REMOTE_LICENSE_URL]) for a signed renewal key
     * matching this device (or universal "ALL") OR remote trial block status.
     */
    suspend fun syncWithAuthorServer(
        context: Context,
        licenseUrl: String = LicenseEngine.DEFAULT_REMOTE_LICENSE_URL
    ): RemoteSyncResult = withContext(Dispatchers.IO) {
        val deviceCode = getStableDeviceCode(context)
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        runCatching {
            val sep = if (licenseUrl.contains("?")) "&" else "?"
            val urlWithTs = "$licenseUrl${sep}_=${System.currentTimeMillis()}"
            val conn = (URL(urlWithTs).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                useCaches = false
                setRequestProperty("User-Agent", "BHT-Scanner-License")
                setRequestProperty("Cache-Control", "no-cache")
            }

            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                val current = evaluateCurrentStatus(context)
                return@withContext RemoteSyncResult(false, current, "Không thể kết nối máy chủ gia hạn (HTTP ${conn.responseCode}).")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            val blockedArr = json.optJSONArray("blockedTrialDevices")
            var remoteBlocked = false
            if (blockedArr != null) {
                for (i in 0 until blockedArr.length()) {
                    if (blockedArr.optString(i).trim().equals(deviceCode, ignoreCase = true)) {
                        remoteBlocked = true
                        break
                    }
                }
            }

            val licensesObj = json.optJSONObject("licenses")
            val candidateRemoteKey = licensesObj?.optString(deviceCode)?.takeIf { it.isNotBlank() }
                ?: licensesObj?.optString(deviceCode.uppercase(Locale.ROOT))?.takeIf { it.isNotBlank() }
                ?: licensesObj?.optString("ALL")?.takeIf { it.isNotBlank() }

            prefs.edit()
                .putBoolean(PREF_REMOTE_BLOCKED, remoteBlocked)
                .apply()

            if (!candidateRemoteKey.isNullOrBlank()) {
                val maxSeen = max(System.currentTimeMillis(), readAllAnchors(context, deviceCode).maxOfOrNull { it.maxSeenMs } ?: 0L)
                val check = LicenseEngine.verifyLicenseKey(candidateRemoteKey, deviceCode, System.currentTimeMillis(), maxSeen)
                if (check is KeyVerifyResult.Valid) {
                    prefs.edit().putString(PREF_REMOTE_KEY, candidateRemoteKey.trim()).apply()
                }
            }

            val updatedStatus = evaluateCurrentStatus(context)
            val msg = when {
                updatedStatus.state == LicenseAccessState.LICENSE_ACTIVE ->
                    "Đã đồng bộ gia hạn từ tác giả: ${updatedStatus.statusDetail}"
                remoteBlocked ->
                    "Thiết bị này đã hết lượt dùng thử theo danh sách bản quyền tác giả."
                else ->
                    "Chưa có key gia hạn mới cho mã thiết bị $deviceCode."
            }
            RemoteSyncResult(true, updatedStatus, msg)
        }.getOrElse { err ->
            val current = evaluateCurrentStatus(context)
            RemoteSyncResult(false, current, err.localizedMessage ?: "Không có kết nối mạng để kiểm tra gia hạn.")
        }
    }
}
