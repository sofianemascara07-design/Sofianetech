package dz.autoprodz.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.lang.reflect.Method
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * État télémétrique natif complet lu directement sur le bus véhicule Android Automotive
 * (android.car.Car / CarPropertyManager via réflexion), avec fallback automatique sur
 * SystemProperties, GPS (LocationManager) et BatteryManager / noyau Linux.
 */
data class TirePressureData(
    val flKpa: Float? = null,
    val frKpa: Float? = null,
    val rlKpa: Float? = null,
    val rrKpa: Float? = null,
    val hasUnderInflation: Boolean = false,
    val hasImbalance: Boolean = false,
    val alertTires: List<String> = emptyList(),
    val imbalanceDiffKpa: Float = 0f
) {
    fun hasAnyValue(): Boolean =
        flKpa != null || frKpa != null || rlKpa != null || rrKpa != null

    fun averageKpa(): Float? {
        val vals = listOfNotNull(flKpa, frKpa, rlKpa, rrKpa)
        return if (vals.isNotEmpty()) vals.average().toFloat() else null
    }

    /** Chaîne compacte en Bar pour `tv_tpms_summary` avec alertes explicites. */
    fun formatBarSummary(): String {
        if (!hasAnyValue()) return "— · — · — · — bar"
        fun fmt(kpa: Float?): String = if (kpa != null) String.format(Locale.US, "%.2f", kpa / 100f) else "—"
        val base = "AV ${fmt(flKpa)}/${fmt(frKpa)} · AR ${fmt(rlKpa)}/${fmt(rrKpa)} bar"
        return when {
            hasUnderInflation && alertTires.isNotEmpty() -> "$base ⚠ BAS (${alertTires.joinToString(",")})"
            hasImbalance -> "$base ⚠ ÉCART ${String.format(Locale.US, "%.0f", imbalanceDiffKpa)} kPa"
            else -> base
        }
    }
}

enum class NativeDataSource(val label: String) {
    VHAL_CAR_API("Car API Native"),
    SYSTEM_PROPS_MCU("MCU / Props"),
    GPS_FALLBACK("GPS / Sys"),
    OBD2_OVERRIDE("OBD2 Prioritaire")
}

data class NativeVehicleTelemetry(
    val source: NativeDataSource = NativeDataSource.GPS_FALLBACK,
    val carApiAvailable: Boolean = false,
    val obdOverrideActive: Boolean = false,
    val speedKmh: Float? = null,
    val speedFromVehicleBus: Boolean = false,
    val rpm: Int? = null,
    val engineRunning: Boolean = false,
    val fuelLevelPct: Float? = null,
    val rangeKm: Float? = null,
    val coolantTempC: Float? = null,
    val oilTempC: Float? = null,
    val odometerKm: Double? = null,
    val batteryVoltageV: Float? = null,
    val batterySource: String = "Aucun",
    val batteryPercent: Int? = null,
    val tires: TirePressureData = TirePressureData(),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val gpsAccuracyM: Float? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun hasVehicleBusData(): Boolean =
        speedFromVehicleBus || rpm != null || fuelLevelPct != null ||
            rangeKm != null || coolantTempC != null || oilTempC != null ||
            odometerKm != null || tires.hasAnyValue()

    fun formatBatteryLabel(): String {
        val v = batteryVoltageV
        return when {
            v != null && batterySource == "SYS" && batteryPercent != null ->
                String.format(Locale.US, "%.1f V · %d%%", v, batteryPercent)
            v != null ->
                String.format(Locale.US, "%.1f V (%s)", v, batterySource)
            batteryPercent != null -> "$batteryPercent%"
            else -> "— V"
        }
    }

    fun formatRangeLabel(): String {
        val fuel = fuelLevelPct
        val range = rangeKm
        return when {
            fuel != null && range != null ->
                String.format(Locale.US, "Carb %.0f%% · %.0f km", fuel, range)
            fuel != null ->
                String.format(Locale.US, "Carburant : %.0f %%", fuel)
            range != null ->
                String.format(Locale.US, "Autonomie : %.0f km", range)
            else -> "Capteurs GPS & Sys"
        }
    }
}

interface VehicleTelemetryListener {
    fun onVehicleTelemetryUpdated(telemetry: NativeVehicleTelemetry)
}

/**
 * Moteur de lecture native sans OBD2 pour autoradios Android 9–13 (Geely/ECARX, BYD, FYT, TS10, etc.).
 * - Utilise uniquement la réflexion Java standard (aucune dépendance AAR `android.car` requise).
 * - Gère proprement SecurityException et NoClassDefFoundError / ClassNotFoundException.
 * - Bascule automatiquement sur GPS + BatteryManager / SystemProperties si l'autoradio bloque Car API.
 * - Laisse la priorité absolue à l'OBD2/ELM327 lorsqu'il est connecté (sans couper l'alimentation
 *   du gestionnaire de trajets/entretien).
 */
class NativeVehicleSensorEngine(
    context: Context,
    private val tankCapacityLiters: Float = 45f,
    private val pollIntervalMs: Long = 1_000L
) {
    companion object {
        // Android Automotive VehiclePropertyIds (standard VHAL)
        const val PERF_VEHICLE_SPEED = 0x11600207     // Float (m/s)
        const val ENGINE_RPM = 0x11600305             // Float (RPM)
        const val FUEL_LEVEL = 0x11600307             // Float (mL ou %)
        const val RANGE_REMAINING = 0x11600308        // Float (mètres ou km)
        const val ENGINE_COOLANT_TEMP = 0x11600301    // Float (°C)
        const val ENGINE_OIL_TEMP = 0x11600304        // Float (°C)
        const val TIRE_PRESSURE = 0x11600309          // Float (kPa, par roue)
        const val PERF_ODOMETER = 0x11600204          // Float (km)
        const val EV_BATTERY_VOLTAGE = 0x1160030B     // Propriété secondaire / OEM selon firme
        const val IGNITION_STATE = 0x11400409         // Int (2=ACC, 4=ON, 5=START)

        // VehicleAreaWheel (bitmask Android VHAL)
        const val WHEEL_LEFT_FRONT = 0x1
        const val WHEEL_RIGHT_FRONT = 0x2
        const val WHEEL_LEFT_REAR = 0x4
        const val WHEEL_RIGHT_REAR = 0x8

        // Seuils d'alerte TPMS
        const val TIRE_UNDER_INFLATION_KPA = 200f
        const val TIRE_IMBALANCE_DELTA_KPA = 15f
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(NativeVehicleTelemetry())
    val state: StateFlow<NativeVehicleTelemetry> = _state.asStateFlow()

    @Volatile
    private var listener: VehicleTelemetryListener? = null

    @Volatile
    private var obdOverrideActive: Boolean = false

    @Volatile
    private var running: Boolean = false

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    // Références réflexion Car API
    private var carInstance: Any? = null
    private var carPropertyManager: Any? = null
    private var getFloatPropertyMethod: Method? = null
    private var getIntPropertyMethod: Method? = null
    private var getPropertyMethod: Method? = null
    private var carPropertyValueGetter: Method? = null
    private var sysPropGetMethod: Method? = null
    private var carApiInitialized = false
    private var carApiBlocked = false

    // Fallback GPS (LocationManager)
    private var locationManager: LocationManager? = null
    @Volatile private var lastGpsSpeedKmh: Float? = null
    @Volatile private var lastGpsLat: Double? = null
    @Volatile private var lastGpsLon: Double? = null
    @Volatile private var lastGpsAccuracyM: Float? = null
    @Volatile private var lastGpsTimeMs: Long = 0L

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastGpsLat = location.latitude
            lastGpsLon = location.longitude
            if (location.hasAccuracy()) lastGpsAccuracyM = location.accuracy
            lastGpsSpeedKmh = if (location.hasSpeed()) {
                (location.speed * 3.6f).coerceIn(0f, 320f)
            } else {
                0f
            }
            lastGpsTimeMs = System.currentTimeMillis()
        }

        @Deprecated("Compatibilité API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {
            lastGpsSpeedKmh = null
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val snapshot = try {
                pollAllSensors()
            } catch (_: Throwable) {
                _state.value.copy(updatedAtMs = System.currentTimeMillis())
            }
            _state.value = snapshot
            val cb = listener
            if (cb != null) {
                mainHandler.post {
                    try {
                        cb.onVehicleTelemetryUpdated(snapshot)
                    } catch (_: Throwable) {}
                }
            }
            if (running) {
                workerHandler?.postDelayed(this, pollIntervalMs)
            }
        }
    }

    fun setListener(l: VehicleTelemetryListener?) {
        this.listener = l
    }

    /**
     * Signale si l'adaptateur OBD2/ELM327 est actuellement connecté.
     * L'UI garde la priorité à l'OBD2 tout en maintenant le fallback GPS/entretien prêt.
     */
    fun setExternalObdOverride(connected: Boolean) {
        obdOverrideActive = connected
    }

    fun start() {
        if (running) return
        running = true
        if (workerThread == null) {
            workerThread = HandlerThread("AutoPro-NativeVehicleSensors").apply { start() }
            workerHandler = Handler(workerThread!!.looper)
        }
        initSystemPropertiesReflection()
        workerHandler?.post {
            initCarApiReflection()
        }
        startGpsUpdates()
        workerHandler?.removeCallbacks(pollRunnable)
        workerHandler?.post(pollRunnable)
    }

    fun stop() {
        running = false
        workerHandler?.removeCallbacks(pollRunnable)
        stopGpsUpdates()
    }

    fun release() {
        stop()
        workerHandler?.post {
            disconnectCarApi()
        }
        try {
            workerThread?.quitSafely()
        } catch (_: Throwable) {}
        workerThread = null
        workerHandler = null
        listener = null
    }

    fun latestSnapshot(): NativeVehicleTelemetry = _state.value

    // --- Initialisation réflexion android.car.Car / CarPropertyManager ---

    private fun initSystemPropertiesReflection() {
        if (sysPropGetMethod != null) return
        try {
            val spClass = Class.forName("android.os.SystemProperties")
            sysPropGetMethod = spClass.getMethod("get", String::class.java, String::class.java)
        } catch (_: Throwable) {
            sysPropGetMethod = null
        }
    }

    private fun initCarApiReflection() {
        if (carApiInitialized || carApiBlocked) return
        try {
            val carClass = Class.forName("android.car.Car")
            val createCarMethod = carClass.getMethod("createCar", Context::class.java)
            val car = createCarMethod.invoke(null, appContext)
            if (car == null) {
                carApiBlocked = true
                return
            }

            // Certains firmwares Android 9 nécessitent connect() s'il n'est pas déjà connecté
            try {
                val isConnected = carClass.getMethod("isConnected").invoke(car) as? Boolean ?: true
                if (!isConnected) {
                    carClass.getMethod("connect").invoke(car)
                }
            } catch (_: Throwable) {
                // Non bloquant sur Android 10+ où createCar(ctx) est synchrone
            }

            val propertyServiceKey = try {
                carClass.getField("PROPERTY_SERVICE").get(null) as? String ?: "property"
            } catch (_: Throwable) {
                "property"
            }

            val mgr = carClass.getMethod("getCarManager", String::class.java).invoke(car, propertyServiceKey)
            if (mgr == null) {
                carApiBlocked = true
                return
            }

            val mgrClass = mgr.javaClass
            getFloatPropertyMethod = try {
                mgrClass.getMethod("getFloatProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            } catch (_: Throwable) {
                null
            }
            getIntPropertyMethod = try {
                mgrClass.getMethod("getIntProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            } catch (_: Throwable) {
                null
            }
            getPropertyMethod = try {
                mgrClass.getMethod("getProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            } catch (_: Throwable) {
                null
            }
            if (getFloatPropertyMethod == null && getPropertyMethod == null) {
                carApiBlocked = true
                return
            }

            carInstance = car
            carPropertyManager = mgr
            carApiInitialized = true
        } catch (_: SecurityException) {
            carApiBlocked = true
            disconnectCarApi()
        } catch (_: NoClassDefFoundError) {
            carApiBlocked = true
            disconnectCarApi()
        } catch (_: ClassNotFoundException) {
            carApiBlocked = true
            disconnectCarApi()
        } catch (_: Throwable) {
            carApiBlocked = true
            disconnectCarApi()
        }
    }

    private fun disconnectCarApi() {
        val car = carInstance
        carInstance = null
        carPropertyManager = null
        getFloatPropertyMethod = null
        getIntPropertyMethod = null
        getPropertyMethod = null
        carPropertyValueGetter = null
        carApiInitialized = false
        if (car != null) {
            try {
                car.javaClass.getMethod("disconnect").invoke(car)
            } catch (_: Throwable) {}
        }
    }

    private fun readFloatProp(propId: Int, areaId: Int = 0): Float? {
        val mgr = carPropertyManager ?: return null
        // 1) Méthode directe getFloatProperty(propId, areaId)
        val direct = getFloatPropertyMethod
        if (direct != null) {
            try {
                val res = direct.invoke(mgr, propId, areaId)
                if (res is Number) {
                    val v = res.toFloat()
                    if (!v.isNaN() && !v.isInfinite()) return v
                }
            } catch (e: java.lang.reflect.InvocationTargetException) {
                if (e.targetException is SecurityException) {
                    return null
                }
            } catch (_: SecurityException) {
                return null
            } catch (_: Throwable) {}
        }
        // 2) Fallback générique getProperty(propId, areaId).getValue()
        val generic = getPropertyMethod ?: return null
        try {
            val cpv = generic.invoke(mgr, propId, areaId) ?: return null
            val getter = carPropertyValueGetter ?: cpv.javaClass.getMethod("getValue").also {
                carPropertyValueGetter = it
            }
            val value = getter.invoke(cpv)
            if (value is Number) {
                val f = value.toFloat()
                if (!f.isNaN() && !f.isInfinite()) return f
            }
        } catch (_: SecurityException) {
            return null
        } catch (_: Throwable) {}
        return null
    }

    private fun readIntProp(propId: Int, areaId: Int = 0): Int? {
        val mgr = carPropertyManager ?: return null
        val m = getIntPropertyMethod ?: return null
        return try {
            val res = m.invoke(mgr, propId, areaId)
            (res as? Number)?.toInt()
        } catch (_: Throwable) {
            null
        }
    }

    private fun readSysProp(vararg keys: String): String? {
        val getter = sysPropGetMethod ?: return null
        for (key in keys) {
            try {
                val v = (getter.invoke(null, key, "") as? String)?.trim()
                if (!v.isNullOrEmpty()) return v
            } catch (_: Throwable) {}
        }
        return null
    }

    private fun readSysPropFloat(vararg keys: String): Float? {
        val raw = readSysProp(*keys) ?: return null
        val cleaned = raw.replace(Regex("[^0-9.,-]"), "").replace(',', '.')
        return cleaned.toFloatOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    // --- Cycle principal de télémétrie (exécuté toutes les 1000 ms) ---

    private fun pollAllSensors(): NativeVehicleTelemetry {
        val now = System.currentTimeMillis()
        val gpsAgeOk = (now - lastGpsTimeMs) in 0L..12_000L
        val gpsSpeed = if (gpsAgeOk) lastGpsSpeedKmh else null

        var speedBus: Float? = null
        var rpmVal: Int? = null
        var fuelPct: Float? = null
        var rangeKm: Float? = null
        var coolantC: Float? = null
        var oilC: Float? = null
        var odometerKm: Double? = null
        var battery12v: Float? = null
        var batterySrc = "Aucun"
        var ignitionOn: Boolean? = null
        var tires = TirePressureData()

        // 1. Lecture bus véhicule natif via android.car.Car (si disponible)
        if (carApiInitialized && !carApiBlocked) {
            readFloatProp(PERF_VEHICLE_SPEED)?.let { raw ->
                // Standard VHAL = m/s ; conversion directe en km/h
                val kmh = (raw * 3.6f).coerceIn(0f, 360f)
                speedBus = kmh
            }
            readFloatProp(ENGINE_RPM)?.let { raw ->
                if (raw in 0f..12_000f) rpmVal = raw.roundToInt()
            }
            readFloatProp(FUEL_LEVEL)?.let { raw ->
                fuelPct = normalizeFuelToPercent(raw)
            }
            readFloatProp(RANGE_REMAINING)?.let { raw ->
                if (raw > 0f) {
                    // Standard VHAL = mètres ; certains constructeurs renvoient déjà des km
                    rangeKm = if (raw > 2_000f) raw / 1_000f else raw
                }
            }
            readFloatProp(ENGINE_COOLANT_TEMP)?.let { raw ->
                if (raw in -40f..180f) coolantC = raw
            }
            readFloatProp(ENGINE_OIL_TEMP)?.let { raw ->
                if (raw in -40f..200f) oilC = raw
            }
            readFloatProp(PERF_ODOMETER)?.let { raw ->
                if (raw > 0f && raw < 2_000_000f) odometerKm = raw.toDouble()
            }
            readIntProp(IGNITION_STATE)?.let { st ->
                ignitionOn = st >= 4 // ON(4) ou START(5)
            }
            readFloatProp(EV_BATTERY_VOLTAGE)?.let { raw ->
                if (raw in 8f..17f) {
                    battery12v = raw
                    batterySrc = "VHAL"
                }
            }

            val fl = normalizeTireToKpa(readFloatProp(TIRE_PRESSURE, WHEEL_LEFT_FRONT))
            val fr = normalizeTireToKpa(readFloatProp(TIRE_PRESSURE, WHEEL_RIGHT_FRONT))
            val rl = normalizeTireToKpa(readFloatProp(TIRE_PRESSURE, WHEEL_LEFT_REAR))
            val rr = normalizeTireToKpa(readFloatProp(TIRE_PRESSURE, WHEEL_RIGHT_REAR))
            tires = buildTireData(fl, fr, rl, rr)
        }

        // 2. Fallback SystemProperties (unités MCU / ECARX / FYT / TS10)
        var usedSysProps = false
        if (speedBus == null) {
            readSysPropFloat("persist.sys.car.speed", "sys.vehicle.speed", "ro.car.speed")?.let {
                if (it in 0f..360f) {
                    speedBus = it
                    usedSysProps = true
                }
            }
        }
        if (rpmVal == null) {
            readSysPropFloat("persist.sys.car.rpm", "sys.vehicle.rpm")?.let {
                if (it in 0f..12_000f) {
                    rpmVal = it.roundToInt()
                    usedSysProps = true
                }
            }
        }
        if (fuelPct == null) {
            readSysPropFloat("persist.sys.car.fuel", "sys.vehicle.fuel_level")?.let {
                fuelPct = normalizeFuelToPercent(it)
                usedSysProps = true
            }
        }
        if (odometerKm == null) {
            readSysPropFloat("persist.sys.car.odometer", "sys.vehicle.odometer", "persist.sys.odo")?.let {
                if (it > 0f && it < 2_000_000f) {
                    odometerKm = it.toDouble()
                    usedSysProps = true
                }
            }
        }
        if (battery12v == null) {
            readSysPropFloat("persist.sys.mcu.voltage", "sys.car.voltage", "ro.car.battery_voltage", "sys.mcu.batt_volt")?.let {
                val v = if (it > 100f) it / 1000f else if (it > 30f) it / 10f else it
                if (v in 8f..17f) {
                    battery12v = v
                    batterySrc = "MCU"
                    usedSysProps = true
                }
            }
        }

        // 3. Fallback tension batterie Android (BatteryManager + sysfs)
        val sysBat = readAndroidBattery()
        if (battery12v == null && sysBat.first != null) {
            battery12v = sysBat.first
            batterySrc = "SYS"
        }

        val resolvedSpeed = speedBus ?: gpsSpeed
        val engineRunning = when {
            rpmVal != null -> rpmVal!! > 200
            ignitionOn != null -> ignitionOn!!
            (speedBus ?: 0f) > 3f -> true
            (battery12v ?: 0f) in 13.3f..15.2f && batterySrc != "SYS" -> true
            else -> false
        }

        val source = when {
            obdOverrideActive -> NativeDataSource.OBD2_OVERRIDE
            carApiInitialized && !carApiBlocked && (
                speedBus != null || rpmVal != null || fuelPct != null ||
                    coolantC != null || oilC != null || tires.hasAnyValue() || odometerKm != null
                ) -> NativeDataSource.VHAL_CAR_API
            usedSysProps -> NativeDataSource.SYSTEM_PROPS_MCU
            else -> NativeDataSource.GPS_FALLBACK
        }

        return NativeVehicleTelemetry(
            source = source,
            carApiAvailable = carApiInitialized && !carApiBlocked,
            obdOverrideActive = obdOverrideActive,
            speedKmh = resolvedSpeed,
            speedFromVehicleBus = speedBus != null,
            rpm = rpmVal,
            engineRunning = engineRunning,
            fuelLevelPct = fuelPct,
            rangeKm = rangeKm,
            coolantTempC = coolantC,
            oilTempC = oilC,
            odometerKm = odometerKm,
            batteryVoltageV = battery12v,
            batterySource = batterySrc,
            batteryPercent = sysBat.second,
            tires = tires,
            latitude = lastGpsLat,
            longitude = lastGpsLon,
            gpsAccuracyM = lastGpsAccuracyM,
            updatedAtMs = now
        )
    }

    private fun normalizeFuelToPercent(raw: Float): Float? {
        if (raw < 0f) return null
        return when {
            raw <= 1.0f -> (raw * 100f).coerceIn(0f, 100f)         // ratio 0..1
            raw <= 100f -> raw.coerceIn(0f, 100f)                  // déjà en %
            raw <= 100_000f -> {
                // Standard VHAL = millilitres (ex. 32000 mL sur réservoir 45 L)
                val liters = raw / 1000f
                ((liters / tankCapacityLiters.coerceAtLeast(15f)) * 100f).coerceIn(0f, 100f)
            }
            else -> null
        }
    }

    private fun normalizeTireToKpa(raw: Float?): Float? {
        if (raw == null || raw <= 0f) return null
        return when {
            raw in 0.5f..8f -> raw * 100f       // reçu en Bar → kPa
            raw in 12f..80f -> raw * 6.89476f   // reçu en PSI → kPa
            raw in 80f..600f -> raw             // déjà en kPa
            else -> null
        }
    }

    private fun buildTireData(fl: Float?, fr: Float?, rl: Float?, rr: Float?): TirePressureData {
        val entries = listOfNotNull(
            fl?.let { "AVG" to it },
            fr?.let { "AVD" to it },
            rl?.let { "ARG" to it },
            rr?.let { "ARD" to it }
        )
        if (entries.isEmpty()) return TirePressureData()

        val avg = entries.map { it.second }.average().toFloat()
        val lowList = entries.filter { it.second < TIRE_UNDER_INFLATION_KPA }.map { it.first }
        var maxDiff = 0f
        val imbalanced = mutableListOf<String>()
        for ((name, kpa) in entries) {
            val diff = abs(kpa - avg)
            if (diff > maxDiff) maxDiff = diff
            if (entries.size >= 2 && diff > TIRE_IMBALANCE_DELTA_KPA) {
                imbalanced.add(name)
            }
        }
        val alerts = (lowList + imbalanced).distinct()
        return TirePressureData(
            flKpa = fl,
            frKpa = fr,
            rlKpa = rl,
            rrKpa = rr,
            hasUnderInflation = lowList.isNotEmpty(),
            hasImbalance = imbalanced.isNotEmpty(),
            alertTires = alerts,
            imbalanceDiffKpa = maxDiff
        )
    }

    private fun readAndroidBattery(): Pair<Float?, Int?> {
        var voltageV: Float? = null
        var pct: Int? = null
        try {
            val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (cap != null && cap in 0..100) pct = cap
        } catch (_: Throwable) {}
        try {
            val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val mv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
            if (mv > 0) voltageV = mv / 1000f
            if (pct == null && intent != null) {
                val lvl = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (lvl >= 0 && scale > 0) pct = ((lvl * 100f) / scale).roundToInt().coerceIn(0, 100)
            }
        } catch (_: Throwable) {}
        // Fallback noyau Linux si BatteryManager renvoie null sur un autoradio fixe
        if (voltageV == null) {
            val paths = arrayOf(
                "/sys/class/power_supply/battery/voltage_now",
                "/sys/class/power_supply/bms/voltage_now"
            )
            for (p in paths) {
                try {
                    val f = File(p)
                    if (f.canRead()) {
                        val raw = f.readText().trim().toLongOrNull() ?: continue
                        val v = if (raw > 100_000L) raw / 1_000_000f else if (raw > 100L) raw / 1_000f else raw.toFloat()
                        if (v in 2.5f..17f) {
                            voltageV = v
                            break
                        }
                    }
                } catch (_: Throwable) {}
            }
        }
        return voltageV to pct
    }

    @SuppressLint("MissingPermission")
    private fun startGpsUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        mainHandler.post {
            try {
                val lm = locationManager ?: (appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)
                locationManager = lm
                if (lm == null) return@post
                if (hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 1f, gpsListener, Looper.getMainLooper())
                    lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { loc ->
                        lastGpsLat = loc.latitude
                        lastGpsLon = loc.longitude
                        if (loc.hasAccuracy()) lastGpsAccuracyM = loc.accuracy
                        lastGpsTimeMs = loc.time
                    }
                }
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5_000L, 10f, gpsListener, Looper.getMainLooper())
                    if (lastGpsLat == null) {
                        lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let { loc ->
                            lastGpsLat = loc.latitude
                            lastGpsLon = loc.longitude
                        }
                    }
                }
            } catch (_: SecurityException) {
            } catch (_: Throwable) {}
        }
    }

    private fun stopGpsUpdates() {
        mainHandler.post {
            try {
                locationManager?.removeUpdates(gpsListener)
            } catch (_: Throwable) {}
        }
    }
}
