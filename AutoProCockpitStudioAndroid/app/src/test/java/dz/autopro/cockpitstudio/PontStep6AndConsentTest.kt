package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.AdbClient
import dz.autopro.cockpitstudio.pont.AdbConnectResult
import dz.autopro.cockpitstudio.pont.AdbInstallResult
import dz.autopro.cockpitstudio.pont.AdbTransferResult
import dz.autopro.cockpitstudio.pont.DeviceInfo
import dz.autopro.cockpitstudio.pont.InstalledPackageInfo
import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import dz.autopro.cockpitstudio.pont.PontTab
import dz.autopro.cockpitstudio.pont.PontVehicle
import dz.autopro.cockpitstudio.pont.WifiAdbClient
import dz.autopro.cockpitstudio.pont.WhitelistEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor

class PontStep6AndConsentTest {

    private class MinimalFakeAdb : AdbClient {
        override fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int) = true
        override fun connectWifi(host: String, port: Int, pairingCode: String?, timeoutMs: Long): AdbConnectResult {
            return AdbConnectResult.Connected("UnitTestHeadUnit")
        }
        override fun disconnect() = Unit
        override fun cancelCurrentConnection() = Unit
        override fun readDeviceInfo(): DeviceInfo? = DeviceInfo("Coolray", "qcm6125", "11", "geely/coolray/11")
        override fun getInstalledPackageInfo(packageName: String): InstalledPackageInfo? = null
        override fun getFreeSpaceKb(remoteDir: String): Long? = 1_000_000L
        override fun pullFile(remotePath: String, localFile: File): AdbTransferResult = AdbTransferResult.Ok
        override fun pushFile(localFile: File, remotePath: String): AdbTransferResult = AdbTransferResult.Ok
        override fun installRemoteApk(remoteApkPath: String): AdbInstallResult = AdbInstallResult.Success
        override fun removeRemoteTempFile(remotePath: String) = Unit
    }

    @Test
    fun firstRunConsentRequiresCheckboxBeforeAccepting() {
        val vm = PontAssistantViewModel(
            adbClient = MinimalFakeAdb(),
            ioExecutor = Executor { it.run() },
            mainDispatcher = { it.run() },
        )
        assertFalse(vm.uiState.consentAccepted)
        assertFalse(vm.acceptConsent())
        assertFalse(vm.uiState.consentAccepted)

        vm.toggleConsentChecked(true)
        assertTrue(vm.acceptConsent())
        assertTrue(vm.uiState.consentAccepted)
        assertTrue(vm.formatExecutionLogs().contains("CONSENT: OK"))
    }

    @Test
    fun step6ActionsAndExecutionJournalPreserveConnectionAndTransitions() {
        val vm = PontAssistantViewModel(
            adbClient = MinimalFakeAdb(),
            ioExecutor = Executor { it.run() },
            mainDispatcher = { it.run() },
        )
        vm.updateBatteryLevel(95)
        vm.toggleCableReady(true)
        vm.toggleOtgEnabled(true)
        vm.toggleAccModeReady(true)
        vm.toggleVehicleParked(true)
        assertTrue(vm.proceedFromStep1())

        vm.selectVehicle(PontVehicle("coolray", "Geely", "Coolray", "Coolray", null, "validated", emptyList()))
        vm.toggleAdbActivationConfirmed(true)
        assertTrue(vm.proceedFromStep2())

        // Cannot jump to store from Extras before connecting
        vm.selectTab(PontTab.EXTRAS)
        vm.openStoreStep()
        assertEquals(PontTab.EXTRAS, vm.uiState.activeTab)

        vm.selectTab(PontTab.ASSISTANT)
        vm.connectWifi()
        assertTrue(vm.proceedFromStep3())
        vm.runPrecheck(listOf(WhitelistEntry("qcm6125", "*", null, dz.autopro.cockpitstudio.pont.Compat.VALIDATED, "OK")))
        assertTrue(vm.proceedFromStep4())

        vm.startNewInstallFromStep6()
        assertEquals(PontTab.ASSISTANT, vm.uiState.activeTab)
        assertEquals(5, vm.uiState.currentStep)
        assertNull(vm.uiState.installSummary)

        vm.openExtrasTab()
        assertEquals(PontTab.EXTRAS, vm.uiState.activeTab)

        vm.openStoreStep()
        assertEquals(PontTab.ASSISTANT, vm.uiState.activeTab)
        assertEquals(5, vm.uiState.currentStep)

        val logDump = vm.formatExecutionLogs()
        assertTrue(logDump.contains("WIFI_OK"))
        assertTrue(logDump.contains("PRECHECK"))
    }

    @Test
    fun thirdPartyPackageGuardBlocksSystemAndAutomotiveCriticalPackages() {
        assertFalse(WifiAdbClient.isSafeThirdPartyPackage("android"))
        assertFalse(WifiAdbClient.isSafeThirdPartyPackage("com.android.settings"))
        assertFalse(WifiAdbClient.isSafeThirdPartyPackage("com.google.android.gms"))
        assertFalse(WifiAdbClient.isSafeThirdPartyPackage("com.geely.mcu.updater"))
        assertFalse(WifiAdbClient.isSafeThirdPartyPackage("com.vendor.canbus.bridge"))
        assertFalse(WifiAdbClient.isSafeThirdPartyPackage("com.example/bad"))

        assertTrue(WifiAdbClient.isSafeThirdPartyPackage("net.programmierecke.radiodroid2"))
        assertTrue(WifiAdbClient.isSafeThirdPartyPackage("com.fr3ts0n.androbd"))
        assertTrue(WifiAdbClient.isSafeThirdPartyPackage("app.organicmaps"))
    }
}
