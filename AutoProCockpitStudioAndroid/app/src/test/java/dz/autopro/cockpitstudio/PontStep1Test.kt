package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PontStep1Test {

    @Test
    fun step1NextButtonStaysBlockedUntilAllChecksAndBatteryOk() {
        val vm = PontAssistantViewModel()
        vm.updateBatteryLevel(85)
        assertFalse(vm.uiState.canProceedStep1)
        assertFalse(vm.proceedFromStep1())
        assertEquals(1, vm.uiState.currentStep)

        vm.toggleCableReady(true)
        assertFalse(vm.uiState.canProceedStep1)

        vm.toggleOtgEnabled(true)
        assertFalse(vm.uiState.canProceedStep1)

        vm.toggleAccModeReady(true)
        assertFalse(vm.uiState.canProceedStep1)

        // Tout est coché mais batterie sous 30 % -> bloqué
        vm.toggleVehicleParked(true)
        vm.updateBatteryLevel(29)
        assertTrue(vm.uiState.isBatteryLow)
        assertFalse(vm.uiState.canProceedStep1)
        assertFalse(vm.proceedFromStep1())
        assertEquals(1, vm.uiState.currentStep)

        // Batterie >= 30 % et toutes les cases cochées -> débloqué
        vm.updateBatteryLevel(30)
        assertFalse(vm.uiState.isBatteryLow)
        assertTrue(vm.uiState.canProceedStep1)
        assertTrue(vm.proceedFromStep1())
        assertEquals(2, vm.uiState.currentStep)
    }
}
