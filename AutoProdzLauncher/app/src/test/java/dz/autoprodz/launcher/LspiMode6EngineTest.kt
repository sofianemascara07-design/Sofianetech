package dz.autoprodz.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspiMode6EngineTest {

    @Test
    fun readOnlyCommandGuardRejectsMode04AndWriteServices() {
        assertTrue(LspiCommandGuard.isReadOnlyAllowed("ATZ"))
        assertTrue(LspiCommandGuard.isReadOnlyAllowed("ATSP6"))
        assertTrue(LspiCommandGuard.isReadOnlyAllowed("010C1"))
        assertTrue(LspiCommandGuard.isReadOnlyAllowed("06A2"))
        assertTrue(LspiCommandGuard.isReadOnlyAllowed("03"))
        assertTrue(LspiCommandGuard.isReadOnlyAllowed("07"))
        assertTrue(LspiCommandGuard.isReadOnlyAllowed("0902"))

        assertFalse(LspiCommandGuard.isReadOnlyAllowed("04"))
        assertFalse(LspiCommandGuard.isReadOnlyAllowed("0400"))
        assertFalse(LspiCommandGuard.isReadOnlyAllowed("2E F1 90"))
        assertFalse(LspiCommandGuard.isReadOnlyAllowed("10 03"))
    }

    @Test
    fun parsesMode01FastPidsAndIsoTpMultiFrameMode06() {
        assertEquals(1950, Elm327Mode6Parser.parseMode01Rpm("41 0C 1E 78"))
        assertEquals(85, Elm327Mode6Parser.parseMode01LoadPct("41 04 DA"))
        assertEquals(185, Elm327Mode6Parser.parseMode01MapKpa("41 0B B9"))
        assertEquals(48, Elm327Mode6Parser.parseMode01IatC("41 0F 58"))

        // Single-frame Mode $06: 46 A2 0B 0C 00 02 00 00 03 E8
        val single = Elm327Mode6Parser.parseMode06Response("7E8 46 A2 0B 0C 00 02 00 00 03 E8", "A2")
        assertEquals(1, single.size)
        assertEquals("7E8", single[0].canId)
        assertEquals("A2", single[0].midHex)
        assertEquals(1, single[0].cylinderIndex)
        assertEquals("0B", single[0].tidHex)
        assertEquals(2, single[0].value)
        assertEquals(1000, single[0].max)

        // Multi-frame ISO-TP Mode $06 (10 13 46 A3 0B ... + 21 ... + 22 ...) with TID $0B and $0C
        val multiRaw = "7E8 10 13 46 A3 0B 0C 00 03 00 00\r\n7E8 21 00 64 A3 0C 0C 00 07 00 00\r\n7E8 22 03 E8 00 00 00 00"
        val multi = Elm327Mode6Parser.parseMode06Response(multiRaw, "A3")
        assertEquals(2, multi.size)
        assertEquals(2, multi[0].cylinderIndex)
        assertEquals("0B", multi[0].tidHex)
        assertEquals(3, multi[0].value)
        assertEquals(100, multi[0].max)
        assertEquals("0C", multi[1].tidHex)
        assertEquals(7, multi[1].value)
        assertEquals(1000, multi[1].max)
    }

    @Test
    fun detectsCriticalZoneAfter1500msAndTriggersLspiFreezeFrameOnMode06Increment() {
        val detector = LspiDetector()

        // Initial baseline Mode $06 = 0 on all 4 cylinders
        val baseRecords = listOf(
            Mode06Record("7E8", "A2", 1, "0B", "Cycle", "0C", 0, 0, 1000, "raw", 1000L),
            Mode06Record("7E8", "A3", 2, "0B", "Cycle", "0C", 0, 0, 1000, "raw", 1000L)
        )
        val (_, baseFf) = detector.ingestMode06(baseRecords, 1000L)
        assertNull(baseFf)

        // Enter critical parameters (1950 RPM, 86% load, 188 kPa MAP, 49°C IAT) at t=2000 (< 1.5s => NORMAL)
        val (snap1, _) = detector.evaluateMode01(1950, 86, 188, 49, 60, 2000L)
        assertEquals(LspiRiskState.NORMAL, snap1.riskState)

        // Sustained > 1.5s at t=3700 => ORANGE CRITICAL ZONE + heat aggravation
        val (snap2, postLoad1) = detector.evaluateMode01(1980, 88, 192, 49, 62, 3700L)
        assertFalse(postLoad1)
        assertEquals(LspiRiskState.WARNING_CRITICAL_ZONE, snap2.riskState)
        assertTrue(snap2.heatAggravated)
        assertTrue(snap2.advice.contains("Rétrograder"))

        // Mode $06 increments Cylinder 2 by +1 during critical zone => RED ALERT + Freeze Frame
        val hitRecords = listOf(
            Mode06Record("7E8", "A3", 2, "0B", "Cycle", "0C", 1, 0, 1000, "7E8 46 A3 0B 0C 00 01 00 00 03 E8", 4000L)
        )
        val (snap3, freezeFrame) = detector.ingestMode06(hitRecords, 4000L)
        assertEquals(LspiRiskState.ALERT_LSPI_EVENT, snap3.riskState)
        assertNotNull(freezeFrame)
        assertTrue(freezeFrame!!.triggerSummary.contains("Cyl 2 (+1)"))
        assertEquals(1980, freezeFrame.rpm)

        // JSON & CSV report export should contain captured Freeze Frame and Mode $06 rows
        val json = LspiReportExporter.buildJsonReport(snap3)
        val csv = LspiReportExporter.buildCsvReport(snap3)
        assertTrue(json.contains("BHE15-EFZ"))
        assertTrue(json.contains("freezeFrames"))
        assertTrue(csv.contains("FREEZE_FRAME"))
        assertTrue(csv.contains("MODE06"))

        // Drop load below 75% => triggers immediate post-load Mode $06 poll
        val (_, postLoad2) = detector.evaluateMode01(2200, 40, 98, 42, 65, 4500L)
        assertTrue(postLoad2)
    }

    @Test
    fun builtinSimulatorProducesParseableFramesAcrossAllScenarios() {
        val sim = Elm327LspiSimulator()
        sim.setScenario(LspiSimScenario.LSPI_EVENT)

        var sawRpm = false
        for (step in 0 until 8) {
            val m1 = sim.nextMode01Frames()
            val rpm = Elm327Mode6Parser.parseMode01Rpm(m1.getValue("010C1"))
            val load = Elm327Mode6Parser.parseMode01LoadPct(m1.getValue("01041"))
            val map = Elm327Mode6Parser.parseMode01MapKpa(m1.getValue("010B1"))
            val iat = Elm327Mode6Parser.parseMode01IatC(m1.getValue("010F1"))
            assertNotNull(rpm)
            assertNotNull(load)
            assertNotNull(map)
            assertNotNull(iat)
            sawRpm = true
        }
        assertTrue(sawRpm)

        val m6 = sim.nextMode06Frames()
        assertEquals(4, m6.size)
        val cyl2Records = Elm327Mode6Parser.parseMode06Response(m6.getValue("06A3"), "A3")
        assertEquals(2, cyl2Records.size)
        assertEquals(2, cyl2Records[0].cylinderIndex)
    }
}
