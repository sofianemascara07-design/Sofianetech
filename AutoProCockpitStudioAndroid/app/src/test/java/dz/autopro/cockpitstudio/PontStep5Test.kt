package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.AdbClient
import dz.autopro.cockpitstudio.pont.AdbConnectResult
import dz.autopro.cockpitstudio.pont.AdbInstallResult
import dz.autopro.cockpitstudio.pont.AdbTransferResult
import dz.autopro.cockpitstudio.pont.ApkArchiveMetadata
import dz.autopro.cockpitstudio.pont.ApkMetadataReader
import dz.autopro.cockpitstudio.pont.ApkVerifyResult
import dz.autopro.cockpitstudio.pont.AppInstallOutcome
import dz.autopro.cockpitstudio.pont.CatalogApp
import dz.autopro.cockpitstudio.pont.CatalogDownloadResult
import dz.autopro.cockpitstudio.pont.CatalogDownloader
import dz.autopro.cockpitstudio.pont.Compat
import dz.autopro.cockpitstudio.pont.DeviceInfo
import dz.autopro.cockpitstudio.pont.InstallFailureReason
import dz.autopro.cockpitstudio.pont.InstalledPackageInfo
import dz.autopro.cockpitstudio.pont.PontApkVerifier
import dz.autopro.cockpitstudio.pont.PontAppInstaller
import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import dz.autopro.cockpitstudio.pont.PontBackupStore
import dz.autopro.cockpitstudio.pont.PontCatalogRepository
import dz.autopro.cockpitstudio.pont.PontDigest
import dz.autopro.cockpitstudio.pont.PontVehicle
import dz.autopro.cockpitstudio.pont.WhitelistEntry
import dz.autopro.cockpitstudio.pont.mapInstallOutcomeToUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor

class PontStep5Test {

    private class FakeInstallAdbClient(
        var deviceInfo: DeviceInfo = DeviceInfo("Coolray", "qcm6125", "11", "geely/coolray/11"),
        var installedPackages: MutableMap<String, Pair<InstalledPackageInfo, ByteArray>> = mutableMapOf(),
        var freeSpaceKb: Long = 2_000_000L,
        var installResultsByRemotePath: MutableMap<String, AdbInstallResult> = mutableMapOf(),
    ) : AdbClient {
        val operationOrder = mutableListOf<String>()
        val pushedRemoteFiles = mutableMapOf<String, ByteArray>()

        override fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int) = true
        override fun connectWifi(host: String, port: Int, pairingCode: String?, timeoutMs: Long): AdbConnectResult {
            return AdbConnectResult.Connected("FakeHeadUnit")
        }
        override fun disconnect() = Unit
        override fun cancelCurrentConnection() = Unit
        override fun readDeviceInfo(): DeviceInfo? = deviceInfo

        override fun getInstalledPackageInfo(packageName: String): InstalledPackageInfo? {
            return installedPackages[packageName]?.first
        }

        override fun getFreeSpaceKb(remoteDir: String): Long? = freeSpaceKb

        override fun pullFile(remotePath: String, localFile: File): AdbTransferResult {
            val match = installedPackages.values.firstOrNull { it.first.apkPath == remotePath }
                ?: return AdbTransferResult.Failed("not found")
            operationOrder.add("BACKUP_PULL:${match.first.packageName}")
            localFile.parentFile?.mkdirs()
            localFile.writeBytes(match.second)
            return AdbTransferResult.Ok
        }

        override fun pushFile(localFile: File, remotePath: String): AdbTransferResult {
            operationOrder.add("PUSH:$remotePath")
            pushedRemoteFiles[remotePath] = localFile.readBytes()
            return AdbTransferResult.Ok
        }

        override fun installRemoteApk(remoteApkPath: String): AdbInstallResult {
            operationOrder.add("INSTALL:$remoteApkPath")
            return installResultsByRemotePath[remoteApkPath] ?: AdbInstallResult.Success
        }

        override fun removeRemoteTempFile(remotePath: String) {
            operationOrder.add("CLEANUP:$remotePath")
            pushedRemoteFiles.remove(remotePath)
        }
    }

    private fun findCatalogFile(): File {
        val candidates = listOf(
            File("src/main/res/raw/catalog.json"),
            File("app/src/main/res/raw/catalog.json"),
            File("AutoProCockpitStudioAndroid/app/src/main/res/raw/catalog.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("res/raw/catalog.json not found from ${File(".").absolutePath}")
    }

    @Test
    fun embeddedCatalogContainsAllRequestedCoffreUtilities() {
        val apps = findCatalogFile().inputStream().use {
            PontCatalogRepository.parseCatalogJson(it)
        }
        assertTrue(apps.size >= 10)
        val orderedCategories = apps.map { it.category }.distinct()
        assertTrue(orderedCategories.contains("Radio DZ"))
        assertTrue(orderedCategories.contains("Jarvis"))
        assertTrue(orderedCategories.contains("Maps"))
        assertTrue(orderedCategories.contains("Coran"))
        assertTrue(orderedCategories.contains("OBD2"))
        assertTrue(orderedCategories.contains("Commande volant"))
        assertEquals("Commande volant", orderedCategories[1])
        val firstCommandeVolantApp = apps.first { it.category == "Commande volant" }
        assertEquals("autoprodz-launcher-pro", firstCommandeVolantApp.id)
    }

    @Test
    fun localApkInstallBacksUpExistingPackageAndPushesViaAdb() {
        val rootTmp = File(System.getProperty("java.io.tmpdir"), "pont_local_${System.nanoTime()}").apply { mkdirs() }
        try {
            val pkg = "dz.autoprodz.launcher"
            val oldBytes = "OLD_LAUNCHER_V1".toByteArray()
            val newApkBytes = "CLIENT_PROVIDED_LAUNCHER_V2".toByteArray()
            val localApkFile = File(rootTmp, "AutoProdzLauncher.apk").apply { writeBytes(newApkBytes) }

            val fakeAdb = FakeInstallAdbClient(
                installedPackages = mutableMapOf(
                    pkg to (InstalledPackageInfo(pkg, "1.1", "/data/app/$pkg/base.apk") to oldBytes)
                )
            )
            val installer = PontAppInstaller(
                adbClient = fakeAdb,
                backupStore = PontBackupStore(File(rootTmp, "backups")),
                cacheDir = File(rootTmp, "cache"),
                metadataReader = ApkMetadataReader { ApkArchiveMetadata(pkg, 21) },
                downloader = CatalogDownloader { _, _, _ -> CatalogDownloadResult.Ok },
            )

            val vm = PontAssistantViewModel(
                adbClient = fakeAdb,
                ioExecutor = Executor { it.run() },
                mainDispatcher = { it.run() },
            )
            vm.updateBatteryLevel(90)
            vm.toggleCableReady(true)
            vm.toggleOtgEnabled(true)
            vm.toggleAccModeReady(true)
            vm.toggleVehicleParked(true)
            assertTrue(vm.proceedFromStep1())
            vm.selectVehicle(PontVehicle("geely-coolray", "Geely", "Coolray", "Coolray", null, "validated", emptyList()))
            vm.toggleAdbActivationConfirmed(true)
            assertTrue(vm.proceedFromStep2())
            vm.connectWifi()
            assertTrue(vm.proceedFromStep3())
            vm.runPrecheck(listOf(WhitelistEntry("qcm6125", "*", null, Compat.VALIDATED, "OK")))
            assertTrue(vm.proceedFromStep4())

            vm.installLocalApk(localApkFile, "AutoProdzLauncher.apk", installer, headUnitSdk = 30)

            assertTrue(vm.uiState.localApkOutcome is AppInstallOutcome.Success)
            val backupIdx = fakeAdb.operationOrder.indexOf("BACKUP_PULL:$pkg")
            val pushIdx = fakeAdb.operationOrder.indexOf("PUSH:/data/local/tmp/autopro_local_apk.apk")
            val installIdx = fakeAdb.operationOrder.indexOf("INSTALL:/data/local/tmp/autopro_local_apk.apk")
            assertTrue(backupIdx in 0 until pushIdx && pushIdx < installIdx)
        } finally {
            rootTmp.deleteRecursively()
        }
    }

    @Test
    fun sha256VerificationAcceptsValidApkAndRejectsAlteredOrMismatchedPackage() {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "pont_verify_${System.nanoTime()}").apply { mkdirs() }
        try {
            val apkBytes = "FAKE_APK_PAYLOAD_RADIODROID_V1".toByteArray()
            val validHash = PontDigest.sha256(apkBytes)
            val validFile = File(tmpDir, "valid.apk").apply { writeBytes(apkBytes) }
            val alteredFile = File(tmpDir, "altered.apk").apply {
                writeBytes("TAMPERED_PAYLOAD_RADIODROID".toByteArray())
            }

            val app = CatalogApp(
                id = "radiodroid",
                name = "RadioDroid · Radio DZ",
                packageName = "net.programmierecke.radiodroid2",
                versionName = "0.86",
                sizeBytes = apkBytes.size.toLong(),
                source = "Coffre",
                sha256 = validHash,
                apkUrl = "https://example.invalid/radiodroid.apk",
                minSdk = 21,
            )

            val matchingReader = ApkMetadataReader {
                ApkArchiveMetadata(packageName = "net.programmierecke.radiodroid2", minSdk = 21)
            }
            assertTrue(PontApkVerifier.verifyDownloadedApk(app, validFile, matchingReader, 30) is ApkVerifyResult.Verified)

            val alteredRes = PontApkVerifier.verifyDownloadedApk(app, alteredFile, matchingReader, 30)
            assertTrue(alteredRes is ApkVerifyResult.Failed)
            assertEquals(InstallFailureReason.HASH_MISMATCH, (alteredRes as ApkVerifyResult.Failed).reason)

            val wrongPkgReader = ApkMetadataReader {
                ApkArchiveMetadata(packageName = "com.evil.impostor", minSdk = 21)
            }
            val pkgRes = PontApkVerifier.verifyDownloadedApk(app, validFile, wrongPkgReader, 30)
            assertTrue(pkgRes is ApkVerifyResult.Failed)
            assertEquals(InstallFailureReason.HASH_MISMATCH, (pkgRes as ApkVerifyResult.Failed).reason)

            val failOutcome = AppInstallOutcome.Failed(app, InstallFailureReason.HASH_MISMATCH)
            assertEquals(R.string.pont_install_fail_hash, mapInstallOutcomeToUi(failOutcome).messageResId)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun backupCreatedBeforeReplacingExistingAppAndRestoreSucceeds() {
        val rootTmp = File(System.getProperty("java.io.tmpdir"), "pont_backup_${System.nanoTime()}").apply { mkdirs() }
        try {
            val backupsDir = File(rootTmp, "backups")
            val cacheDir = File(rootTmp, "cache")
            val oldApkBytes = "OLD_INSTALLED_APP_BYTES_V1".toByteArray()
            val newApkBytes = "NEW_VERIFIED_APP_BYTES_V2".toByteArray()
            val newHash = PontDigest.sha256(newApkBytes)

            val pkg = "com.fr3ts0n.androbd"
            val fakeAdb = FakeInstallAdbClient(
                installedPackages = mutableMapOf(
                    pkg to (InstalledPackageInfo(pkg, "1.0", "/data/app/$pkg/base.apk") to oldApkBytes)
                )
            )
            val backupStore = PontBackupStore(backupsDir)
            val app = CatalogApp(
                id = "androbd",
                name = "AndrOBD",
                packageName = pkg,
                versionName = "2.0",
                sizeBytes = newApkBytes.size.toLong(),
                source = "Coffre",
                sha256 = newHash,
                apkUrl = "https://example.invalid/androbd.apk",
                minSdk = 21,
            )

            val installer = PontAppInstaller(
                adbClient = fakeAdb,
                backupStore = backupStore,
                cacheDir = cacheDir,
                metadataReader = ApkMetadataReader { ApkArchiveMetadata(pkg, 21) },
                downloader = CatalogDownloader { _, destFile, _ ->
                    destFile.writeBytes(newApkBytes)
                    CatalogDownloadResult.Ok
                },
            )

            val summary = installer.installSelectedApps(listOf(app))
            assertEquals(1, summary.installedCount)
            assertEquals(0, summary.failedCount)
            assertEquals(1, summary.createdBackups.size)

            val backupIdx = fakeAdb.operationOrder.indexOf("BACKUP_PULL:$pkg")
            val pushIdx = fakeAdb.operationOrder.indexOf("PUSH:/data/local/tmp/autopro_androbd.apk")
            val installIdx = fakeAdb.operationOrder.indexOf("INSTALL:/data/local/tmp/autopro_androbd.apk")
            assertTrue("Backup must occur BEFORE push & install", backupIdx in 0 until pushIdx && pushIdx < installIdx)

            val savedBackups = backupStore.listBackups()
            assertEquals(1, savedBackups.size)
            val backup = savedBackups.first()
            assertEquals(pkg, backup.packageName)
            assertEquals("1.0", backup.versionName)
            assertEquals(PontDigest.sha256(oldApkBytes), backup.sha256)

            // Restore saved backup
            fakeAdb.operationOrder.clear()
            val restoreRes = backupStore.restoreBackup(fakeAdb, backup)
            assertTrue(restoreRes is AdbInstallResult.Success)
            assertTrue(fakeAdb.operationOrder.any { it.startsWith("PUSH:/data/local/tmp/autopro_restore_") })
            assertTrue(fakeAdb.operationOrder.any { it.startsWith("INSTALL:/data/local/tmp/autopro_restore_") })
        } finally {
            rootTmp.deleteRecursively()
        }
    }

    @Test
    fun blockedDeviceCannotEnterOrRunStep5AndErrorsContinueBatch() {
        val rootTmp = File(System.getProperty("java.io.tmpdir"), "pont_batch_${System.nanoTime()}").apply { mkdirs() }
        try {
            val fakeAdb = FakeInstallAdbClient()
            val vm = PontAssistantViewModel(
                adbClient = fakeAdb,
                ioExecutor = Executor { it.run() },
                mainDispatcher = { it.run() },
            )
            vm.updateBatteryLevel(90)
            vm.toggleCableReady(true)
            vm.toggleOtgEnabled(true)
            vm.toggleAccModeReady(true)
            vm.toggleVehicleParked(true)
            assertTrue(vm.proceedFromStep1())

            val vehicle = PontVehicle("geely-coolray", "Geely", "Coolray", "Coolray", null, "validated", emptyList())
            vm.selectVehicle(vehicle)
            vm.toggleAdbActivationConfirmed(true)
            assertTrue(vm.proceedFromStep2())
            vm.connectWifi()
            assertTrue(vm.proceedFromStep3())

            // Blocked device cannot advance to Step 5
            fakeAdb.deviceInfo = DeviceInfo("Blocked", "ark1668", "Linux", "ark1668")
            vm.runPrecheck(listOf(WhitelistEntry("ark1668", "*", null, Compat.BLOCKED, "No Android")))
            assertFalse(vm.proceedFromStep4())
            assertFalse(vm.uiState.canInstallStep5)

            // Validated device unlocks Step 5 and handles partial failures gracefully
            fakeAdb.deviceInfo = DeviceInfo("Coolray", "qcm6125", "11", "geely/coolray/11")
            vm.runPrecheck(listOf(WhitelistEntry("qcm6125", "*", null, Compat.VALIDATED, "OK")))
            assertTrue(vm.proceedFromStep4())
            assertEquals(5, vm.uiState.currentStep)

            val badBytes = "CORRUPT_APP".toByteArray()
            val goodBytes = "GOOD_QURAN_APK".toByteArray()
            val goodHash = PontDigest.sha256(goodBytes)
            val expectedWrongHash = PontDigest.sha256("EXPECTED_ORIG".toByteArray())

            val badApp = CatalogApp("bad", "BadApp", "com.bad.app", "1.0", 13L, "Coffre", expectedWrongHash, "https://example.invalid/bad.apk", 21)
            val goodApp = CatalogApp("quran-android", "Quran", "com.quran.labs.androidquran", "3.0", goodBytes.size.toLong(), "Coffre", goodHash, "https://example.invalid/quran.apk", 21)

            val installer = PontAppInstaller(
                adbClient = fakeAdb,
                backupStore = PontBackupStore(File(rootTmp, "backups")),
                cacheDir = File(rootTmp, "cache"),
                metadataReader = ApkMetadataReader { file ->
                    val content = file.readText()
                    if (content == "GOOD_QURAN_APK") ApkArchiveMetadata("com.quran.labs.androidquran", 21)
                    else ApkArchiveMetadata("com.bad.app", 21)
                },
                downloader = CatalogDownloader { app, destFile, _ ->
                    if (app.id == "bad") destFile.writeBytes(badBytes)
                    else destFile.writeBytes(goodBytes)
                    CatalogDownloadResult.Ok
                },
            )

            vm.setCatalogApps(listOf(badApp, goodApp))
            vm.toggleAppSelection("bad")
            vm.toggleAppSelection("quran-android")
            vm.startSelectedInstall(installer, headUnitSdk = 30)

            assertNotNull(vm.uiState.installSummary)
            assertEquals(1 to 1, vm.uiState.installSummary)
            assertTrue(vm.uiState.appInstallResults["bad"] is AppInstallOutcome.Failed)
            assertTrue(vm.uiState.appInstallResults["quran-android"] is AppInstallOutcome.Success)
            assertTrue(vm.uiState.canProceedStep5)
        } finally {
            rootTmp.deleteRecursively()
        }
    }
}
