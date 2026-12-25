package com.bht.scanner

import com.bht.scanner.util.KeyVerifyResult
import com.bht.scanner.util.LicenseAccessState
import com.bht.scanner.util.LicenseBase64
import com.bht.scanner.util.LicenseEngine
import com.bht.scanner.util.TrialAnchorRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class LicenseManagerTest {

    private fun generateTestKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        return kpg.generateKeyPair()
    }

    private fun signTestKey(kp: KeyPair, devicePattern: String, expToken: String): String {
        val payload = "BHT1|$devicePattern|$expToken"
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(kp.private)
        sig.update(payload.toByteArray(Charsets.UTF_8))
        val sigBytes = sig.sign()
        return "BHT1.${LicenseBase64.encodeUrlNoPad(payload.toByteArray(Charsets.UTF_8))}.${LicenseBase64.encodeUrlNoPad(sigBytes)}"
    }

    @Test
    fun ecdsaSignedKeyValidatesLifetimeSpecificDeviceAndRejectsWrongDevice() {
        val kp = generateTestKeyPair()
        val devA = "BHT-1A2B-3C4D-5E6F"
        val devB = "BHT-FFFF-0000-9999"

        val permKey = signTestKey(kp, devA, "PERM")
        val ok = LicenseEngine.verifyLicenseKey(permKey, devA, nowMs = 1_790_000_000_000L, publicKey = kp.public)
        assertTrue("Expected Valid lifetime key", ok is KeyVerifyResult.Valid && ok.payload.isLifetime)

        val wrong = LicenseEngine.verifyLicenseKey(permKey, devB, nowMs = 1_790_000_000_000L, publicKey = kp.public)
        assertTrue("Expected WrongDevice for another phone", wrong is KeyVerifyResult.WrongDevice)

        val universal = signTestKey(kp, "ALL", "20991231")
        val okUniversal = LicenseEngine.verifyLicenseKey(universal, devB, nowMs = 1_790_000_000_000L, publicKey = kp.public)
        assertTrue("Expected Valid universal key for any device", okUniversal is KeyVerifyResult.Valid)
    }

    @Test
    fun tamperedOrForgedKeyIsRejected() {
        val kp = generateTestKeyPair()
        val dev = "BHT-1122-3344-5566"
        val key = signTestKey(kp, dev, "20261231")
        val parts = key.split(".")
        val alteredPayload = "BHT1|$dev|PERM".toByteArray(Charsets.UTF_8)
        val tampered = "BHT1.${LicenseBase64.encodeUrlNoPad(alteredPayload)}.${parts[2]}"

        val res = LicenseEngine.verifyLicenseKey(tampered, dev, publicKey = kp.public)
        assertTrue("Tampered key must fail signature check", res is KeyVerifyResult.InvalidSignature)

        // Key signed with different attacker ECDSA keypair must also fail against pinned public key
        val attacker = generateTestKeyPair()
        val forged = signTestKey(attacker, dev, "PERM")
        val forgedRes = LicenseEngine.verifyLicenseKey(forged, dev, publicKey = kp.public)
        assertTrue("Forged key with rogue private key must fail", forgedRes is KeyVerifyResult.InvalidSignature)
    }

    @Test
    fun reinstallAfterTrialExpiryCannotResetTrialEvenWithFreshInstallTime() {
        val kp = generateTestKeyPair()
        val dev = "BHT-ABCD-1234-5678"
        val day0 = 1_700_000_000_000L
        val day9 = day0 + 9L * 24L * 3600L * 1000L // 9 days later (> 7 day trial)

        // Initial trial on day 0
        val (s0, anchorDay0) = LicenseEngine.evaluateAccess(
            deviceCode = dev,
            anchors = emptyList(),
            packageFirstInstallTimeMs = day0,
            nowMs = day0,
            publicKey = kp.public
        )
        assertTrue(s0.isAllowed)
        assertEquals(LicenseAccessState.TRIAL_ACTIVE, s0.state)
        assertEquals(7, s0.remainingDays)

        // Simulate user uninstalls & reinstalls on day 9 -> fresh PackageInfo.firstInstallTime = day9!
        // Only the earlier external/backup anchor from day 0 remains.
        val (sReinstall, mergedAfterReinstall) = LicenseEngine.evaluateAccess(
            deviceCode = dev,
            anchors = listOf(anchorDay0),
            packageFirstInstallTimeMs = day9,
            nowMs = day9,
            publicKey = kp.public
        )
        assertFalse("Must BLOCK app after 7-day trial expired, even on fresh reinstall!", sReinstall.isAllowed)
        assertEquals(LicenseAccessState.TRIAL_EXPIRED, sReinstall.state)
        assertTrue("Anchor must permanently mark trialExhausted = true", mergedAfterReinstall.trialExhausted)
    }

    @Test
    fun reinstallMidTrialPreservesExactElapsedDaysNotFreshSevenDays() {
        val kp = generateTestKeyPair()
        val dev = "BHT-AAAA-BBBB-CCCC"
        val day0 = 1_700_000_000_000L
        val day4 = day0 + 4L * 24L * 3600L * 1000L

        val (_, anchor0) = LicenseEngine.evaluateAccess(dev, emptyList(), day0, nowMs = day0, publicKey = kp.public)
        val (s4, _) = LicenseEngine.evaluateAccess(dev, listOf(anchor0), day4, nowMs = day4, publicKey = kp.public)

        assertTrue(s4.isAllowed)
        assertEquals(LicenseAccessState.TRIAL_ACTIVE, s4.state)
        assertEquals("Reinstalling on day 4 must only leave 3 trial days", 3, s4.remainingDays)
    }

    @Test
    fun expiredKeyLocksHardUntilAuthorIssuesNewKeyOrRenewal() {
        val kp = generateTestKeyPair()
        val dev = "BHT-7777-8888-9999"
        val day0 = 1_700_000_000_000L
        val expPast = "20231115" // expires 2023-11-15
        val pastKey = signTestKey(kp, dev, expPast)

        // Year 2026 (> 2023-11-15) -> key is expired!
        val now2026 = 1_798_000_000_000L
        val (expiredStatus, expiredAnchor) = LicenseEngine.evaluateAccess(
            deviceCode = dev,
            anchors = listOf(TrialAnchorRecord(dev, day0, now2026, false, pastKey, now2026)),
            packageFirstInstallTimeMs = now2026,
            nowMs = now2026,
            publicKey = kp.public
        )
        assertFalse("Expired license key MUST block access cleanly", expiredStatus.isAllowed)
        assertEquals(LicenseAccessState.LICENSE_EXPIRED, expiredStatus.state)

        // Author issues renewed key for 2099-12-31
        val renewalKey = signTestKey(kp, dev, "20991231")
        val (renewedStatus, _) = LicenseEngine.evaluateAccess(
            deviceCode = dev,
            anchors = listOf(expiredAnchor),
            packageFirstInstallTimeMs = now2026,
            remoteKey = renewalKey,
            nowMs = now2026,
            publicKey = kp.public
        )
        assertTrue("Author renewal key MUST immediately unlock app", renewedStatus.isAllowed)
        assertEquals(LicenseAccessState.LICENSE_ACTIVE, renewedStatus.state)
    }

    @Test
    fun clockRollbackLocksTimedTrialAndSignedAnchorRejectsFileEditing() {
        val kp = generateTestKeyPair()
        val dev = "BHT-3333-4444-5555"
        val day5 = 1_700_432_000_000L
        val rolledBackToDay1 = day5 - 4L * 24L * 3600L * 1000L

        val anchorAtDay5 = TrialAnchorRecord(dev, day5 - 5L * 86_400_000L, maxSeenMs = day5, false, "", day5)
        val (tamperStatus, _) = LicenseEngine.evaluateAccess(
            deviceCode = dev,
            anchors = listOf(anchorAtDay5),
            packageFirstInstallTimeMs = rolledBackToDay1,
            nowMs = rolledBackToDay1,
            publicKey = kp.public
        )
        assertFalse("Clock rollback > 6h MUST lock software", tamperStatus.isAllowed)
        assertEquals(LicenseAccessState.CLOCK_TAMPERED, tamperStatus.state)

        // Editing local guard anchor string manually must invalidate HMAC signature
        val encoded = LicenseEngine.encodeAnchor(anchorAtDay5)
        assertNotNull(LicenseEngine.decodeAnchor(encoded, dev))
        val forgedText = encoded.replace("${anchorAtDay5.trialStartMs}", "${anchorAtDay5.trialStartMs + 99999999L}")
        assertNull("Manually tampered anchor text must be rejected", LicenseEngine.decodeAnchor(forgedText, dev))
    }
}
