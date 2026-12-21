package dz.autoprodz.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Source active de télémétrie cockpit :
 * - OBD2_FULL          : adaptateur ELM327/OBD2 réel connecté
 * - SIMULATOR          : mode démo / simulateur ELM327 activé manuellement
 * - AUTONOMOUS_GPS_SYS : mode autonome "Santé Minimale" (GPS + capteurs système, sans OBD2 ni ADB)
 */
enum class TelemetrySource {
    OBD2_FULL,
    AUTONOMOUS_GPS_SYS,
    SIMULATOR
}

/**
 * État immuable exposé via StateFlow pour alimenter le tableau de bord AutoProdz Launcher Pro.
 *
 * Branchement recommandé sur les vues existantes de `activity_main.xml` / `MainActivity.kt` :
 * - `tv_speed_value`      → `state.speedKmh?.toString() ?: "0"` (et `homeSpeedDial.speedKmh = state.speedKmh`)
 * - `tv_trip_km`          → `String.format(Locale.US, "%.2f km", state.tripDistanceKm)`
 * - `tv_battery_value`    → `state.formattedVoltage()` (ex. "13.8 V" ou "3.9 V (Sys)")
 * - `tv_sys_sensors_line` → `state.formattedSensorsLine()` (ex. "CPU 48°C · MCU v2.1 · GPS OK")
 * - `tv_ram_value`        → `state.formattedRam()` (ex. "1.8 Go")
 */
data class AutonomousTelemetryState(
    val source: TelemetrySource = TelemetrySource.AUTONOMOUS_GPS_SYS,
    val speedKmh: Int? = null,
    val rawSpeedKmh: Float? = null,
    val tripDistanceKm: Float = 0f,
    val gpsActive: Boolean = false,
    val gpsPermissionGranted: Boolean = false,
    val voltageVolts: Float? = null,
    val voltageSource: String = "Aucun",
    val batteryPercent: Int? = null,
    val cpuTempC: Float? = null,
    val ramFreeMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val mcuVersion: String? = null,
    val vehicleProps: Map<String, String> = emptyMap(),
    val lastMcuAction: String? = null,
    val lastMcuExtras: Map<String, String> = emptyMap(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    /** Tension lisible pour `tv_battery_value`. */
    fun formattedVoltage(): String {
        val v = voltageVolts ?: return batteryPercent?.let { "$it%" } ?: "— V"
        val pctSuffix = batteryPercent?.let { " · $it%" } ?: ""
        return String.format(Locale.US, "%.1f V%s", v, pctSuffix)
    }

    /** Ligne synthèse santé système pour `tv_sys_sensors_line`. */
    fun formattedSensorsLine(): String {
        val parts = mutableListOf<String>()
        cpuTempC?.let { parts.add(String.format(Locale.US, "CPU %.0f°C", it)) }
        mcuVersion?.takeIf { it.isNotBlank() }?.let { parts.add("MCU ${it.take(14)}") }
        parts.add(if (gpsActive) "GPS OK" else if (gpsPermissionGranted) "GPS prêt" else "GPS off")
        return parts.joinToString(" · ")
    }

    /** RAM libre lisible pour `tv_ram_value`. */
    fun formattedRam(): String {
        if (ramFreeMb <= 0L) return "— Mo"
        return if (ramFreeMb >= 1024L) {
            String.format(Locale.US, "%.1f Go", ramFreeMb / 1024f)
        } else {
            "$ramFreeMb Mo"
        }
    }
}

/**
 * Gestionnaire autonome "Santé Minimale (Sans OBD2)" pour AutoProdz Launcher Pro :
 * - Collecte en temps réel vitesse & trajet GPS (lissage exponentiel EMA)
 * - Lit la tension via BatteryManager puis fallback noyau Linux `/sys/class/power_supply/...`
 * - Scanne la température CPU (`thermal_zone0`..`thermal_zone5`) avec normalisation auto
 * - Lit la RAM libre/totale via ActivityManager.MemoryInfo
 * - Lit les propriétés MCU/véhicule via `getprop` (lecture seule, sans root ni ADB)
 * - Écoute un BroadcastReceiver MCU/CAN-Bus configurable pour les postes chinois
 * - Bascule automatiquement vers `AUTONOMOUS_GPS_SYS` dès que l'OBD2 et le simulateur sont inactifs
 */
class AutonomousVehicleTelemetry(
    context: Context,
    private val mcuBroadcastActions: List<String> = DEFAULT_MCU_ACTIONS,
    private val pollIntervalMs: Long = 2_500L,
    private val externalScope: CoroutineScope? = null
) {

    private val appContext = context.applicationContext
    private val ownsScope = externalScope == null
    private val scope: CoroutineScope = externalScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(AutonomousTelemetryState())
    val state: StateFlow<AutonomousTelemetryState> = _state.asStateFlow()

    @Volatile
    private var obdConnected: Boolean = false

    @Volatile
    private var simulatorEnabled: Boolean = false

    @Volatile
    private var isStarted: Boolean = false

    private var pollJob: Job? = null
    private var locationManager: LocationManager? = null
    private var lastLocation: Location? = null
    private var smoothedSpeedKmh: Float = 0f
    private var tripMeters: Double = 0.0
    private var propsLoadedOnce: Boolean = false
    private var mcuReceiverRegistered: Boolean = false

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        @Deprecated("Compatibilité Android API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
            // Ignoré volontairement pour éviter les crashes sur firmwares modifiés
        }

        override fun onProviderEnabled(provider: String) {
            _state.update { it.copy(gpsActive = true, updatedAtMs = System.currentTimeMillis()) }
        }

        override fun onProviderDisabled(provider: String) {
            _state.update { it.copy(gpsActive = false, speedKmh = null, updatedAtMs = System.currentTimeMillis()) }
        }
    }

    private val mcuReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            try {
                val action = intent.action ?: return
                val extrasMap = mutableMapOf<String, String>()
                intent.extras?.let { bundle ->
                    for (key in bundle.keySet()) {
                        @Suppress("DEPRECATION")
                        val raw = bundle.get(key)
                        if (raw != null) {
                            extrasMap[key] = raw.toString().take(80)
                        }
                    }
                }
                _state.update {
                    it.copy(
                        lastMcuAction = action,
                        lastMcuExtras = extrasMap,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
            } catch (_: Throwable) {
                // Protection anti-crash si l'intent propriétaire contient des Parcelables inconnus
            }
        }
    }

    /** Démarre la collecte autonome (GPS + système + propriétés MCU + receiver). */
    fun start() {
        if (isStarted) return
        isStarted = true
        refreshSourceState()
        registerMcuReceiverSafely()
        startGpsSafely()

        pollJob = scope.launch {
            while (isActive) {
                try {
                    sampleSystemMetrics()
                } catch (_: Throwable) {
                    // Ne jamais faire planter l'UI autoradio
                }
                delay(pollIntervalMs)
            }
        }
    }

    /** Arrête proprement les capteurs, le receiver et la boucle de lecture (réutilisable au prochain onResume). */
    fun stop() {
        if (!isStarted) return
        isStarted = false
        pollJob?.cancel()
        pollJob = null
        stopGpsSafely()
        unregisterMcuReceiverSafely()
    }

    /** Libère définitivement les coroutines internes (à appeler dans onDestroy). */
    fun release() {
        stop()
        if (ownsScope) {
            scope.cancel()
        }
    }

    /** Remet à zéro la distance cumulée du trajet GPS. */
    fun resetTrip() {
        tripMeters = 0.0
        lastLocation = null
        _state.update { it.copy(tripDistanceKm = 0f, updatedAtMs = System.currentTimeMillis()) }
    }

    /**
     * À appeler dès que le statut de connexion ELM327/OBD2 ou du simulateur change.
     * Bascule automatiquement vers `AUTONOMOUS_GPS_SYS` quand aucun des deux n'est actif.
     */
    fun updateExternalSources(isObdConnected: Boolean, isSimulatorEnabled: Boolean) {
        obdConnected = isObdConnected
        simulatorEnabled = isSimulatorEnabled
        refreshSourceState()
    }

    /** À rappeler après acceptation de la permission `ACCESS_FINE_LOCATION`. */
    fun onLocationPermissionGranted() {
        if (isStarted) {
            startGpsSafely()
        }
    }

    /** Permet de calculer la source active (fallback automatique sans OBD2 ni simulateur). */
    private fun refreshSourceState() {
        val activeSource = when {
            obdConnected -> TelemetrySource.OBD2_FULL
            simulatorEnabled -> TelemetrySource.SIMULATOR
            else -> TelemetrySource.AUTONOMOUS_GPS_SYS
        }
        _state.update { it.copy(source = activeSource, updatedAtMs = System.currentTimeMillis()) }
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    private fun startGpsSafely() {
        val granted = hasLocationPermission()
        _state.update { it.copy(gpsPermissionGranted = granted) }
        if (!granted) return

        try {
            val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            locationManager = lm
            val providerEnabled = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
            _state.update { it.copy(gpsActive = providerEnabled) }

            if (providerEnabled) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1_000L,
                    1f,
                    gpsListener,
                    Looper.getMainLooper()
                )
            }
        } catch (_: SecurityException) {
            _state.update { it.copy(gpsPermissionGranted = false, gpsActive = false) }
        } catch (_: Throwable) {
            _state.update { it.copy(gpsActive = false) }
        }
    }

    private fun stopGpsSafely() {
        try {
            locationManager?.removeUpdates(gpsListener)
        } catch (_: Throwable) {
            // Ignoré
        } finally {
            locationManager = null
        }
    }

    private fun handleLocation(location: Location) {
        // Ignore les positions trop imprécises (> 35 m) pour éviter les sauts à l'arrêt
        val accuracyOk = !location.hasAccuracy() || location.accuracy <= 35f

        val rawKmh = if (location.hasSpeed()) {
            (location.speed * 3.6f).coerceIn(0f, 320f)
        } else {
            val prev = lastLocation
            if (prev != null && accuracyOk) {
                val dtSec = (location.time - prev.time) / 1000f
                val dist = prev.distanceTo(location)
                if (dtSec in 0.4f..10f && dist in 0f..500f) {
                    (dist / dtSec * 3.6f).coerceIn(0f, 320f)
                } else 0f
            } else 0f
        }

        // Lissage EMA (évite le tremblement GPS à basse vitesse)
        val clamped = if (rawKmh < 1.8f) 0f else rawKmh
        smoothedSpeedKmh = if (clamped == 0f) {
            0f
        } else if (smoothedSpeedKmh == 0f) {
            clamped
        } else {
            smoothedSpeedKmh * 0.65f + clamped * 0.35f
        }

        // Accumulation distance trajet (filtre anti-dérive GPS)
        val prevLoc = lastLocation
        if (prevLoc != null && accuracyOk) {
            val stepMeters = prevLoc.distanceTo(location).toDouble()
            if (stepMeters in 2.5..500.0) {
                tripMeters += stepMeters
            }
        }
        if (accuracyOk) {
            lastLocation = location
        }

        _state.update {
            it.copy(
                gpsActive = true,
                rawSpeedKmh = clamped,
                speedKmh = smoothedSpeedKmh.roundToInt(),
                tripDistanceKm = (tripMeters / 1000.0).toFloat(),
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    private suspend fun sampleSystemMetrics() = withContext(Dispatchers.IO) {
        val (voltage, vSrc, pct) = readBatteryVoltage()
        val cpuTemp = readCpuTemperatureCelsius()
        val (freeMb, totalMb) = readRamMemoryMb()

        val loadedProps: Map<String, String>
        val mcuVer: String?
        if (!propsLoadedOnce) {
            propsLoadedOnce = true
            loadedProps = readVehicleSystemProperties()
            mcuVer = MCU_PROP_KEYS.firstNotNullOfOrNull { loadedProps[it]?.takeIf(String::isNotBlank) }
        } else {
            loadedProps = _state.value.vehicleProps
            mcuVer = _state.value.mcuVersion
        }

        _state.update {
            it.copy(
                voltageVolts = voltage,
                voltageSource = vSrc,
                batteryPercent = pct,
                cpuTempC = cpuTemp,
                ramFreeMb = freeMb,
                ramTotalMb = totalMb,
                mcuVersion = mcuVer,
                vehicleProps = loadedProps,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    /**
     * Tension système :
     * 1. `BatteryManager` (`EXTRA_VOLTAGE` en mV)
     * 2. Fallback fichiers noyau `/sys/class/power_supply/battery/voltage_now` (souvent µV ou mV)
     */
    private fun readBatteryVoltage(): Triple<Float?, String, Int?> {
        var pct: Int? = null
        try {
            val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) pct = ((level * 100f) / scale).roundToInt()

                val mv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
                if (mv > 500) {
                    return Triple(mv / 1000f, "BatteryManager", pct)
                }
            }
        } catch (_: Throwable) {
            // Repli sur sysfs
        }

        for (path in VOLTAGE_SYSFS_PATHS) {
            val raw = readSysfsNumber(path) ?: continue
            val volts = when {
                raw > 1_000_000.0 -> (raw / 1_000_000.0).toFloat() // µV -> V
                raw > 500.0 -> (raw / 1_000.0).toFloat()           // mV -> V
                raw in 2.5..20.0 -> raw.toFloat()                  // déjà en V
                else -> continue
            }
            if (volts in 2.5f..20.0f) {
                return Triple(volts, path.substringAfterLast('/'), pct)
            }
        }

        return Triple(null, "Indisponible", pct)
    }

    /** Température CPU : scanne `/sys/class/thermal/thermal_zone0/temp` à `thermal_zone5/temp`. */
    private fun readCpuTemperatureCelsius(): Float? {
        var bestTemp: Float? = null
        for (i in 0..5) {
            val path = "/sys/class/thermal/thermal_zone$i/temp"
            val raw = readSysfsNumber(path) ?: continue
            val celsius = when {
                raw > 1_000.0 -> (raw / 1_000.0).toFloat() // millidegrés -> °C
                raw > 200.0 -> (raw / 10.0).toFloat()      // dixièmes -> °C
                else -> raw.toFloat()
            }
            if (celsius in 5f..125f) {
                if (bestTemp == null || celsius > bestTemp) {
                    bestTemp = celsius
                }
            }
        }
        return bestTemp
    }

    private fun readSysfsNumber(path: String): Double? = try {
        val file = File(path)
        if (!file.exists() || !file.canRead()) null
        else file.readText().trim().toDoubleOrNull()
    } catch (_: Throwable) {
        null
    }

    /** Mémoire RAM libre / totale (Mo) via ActivityManager.MemoryInfo. */
    private fun readRamMemoryMb(): Pair<Long, Long> = try {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null) {
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val freeMb = (mi.availMem / (1024L * 1024L)).coerceAtLeast(0L)
            val totalMb = (mi.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
            freeMb to totalMb
        } else {
            0L to 0L
        }
    } catch (_: Throwable) {
        0L to 0L
    }

    /** Lecture sécurisée des propriétés système MCU / matériel via `getprop` (sans shell ni root). */
    private fun readVehicleSystemProperties(): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (key in VEHICLE_PROP_KEYS) {
            val value = execGetProp(key)
            if (!value.isNullOrBlank()) {
                result[key] = value
            }
        }
        return result
    }

    private fun execGetProp(key: String): String? = try {
        val proc = ProcessBuilder("/system/bin/getprop", key)
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().use { it.readText().trim() }
        proc.waitFor()
        out.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    private fun registerMcuReceiverSafely() {
        if (mcuReceiverRegistered || mcuBroadcastActions.isEmpty()) return
        try {
            val filter = IntentFilter().apply {
                mcuBroadcastActions.forEach { addAction(it) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(mcuReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appContext.registerReceiver(mcuReceiver, filter)
            }
            mcuReceiverRegistered = true
        } catch (_: Throwable) {
            mcuReceiverRegistered = false
        }
    }

    private fun unregisterMcuReceiverSafely() {
        if (!mcuReceiverRegistered) return
        try {
            appContext.unregisterReceiver(mcuReceiver)
        } catch (_: Throwable) {
            // Ignoré
        } finally {
            mcuReceiverRegistered = false
        }
    }

    companion object {
        private val VOLTAGE_SYSFS_PATHS = listOf(
            "/sys/class/power_supply/battery/voltage_now",
            "/sys/class/power_supply/bms/voltage_now",
            "/sys/class/power_supply/usb/voltage_now"
        )

        private val MCU_PROP_KEYS = listOf(
            "ro.mcu.version",
            "persist.sys.mcu.version",
            "ro.product.mcu",
            "ro.build.mcu.version",
            "sys.mcu.version",
            "persist.vendor.mcu.version"
        )

        private val VEHICLE_PROP_KEYS = MCU_PROP_KEYS + listOf(
            "ro.product.manufacturer",
            "ro.product.model",
            "ro.product.board",
            "ro.build.version.release",
            "persist.sys.car.type",
            "persist.sys.canbus.type",
            "ro.byd.dilink.version"
        )

        /** Actions Broadcast MCU/CAN-Bus fréquentes sur autoradios Android (modifiable à l'init). */
        val DEFAULT_MCU_ACTIONS = listOf(
            "com.microntek.mcu.intent",
            "com.syu.ms.intent",
            "com.ts.can.intent",
            "com.fyt.car.intent",
            "com.byd.action.VEHICLE_STATUS"
        )
    }
}

/*
 * ============================================================================
 * EXEMPLE D'INTÉGRATION DANS `MainActivity.kt` (AutoProdz Launcher Pro)
 * ============================================================================
 *
 * private lateinit var autoTelemetry: AutonomousVehicleTelemetry
 *
 * // Dans onCreate() :
 * autoTelemetry = AutonomousVehicleTelemetry(this)
 * lifecycleScope.launch { // ou CoroutineScope(Dispatchers.Main.immediate)
 *     autoTelemetry.state.collect { st ->
 *         // Si l'OBD2 n'est pas connecté (mode autonome), on alimente les vues existantes :
 *         if (st.source == TelemetrySource.AUTONOMOUS_GPS_SYS) {
 *             tvSpeedValue.text = st.speedKmh?.toString() ?: "0"         // tv_speed_value
 *             homeSpeedDial.speedKmh = st.speedKmh
 *             tvTripKm.text = String.format(Locale.US, "%.2f km", st.tripDistanceKm) // tv_trip_km
 *             tvBatteryValue.text = st.formattedVoltage()                // tv_battery_value
 *             tvSysSensorsLine.text = st.formattedSensorsLine()          // tv_sys_sensors_line
 *             tvRamValue.text = st.formattedRam()                        // tv_ram_value
 *         }
 *     }
 * }
 *
 * // Dans onResume() : autoTelemetry.start()
 * // Dans onPause()  : autoTelemetry.stop()
 * // Dans applyObdTelemetry(t) :
 * //     autoTelemetry.updateExternalSources(isObdConnected = t.connected, isSimulatorEnabled = simActive)
 */
