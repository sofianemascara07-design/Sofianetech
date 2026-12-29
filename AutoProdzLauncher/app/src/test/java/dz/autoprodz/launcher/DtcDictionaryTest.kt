package dz.autoprodz.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcDictionaryTest {

    @Test
    fun containsAll91ValidGenericCodesInThreeLanguages() {
        val codes = DtcDictionary.genericCodes
        assertEquals("Le dictionnaire générique doit contenir exactement 91 codes", 91, codes.size)

        val pattern = Regex("^[PBCU]0[0-9A-F]{3}$")
        codes.forEach { (key, entry) ->
            assertTrue("Code mal formé : $key", pattern.matches(key))
            assertEquals("Clé incohérente : $key", key, entry.code)
            assertTrue("Libellé FR vide pour $key", entry.labelFr.isNotBlank())
            assertTrue("Libellé AR vide pour $key", entry.labelAr.isNotBlank())
            assertTrue("Libellé EN vide pour $key", entry.labelEn.isNotBlank())
            assertTrue(
                "Gravité invalide pour $key",
                entry.severity == DtcSeverity.WATCH || entry.severity == DtcSeverity.URGENT
            )
        }
    }

    @Test
    fun translatesKnownGenericCodesWithExpectedSeverityAndLanguages() {
        val misfire = DtcDictionary.lookup("p0300")
        assertNotNull(misfire)
        assertEquals(DtcSeverity.URGENT, misfire!!.severity)
        assertTrue(misfire.label("fr").contains("Ratés", ignoreCase = true))
        assertTrue(misfire.label("en").contains("misfire", ignoreCase = true))
        assertTrue(misfire.label("ar").isNotBlank())

        val lean = DtcDictionary.lookup("P0171")
        assertNotNull(lean)
        assertEquals(DtcSeverity.WATCH, lean!!.severity)

        val overheat = DtcDictionary.lookup("P0217")
        assertNotNull(overheat)
        assertEquals(DtcSeverity.URGENT, overheat!!.severity)

        assertNotNull(DtcDictionary.lookup("B0001"))
        assertEquals(DtcSeverity.URGENT, DtcDictionary.lookup("B0001")!!.severity)

        assertNotNull(DtcDictionary.lookup("C0110"))
        assertEquals(DtcSeverity.URGENT, DtcDictionary.lookup("C0110")!!.severity)

        assertNotNull(DtcDictionary.lookup("U0100"))
        assertEquals(DtcSeverity.WATCH, DtcDictionary.lookup("U0100")!!.severity)
    }

    @Test
    fun manufacturerSpecificCodesNeverInventTranslations() {
        val makerCodes = listOf("P1336", "P2002", "P2187", "P3000", "B1000", "C1200", "U1000")
        makerCodes.forEach { code ->
            assertNull("Code constructeur ne doit pas être dans le dictionnaire : $code", DtcDictionary.lookup(code))
            assertTrue("Devrait être détecté comme code constructeur : $code", DtcDictionary.isManufacturerSpecific(code))
            assertEquals(DtcDictionary.unknownMakerMessage("fr"), DtcDictionary.describe(code, "fr"))
            assertEquals(DtcDictionary.unknownMakerMessage("ar"), DtcDictionary.describe(code, "ar"))
            assertEquals(DtcDictionary.unknownMakerMessage("en"), DtcDictionary.describe(code, "en"))
        }
    }

    @Test
    fun unknownNonMakerCodeReturnsHonestUnknownMessage() {
        assertNull(DtcDictionary.lookup("Z9999"))
        assertFalse(DtcDictionary.isManufacturerSpecific("Z9999"))
        assertEquals(DtcDictionary.unknownCodeMessage("fr"), DtcDictionary.describe("Z9999", "fr"))
        assertEquals(DtcDictionary.unknownCodeMessage("en"), DtcDictionary.describe("Z9999", "en"))
    }

    @Test
    fun vinBrandDecodingRemainsCompatible() {
        assertEquals("Geely", DtcDictionary.decodeVinBrand("L6T7824S0P0000001"))
        assertEquals("Renault / Dacia", DtcDictionary.decodeVinBrand("VF1LM1B0H12345678"))
        assertEquals("", DtcDictionary.decodeVinBrand("A"))
    }

    @Test
    fun drivingSafetyGuardBlocksOnlyWhenMoving() {
        assertFalse(SpeedSafetyGuard.isVehicleMoving(null, null))
        assertFalse(SpeedSafetyGuard.isVehicleMoving(0, 0))
        assertFalse(SpeedSafetyGuard.isVehicleMoving(null, 3))
        assertTrue(SpeedSafetyGuard.isVehicleMoving(12, 0))
        assertTrue(SpeedSafetyGuard.isVehicleMoving(null, 25))
    }

    @Test
    fun specClusterThemesExistInGaugeStyles() {
        val ids = CockpitThemes.GAUGE_STYLES.map { it.id }.toSet()
        val expected = listOf(
            "classic_sobre",
            "sport_red", "sport_trek", "sport_turbo",
            "prestige_gold", "prestige_almaz", "prestige_saphir",
            "neon_cyber", "neon_laser", "neon_tokyo",
            "desert_maghreb", "desert_djurdjura", "desert_kasba"
        )
        expected.forEach { id ->
            assertTrue("Thème manquant dans GAUGE_STYLES : $id", ids.contains(id))
        }
    }
}
