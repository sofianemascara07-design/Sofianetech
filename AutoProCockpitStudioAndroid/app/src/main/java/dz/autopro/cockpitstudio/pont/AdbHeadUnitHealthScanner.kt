package dz.autopro.cockpitstudio.pont

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Rapport d'audit matériel/système en lecture seule extrait de l'autoradio via ADB (USB-OTG ou Wi-Fi).
 * Aucune écriture ni modification du MCU ou du système Android n'est effectuée.
 */
data class HeadUnitDiagnosticReport(
    val voltageVolts: Float? = null,
    val batteryLevelPct: Int? = null,
    val batteryTempC: Float? = null,
    val cpuTempC: Float? = null,
    val thermalZonesC: Map<String, Float> = emptyMap(),
    val ramTotalMb: Long? = null,
    val ramAvailableMb: Long? = null,
    val ramFreeMb: Long? = null,
    val mcuVersion: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
    val board: String? = null,
    val androidVersion: String? = null,
    val vehicleProps: Map<String, String> = emptyMap(),
    val systemVehicleSettings: Map<String, String> = emptyMap(),
    val globalVehicleSettings: Map<String, String> = emptyMap(),
    val matchedLogcatLines: List<String> = emptyList(),
    val detectedProprietaryKeys: List<String> = emptyList(),
    val rawOutputLength: Int = 0,
    val scannedAtMs: Long = System.currentTimeMillis()
) {
    /** Format prêt à afficher dans une carte Compose (ex. "1.8 Go / 4.0 Go"). */
    fun formattedRam(): String {
        val avail = ramAvailableMb ?: ramFreeMb ?: return "—"
        val total = ramTotalMb
        val availStr = if (avail >= 1024L) String.format(Locale.US, "%.1f Go", avail / 1024f) else "$avail Mo"
        val totalStr = total?.let {
            if (it >= 1024L) String.format(Locale.US, "%.1f Go", it / 1024f) else "$it Mo"
        }
        return if (totalStr != null) "$availStr / $totalStr" else availStr
    }

    /** Résumé compact compatible avec la ligne `tv_sys_sensors_line` du launcher. */
    fun formattedSummaryLine(): String {
        val parts = mutableListOf<String>()
        voltageVolts?.let { parts.add(String.format(Locale.US, "%.1f V", it)) }
        cpuTempC?.let { parts.add(String.format(Locale.US, "CPU %.0f°C", it)) }
        mcuVersion?.takeIf { it.isNotBlank() }?.let { parts.add("MCU ${it.take(16)}") }
        return if (parts.isEmpty()) "Audit incomplet" else parts.joinToString(" · ")
    }
}

/** État Jetpack Compose (`collectAsState()`) pour l'écran d'audit ADB sans PC. */
sealed class HealthScanState {
    object Idle : HealthScanState()
    object Scanning : HealthScanState()
    data class Success(val report: HeadUnitDiagnosticReport) : HealthScanState()
    data class Error(val message: String) : HealthScanState()
}

/**
 * Auditeur ADB en lecture seule pour "AutoPro Cockpit Studio / AutoPro Pont".
 * Exécute une commande shell unique via le canal `AdbClient` existant (USB-OTG ou Wi-Fi ADB),
 * sans jamais toucher au MCU ni modifier de paramètre système.
 *
 * Exemple d'usage Jetpack Compose :
 * ```kotlin
 * val scanner = remember(adbClient) { AdbHeadUnitHealthScanner(adbClient) }
 * val scanState by scanner.scanState.collectAsState()
 * val scope = rememberCoroutineScope()
 * Button(onClick = { scope.launch { scanner.scan() } }) { Text("Auditer l'autoradio") }
 * ```
 */
class AdbHeadUnitHealthScanner(
    private val adbClient: AdbClient,
    private val timeoutMs: Long = 15_000L
) {
    private val _scanState = MutableStateFlow<HealthScanState>(HealthScanState.Idle)
    val scanState: StateFlow<HealthScanState> = _scanState.asStateFlow()

    /** Lance l'audit lecture seule via `AdbClient.executeReadOnlyShell`. */
    suspend fun scan(): Result<HeadUnitDiagnosticReport> = scanWithExecutor(timeoutMs) { cmd ->
        adbClient.executeReadOnlyShell(cmd, timeoutMs = timeoutMs)
    }

    /** Variante injectable (utile pour les tests unitaires JUnit ou un canal ADB custom). */
    suspend fun scanWithExecutor(
        execTimeoutMs: Long = timeoutMs,
        executor: (String) -> String?
    ): Result<HeadUnitDiagnosticReport> {
        _scanState.value = HealthScanState.Scanning
        return withContext(Dispatchers.IO) {
            try {
                val raw = withTimeoutOrNull(execTimeoutMs) {
                    executor(READ_ONLY_AUDIT_COMMAND)
                }
                if (raw.isNullOrBlank()) {
                    val err = "Aucune réponse ADB (connexion fermée, non autorisée ou timeout)"
                    _scanState.value = HealthScanState.Error(err)
                    Result.failure(IllegalStateException(err))
                } else {
                    val report = parseAuditOutput(raw)
                    _scanState.value = HealthScanState.Success(report)
                    Result.success(report)
                }
            } catch (t: Throwable) {
                val msg = "Erreur audit ADB : ${t.message ?: t.javaClass.simpleName}"
                _scanState.value = HealthScanState.Error(msg)
                Result.failure(t)
            }
        }
    }

    fun reset() {
        _scanState.value = HealthScanState.Idle
    }

    companion object {
        private const val MARK_BATTERY = "===AUTOPRO_BATTERY==="
        private const val MARK_THERMAL = "===AUTOPRO_THERMAL==="
        private const val MARK_MEMINFO = "===AUTOPRO_MEMINFO==="
        private const val MARK_GETPROP = "===AUTOPRO_GETPROP==="
        private const val MARK_SYS_SET = "===AUTOPRO_SETTINGS_SYS==="
        private const val MARK_GLB_SET = "===AUTOPRO_SETTINGS_GLOBAL==="
        private const val MARK_LOGCAT = "===AUTOPRO_LOGCAT==="
        private const val MARK_END = "===AUTOPRO_END==="

        /**
         * Commande UNIQUE 100 % lecture seule :
         * - `dumpsys battery`
         * - `thermal_zone0..5`
         * - `/proc/meminfo`
         * - `getprop` (filtré matériel / MCU / véhicule)
         * - `settings list system` / `settings list global` (filtré clés véhicule / CAN)
         * - `logcat -d -t 250` (filtré `mcu|canbus|carservice|voltage|tpms`)
         */
        val READ_ONLY_AUDIT_COMMAND: String = listOf(
            "echo $MARK_BATTERY",
            "dumpsys battery 2>/dev/null || true",
            "echo $MARK_THERMAL",
            "for z in 0 1 2 3 4 5; do if [ -r /sys/class/thermal/thermal_zone\$z/temp ]; then echo \"zone\$z=\$(cat /sys/class/thermal/thermal_zone\$z/temp 2>/dev/null)\"; fi; done",
            "echo $MARK_MEMINFO",
            "head -n 8 /proc/meminfo 2>/dev/null || true",
            "echo $MARK_GETPROP",
            "getprop 2>/dev/null | grep -iE 'mcu|product\\.manufacturer|product\\.model|product\\.board|version\\.release|canbus|car\\.type|dilink' || true",
            "echo $MARK_SYS_SET",
            "settings list system 2>/dev/null | grep -iE 'mcu|can|car|tpms|hvac|volt|speed|mode' | head -n 40 || true",
            "echo $MARK_GLB_SET",
            "settings list global 2>/dev/null | grep -iE 'mcu|can|car|tpms|hvac|volt|speed|mode' | head -n 40 || true",
            "echo $MARK_LOGCAT",
            "logcat -d -t 250 2>/dev/null | grep -iE 'mcu|canbus|carservice|voltage|tpms' | tail -n 30 || true",
            "echo $MARK_END"
        ).joinToString("; ")

        private val GETPROP_REGEX = Regex("""^\[([^\]]+)\]:\s*\[(.*)]$""")
        private val MEMINFO_REGEX = Regex("""^(\w+):\s*(\d+)\s*kB""", RegexOption.IGNORE_CASE)
        private val PROPRIETARY_KEY_REGEX = Regex(
            """(ro\.[a-z0-9._-]*mcu[a-z0-9._-]*|persist\.[a-z0-9._-]*(?:mcu|can|car|byd|geely|tpms)[a-z0-9._-]*|com\.[a-z0-9._-]*(?:mcu|can|car|hvac|tpms|ac)[a-z0-9._-]*)""",
            RegexOption.IGNORE_CASE
        )

        /** Parseur pur Kotlin (sans dépendance Android, testable directement sous JUnit). */
        fun parseAuditOutput(raw: String): HeadUnitDiagnosticReport {
            val sections = splitSections(raw)

            val (voltV, batPct, batTempC) = parseBattery(sections[MARK_BATTERY].orEmpty())
            val (cpuTempC, thermalMap) = parseThermalZones(sections[MARK_THERMAL].orEmpty())
            val (memTotalMb, memAvailMb, memFreeMb) = parseMemInfo(sections[MARK_MEMINFO].orEmpty())
            val props = parseGetProp(sections[MARK_GETPROP].orEmpty())
            val sysSettings = parseKeyValueLines(sections[MARK_SYS_SET].orEmpty())
            val glbSettings = parseKeyValueLines(sections[MARK_GLB_SET].orEmpty())
            val logLines = sections[MARK_LOGCAT]
                .orEmpty()
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(30)
                .toList()

            val mcuVersion = listOf(
                "ro.mcu.version",
                "persist.sys.mcu.version",
                "ro.product.mcu",
                "ro.build.mcu.version",
                "sys.mcu.version",
                "persist.vendor.mcu.version"
            ).firstNotNullOfOrNull { props[it]?.takeIf(String::isNotBlank) }
                ?: props.entries.firstOrNull { it.key.contains("mcu", ignoreCase = true) && it.value.isNotBlank() }?.value

            val discoveredKeys = linkedSetOf<String>()
            props.keys.forEach { if (it.contains("mcu", true) || it.contains("can", true) || it.contains("dilink", true)) discoveredKeys.add(it) }
            sysSettings.keys.forEach { discoveredKeys.add("sys:$it") }
            glbSettings.keys.forEach { discoveredKeys.add("global:$it") }
            logLines.forEach { line ->
                PROPRIETARY_KEY_REGEX.findAll(line).forEach { match ->
                    discoveredKeys.add(match.value)
                }
            }

            return HeadUnitDiagnosticReport(
                voltageVolts = voltV,
                batteryLevelPct = batPct,
                batteryTempC = batTempC,
                cpuTempC = cpuTempC,
                thermalZonesC = thermalMap,
                ramTotalMb = memTotalMb,
                ramAvailableMb = memAvailMb,
                ramFreeMb = memFreeMb,
                mcuVersion = mcuVersion,
                manufacturer = props["ro.product.manufacturer"],
                model = props["ro.product.model"],
                board = props["ro.product.board"],
                androidVersion = props["ro.build.version.release"],
                vehicleProps = props,
                systemVehicleSettings = sysSettings,
                globalVehicleSettings = glbSettings,
                matchedLogcatLines = logLines,
                detectedProprietaryKeys = discoveredKeys.take(40),
                rawOutputLength = raw.length
            )
        }

        private fun splitSections(raw: String): Map<String, String> {
            val map = linkedMapOf<String, StringBuilder>()
            var current: String? = null
            val markers = setOf(
                MARK_BATTERY, MARK_THERMAL, MARK_MEMINFO,
                MARK_GETPROP, MARK_SYS_SET, MARK_GLB_SET, MARK_LOGCAT, MARK_END
            )
            for (line in raw.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed in markers) {
                    current = if (trimmed == MARK_END) null else trimmed
                    if (current != null && current !in map) {
                        map[current] = StringBuilder()
                    }
                } else if (current != null) {
                    map[current]?.appendLine(line)
                }
            }
            return map.mapValues { it.value.toString() }
        }

        private fun parseBattery(text: String): Triple<Float?, Int?, Float?> {
            var voltV: Float? = null
            var level: Int? = null
            var scale = 100
            var tempC: Float? = null
            for (line in text.lineSequence()) {
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                val key = line.substring(0, idx).trim().lowercase(Locale.US)
                val value = line.substring(idx + 1).trim()
                when (key) {
                    "voltage" -> value.toIntOrNull()?.let { mv ->
                        if (mv > 500) voltV = mv / 1000f
                    }
                    "level" -> level = value.toIntOrNull()
                    "scale" -> scale = value.toIntOrNull()?.takeIf { it > 0 } ?: 100
                    "temperature" -> value.toIntOrNull()?.let { tenth ->
                        tempC = tenth / 10f
                    }
                }
            }
            val pct = level?.let { ((it * 100f) / scale).roundToInt().coerceIn(0, 100) }
            return Triple(voltV, pct, tempC)
        }

        private fun parseThermalZones(text: String): Pair<Float?, Map<String, Float>> {
            val zones = linkedMapOf<String, Float>()
            var maxTemp: Float? = null
            for (line in text.lineSequence()) {
                val parts = line.trim().split('=', limit = 2)
                if (parts.size != 2) continue
                val raw = parts[1].trim().toDoubleOrNull() ?: continue
                val c = when {
                    raw > 1_000.0 -> (raw / 1_000.0).toFloat()
                    raw > 200.0 -> (raw / 10.0).toFloat()
                    else -> raw.toFloat()
                }
                if (c in 5f..125f) {
                    zones[parts[0].trim()] = c
                    if (maxTemp == null || c > maxTemp) maxTemp = c
                }
            }
            return maxTemp to zones
        }

        private fun parseMemInfo(text: String): Triple<Long?, Long?, Long?> {
            var totalMb: Long? = null
            var availMb: Long? = null
            var freeMb: Long? = null
            for (line in text.lineSequence()) {
                val m = MEMINFO_REGEX.find(line.trim()) ?: continue
                val mb = (m.groupValues[2].toLongOrNull() ?: continue) / 1024L
                when (m.groupValues[1].lowercase(Locale.US)) {
                    "memtotal" -> totalMb = mb
                    "memavailable" -> availMb = mb
                    "memfree" -> freeMb = mb
                }
            }
            return Triple(totalMb, availMb, freeMb)
        }

        private fun parseGetProp(text: String): Map<String, String> {
            val map = linkedMapOf<String, String>()
            for (line in text.lineSequence()) {
                val m = GETPROP_REGEX.find(line.trim()) ?: continue
                val k = m.groupValues[1].trim()
                val v = m.groupValues[2].trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
            return map
        }

        private fun parseKeyValueLines(text: String): Map<String, String> {
            val map = linkedMapOf<String, String>()
            for (line in text.lineSequence()) {
                val idx = line.indexOf('=')
                if (idx <= 0) continue
                val k = line.substring(0, idx).trim()
                val v = line.substring(idx + 1).trim()
                if (k.isNotEmpty()) {
                    map[k] = v.take(120)
                }
            }
            return map
        }
    }
}
