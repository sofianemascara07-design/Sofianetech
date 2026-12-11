package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.AdbClient
import dz.autopro.cockpitstudio.pont.AdbConnectResult
import dz.autopro.cockpitstudio.pont.Compat
import dz.autopro.cockpitstudio.pont.DeviceInfo
import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import dz.autopro.cockpitstudio.pont.PontVehicle
import dz.autopro.cockpitstudio.pont.PontWhitelistRepository
import dz.autopro.cockpitstudio.pont.WhitelistEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor

class PontStep4Test {

    private class FakePrecheckAdbClient(
        var deviceInfo: DeviceInfo?,
    ) : AdbClient {
        override fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int) = true
        override fun connectWifi(
            host: String,
            port: Int,
            pairingCode: String?,
            timeoutMs: Long,
        ): AdbConnectResult = AdbConnectResult.Connected("FakeDevice")
        override fun disconnect() = Unit
        override fun cancelCurrentConnection() = Unit
        override fun readDeviceInfo(): DeviceInfo? = deviceInfo
        override fun getInstalledPackageInfo(packageName: String) = null
        override fun getFreeSpaceKb(remoteDir: String) = 1_000_000L
        override fun pullFile(remotePath: String, localFile: File) = dz.autopro.cockpitstudio.pont.AdbTransferResult.Ok
        override fun pushFile(localFile: File, remotePath: String) = dz.autopro.cockpitstudio.pont.AdbTransferResult.Ok
        override fun installRemoteApk(remoteApkPath: String) = dz.autopro.cockpitstudio.pont.AdbInstallResult.Success
        override fun removeRemoteTempFile(remotePath: String) = Unit
    }

    private fun findWhitelistFile(): File {
        val candidates = listOf(
            File("src/main/res/raw/whitelist.json"),
            File("app/src/main/res/raw/whitelist.json"),
            File("AutoProCockpitStudioAndroid/app/src/main/res/raw/whitelist.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("res/raw/whitelist.json not found from ${File(".").absolutePath}")
    }

    private fun newVmAtStep4(
        fakeAdb: FakePrecheckAdbClient,
        vehicle: PontVehicle,
    ): PontAssistantViewModel {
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

        vm.selectVehicle(vehicle)
        vm.toggleAdbActivationConfirmed(true)
        assertTrue(vm.proceedFromStep2())

        vm.connectWifi()
        assertTrue(vm.proceedFromStep3())
        assertEquals(4, vm.uiState.currentStep)
        return vm
    }

    @Test
    fun step5RemainsLockedWhenDeviceIsBlockedInWhitelist() {
        val whitelist = findWhitelistFile().inputStream().use {
            PontWhitelistRepository.parseWhitelistJson(it)
        }
        val coolray = PontVehicle("geely-coolray", "Geely", "Coolray", "Coolray", null, "untested", emptyList())
        val fakeAdb = FakePrecheckAdbClient(
            DeviceInfo(
                model = "CarbitLink-HeadUnit",
                platform = "ark1668",
                androidRelease = "Linux",
                buildFingerprint = "ark1668/user",
            )
        )
        val vm = newVmAtStep4(fakeAdb, coolray)

        vm.runPrecheck(whitelist)
        val eval = vm.uiState.precheckEvaluation
        assertNotNull(eval)
        assertEquals(Compat.BLOCKED, eval!!.compat)
        assertFalse(vm.uiState.canProceedStep4)
        assertFalse(vm.proceedFromStep4())
        assertEquals(4, vm.uiState.currentStep)
    }

    @Test
    fun mismatchBetweenSelectedVehicleAndDetectedModelTriggersWarning() {
        val whitelist = listOf(
            WhitelistEntry(
                platform = "qcm6125",
                model = "BYD-Seal",
                androidRelease = null,
                status = Compat.VALIDATED,
                note = "Testé OK",
            )
        )
        val coolray = PontVehicle("geely-coolray", "Geely", "Coolray", "Coolray", null, "untested", emptyList())
        val fakeAdb = FakePrecheckAdbClient(
            DeviceInfo(
                model = "BYD-Seal",
                platform = "qcm6125",
                androidRelease = "11",
                buildFingerprint = "byd/qcm6125/release",
            )
        )
        val vm = newVmAtStep4(fakeAdb, coolray)
        vm.runPrecheck(whitelist)

        val eval = vm.uiState.precheckEvaluation!!
        assertEquals(Compat.VALIDATED, eval.compat)
        assertTrue("Mismatch expected between Coolray and BYD-Seal", eval.vehicleMismatch)
        assertTrue(vm.uiState.canProceedStep4)
        assertTrue(vm.proceedFromStep4())
        assertEquals(5, vm.uiState.currentStep)
    }

    @Test
    fun untestedHeadUnitAllowsProceedingAndOtherVehicleDoesNotMismatch() {
        val autre = PontVehicle("autre-modele", "Autre", "Autre", "Mon modèle n'est pas dans la liste", null, "untested", emptyList())
        val fakeAdb = FakePrecheckAdbClient(
            DeviceInfo(
                model = "Custom-Cockpit-X1",
                platform = "mt8666",
                androidRelease = "10",
                buildFingerprint = "mtk/mt8666/test",
            )
        )
        val vm = newVmAtStep4(fakeAdb, autre)
        vm.runPrecheck(emptyList())

        val eval = vm.uiState.precheckEvaluation!!
        assertEquals(Compat.UNTESTED, eval.compat)
        assertFalse(eval.vehicleMismatch)
        assertTrue(vm.uiState.canProceedStep4)
        assertTrue(vm.proceedFromStep4())
        assertEquals(5, vm.uiState.currentStep)
    }
}
