package dz.autoprodz.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Moteur de surveillance préventive LSPI (Low-Speed Pre-Ignition) pour Geely Coolray 1.5 TD (BHE15-EFZ).
 * Combine Mode $01 rapide (250 ms) et Mode $06 (MIDs $A2..$A5, ISO 15765-4 CAN 11-bit 500 kbps)
 * en lecture seule stricte, avec simulateur ELM327 intégré et export JSON/CSV.
 */
object LspiCommandGuard {
    private val ALLOWED_AT_PREFIXES = listOf("ATZ", "ATE", "ATL", "ATH", "ATS", "ATAT", "ATDP", "ATRV", "ATSP")

    fun isReadOnlyAllowed(rawCmd: String): Boolean {
        val cmd = rawCmd.trim().uppercase(Locale.US).replace(" ", "")
        if (cmd.isEmpty()) return false
        if (ALLOWED_AT_PREFIXES.any { cmd.startsWith(it) }) return true
        // Modes OBD-II strictement lecture seule : 01 (Live), 03 (DTC), 06 (Mode $06), 07 (Pending), 09 (VIN)
        return cmd.startsWith("01") ||
            cmd.startsWith("03") ||
            cmd.startsWith("06") ||
            cmd.startsWith("07") ||
            cmd.startsWith("09")
    }
}

object LspiElmProtocol {
    val INIT_COMMANDS = listOf("ATZ", "ATE0", "ATL0", "ATH0", "ATSP6")
    val FAST_MODE01_PIDS = listOf("010C1", "01041", "010B1", "010F1")
    val MODE06_MIDS = listOf("06A2", "06A3", "06A4", "06A5")
}

enum class LspiRiskState(val code: String) {
    NORMAL("normal"),
    WARNING_CRITICAL_ZONE("warning"),
    ALERT_LSPI_EVENT("alert")
}

enum class LspiSimScenario(val id: String, val label: String) {
    AUTO_CYCLE("auto", "Cycle Auto (Coolray 1.5T)"),
    NORMAL_CRUISE("normal", "Croisière Normale"),
    CRITICAL_ZONE("critical", "Zone Critique LSPI (1950 RPM · 86%)"),
    LSPI_EVENT("event", "Événement LSPI / Raté Cyl 2-3")
}

data class Mode06Record(
    val canId: String,
    val midHex: String,
    val cylinderIndex: Int,
    val tidHex: String,
    val tidLabel: String,
    val uasHex: String,
    val value: Int,
    val min: Int,
    val max: Int,
    val rawFrame: String,
    val timestampMs: Long
)

data class CylinderMisfireStatus(
    val cylinder: Int,
    val midHex: String,
    val currentCycleCount: Int,
    val tenCycleCount: Int,
    val maxThreshold: Int,
    val lastDelta: Int
)

data class LspiFreezeFrame(
    val id: String,
    val timestampIso: String,
    val timestampMs: Long,
    val rpm: Int,
    val loadPct: Int,
    val mapKpa: Int,
    val iatC: Int,
    val heatAggravated: Boolean,
    val triggerSummary: String,
    val cylinderCounts: List<Int>,
    val cylinderDeltas: List<Int>,
    val advice: String
)

data class LspiUiSnapshot(
    val connected: Boolean = false,
    val simulatorActive: Boolean = false,
    val nativeModeActive: Boolean = false,
    val loadAvailable: Boolean = true,
    val simScenario: LspiSimScenario = LspiSimScenario.AUTO_CYCLE,
    val rpm: Int = 0,
    val loadPct: Int = 0,
    val mapKpa: Int = 0,
    val iatC: Int = 0,
    val speedKmh: Int = 0,
    val heatAggravated: Boolean = false,
    val riskState: LspiRiskState = LspiRiskState.NORMAL,
    val criticalDurationMs: Long = 0L,
    val advice: String = "",
    val cylinders: List<CylinderMisfireStatus> = defaultCylinders(),
    val rawMode06Records: List<Mode06Record> = emptyList(),
    val freezeFrames: List<LspiFreezeFrame> = emptyList(),
    val lastMode06PollMs: Long = 0L,
    val alertPulseTimestampMs: Long = 0L
) {
    companion object {
        fun defaultCylinders(): List<CylinderMisfireStatus> = listOf(
            CylinderMisfireStatus(1, "A2", 0, 0, 65535, 0),
            CylinderMisfireStatus(2, "A3", 0, 0, 65535, 0),
            CylinderMisfireStatus(3, "A4", 0, 0, 65535, 0),
            CylinderMisfireStatus(4, "A5", 0, 0, 65535, 0)
        )
    }
}

/**
 * Parseur CAN ISO 15765-4 / ISO-TP exact pour Mode $01 et Mode $06 (MID $A2..$A5, TID $0B/$0C).
 */
object Elm327Mode6Parser {

    fun parseMode01Rpm(raw: String): Int? = parseTwoBytes(raw, "410C") { a, b -> ((a * 256) + b) / 4 }

    fun parseMode01LoadPct(raw: String): Int? = parseOneByte(raw, "4104") { a -> (a * 100) / 255 }

    fun parseMode01MapKpa(raw: String): Int? = parseOneByte(raw, "410B") { a -> a }

    fun parseMode01IatC(raw: String): Int? = parseOneByte(raw, "410F") { a -> a - 40 }

    private fun cleanRawLines(raw: String): List<String> =
        raw.uppercase(Locale.US)
            .replace("\r", "\n")
            .split('\n')
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.contains("NO DATA") &&
                    !line.contains("ERROR") &&
                    !line.contains("UNABLE") &&
                    line != ">"
            }

    private fun parseOneByte(raw: String, prefix: String, calc: (Int) -> Int): Int? {
        val hex = raw.uppercase(Locale.US)
        if (hex.contains("NO DATA") || hex.contains("ERROR")) return null
        val compact = hex.replace(Regex("[^0-9A-F]"), "")
        val idx = compact.indexOf(prefix)
        if (idx < 0 || compact.length < idx + prefix.length + 2) return null
        val a = compact.substring(idx + prefix.length, idx + prefix.length + 2).toIntOrNull(16) ?: return null
        return calc(a)
    }

    private fun parseTwoBytes(raw: String, prefix: String, calc: (Int, Int) -> Int): Int? {
        val hex = raw.uppercase(Locale.US)
        if (hex.contains("NO DATA") || hex.contains("ERROR")) return null
        val compact = hex.replace(Regex("[^0-9A-F]"), "")
        val idx = compact.indexOf(prefix)
        if (idx < 0 || compact.length < idx + prefix.length + 4) return null
        val a = compact.substring(idx + prefix.length, idx + prefix.length + 2).toIntOrNull(16) ?: return null
        val b = compact.substring(idx + prefix.length + 2, idx + prefix.length + 4).toIntOrNull(16) ?: return null
        return calc(a, b)
    }

    /**
     * Reassemble les trames ISO-TP simples ou multi-trames (10 xx / 21 xx / 22 xx ou lignes ELM `0:` / `1:`)
     * et extrait chaque enregistrement Mode $06 : `46 [MID] [TID] [UAS] [VAL_MSB] [VAL_LSB] [MIN_MSB] [MIN_LSB] [MAX_MSB] [MAX_LSB]`.
     */
    fun parseMode06Response(
        raw: String,
        requestedMidHex: String = "A2",
        timestampMs: Long = System.currentTimeMillis()
    ): List<Mode06Record> {
        val lines = cleanRawLines(raw)
        if (lines.isEmpty()) return emptyList()

        var detectedCanId = "7E8"
        val assembledBytes = mutableListOf<Int>()

        for (line in lines) {
            var work = line.replace(">", "").trim()
            // Format ELM multi-ligne avec index "0:" / "1:"
            work = work.replace(Regex("^[0-9A-F]:\\s*"), "")
            val tokens = work.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue

            // Vérifier si le premier token est un CAN ID 11-bit (ex: 7E8)
            var startIdx = 0
            if (tokens[0].length == 3 && tokens[0].matches(Regex("7[0-9A-F]{2}"))) {
                detectedCanId = tokens[0]
                startIdx = 1
            }
            val hexBytes = if (startIdx < tokens.size && tokens.subList(startIdx, tokens.size).all { it.length == 2 && it.matches(Regex("[0-9A-F]{2}")) }) {
                tokens.subList(startIdx, tokens.size).map { it.toInt(16) }
            } else {
                val joined = tokens.subList(startIdx, tokens.size).joinToString("").replace(Regex("[^0-9A-F]"), "")
                val list = mutableListOf<Int>()
                var i = 0
                while (i + 2 <= joined.length) {
                    joined.substring(i, i + 2).toIntOrNull(16)?.let { list.add(it) }
                    i += 2
                }
                list
            }
            if (hexBytes.isEmpty()) continue

            // Détection PCI ISO-TP (Single Frame 0N, First Frame 1N LL, Consecutive Frame 2N)
            val b0 = hexBytes[0]
            when {
                b0 == 0x46 -> {
                    // Réponse directe sans PCI (ATH0)
                    assembledBytes.addAll(hexBytes)
                }
                (b0 and 0xF0) == 0x10 && hexBytes.size >= 4 && hexBytes[2] == 0x46 -> {
                    // ISO-TP First Frame : [1N, LEN, 46, ...]
                    assembledBytes.addAll(hexBytes.subList(2, hexBytes.size))
                }
                (b0 and 0xF0) == 0x20 && assembledBytes.isNotEmpty() -> {
                    // ISO-TP Consecutive Frame : [2N, data...]
                    assembledBytes.addAll(hexBytes.subList(1, hexBytes.size))
                }
                (b0 and 0xF0) == 0x00 && hexBytes.size >= 3 && hexBytes[1] == 0x46 -> {
                    // ISO-TP Single Frame : [0L, 46, ...]
                    val len = (b0 and 0x0F).coerceAtMost(hexBytes.size - 1)
                    assembledBytes.addAll(hexBytes.subList(1, 1 + len))
                }
                else -> {
                    assembledBytes.addAll(hexBytes)
                }
            }
        }

        if (assembledBytes.isEmpty()) return emptyList()

        // Rechercher l'octet de service Mode $06 réponse = 0x46
        val idx46 = assembledBytes.indexOf(0x46)
        if (idx46 < 0) return emptyList()

        val records = mutableListOf<Mode06Record>()
        var cursor = idx46 + 1
        val rawSummary = lines.joinToString(" | ")

        // Chaque test Mode $06 standard CAN fait 9 octets : [MID][TID][UAS][VAL_H][VAL_L][MIN_H][MIN_L][MAX_H][MAX_L]
        // Si un nouvel octet 0x46 apparaît en tête de trame répétée, on le saute proprement.
        while (cursor + 9 <= assembledBytes.size) {
            if (assembledBytes[cursor] == 0x46 && cursor + 10 <= assembledBytes.size) {
                cursor += 1
            }
            val mid = assembledBytes[cursor]
            val tid = assembledBytes[cursor + 1]
            val uas = assembledBytes[cursor + 2]
            val valMsb = assembledBytes[cursor + 3]
            val valLsb = assembledBytes[cursor + 4]
            val minMsb = assembledBytes[cursor + 5]
            val minLsb = assembledBytes[cursor + 6]
            val maxMsb = assembledBytes[cursor + 7]
            val maxLsb = assembledBytes[cursor + 8]
            cursor += 9

            if (mid !in 0xA1..0xAF) continue
            val midHex = "%02X".format(Locale.US, mid).ifBlank { requestedMidHex.uppercase(Locale.US) }
            val tidHex = "%02X".format(Locale.US, tid)
            val uasHex = "%02X".format(Locale.US, uas)
            val value = (valMsb shl 8) or valLsb
            val min = (minMsb shl 8) or minLsb
            val max = (maxMsb shl 8) or maxLsb
            val cyl = when (mid) {
                0xA2 -> 1
                0xA3 -> 2
                0xA4 -> 3
                0xA5 -> 4
                else -> 0
            }
            val tidLabel = when (tid) {
                0x0B -> "Cycle en cours (\u00240B)"
                0x0C -> "Moy. 10 cycles (\u00240C)"
                else -> "TID \u0024$tidHex"
            }

            records.add(
                Mode06Record(
                    canId = detectedCanId,
                    midHex = midHex,
                    cylinderIndex = cyl,
                    tidHex = tidHex,
                    tidLabel = tidLabel,
                    uasHex = uasHex,
                    value = value,
                    min = min,
                    max = max,
                    rawFrame = rawSummary.ifBlank { "46 $midHex $tidHex $uasHex" },
                    timestampMs = timestampMs
                )
            )
        }

        return records
    }
}

/**
 * Détecteur LSPI temps réel avec fenêtre Zone Critique (> 1.5s) et corrélation Mode $06.
 */
class LspiDetector {
    private var criticalEnteredAtMs: Long? = null
    private var lastCriticalSeenAtMs: Long = 0L
    private var alertActiveUntilMs: Long = 0L
    private var wasHighLoad: Boolean = false
    private val prevCylCounts = IntArray(4) { -1 }
    private val lastDeltas = IntArray(4) { 0 }
    private val freezeFrames = mutableListOf<LspiFreezeFrame>()

    private var lastRpm = 0
    private var lastLoad = 0
    private var lastMap = 0
    private var lastIat = 0
    private var lastSpeed = 0

    private val currentCycleByCyl = IntArray(4)
    private val tenCycleByCyl = IntArray(4)
    private val maxThreshByCyl = IntArray(4) { 65535 }
    private val rawRecords = ArrayDeque<Mode06Record>()
    private var lastMode06PollMs = 0L
    private var lastAlertPulseMs = 0L

    fun evaluateMode01(
        rpm: Int,
        loadPct: Int,
        mapKpa: Int,
        iatC: Int,
        speedKmh: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<LspiUiSnapshot, Boolean> {
        lastRpm = rpm
        lastLoad = loadPct
        lastMap = mapKpa
        lastIat = iatC
        lastSpeed = speedKmh

        val inParams = rpm in 1500..2500 && loadPct > 75 && mapKpa > 165
        if (inParams) {
            if (criticalEnteredAtMs == null) criticalEnteredAtMs = nowMs
            lastCriticalSeenAtMs = nowMs
        } else {
            criticalEnteredAtMs = null
        }

        // Déclenchement immédiat Mode $06 en sortie de forte charge (>75%)
        val shouldTriggerPostLoadMode06 = wasHighLoad && loadPct <= 75
        wasHighLoad = loadPct > 75

        val snap = buildSnapshot(nowMs)
        return snap to shouldTriggerPostLoadMode06
    }

    fun ingestMode06(
        records: List<Mode06Record>,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<LspiUiSnapshot, LspiFreezeFrame?> {
        lastMode06PollMs = nowMs
        for (rec in records) {
            rawRecords.addFirst(rec)
            while (rawRecords.size > 48) rawRecords.removeLast()

            val cIdx = rec.cylinderIndex - 1
            if (cIdx in 0..3) {
                if (rec.max > 0) maxThreshByCyl[cIdx] = rec.max
                if (rec.tidHex == "0C") {
                    tenCycleByCyl[cIdx] = rec.value
                } else {
                    // TID $0B (ou principal)
                    currentCycleByCyl[cIdx] = rec.value
                }
            }
        }

        // Vérifier incrément >= +1 sur un compteur Mode $06 pendant ou juste après (<= 10s) Zone Critique
        val inOrJustAfterCritical = isInCriticalZone(nowMs) ||
            (lastCriticalSeenAtMs > 0L && (nowMs - lastCriticalSeenAtMs) <= 10_000L)

        val triggeredCyls = mutableListOf<Int>()
        for (i in 0..3) {
            val cur = currentCycleByCyl[i]
            val prev = prevCylCounts[i]
            if (prev >= 0 && cur > prev) {
                val delta = cur - prev
                lastDeltas[i] = delta
                if (inOrJustAfterCritical) {
                    triggeredCyls.add(i + 1)
                }
            } else {
                lastDeltas[i] = 0
            }
            prevCylCounts[i] = cur
        }

        var createdFrame: LspiFreezeFrame? = null
        if (triggeredCyls.isNotEmpty()) {
            alertActiveUntilMs = nowMs + 8_000L
            lastAlertPulseMs = nowMs
            val heat = lastIat > 45
            val advice = if (heat) {
                "Rétrograder / Réduire la charge · IAT élevée (${lastIat}°C)"
            } else {
                "Rétrograder / Réduire la charge"
            }
            val summary = triggeredCyls.joinToString(", ") { "Cyl $it (+${lastDeltas[it - 1]})" }
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date(nowMs))
            createdFrame = LspiFreezeFrame(
                id = "FF-${nowMs % 1_000_000}",
                timestampIso = iso,
                timestampMs = nowMs,
                rpm = lastRpm,
                loadPct = lastLoad,
                mapKpa = lastMap,
                iatC = lastIat,
                heatAggravated = heat,
                triggerSummary = summary,
                cylinderCounts = currentCycleByCyl.toList(),
                cylinderDeltas = lastDeltas.toList(),
                advice = advice
            )
            freezeFrames.add(0, createdFrame)
            while (freezeFrames.size > 30) freezeFrames.removeAt(freezeFrames.lastIndex)
        }

        return buildSnapshot(nowMs) to createdFrame
    }

    fun reset() {
        criticalEnteredAtMs = null
        lastCriticalSeenAtMs = 0L
        alertActiveUntilMs = 0L
        wasHighLoad = false
        for (i in 0..3) {
            prevCylCounts[i] = -1
            lastDeltas[i] = 0
            currentCycleByCyl[i] = 0
            tenCycleByCyl[i] = 0
            maxThreshByCyl[i] = 65535
        }
        rawRecords.clear()
        freezeFrames.clear()
    }

    private fun criticalDuration(nowMs: Long): Long {
        val entered = criticalEnteredAtMs ?: return 0L
        return (nowMs - entered).coerceAtLeast(0L)
    }

    private fun isInCriticalZone(nowMs: Long): Boolean = criticalDuration(nowMs) >= 1500L

    fun buildSnapshot(
        nowMs: Long = System.currentTimeMillis(),
        connected: Boolean = true,
        simulatorActive: Boolean = false,
        simScenario: LspiSimScenario = LspiSimScenario.AUTO_CYCLE
    ): LspiUiSnapshot {
        val dur = criticalDuration(nowMs)
        val inCrit = dur >= 1500L
        val inAlert = nowMs < alertActiveUntilMs
        val heat = lastIat > 45
        val state = when {
            inAlert -> LspiRiskState.ALERT_LSPI_EVENT
            inCrit -> LspiRiskState.WARNING_CRITICAL_ZONE
            else -> LspiRiskState.NORMAL
        }
        val advice = when (state) {
            LspiRiskState.ALERT_LSPI_EVENT ->
                if (heat) "ALERTE LSPI — Rétrograder immédiatement (IAT ${lastIat}°C > 45°C)"
                else "ALERTE LSPI — Rétrograder immédiatement"
            LspiRiskState.WARNING_CRITICAL_ZONE ->
                if (heat) "Rétrograder / Réduire la charge (Aggravé IAT ${lastIat}°C)"
                else "Rétrograder / Réduire la charge"
            LspiRiskState.NORMAL ->
                if (lastRpm > 0) "Régime et charge hors zone critique LSPI" else "En attente télémétrie BHE15-EFZ"
        }

        val cyls = (0..3).map { i ->
            CylinderMisfireStatus(
                cylinder = i + 1,
                midHex = "A${2 + i}",
                currentCycleCount = currentCycleByCyl[i],
                tenCycleCount = tenCycleByCyl[i],
                maxThreshold = maxThreshByCyl[i],
                lastDelta = lastDeltas[i]
            )
        }
        return LspiUiSnapshot(
            connected = connected,
            simulatorActive = simulatorActive,
            simScenario = simScenario,
            rpm = lastRpm,
            loadPct = lastLoad,
            mapKpa = lastMap,
            iatC = lastIat,
            speedKmh = lastSpeed,
            heatAggravated = heat,
            riskState = state,
            criticalDurationMs = dur,
            advice = advice,
            cylinders = cyls,
            rawMode06Records = rawRecords.toList(),
            freezeFrames = freezeFrames.toList(),
            lastMode06PollMs = lastMode06PollMs,
            alertPulseTimestampMs = lastAlertPulseMs
        )
    }
}

/**
 * Simulateur ELM327 intégré générant de véritables trames hex CAN (010C1/01041/010B1/010F1 et 06A2..06A5 ISO-TP)
 * pour valider le parseur, l'interface et les alertes sans véhicule connecté.
 */
class Elm327LspiSimulator {
    private var tickCount = 0
    private var scenario = LspiSimScenario.AUTO_CYCLE
    private val cylCounts = intArrayOf(0, 1, 0, 0)
    private var eventInjectedForPhase = false

    fun setScenario(s: LspiSimScenario) {
        scenario = s
        tickCount = 0
        eventInjectedForPhase = false
    }

    fun getScenario(): LspiSimScenario = scenario

    fun nextMode01Frames(): Map<String, String> {
        tickCount++
        val activeMode = when (scenario) {
            LspiSimScenario.AUTO_CYCLE -> {
                val phase = (tickCount / 16) % 4 // 4s par phase @ 250ms
                when (phase) {
                    0 -> LspiSimScenario.NORMAL_CRUISE
                    1 -> LspiSimScenario.CRITICAL_ZONE
                    2 -> LspiSimScenario.LSPI_EVENT
                    else -> LspiSimScenario.NORMAL_CRUISE
                }
            }
            else -> scenario
        }

        val (rpm, load, map, iat) = when (activeMode) {
            LspiSimScenario.NORMAL_CRUISE -> {
                eventInjectedForPhase = false
                Quad(2350 + (tickCount % 3) * 40, 42, 102, 33)
            }
            LspiSimScenario.CRITICAL_ZONE -> {
                Quad(1920 + (tickCount % 4) * 35, 86, 188, 48)
            }
            LspiSimScenario.LSPI_EVENT -> {
                if (!eventInjectedForPhase && tickCount % 6 == 0) {
                    cylCounts[1] += 1
                    cylCounts[2] += 1
                    eventInjectedForPhase = true
                }
                Quad(1780 + (tickCount % 3) * 25, 91, 198, 52)
            }
            LspiSimScenario.AUTO_CYCLE -> Quad(2100, 40, 100, 32)
        }

        val rpmRaw = rpm * 4
        val rpmA = (rpmRaw shr 8) and 0xFF
        val rpmB = rpmRaw and 0xFF
        val loadA = ((load * 255) / 100).coerceIn(0, 255)
        val mapA = map.coerceIn(0, 255)
        val iatA = (iat + 40).coerceIn(0, 255)

        return linkedMapOf(
            "010C1" to "41 0C %02X %02X".format(Locale.US, rpmA, rpmB),
            "01041" to "41 04 %02X".format(Locale.US, loadA),
            "010B1" to "41 0B %02X".format(Locale.US, mapA),
            "010F1" to "41 0F %02X".format(Locale.US, iatA)
        )
    }

    fun nextMode06Frames(): Map<String, String> {
        if (scenario == LspiSimScenario.LSPI_EVENT && (tickCount % 4 == 0)) {
            cylCounts[1] += 1
        }
        val out = linkedMapOf<String, String>()
        for (i in 0..3) {
            val mid = 0xA2 + i
            val curVal = cylCounts[i]
            val tenVal = curVal + i
            // Réponse multi-trame ISO-TP réelle (7E8 10 13 46 [MID] 0B ... + 21 ... avec TID $0B & $0C)
            val frame1 = "7E8 10 13 46 %02X 0B 0C %02X %02X 00 00".format(
                Locale.US,
                mid,
                (curVal shr 8) and 0xFF,
                curVal and 0xFF
            )
            val frame2 = "7E8 21 00 64 %02X 0C 0C %02X %02X 00 00".format(
                Locale.US,
                mid,
                (tenVal shr 8) and 0xFF,
                tenVal and 0xFF
            )
            val frame3 = "7E8 22 03 E8 00 00 00 00"
            out["06%02X".format(Locale.US, mid)] = "$frame1\r\n$frame2\r\n$frame3"
        }
        return out
    }

    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)
}

object LspiReportExporter {
    fun buildJsonReport(snapshot: LspiUiSnapshot): String {
        val root = JSONObject()
        root.put("engine", "Geely Coolray 1.5 TD BHE15-EFZ (CAN 11-bit 500 kbps)")
        root.put("generatedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
        root.put("riskState", snapshot.riskState.code)
        root.put("rpm", snapshot.rpm)
        root.put("loadPct", snapshot.loadPct)
        root.put("mapKpa", snapshot.mapKpa)
        root.put("iatC", snapshot.iatC)

        val cylArr = JSONArray()
        snapshot.cylinders.forEach { c ->
            cylArr.put(JSONObject().apply {
                put("cylinder", c.cylinder)
                put("mid", "$" + c.midHex)
                put("currentCycle", c.currentCycleCount)
                put("tenCycles", c.tenCycleCount)
                put("maxThreshold", c.maxThreshold)
                put("lastDelta", c.lastDelta)
            })
        }
        root.put("cylinders", cylArr)

        val rawArr = JSONArray()
        snapshot.rawMode06Records.forEach { r ->
            rawArr.put(JSONObject().apply {
                put("canId", r.canId)
                put("mid", "$" + r.midHex)
                put("tid", "$" + r.tidHex)
                put("uas", "$" + r.uasHex)
                put("value", r.value)
                put("min", r.min)
                put("max", r.max)
                put("rawFrame", r.rawFrame)
            })
        }
        root.put("mode06Raw", rawArr)

        val ffArr = JSONArray()
        snapshot.freezeFrames.forEach { f ->
            ffArr.put(JSONObject().apply {
                put("id", f.id)
                put("timestamp", f.timestampIso)
                put("rpm", f.rpm)
                put("loadPct", f.loadPct)
                put("mapKpa", f.mapKpa)
                put("iatC", f.iatC)
                put("heatAggravated", f.heatAggravated)
                put("trigger", f.triggerSummary)
                put("advice", f.advice)
            })
        }
        root.put("freezeFrames", ffArr)
        return root.toString(2)
    }

    fun buildCsvReport(snapshot: LspiUiSnapshot): String {
        val sb = StringBuilder()
        sb.append("type,timestamp,canId,mid,tid,uas,value,min,max,rpm,load_pct,map_kpa,iat_c,details\n")
        snapshot.rawMode06Records.forEach { r ->
            sb.append("MODE06,${r.timestampMs},${r.canId},\u0024${r.midHex},\u0024${r.tidHex},\u0024${r.uasHex},${r.value},${r.min},${r.max},${snapshot.rpm},${snapshot.loadPct},${snapshot.mapKpa},${snapshot.iatC},\"${r.rawFrame.replace("\"", "'")}\"\n")
        }
        snapshot.freezeFrames.forEach { f ->
            sb.append("FREEZE_FRAME,${f.timestampIso},7E8,-,-,-,-,-,-,${f.rpm},${f.loadPct},${f.mapKpa},${f.iatC},\"${f.triggerSummary} | ${f.advice}\"\n")
        }
        return sb.toString()
    }

    fun writeReportFile(context: Context, ext: String, content: String): File {
        val dir = File(context.filesDir, "lspi_reports").apply { if (!exists()) mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val out = File(dir, "lspi_bhe15_$stamp.$ext")
        out.writeText(content, Charsets.UTF_8)
        return out
    }
}

/**
 * Contrôleur global thread-safe alimenté soit par Obd2ProClient (réel ELM327) soit par Elm327LspiSimulator.
 */
object LspiMonitorController {
    val detector = LspiDetector()
    private val simulator = Elm327LspiSimulator()
    private val listeners = CopyOnWriteArrayList<(LspiUiSnapshot) -> Unit>()
    private val simRunning = AtomicBoolean(false)

    @Volatile
    private var simThread: Thread? = null

    @Volatile
    var realObdMonitoringActive: Boolean = false

    @Volatile
    var latestSnapshot: LspiUiSnapshot = LspiUiSnapshot()
        private set

    fun addListener(listener: (LspiUiSnapshot) -> Unit) {
        listeners.addIfAbsent(listener)
        listener(latestSnapshot)
    }

    fun removeListener(listener: (LspiUiSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    fun isSimulatorRunning(): Boolean = simRunning.get()

    fun setSimScenario(scenario: LspiSimScenario) {
        simulator.setScenario(scenario)
        latestSnapshot = latestSnapshot.copy(simScenario = scenario)
        notifyAllListeners(latestSnapshot)
    }

    fun startSimulator() {
        if (simRunning.getAndSet(true)) return
        detector.reset()
        simThread = Thread({
            var lastM6 = 0L
            while (simRunning.get()) {
                val now = System.currentTimeMillis()
                val m1 = simulator.nextMode01Frames()
                val rpm = m1["010C1"]?.let { Elm327Mode6Parser.parseMode01Rpm(it) } ?: 0
                val load = m1["01041"]?.let { Elm327Mode6Parser.parseMode01LoadPct(it) } ?: 0
                val map = m1["010B1"]?.let { Elm327Mode6Parser.parseMode01MapKpa(it) } ?: 0
                val iat = m1["010F1"]?.let { Elm327Mode6Parser.parseMode01IatC(it) } ?: 0

                val (_, postLoadTrigger) = detector.evaluateMode01(rpm, load, map, iat, 0, now)
                if (postLoadTrigger || (now - lastM6) >= 1500L) {
                    lastM6 = now
                    val m6 = simulator.nextMode06Frames()
                    val allRecs = mutableListOf<Mode06Record>()
                    m6.forEach { (cmd, raw) ->
                        allRecs.addAll(Elm327Mode6Parser.parseMode06Response(raw, cmd.takeLast(2), now))
                    }
                    detector.ingestMode06(allRecs, now)
                }

                val snap = detector.buildSnapshot(
                    nowMs = now,
                    connected = true,
                    simulatorActive = true,
                    simScenario = simulator.getScenario()
                )
                latestSnapshot = snap
                notifyAllListeners(snap)
                try {
                    Thread.sleep(250L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "AutoProdz-LspiSim").apply {
            isDaemon = true
            start()
        }
    }

    fun stopSimulator() {
        simRunning.set(false)
        try { simThread?.interrupt() } catch (_: Exception) {}
        simThread = null
        latestSnapshot = latestSnapshot.copy(
            simulatorActive = false,
            connected = false,
            nativeModeActive = true,
            loadAvailable = false
        )
        notifyAllListeners(latestSnapshot)
    }

    fun onObdDisconnected() {
        if (simRunning.get()) return
        val cur = latestSnapshot
        if (cur.connected && !cur.simulatorActive) {
            latestSnapshot = cur.copy(
                connected = false,
                nativeModeActive = true,
                loadAvailable = false
            )
            notifyAllListeners(latestSnapshot)
        }
    }

    fun feedRealMode01(rpm: Int, loadPct: Int, mapKpa: Int, iatC: Int, speedKmh: Int): Boolean {
        if (simRunning.get()) return false
        val now = System.currentTimeMillis()
        val (_, triggerM6) = detector.evaluateMode01(rpm, loadPct, mapKpa, iatC, speedKmh, now)
        val snap = detector.buildSnapshot(
            nowMs = now,
            connected = true,
            simulatorActive = false,
            simScenario = simulator.getScenario()
        ).copy(nativeModeActive = false, loadAvailable = true)
        latestSnapshot = snap
        notifyAllListeners(snap)
        return triggerM6
    }

    /**
     * Alimente le widget LSPI avec la vitesse / RPM natifs (sans OBD2) pour un affichage live
     * honnête, sans déclencher de fausse alerte LSPI tant que Mode $01/$06 ELM327 n'est pas connecté.
     */
    fun feedNativeSensors(rpm: Int?, speedKmh: Int?, loadPct: Int? = null) {
        if (simRunning.get()) return
        val cur = latestSnapshot
        if (cur.connected && !cur.nativeModeActive) return
        val safeSpeed = (speedKmh ?: 0).coerceIn(0, 360)
        val safeRpm = (rpm ?: 0).coerceIn(0, 12_000)
        val hasLoad = loadPct != null
        val safeLoad = (loadPct ?: 0).coerceIn(0, 100)
        val updated = cur.copy(
            connected = false,
            simulatorActive = false,
            nativeModeActive = true,
            loadAvailable = hasLoad,
            speedKmh = safeSpeed,
            rpm = safeRpm,
            loadPct = safeLoad,
            riskState = LspiRiskState.NORMAL,
            advice = if (hasLoad) "" else "OBD2 ELM327 requis pour la charge moteur, MAP, IAT et le Mode \$06."
        )
        latestSnapshot = updated
        notifyAllListeners(updated)
    }

    fun feedRealMode06(records: List<Mode06Record>) {
        if (simRunning.get() || records.isEmpty()) return
        val now = System.currentTimeMillis()
        detector.ingestMode06(records, now)
        val snap = detector.buildSnapshot(
            nowMs = now,
            connected = true,
            simulatorActive = false,
            simScenario = simulator.getScenario()
        )
        latestSnapshot = snap
        notifyAllListeners(snap)
    }

    private fun notifyAllListeners(snapshot: LspiUiSnapshot) {
        listeners.forEach { it(snapshot) }
    }
}
