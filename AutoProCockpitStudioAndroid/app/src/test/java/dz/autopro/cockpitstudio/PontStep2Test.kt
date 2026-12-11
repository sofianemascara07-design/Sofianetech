package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import dz.autopro.cockpitstudio.pont.PontVehicleRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PontStep2Test {

    private fun findVehiclesJson(): File {
        val candidates = listOf(
            File("src/main/res/raw/vehicles.json"),
            File("app/src/main/res/raw/vehicles.json"),
            File("AutoProCockpitStudioAndroid/app/src/main/res/raw/vehicles.json"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("res/raw/vehicles.json not found from ${File(".").absolutePath}")
    }

    @Test
    fun loadsAndGroupsVehiclesFromRawResource() {
        val vehicles = findVehiclesJson().inputStream().use {
            PontVehicleRepository.parseVehiclesJson(it)
        }
        assertTrue(vehicles.size >= 3)

        val grouped = PontVehicleRepository.filterAndGroupByBrand(vehicles, "")
        assertTrue(grouped.containsKey("Geely"))
        assertEquals(2, grouped["Geely"]?.size)
        assertTrue(grouped.containsKey("Autre"))

        val filtered = PontVehicleRepository.filterAndGroupByBrand(vehicles, "cool")
        assertEquals(1, filtered["Geely"]?.size)
        assertEquals("Coolray", filtered["Geely"]?.first()?.name)
        assertFalse(filtered.containsKey("Autre"))
    }

    @Test
    fun step2NextButtonStaysBlockedWithoutSelectedVehicleAndAdbConfirmation() {
        val vehicles = findVehiclesJson().inputStream().use {
            PontVehicleRepository.parseVehiclesJson(it)
        }
        val vm = PontAssistantViewModel()
        vm.updateBatteryLevel(80)
        vm.toggleCableReady(true)
        vm.toggleOtgEnabled(true)
        vm.toggleAccModeReady(true)
        vm.toggleVehicleParked(true)
        assertTrue(vm.proceedFromStep1())
        assertEquals(2, vm.uiState.currentStep)

        vm.setVehicles(vehicles)

        // Aucun véhicule sélectionné même si ADB est confirmé -> bloqué
        vm.toggleAdbActivationConfirmed(true)
        assertFalse(vm.uiState.canProceedStep2)
        assertFalse(vm.proceedFromStep2())
        assertEquals(2, vm.uiState.currentStep)

        // Véhicule sélectionné sans confirmation ADB -> bloqué
        vm.toggleAdbActivationConfirmed(false)
        val coolray = vehicles.first { it.id == "geely-coolray" }
        vm.selectVehicle(coolray)
        assertFalse(vm.uiState.canProceedStep2)
        assertFalse(vm.proceedFromStep2())
        assertEquals(2, vm.uiState.currentStep)

        // Véhicule sélectionné + confirmation ADB -> débloqué et conservé dans l'état
        vm.toggleAdbActivationConfirmed(true)
        assertTrue(vm.uiState.canProceedStep2)
        assertTrue(vm.proceedFromStep2())
        assertEquals(3, vm.uiState.currentStep)
        assertEquals(coolray, vm.uiState.selectedVehicle)
    }
}
