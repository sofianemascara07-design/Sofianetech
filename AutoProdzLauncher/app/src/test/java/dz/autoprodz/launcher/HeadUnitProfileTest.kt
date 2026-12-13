package dz.autoprodz.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HeadUnitProfileTest {

    private fun loadProfilesJson(): String {
        val candidates = listOf(
            File("src/main/res/raw/profils_postes.json"),
            File("app/src/main/res/raw/profils_postes.json"),
            File("AutoProdzLauncher/app/src/main/res/raw/profils_postes.json")
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("profils_postes.json introuvable")
        return file.readText(Charsets.UTF_8)
    }

    @Test
    fun parsesAndMatchesCoolrayLivanAndGenericFallback() {
        val profiles = HeadUnitProfileCore.parseProfiles(loadProfilesJson())
        assertTrue(profiles.size >= 4)

        val coolray = HeadUnitProfileCore.matchProfile(profiles, "ECARX", "Geely Coolray Super Max", "e02")
        assertEquals("geely_coolray_super_max", coolray.id)
        assertEquals(HeadUnitValidationStatus.UNVALIDATED, coolray.status)
        assertTrue(coolray.warningMessage.isNotBlank())

        val livan = HeadUnitProfileCore.matchProfile(profiles, "Livan", "X3 Pro", "ac8227l")
        assertEquals("geely_livan_series", livan.id)
        assertEquals(HeadUnitValidationStatus.UNVALIDATED, livan.status)

        val fyt = HeadUnitProfileCore.matchProfile(profiles, "FYT", "UIS7862", "ums512")
        assertEquals("fyt_uis7862", fyt.id)
        assertEquals(HeadUnitValidationStatus.VALIDATED, fyt.status)

        val unknown = HeadUnitProfileCore.matchProfile(profiles, "UnknownVendor", "CustomBox", "board99")
        assertEquals("generic_android_headunit", unknown.id)
        assertEquals(HeadUnitValidationStatus.UNVALIDATED, unknown.status)
    }

    @Test
    fun speedSafetyGuardBlocksOnlyWhenMoving() {
        assertFalse(SpeedSafetyGuard.isVehicleMoving(0, 0))
        assertFalse(SpeedSafetyGuard.isVehicleMoving(null, 3))
        assertTrue(SpeedSafetyGuard.isVehicleMoving(18, 0))
        assertTrue(SpeedSafetyGuard.isVehicleMoving(null, 45))
    }
}
