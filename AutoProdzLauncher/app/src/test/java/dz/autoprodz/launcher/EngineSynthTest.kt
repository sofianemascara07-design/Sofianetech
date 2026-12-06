package dz.autoprodz.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EngineSynthTest {

    @Test
    fun has22ProfilesAndPreservesFirstEightIndices() {
        assertEquals(22, EngineSound.PROFILES.size)
        val expectedFirstEight = listOf(
            "4 cylindres atmosphérique",
            "4 cylindres turbo",
            "6 cylindres en ligne",
            "V6",
            "Flat-6",
            "V8 muscle",
            "V10",
            "V12"
        )
        expectedFirstEight.forEachIndexed { idx, name ->
            assertEquals("Index $idx modifié !", name, EngineSound.PROFILES[idx].name)
        }
    }

    @Test
    fun fundamentalFrequencyMatchesFormulaWithinOnePercent() {
        val core = EngineSynthCore(EngineSound.PROFILES)
        val buf = ShortArray(core.chunkSize)
        for ((idx, profile) in EngineSound.PROFILES.withIndex()) {
            if (profile.isElectric) continue
            core.reset(profile.idleRpm.toFloat())
            val testRpm = ((profile.idleRpm + profile.redlineRpm) / 2).coerceAtLeast(1500)
            repeat(80) {
                core.processBlock(
                    profileIndex = idx,
                    volume = 0.5f,
                    pops = false,
                    style = DrivingStyle.SPORT,
                    speedInKmh = 90f,
                    obdRpm = testRpm,
                    throttlePct = 60,
                    linearAccelMs2 = null,
                    outPcm = buf
                )
            }
            val expectedHz = core.currentRpm / 60.0 * profile.cylinders / 2.0
            val diffRatio = abs(core.lastFundamentalHz - expectedHz) / expectedHz
            assertTrue(
                "Profil ${profile.name}: Hz=${core.lastFundamentalHz} attendu=$expectedHz",
                diffRatio <= 0.01
            )
        }
    }

    @Test
    fun maxAmplitudeAlwaysBelow095EvenAtFullVolumeAndRedline() {
        val core = EngineSynthCore(EngineSound.PROFILES)
        val buf = ShortArray(core.chunkSize)
        for (idx in EngineSound.PROFILES.indices) {
            core.reset(1000f)
            repeat(60) {
                core.processBlock(
                    profileIndex = idx,
                    volume = 1.0f,
                    pops = true,
                    style = DrivingStyle.SPORT,
                    speedInKmh = 180f,
                    obdRpm = EngineSound.PROFILES[idx].redlineRpm,
                    throttlePct = 100,
                    linearAccelMs2 = 5.0f,
                    outPcm = buf
                )
                assertTrue(
                    "Amplitude trop élevée (${core.lastPeakAbsSample}) pour profil $idx",
                    core.lastPeakAbsSample < 0.95f
                )
            }
        }
    }

    @Test
    fun virtualGearboxStaysWithinBoundsAndHasSignalContinuityAcrossShifts() {
        val core = EngineSynthCore(EngineSound.PROFILES)
        val buf = ShortArray(core.chunkSize)
        val v8Idx = 5
        val gearsCount = EngineSound.PROFILES[v8Idx].gearTopKmh.size

        var prevLastSample = 0
        var seenGearUp = false
        var prevGear = 0

        for (step in 0 until 320) {
            val speed = (step * 0.85f).coerceAtMost(240f)
            core.processBlock(
                profileIndex = v8Idx,
                volume = 0.6f,
                pops = false,
                style = DrivingStyle.SPORT,
                speedInKmh = speed,
                obdRpm = -1,
                throttlePct = -1,
                linearAccelMs2 = 2.5f,
                outPcm = buf
            )
            assertTrue("Rapport hors limites: ${core.currentGear}", core.currentGear in 0 until gearsCount)
            if (core.currentGear > prevGear) {
                seenGearUp = true
            }
            prevGear = core.currentGear

            if (step > 5) {
                // Pas de saut brutal plein-échelle (clic numérique) entre fin du bloc précédent et début du bloc suivant
                val jump = abs(buf[0].toInt() - prevLastSample)
                assertTrue("Discontinuité audio au bloc $step (saut=$jump)", jump < 12000)
            }
            prevLastSample = buf[buf.size - 1].toInt()
        }
        assertTrue("La boîte virtuelle doit monter les rapports à l'accélération", seenGearUp)
    }
}
