package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.AdbClient
import dz.autopro.cockpitstudio.pont.AdbConnectResult
import dz.autopro.cockpitstudio.pont.AdbFailureCause
import dz.autopro.cockpitstudio.pont.AdbRsaKeyStore
import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import dz.autopro.cockpitstudio.pont.PontVehicle
import dz.autopro.cockpitstudio.pont.mapAdbFailureToStringRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.Executor

class PontStep3Test {

    private class FakeAdbClient(
        var nextResult: AdbConnectResult,
    ) : AdbClient {
        var cancelCalls = 0
        var lastTimeoutMs = 0L

        override fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
            return nextResult is AdbConnectResult.Connected
        }

        override fun connectWifi(
            host: String,
            port: Int,
            pairingCode: String?,
            timeoutMs: Long,
        ): AdbConnectResult {
            lastTimeoutMs = timeoutMs
            return nextResult
        }

        override fun disconnect() = Unit

        override fun cancelCurrentConnection() {
            cancelCalls++
        }

        override fun readDeviceInfo() = null
        override fun getInstalledPackageInfo(packageName: String) = null
        override fun getFreeSpaceKb(remoteDir: String) = 1_000_000L
        override fun pullFile(remotePath: String, localFile: File) = dz.autopro.cockpitstudio.pont.AdbTransferResult.Ok
        override fun pushFile(localFile: File, remotePath: String) = dz.autopro.cockpitstudio.pont.AdbTransferResult.Ok
        override fun installRemoteApk(remoteApkPath: String) = dz.autopro.cockpitstudio.pont.AdbInstallResult.Success
        override fun removeRemoteTempFile(remotePath: String) = Unit
    }

    private fun newVmAtStep3(fakeClient: FakeAdbClient): PontAssistantViewModel {
        val inlineExecutor = Executor { it.run() }
        val vm = PontAssistantViewModel(
            adbClient = fakeClient,
            ioExecutor = inlineExecutor,
            mainDispatcher = { it.run() },
        )
        vm.updateBatteryLevel(90)
        vm.toggleCableReady(true)
        vm.toggleOtgEnabled(true)
        vm.toggleAccModeReady(true)
        vm.toggleVehicleParked(true)
        assertTrue(vm.proceedFromStep1())

        val vehicle = PontVehicle("geely-coolray", "Geely", "Coolray", "Coolray", null, "untested", emptyList())
        vm.selectVehicle(vehicle)
        vm.toggleAdbActivationConfirmed(true)
        assertTrue(vm.proceedFromStep2())
        return vm
    }

    @Test
    fun mapsEachAdbFailureCauseToExpectedStringResource() {
        assertEquals(R.string.pont_connect_fail_timeout, mapAdbFailureToStringRes(AdbFailureCause.TIMEOUT).messageResId)
        assertEquals(R.string.pont_connect_fail_unauthorized, mapAdbFailureToStringRes(AdbFailureCause.UNAUTHORIZED).messageResId)
        assertEquals(R.string.pont_connect_fail_no_adb, mapAdbFailureToStringRes(AdbFailureCause.NO_ADB).messageResId)

        val generic = mapAdbFailureToStringRes(AdbFailureCause.GENERIC, "Hôte inconnu")
        assertEquals(R.string.pont_connect_fail_generic, generic.messageResId)
        assertEquals("Hôte inconnu", generic.formatArg)
    }

    @Test
    fun wifiConnectFailureCasesAndSuccessUpdateViewModelState() {
        val fake = FakeAdbClient(AdbConnectResult.Failed(AdbFailureCause.TIMEOUT))
        val vm = newVmAtStep3(fake)

        vm.connectWifi()
        assertEquals(10_000L, fake.lastTimeoutMs)
        assertFalse(vm.uiState.isConnecting)
        assertNull(vm.uiState.connectedDeviceLabel)
        assertEquals(R.string.pont_connect_fail_timeout, vm.uiState.connectError?.messageResId)
        assertFalse(vm.uiState.canProceedStep3)

        fake.nextResult = AdbConnectResult.Failed(AdbFailureCause.UNAUTHORIZED)
        vm.connectWifi()
        assertEquals(R.string.pont_connect_fail_unauthorized, vm.uiState.connectError?.messageResId)

        fake.nextResult = AdbConnectResult.Failed(AdbFailureCause.NO_ADB)
        vm.connectWifi()
        assertEquals(R.string.pont_connect_fail_no_adb, vm.uiState.connectError?.messageResId)

        fake.nextResult = AdbConnectResult.Failed(AdbFailureCause.GENERIC, "DNS")
        vm.connectWifi()
        assertEquals(R.string.pont_connect_fail_generic, vm.uiState.connectError?.messageResId)
        assertEquals("DNS", vm.uiState.connectError?.formatArg)

        // Succès -> débloque Suivant et conserve le véhicule choisi
        fake.nextResult = AdbConnectResult.Connected("Coolray (192.168.43.100:5555)")
        vm.connectWifi()
        assertNull(vm.uiState.connectError)
        assertEquals("Coolray (192.168.43.100:5555)", vm.uiState.connectedDeviceLabel)
        assertTrue(vm.uiState.canProceedStep3)
        assertTrue(vm.proceedFromStep3())
        assertEquals(4, vm.uiState.currentStep)
        assertEquals("geely-coolray", vm.uiState.selectedVehicle?.id)
    }

    @Test
    fun cancelConnectionInvokesAdbClientAndClearsConnectingState() {
        val fake = FakeAdbClient(AdbConnectResult.Cancelled)
        val vm = newVmAtStep3(fake)
        vm.cancelWifiConnection()
        assertEquals(1, fake.cancelCalls)
        assertFalse(vm.uiState.isConnecting)
        assertNull(vm.uiState.connectError)
    }

    @Test
    fun rsaKeyStoreCreatesAndReusesPrivateKeyPair() {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "pont_rsa_test_${System.nanoTime()}")
        try {
            val kp1 = AdbRsaKeyStore.loadOrCreateKeyPair(tmpDir)
            val kp2 = AdbRsaKeyStore.loadOrCreateKeyPair(tmpDir)
            assertNotNull(kp1.private)
            assertNotNull(kp1.public)
            assertEquals(kp1.public.encoded.toList(), kp2.public.encoded.toList())
            val encodedPub = String(AdbRsaKeyStore.encodeAdbPublicKey(kp1.public as RSAPublicKey), Charsets.US_ASCII)
            assertTrue(encodedPub.endsWith(" autopro@pont\u0000"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
