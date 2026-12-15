package dz.autoprodz.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class LicenseAndOtaTest {

    @Test
    fun deviceIdFormatIsDeterministicAndMatchesPrefix() {
        val id1 = LicenseCryptoCore.formatDeviceId("9774d56d682e549c", "topway", "TS10")
        val id2 = LicenseCryptoCore.formatDeviceId("9774d56d682e549c", "topway", "TS10")
        val other = LicenseCryptoCore.formatDeviceId("1111222233334444", "topway", "TS10")

        assertEquals(id1, id2)
        assertTrue(id1.matches(Regex("^APDZ-[0-9A-F]{4}-[0-9A-F]{4}$")))
        assertFalse(id1 == other)
    }

    @Test
    fun ecdsaOfflineLicenseVerifiesValidKeyAndRejectsTamperedOrWrongDevice() {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        val myDevice = LicenseCryptoCore.formatDeviceId("abc12345", "fyt", "UIS7862")
        val payload = "$myDevice|pro|0"
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(kp.private)
            update(payload.toByteArray(Charsets.UTF_8))
            sign()
        }
        val b64u = Base64.getUrlEncoder().withoutPadding()
        val offlineKey = "AP2-${b64u.encodeToString(payload.toByteArray(Charsets.UTF_8))}.${b64u.encodeToString(sig)}"

        val ok = LicenseCryptoCore.verifyOfflineKey(offlineKey, myDevice, pubB64, nowEpochSec = 1_700_000_000L)
        assertTrue("Clé valide doit être acceptée : ${ok.error}", ok.valid)
        assertEquals("pro", ok.tier)

        val wrongDevice = LicenseCryptoCore.verifyOfflineKey(offlineKey, "APDZ-FFFF-FFFF", pubB64)
        assertFalse(wrongDevice.valid)

        val expiredPayload = "$myDevice|pro|1000"
        val expSig = Signature.getInstance("SHA256withECDSA").run {
            initSign(kp.private)
            update(expiredPayload.toByteArray(Charsets.UTF_8))
            sign()
        }
        val expiredKey = "AP2-${b64u.encodeToString(expiredPayload.toByteArray(Charsets.UTF_8))}.${b64u.encodeToString(expSig)}"
        val expiredRes = LicenseCryptoCore.verifyOfflineKey(expiredKey, myDevice, pubB64, nowEpochSec = 2000L)
        assertFalse(expiredRes.valid)
    }

    @Test
    fun standardTierOfflineLicenseSupportedOnlyWhenAllowed() {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        val myDevice = LicenseCryptoCore.formatDeviceId("std999", "topway", "TS10")
        val payload = "$myDevice|standard|0"
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(kp.private)
            update(payload.toByteArray(Charsets.UTF_8))
            sign()
        }
        val b64u = Base64.getUrlEncoder().withoutPadding()
        val stdKey = "AP2-${b64u.encodeToString(payload.toByteArray(Charsets.UTF_8))}.${b64u.encodeToString(sig)}"

        val rejectedForPro = LicenseCryptoCore.verifyOfflineKey(stdKey, myDevice, pubB64, allowStandardTier = false)
        assertFalse(rejectedForPro.valid)

        val acceptedForStd = LicenseCryptoCore.verifyOfflineKey(stdKey, myDevice, pubB64, allowStandardTier = true)
        assertTrue("Clé standard valide doit être acceptée : ${acceptedForStd.error}", acceptedForStd.valid)
        assertEquals("standard", acceptedForStd.tier)
    }

    @Test
    fun trialWindowExpiresExactlyAfter48Hours() {
        val start = 1_700_000_000_000L
        val dur = 48L * 3600L * 1000L
        assertTrue(LicenseCryptoCore.isTrialWithinWindow(start, start, dur))
        assertTrue(LicenseCryptoCore.isTrialWithinWindow(start, start + dur - 1L, dur))
        assertFalse(LicenseCryptoCore.isTrialWithinWindow(start, start + dur, dur))
        assertFalse(LicenseCryptoCore.isTrialWithinWindow(start, start - 1000L, dur))
        assertFalse(LicenseCryptoCore.isTrialWithinWindow(0L, start, dur))
    }

    @Test
    fun otaVersionComparisonAndUrlResolutionWork() {
        assertTrue(OtaCore.shouldUpdate(10, 11))
        assertFalse(OtaCore.shouldUpdate(11, 11))
        assertFalse(OtaCore.shouldUpdate(12, 11))

        assertEquals(
            "https://autopro-suitebacken.onrender.com/api/launcher/ota-download?edition=pro",
            OtaCore.resolveAbsoluteUrl("https://autopro-suitebacken.onrender.com/", "/api/launcher/ota-download?edition=pro")
        )
    }
}
