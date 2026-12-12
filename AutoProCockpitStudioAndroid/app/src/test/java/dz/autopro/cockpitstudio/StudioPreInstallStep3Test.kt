package dz.autopro.cockpitstudio

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioPreInstallStep3Test {

    @Test
    fun systemSharedUserIdManifestIsRefusedWithExactMessage() {
        val expectedMsg =
            "Application système : elle ne peut pas être remplacée par une copie signée par AutoPro."
        val systemIds = listOf(
            "android.uid.system",
            "android.uid.phone",
            "android.uid.bluetooth",
            "android.uid.nfc",
            "android.uid.radio",
            "android.uid.shell"
        )
        for (uid in systemIds) {
            val manifest = ApkManifestInfo(
                packageName = "com.car.systemui",
                versionName = "1.0",
                versionCode = 10L,
                minSdkVersion = 28,
                targetSdkVersion = 34,
                sharedUserId = uid
            )
            val verdict = PreInstallChecker.evaluatePreInstall(
                manifestInfo = manifest,
                targetSignerSha256s = setOf("aaaa"),
                installedInfo = null,
                frameworkSignerSha256s = setOf("ffff")
            )
            assertTrue("Expected BlockedSystem for $uid", verdict is PreInstallVerdict.BlockedSystem)
            assertEquals(expectedMsg, (verdict as PreInstallVerdict.BlockedSystem).message)
        }
    }

    @Test
    fun frameworkResSignerMatchIsRefusedEvenWithoutSystemSharedUserId() {
        val manifest = ApkManifestInfo(
            packageName = "com.vendor.cockpit",
            versionName = "2.0",
            versionCode = 20L,
            minSdkVersion = 28,
            targetSdkVersion = 34,
            sharedUserId = ""
        )
        val fwCert = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val verdict = PreInstallChecker.evaluatePreInstall(
            manifestInfo = manifest,
            targetSignerSha256s = setOf(fwCert),
            installedInfo = null,
            frameworkSignerSha256s = setOf(fwCert)
        )
        assertTrue(verdict is PreInstallVerdict.BlockedSystem)
        assertEquals(
            "Application système : elle ne peut pas être remplacée par une copie signée par AutoPro.",
            (verdict as PreInstallVerdict.BlockedSystem).message
        )
    }

    @Test
    fun installedKeyAndVersionChecksDetectUpdateDowngradeAndDifferentSigner() {
        val manifest = ApkManifestInfo(
            packageName = "com.vendor.media",
            versionName = "2.0",
            versionCode = 20L,
            minSdkVersion = 26,
            targetSdkVersion = 34
        )
        val autoproSigner = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val origSigner = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

        val diffKey = PreInstallChecker.evaluatePreInstall(
            manifestInfo = manifest,
            targetSignerSha256s = setOf(autoproSigner),
            installedInfo = InstalledAppInspection("com.vendor.media", 15L, "1.5", setOf(origSigner)),
            frameworkSignerSha256s = emptySet()
        )
        assertTrue(diffKey is PreInstallVerdict.SignatureMismatchNeedsUninstall)
        assertEquals(
            "Désinstaller d’abord l’application d’origine. Ses données seront perdues",
            (diffKey as PreInstallVerdict.SignatureMismatchNeedsUninstall).message
        )

        val sameKeyUpdate = PreInstallChecker.evaluatePreInstall(
            manifestInfo = manifest,
            targetSignerSha256s = setOf(autoproSigner),
            installedInfo = InstalledAppInspection("com.vendor.media", 15L, "1.5", setOf(autoproSigner)),
            frameworkSignerSha256s = emptySet()
        )
        assertTrue(sameKeyUpdate is PreInstallVerdict.ReadyUpdate)

        val downgrade = PreInstallChecker.evaluatePreInstall(
            manifestInfo = manifest.copy(versionCode = 12L),
            targetSignerSha256s = setOf(autoproSigner),
            installedInfo = InstalledAppInspection("com.vendor.media", 15L, "1.5", setOf(autoproSigner)),
            frameworkSignerSha256s = emptySet()
        )
        assertTrue(downgrade is PreInstallVerdict.DowngradeBlocked)
        assertEquals(
            "Une version plus récente est déjà installée.",
            (downgrade as PreInstallVerdict.DowngradeBlocked).message
        )
    }

    @Test
    fun mapsAllPackageInstallerErrorCodesToExpectedFrenchMessages() {
        assertEquals(
            "Une version signée différemment est déjà installée. Désinstallez-la d’abord.",
            PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                PackageInstaller.STATUS_FAILURE_CONFLICT,
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match"
            )
        )
        assertEquals(
            "La signature est invalide ou le fichier a été modifié après la signature.",
            PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                PackageInstaller.STATUS_FAILURE_INVALID,
                "INSTALL_PARSE_FAILED_NO_CERTIFICATES"
            )
        )
        assertEquals(
            "La signature est invalide ou le fichier a été modifié après la signature.",
            PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                PackageInstaller.STATUS_FAILURE_INVALID,
                "INVALID_APK"
            )
        )
        assertEquals(
            "Une version plus récente est déjà installée.",
            PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                PackageInstaller.STATUS_FAILURE_CONFLICT,
                "INSTALL_FAILED_VERSION_DOWNGRADE"
            )
        )
        assertEquals(
            "Cette application demande une version d’Android plus récente.",
            PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
                "INSTALL_FAILED_OLDER_SDK"
            )
        )
        assertEquals(
            "Cette application n’est pas compatible avec le processeur de l’appareil.",
            PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
                "INSTALL_FAILED_NO_MATCHING_ABIS"
            )
        )
        assertEquals(
            "Installation refusée : INSTALL_FAILED_INTERNAL_ERROR",
            PackageInstallerStatusMapper.mapStatusToFrenchMessage(
                PackageInstaller.STATUS_FAILURE,
                "INSTALL_FAILED_INTERNAL_ERROR"
            )
        )
        assertFalse(
            PackageInstallerStatusMapper.isSignatureConflict(
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
                "INSTALL_FAILED_OLDER_SDK"
            )
        )
        assertTrue(
            PackageInstallerStatusMapper.isSignatureConflict(
                PackageInstaller.STATUS_FAILURE_CONFLICT,
                "INSTALL_FAILED_UPDATE_INCOMPATIBLE"
            )
        )
    }
}
