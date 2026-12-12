package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.AdbClient
import dz.autopro.cockpitstudio.pont.AdbConnectResult
import dz.autopro.cockpitstudio.pont.AdbFailureCause
import dz.autopro.cockpitstudio.pont.AdbInstallResult
import dz.autopro.cockpitstudio.pont.AdbTransferResult
import dz.autopro.cockpitstudio.pont.ApkArchiveMetadata
import dz.autopro.cockpitstudio.pont.ApkMetadataReader
import dz.autopro.cockpitstudio.pont.AppInstallOutcome
import dz.autopro.cockpitstudio.pont.CatalogApp
import dz.autopro.cockpitstudio.pont.CatalogDownloadResult
import dz.autopro.cockpitstudio.pont.CatalogDownloader
import dz.autopro.cockpitstudio.pont.Compat
import dz.autopro.cockpitstudio.pont.DeviceInfo
import dz.autopro.cockpitstudio.pont.PontAppInstaller
import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import dz.autopro.cockpitstudio.pont.PontBackupStore
import dz.autopro.cockpitstudio.pont.PontConnectMode
import dz.autopro.cockpitstudio.pont.PontDigest
import dz.autopro.cockpitstudio.pont.PontVehicle
import dz.autopro.cockpitstudio.pont.UsbAdbProtocol
import dz.autopro.cockpitstudio.pont.UsbInterfaceDescriptor
import dz.autopro.cockpitstudio.pont.UsbOtgDeviceSummary
import dz.autopro.cockpitstudio.pont.WhitelistEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor

class PontUsbOtgTest {

    private class FakeUsbAdbClient(
        var usbDevices: List<UsbOtgDeviceSummary>,
        var usbConnectResult: AdbConnectResult,
    ) : AdbClient {
        var lastConnectedDeviceKey: String? = null
        val pushedRemotePaths = mutableListOf<String>()

        override fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int) = false
        override fun connectWifi(host: String, port: Int, pairingCode: String?, timeoutMs: Long) =
            AdbConnectResult.Failed(AdbFailureCause.NO_ADB)

        override fun listUsbOtgDevices(): List<UsbOtgDeviceSummary> = usbDevices

        override fun connectUsbOtg(deviceKey: String?, timeoutMs: Long): AdbConnectResult {
            lastConnectedDeviceKey = deviceKey
            return usbConnectResult
        }

        override fun disconnect() = Unit
        override fun cancelCurrentConnection() = Unit
        override fun readDeviceInfo() = DeviceInfo("Coolray", "qcm6125", "11", "geely/coolray/11")
        override fun getInstalledPackageInfo(packageName: String) = null
        override fun getFreeSpaceKb(remoteDir: String) = 2_000_000L
        override fun pullFile(remotePath: String, localFile: File) = AdbTransferResult.Ok
        override fun pushFile(localFile: File, remotePath: String): AdbTransferResult {
            pushedRemotePaths.add(remotePath)
            return AdbTransferResult.Ok
        }
        override fun installRemoteApk(remoteApkPath: String) = AdbInstallResult.Success
        override fun removeRemoteTempFile(remotePath: String) = Unit
    }

    @Test
    fun detectsStandardAdbUsbInterfaceAndFormatsDeviceLabel() {
        val interfaces = listOf(
            UsbInterfaceDescriptor(0, 0x06, 0x01, 0x01, true, true), // MTP
            UsbInterfaceDescriptor(1, 0xFF, 0x42, 0x01, false, true), // incomplete endpoints
            UsbInterfaceDescriptor(2, 0xFF, 0x42, 0x01, true, true),  // valid ADB
        )
        assertEquals(2, UsbAdbProtocol.findAdbInterfaceIndex(interfaces))
        assertNull(UsbAdbProtocol.findAdbInterfaceIndex(interfaces.take(2)))

        val named = UsbAdbProtocol.formatUsbDeviceLabel("Cockpit HeadUnit", "Geely", 0x18D1, 0x4EE7)
        assertEquals("Geely Cockpit HeadUnit (USB 18D1:4EE7)", named)

        val fallback = UsbAdbProtocol.formatUsbDeviceLabel(null, "", 0x05C6, 0x901D)
        assertEquals("Poste USB-OTG (05C6:901D)", fallback)
    }

    @Test
    fun usbOtgConnectInstallsAutoprodzLauncherProFromPont() {
        val tmpRoot = File(System.getProperty("java.io.tmpdir"), "pont_otg_${System.nanoTime()}").apply { mkdirs() }
        try {
            val usbDev = UsbOtgDeviceSummary(
                deviceKey = "/dev/bus/usb/001/002",
                displayName = "Cockpit HeadUnit (USB 18D1:4EE7)",
                vendorId = 0x18D1,
                productId = 0x4EE7,
                hasAdbInterface = true,
                permissionGranted = true,
            )
            val fakeAdb = FakeUsbAdbClient(
                usbDevices = listOf(usbDev),
                usbConnectResult = AdbConnectResult.Connected("Coolray (USB 18D1:4EE7)"),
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

            vm.selectConnectMode(PontConnectMode.USB_OTG)
            assertEquals(1, vm.uiState.usbOtgDevices.size)
            assertEquals("/dev/bus/usb/001/002", vm.uiState.selectedUsbDeviceKey)

            vm.connectUsbOtg()
            assertEquals("/dev/bus/usb/001/002", fakeAdb.lastConnectedDeviceKey)
            assertEquals("Coolray (USB 18D1:4EE7)", vm.uiState.connectedDeviceLabel)
            assertTrue(vm.proceedFromStep3())

            vm.runPrecheck(listOf(WhitelistEntry("qcm6125", "*", null, Compat.VALIDATED, "OK")))
            assertTrue(vm.proceedFromStep4())
            assertEquals(5, vm.uiState.currentStep)

            val launcherBytes = "AUTOPRODZ_LAUNCHER_PRO_APK".toByteArray()
            val launcherHash = PontDigest.sha256(launcherBytes)
            val launcherApp = CatalogApp(
                id = "autoprodz-launcher-pro",
                name = "AutoProdz Launcher Pro · Commande Volant & Cockpit",
                packageName = "dz.autoprodz.launcher",
                versionName = "1.2",
                sizeBytes = launcherBytes.size.toLong(),
                source = "AutoPro DZ Officiel",
                sha256 = launcherHash,
                apkUrl = "https://example.invalid/api/pont/apk/autoprodz-launcher-pro",
                minSdk = 21,
                category = "Commande volant",
                requiresLicense = true,
                locked = false,
            )

            val installer = PontAppInstaller(
                adbClient = fakeAdb,
                backupStore = PontBackupStore(File(tmpRoot, "backups")),
                cacheDir = File(tmpRoot, "cache"),
                metadataReader = ApkMetadataReader { ApkArchiveMetadata("dz.autoprodz.launcher", 21) },
                downloader = CatalogDownloader { _, destFile, _ ->
                    destFile.writeBytes(launcherBytes)
                    CatalogDownloadResult.Ok
                },
            )

            vm.setCatalogApps(listOf(launcherApp))
            vm.installSingleApp(launcherApp, installer, headUnitSdk = 30)

            assertEquals(1 to 0, vm.uiState.installSummary)
            assertTrue(vm.uiState.appInstallResults["autoprodz-launcher-pro"] is AppInstallOutcome.Success)
            assertTrue(fakeAdb.pushedRemotePaths.any { it.contains("autoprodz-launcher-pro") })
        } finally {
            tmpRoot.deleteRecursively()
        }
    }
}
