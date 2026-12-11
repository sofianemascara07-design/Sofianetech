package dz.autopro.cockpitstudio.pont

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import java.util.concurrent.Executor
import java.util.concurrent.Executors

enum class PontTab {
    ASSISTANT,
    EXTRAS,
    ME,
}

data class PontUiState(
    val activeTab: PontTab = PontTab.ASSISTANT,
    val currentStep: Int = 1,
    val totalSteps: Int = 6,
    val connectedDeviceLabel: String? = null,
    val cableReady: Boolean = false,
    val otgEnabled: Boolean = false,
    val accModeReady: Boolean = false,
    val vehicleParked: Boolean = false,
    val batteryPercent: Int = 100,
    val showCableHelp: Boolean = false,
    val vehicles: List<PontVehicle> = emptyList(),
    val vehicleSearchQuery: String = "",
    val selectedVehicle: PontVehicle? = null,
    val adbActivationConfirmed: Boolean = false,
    val wifiIp: String = "192.168.43.100",
    val wifiPort: String = "5555",
    val wifiPairingCode: String = "",
    val isConnecting: Boolean = false,
    val connectError: PontConnectErrorUi? = null,
    val whitelist: List<WhitelistEntry> = emptyList(),
    val isPrechecking: Boolean = false,
    val precheckEvaluation: PrecheckEvaluation? = null,
    val precheckErrorLostConnection: Boolean = false,
) {
    val isBatteryLow: Boolean
        get() = batteryPercent in 0..29

    val canProceedStep1: Boolean
        get() = cableReady && otgEnabled && accModeReady && vehicleParked && !isBatteryLow

    val canProceedStep2: Boolean
        get() = selectedVehicle != null && adbActivationConfirmed

    val canStartWifiConnect: Boolean
        get() = !isConnecting && wifiIp.isNotBlank() && (wifiPort.toIntOrNull() in 1..65535)

    val canProceedStep3: Boolean
        get() = !connectedDeviceLabel.isNullOrBlank()

    val canProceedStep4: Boolean
        get() {
            val eval = precheckEvaluation ?: return false
            return eval.compat != Compat.BLOCKED
        }
}

class PontAssistantViewModel(
    private val adbClient: AdbClient? = null,
    private val ioExecutor: Executor = Executors.newSingleThreadExecutor(),
    private val mainDispatcher: (Runnable) -> Unit = { it.run() },
) : ViewModel() {

    var uiState by mutableStateOf(PontUiState())
        private set

    fun selectTab(tab: PontTab) {
        uiState = uiState.copy(activeTab = tab)
    }

    fun toggleCableReady(checked: Boolean) {
        uiState = uiState.copy(cableReady = checked)
    }

    fun toggleOtgEnabled(checked: Boolean) {
        uiState = uiState.copy(otgEnabled = checked)
    }

    fun toggleAccModeReady(checked: Boolean) {
        uiState = uiState.copy(accModeReady = checked)
    }

    fun toggleVehicleParked(checked: Boolean) {
        uiState = uiState.copy(vehicleParked = checked)
    }

    fun updateBatteryLevel(percent: Int) {
        uiState = uiState.copy(batteryPercent = percent.coerceIn(0, 100))
    }

    fun openCableHelp() {
        uiState = uiState.copy(showCableHelp = true)
    }

    fun closeCableHelp() {
        uiState = uiState.copy(showCableHelp = false)
    }

    fun proceedFromStep1(): Boolean {
        if (!uiState.canProceedStep1) return false
        uiState = uiState.copy(currentStep = 2)
        return true
    }

    fun setVehicles(list: List<PontVehicle>) {
        uiState = uiState.copy(vehicles = list)
    }

    fun updateVehicleSearch(query: String) {
        uiState = uiState.copy(vehicleSearchQuery = query)
    }

    fun selectVehicle(vehicle: PontVehicle) {
        uiState = uiState.copy(selectedVehicle = vehicle)
    }

    fun toggleAdbActivationConfirmed(checked: Boolean) {
        uiState = uiState.copy(adbActivationConfirmed = checked)
    }

    fun proceedFromStep2(): Boolean {
        if (!uiState.canProceedStep2) return false
        uiState = uiState.copy(currentStep = 3)
        return true
    }

    fun initWifiEndpointIfDefault(savedIp: String?, savedPort: Int?) {
        if (!savedIp.isNullOrBlank()) {
            uiState = uiState.copy(
                wifiIp = savedIp,
                wifiPort = (savedPort ?: 5555).toString(),
            )
        }
    }

    fun updateWifiIp(ip: String) {
        uiState = uiState.copy(wifiIp = ip, connectError = null)
    }

    fun updateWifiPort(port: String) {
        val digits = port.filter { it.isDigit() }.take(5)
        uiState = uiState.copy(wifiPort = digits, connectError = null)
    }

    fun updateWifiPairingCode(code: String) {
        val digits = code.filter { it.isDigit() }.take(6)
        uiState = uiState.copy(wifiPairingCode = digits)
    }

    fun connectWifi(
        timeoutMs: Long = 10_000L,
        onRememberEndpoint: (String, Int) -> Unit = { _, _ -> },
    ) {
        val client = adbClient ?: return
        val host = uiState.wifiIp.trim()
        val port = uiState.wifiPort.toIntOrNull() ?: 5555
        val pair = uiState.wifiPairingCode.trim().ifEmpty { null }
        if (host.isEmpty() || port !in 1..65535) return

        onRememberEndpoint(host, port)
        uiState = uiState.copy(
            isConnecting = true,
            connectError = null,
            connectedDeviceLabel = null,
        )

        ioExecutor.execute {
            val result = client.connectWifi(
                host = host,
                port = port,
                pairingCode = pair,
                timeoutMs = timeoutMs,
            )
            mainDispatcher {
                uiState = when (result) {
                    is AdbConnectResult.Connected -> uiState.copy(
                        isConnecting = false,
                        connectedDeviceLabel = result.deviceLabel,
                        connectError = null,
                    )
                    is AdbConnectResult.Failed -> uiState.copy(
                        isConnecting = false,
                        connectedDeviceLabel = null,
                        connectError = mapAdbFailureToStringRes(result.cause, result.detail),
                    )
                    AdbConnectResult.Cancelled -> uiState.copy(
                        isConnecting = false,
                        connectedDeviceLabel = null,
                        connectError = null,
                    )
                }
            }
        }
    }

    fun cancelWifiConnection() {
        adbClient?.cancelCurrentConnection()
        uiState = uiState.copy(isConnecting = false, connectError = null)
    }

    fun disconnectWifi() {
        adbClient?.disconnect()
        uiState = uiState.copy(connectedDeviceLabel = null, connectError = null)
    }

    fun proceedFromStep3(): Boolean {
        if (!uiState.canProceedStep3) return false
        uiState = uiState.copy(
            currentStep = 4,
            precheckEvaluation = null,
            precheckErrorLostConnection = false,
        )
        return true
    }

    fun runPrecheck(whitelistEntries: List<WhitelistEntry>? = null) {
        val activeWhitelist = whitelistEntries ?: uiState.whitelist
        if (whitelistEntries != null) {
            uiState = uiState.copy(whitelist = whitelistEntries)
        }
        val client = adbClient ?: return
        uiState = uiState.copy(
            isPrechecking = true,
            precheckErrorLostConnection = false,
            precheckEvaluation = null,
        )
        ioExecutor.execute {
            val info = client.readDeviceInfo()
            mainDispatcher {
                if (info == null) {
                    uiState = uiState.copy(
                        isPrechecking = false,
                        precheckEvaluation = null,
                        precheckErrorLostConnection = true,
                    )
                } else {
                    val eval = PontWhitelistRepository.evaluate(
                        deviceInfo = info,
                        whitelist = activeWhitelist,
                        selectedVehicle = uiState.selectedVehicle,
                    )
                    uiState = uiState.copy(
                        isPrechecking = false,
                        precheckEvaluation = eval,
                        precheckErrorLostConnection = false,
                    )
                }
            }
        }
    }

    fun proceedFromStep4(): Boolean {
        if (!uiState.canProceedStep4) return false
        uiState = uiState.copy(currentStep = 5)
        return true
    }

    fun stopPrecheckAndDisconnect() {
        adbClient?.disconnect()
        uiState = uiState.copy(
            connectedDeviceLabel = null,
            precheckEvaluation = null,
            precheckErrorLostConnection = false,
            currentStep = 3,
        )
    }

    fun goToPreviousStep() {
        if (uiState.currentStep > 1) {
            uiState = uiState.copy(currentStep = uiState.currentStep - 1)
        }
    }
}
