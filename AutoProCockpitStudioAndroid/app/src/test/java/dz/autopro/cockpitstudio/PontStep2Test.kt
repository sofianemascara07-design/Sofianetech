package dz.autopro.cockpitstudio

import dz.autopro.cockpitstudio.pont.AdbInstallResult
import dz.autopro.cockpitstudio.pont.PontAssistantViewModel
import dz.autopro.cockpitstudio.pont.PontVehicleRepository
import dz.autopro.cockpitstudio.pont.WifiAdbClient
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
        assertTrue(vehicles.size >= 5)

        val grouped = PontVehicleRepository.filterAndGroupByBrand(vehicles, "")
        assertTrue(grouped.containsKey("Geely"))
        assertEquals(4, grouped["Geely"]?.size)
        assertTrue(grouped.containsKey("Autre"))

        val filteredCool = PontVehicleRepository.filterAndGroupByBrand(vehicles, "cool")
        assertEquals(2, filteredCool["Geely"]?.size)
        assertEquals(
            listOf("Coolray", "Coolray Super Max"),
            filteredCool["Geely"]?.map { it.name },
        )
        assertFalse(filteredCool.containsKey("Autre"))

        val filteredLivan = PontVehicleRepository.filterAndGroupByBrand(vehicles, "geely livan")
        assertEquals(1, filteredLivan["Geely"]?.size)
        assertEquals("geely-livan", filteredLivan["Geely"]?.first()?.id)

        val superMax = vehicles.first { it.id == "geely-coolray-super-max" }
        val livan = vehicles.first { it.id == "geely-livan" }
        listOf(superMax, livan).forEach { restricted ->
            assertEquals("adb_restricted", restricted.status)
            assertFalse(restricted.adbIssueNote.isNullOrBlank())
            assertTrue(restricted.adbSteps.isNotEmpty())
        }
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

    @Test
    fun buildsOemFallbackCommandsAndParsesUserRestrictedErrors() {
        val apkPath = "/data/local/tmp/autoprodz_launcher.apk"
        val withoutSize = WifiAdbClient.buildPmInstallFallbackCommands(apkPath, null)
        assertEquals(4, withoutSize.size)
        assertTrue(withoutSize.any { it.contains("-i com.android.vending") })
        assertTrue(withoutSize.any { it.contains("cmd package install") })

        val withSize = WifiAdbClient.buildPmInstallFallbackCommands(apkPath, 4_200_000L)
        assertEquals(6, withSize.size)
        assertTrue(withSize.any { it.contains("cat \"$apkPath\" | pm install -r -S 4200000") })

        assertTrue(WifiAdbClient.buildPmInstallFallbackCommands("/sdcard/evil.apk", 100L).isEmpty())

        assertEquals(AdbInstallResult.Success, WifiAdbClient.parsePmInstallOutput("Success"))
        assertEquals(
            AdbInstallResult.InsufficientSpace,
            WifiAdbClient.parsePmInstallOutput("Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]"),
        )
        assertEquals(
            AdbInstallResult.SignatureConflict,
            WifiAdbClient.parsePmInstallOutput("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"),
        )

        val userRestricted = WifiAdbClient.parsePmInstallOutput("Failure [INSTALL_FAILED_USER_RESTRICTED]")
        assertTrue(userRestricted is AdbInstallResult.Failed)
        assertTrue((userRestricted as AdbInstallResult.Failed).detail.contains("USER_RESTRICTED"))

        val verificationBlocked = WifiAdbClient.parsePmInstallOutput("Failure [INSTALL_FAILED_VERIFICATION_FAILURE]")
        assertTrue(verificationBlocked is AdbInstallResult.Failed)
        assertTrue((verificationBlocked as AdbInstallResult.Failed).detail.contains("VERIFICATION_FAILURE"))
    }
}
