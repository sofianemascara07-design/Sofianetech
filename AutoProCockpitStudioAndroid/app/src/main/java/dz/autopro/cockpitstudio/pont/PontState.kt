package dz.autopro.cockpitstudio.pont

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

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
) {
    val isBatteryLow: Boolean
        get() = batteryPercent in 0..29

    val canProceedStep1: Boolean
        get() = cableReady && otgEnabled && accModeReady && vehicleParked && !isBatteryLow

    val canProceedStep2: Boolean
        get() = selectedVehicle != null && adbActivationConfirmed
}

class PontAssistantViewModel : ViewModel() {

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

    fun goToPreviousStep() {
        if (uiState.currentStep > 1) {
            uiState = uiState.copy(currentStep = uiState.currentStep - 1)
        }
    }
}
