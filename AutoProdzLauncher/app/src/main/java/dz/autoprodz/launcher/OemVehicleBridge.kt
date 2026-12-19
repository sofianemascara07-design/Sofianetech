package dz.autoprodz.launcher

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.widget.Toast
import java.lang.reflect.InvocationTargetException
import java.util.Locale

/**
 * Pont Véhicule OEM (Climatisation, Modes de conduite & Télémétrie Directe sans OBD2) :
 * - Tente en priorité les API constructeur présentes sur le firmware (BYD DiLink `android.hardware.bydauto.*`
 *   et Android Automotive `android.car.Car` / `CarPropertyManager`) uniquement via réflexion sûre,
 *   en lecture seule pour la télémétrie, sans dépendance cachée ni crash sur un autre poste.
 * - Si le firmware refuse la permission système (`android.uid.system`) ou ne possède pas l'API,
 *   bascule proprement vers l'application d'origine Climatisation / Véhicule (pour les commandes)
 *   et laisse l'OBD2 / GPS alimenter le tableau de bord (sans jamais afficher de fausses valeurs).
 */
object OemVehicleBridge {

    const val PREF_ENABLED = "oem_bridge_enabled"
    const val PREF_AC_PKG = "oem_ac_pkg"
    const val PREF_MODE_PKG = "oem_mode_pkg"
    const val PREF_MODE_OPEN_ON_TAP = "oem_mode_open_on_tap"
    const val PREF_DIRECT_TELEMETRY = "oem_direct_telemetry"

    data class OemAppEntry(
        val label: String,
        val pkg: String,
        val intent: Intent
    )

    data class DirectVehicleTelemetry(
        val source: String = "",
        val speedKmh: Int? = null,
        val rpm: Int? = null,
        val coolantTempC: Int? = null,
        val fuelLevelPct: Int? = null,
        val evBatteryPct: Int? = null,
        val rangeKm: Int? = null,
        val totalOdometerKm: Int? = null,
        val batteryVoltageV: Float? = null,
        val gear: String? = null,
        val energyMode: String? = null,
        val tpmsLabel: String? = null,
        val bydApiDetected: Boolean = false,
        val carApiDetected: Boolean = false,
        val lastError: String? = null
    ) {
        fun hasAnyLiveValue(): Boolean =
            speedKmh != null || rpm != null || coolantTempC != null ||
                fuelLevelPct != null || evBatteryPct != null || rangeKm != null ||
                totalOdometerKm != null || batteryVoltageV != null || gear != null ||
                tpmsLabel != null
    }

    private val AC_KEYWORDS = listOf(
        "com.byd.ac", "com.byd.aircondition", "com.byd.hvac", "byd.ac",
        "ecarx.hvac", "ecarx.air", "geely.hvac", "geely.ac",
        "aircondition", "climate", "hvac", "climatisation", "aircon", "myair"
    )

    private val MODE_KEYWORDS = listOf(
        "com.byd.carsettings", "com.byd.vehiclesettings", "com.byd.carsetting",
        "com.byd.setting", "com.byd.energy", "com.byd.di",
        "ecarx.carsettings", "geely.carsettings", "chery.carsettings",
        "carsetting", "vehiclesetting", "drivemode", "carinfo", "vehiclecontrol", "carcontrol"
    )

    // Identifiants standard Android Automotive VehiclePropertyIds
    private const val PROP_ENGINE_COOLANT_TEMP = 0x11600301
    private const val PROP_ENGINE_RPM = 0x11600305
    private const val PROP_FUEL_LEVEL = 0x11600307
    private const val PROP_RANGE_REMAINING = 0x11600308
    private const val PROP_EV_BATTERY_LEVEL = 0x11600309
    private const val PROP_PERF_ODOMETER = 0x11600204
    private const val PROP_PERF_VEHICLE_SPEED = 0x11600207
    private const val PROP_CURRENT_GEAR = 0x11400401

    @Volatile
    private var cachedCarManager: Any? = null
    @Volatile
    private var carApiInitAttempted = false

    fun isEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(PREF_ENABLED, true)

    fun isDirectTelemetryEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(PREF_DIRECT_TELEMETRY, true)

    fun isModeOpenOnTap(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(PREF_MODE_OPEN_ON_TAP, false)

    fun isBydApiPresent(): Boolean =
        classExists("android.hardware.bydauto.ac.BYDAutoAcDevice") ||
            classExists("android.hardware.bydauto.speed.BYDAutoSpeedDevice") ||
            classExists("android.hardware.bydauto.statistic.BYDAutoStatisticDevice")

    fun isAndroidCarApiPresent(): Boolean =
        classExists("android.car.Car")

    private fun classExists(name: String): Boolean = try {
        Class.forName(name)
        true
    } catch (_: Throwable) {
        false
    }

    private val BYD_DIAG_PERMISSIONS = listOf(
        "BYDAUTO_SPEED_GET",
        "BYDAUTO_SPEED_COMMON",
        "BYDAUTO_STATISTIC_GET",
        "BYDAUTO_STATISTIC_COMMON",
        "BYDAUTO_GEARBOX_GET",
        "BYDAUTO_GEARBOX_COMMON",
        "BYDAUTO_ENGINE_GET",
        "BYDAUTO_ENGINE_COMMON",
        "BYDAUTO_AC_GET",
        "BYDAUTO_AC_SET",
        "BYDAUTO_AC_COMMON",
        "BYDAUTO_BODYWORK_GET",
        "BYDAUTO_BODYWORK_COMMON",
        "BYDAUTO_ENERGY_GET",
        "BYDAUTO_ENERGY_COMMON",
        "BYDAUTO_TYRE_GET",
        "BYDAUTO_TYRE_COMMON",
        "BYDAUTO_CHARGING_GET",
        "BYDAUTO_CHARGING_COMMON"
    )

    private fun unwrapError(t: Throwable): String {
        val root: Throwable = (t as? InvocationTargetException)?.targetException ?: t.cause ?: t
        val simple = root.javaClass.simpleName
        val msg = root.message?.trim()
        return if (!msg.isNullOrEmpty()) "$simple: $msg" else simple
    }

    private fun getBydDevice(
        context: Context,
        className: String,
        onError: ((String) -> Unit)? = null
    ): Any? = try {
        val cls = Class.forName(className)
        val getInst = cls.getMethod("getInstance", Context::class.java)
        val inst = getInst.invoke(null, context.applicationContext)
        if (inst == null) onError?.invoke("${cls.simpleName}.getInstance() = null")
        inst
    } catch (t: Throwable) {
        onError?.invoke(unwrapError(t))
        null
    }

    private fun invokeBydIntMethod(instance: Any, methodNames: List<String>, args: Array<Any>): Boolean {
        val cls = instance.javaClass
        for (name in methodNames) {
            try {
                for (m in cls.methods) {
                    if (m.name != name || m.parameterTypes.size != args.size) continue
                    val res = m.invoke(instance, *args)
                    return when (res) {
                        is Int -> res == 0
                        is Boolean -> res
                        null -> true
                        else -> false
                    }
                }
            } catch (_: Throwable) {
                // Permission système refusée ou signature différente : on essaie la méthode suivante
            }
        }
        return false
    }

    private fun readBydNumber(
        instance: Any?,
        methodNames: List<String>,
        vararg args: Any,
        onError: ((String) -> Unit)? = null
    ): Number? {
        if (instance == null) return null
        val cls = instance.javaClass
        var lastErr: String? = null
        var foundMethod = false
        for (name in methodNames) {
            try {
                for (m in cls.methods) {
                    if (m.name != name || m.parameterTypes.size != args.size) continue
                    foundMethod = true
                    val res = m.invoke(instance, *args)
                    if (res is Number) return res
                    lastErr = "${name}() -> ${res ?: "null"}"
                }
            } catch (t: Throwable) {
                lastErr = "${name}(): ${unwrapError(t)}"
            }
        }
        if (lastErr != null) {
            onError?.invoke(lastErr)
        } else if (!foundMethod) {
            onError?.invoke("${cls.simpleName}: méthode ${methodNames.first()} absente")
        }
        return null
    }

    /** Lecture directe sécurisée des données véhicule sans boîtier OBD2 (BYD DiLink puis Android Automotive Car API). */
    fun readDirectTelemetry(context: Context): DirectVehicleTelemetry {
        val bydPresent = isBydApiPresent()
        val carPresent = isAndroidCarApiPresent()
        var lastErr: String? = null

        if (bydPresent) {
            try {
                val byd = readBydDirectTelemetry(context, carPresent)
                if (byd.hasAnyLiveValue()) return byd
                lastErr = byd.lastError ?: "API BYD détectée mais lecture restreinte par le firmware"
            } catch (t: Throwable) {
                lastErr = t.cause?.message ?: t.message
            }
        }

        if (carPresent) {
            try {
                val carData = readAndroidCarTelemetry(context, bydPresent)
                if (carData.hasAnyLiveValue()) return carData
                if (lastErr == null) {
                    lastErr = carData.lastError ?: "API Android Car détectée mais lecture restreinte"
                }
            } catch (t: Throwable) {
                if (lastErr == null) lastErr = t.cause?.message ?: t.message
            }
        }

        return DirectVehicleTelemetry(
            bydApiDetected = bydPresent,
            carApiDetected = carPresent,
            lastError = lastErr
        )
    }

    private fun readBydDirectTelemetry(context: Context, carPresent: Boolean): DirectVehicleTelemetry {
        var speedKmh: Int? = null
        var rpm: Int? = null
        var coolantC: Int? = null
        var fuelPct: Int? = null
        var evPct: Int? = null
        var rangeKm: Int? = null
        var totalKm: Int? = null
        var volt12: Float? = null
        var gear: String? = null
        var energyMode: String? = null
        var tpmsLabel: String? = null
        var errMsg: String? = null

        val errors = mutableListOf<String>()
        val recordErr: (String) -> Unit = { msg ->
            if (errors.size < 4 && !errors.contains(msg)) errors.add(msg)
        }

        try {
            val spdDev = getBydDevice(context, "android.hardware.bydauto.speed.BYDAutoSpeedDevice", recordErr)
            val rawSpd = readBydNumber(spdDev, listOf("getCurrentSpeed"), onError = recordErr)?.toDouble()
            if (rawSpd != null && rawSpd in 0.0..320.0) {
                speedKmh = rawSpd.toInt()
            } else if (rawSpd != null) {
                recordErr("speed=$rawSpd")
            }
        } catch (t: Throwable) {
            recordErr(unwrapError(t))
        }

        try {
            val gearDev = getBydDevice(context, "android.hardware.bydauto.gearbox.BYDAutoGearboxDevice", recordErr)
            val rawGear = readBydNumber(gearDev, listOf("getGearboxAutoModeType", "getGearboxCode"), onError = recordErr)?.toInt()
            gear = when (rawGear) {
                1 -> "P"
                2 -> "R"
                3 -> "N"
                4 -> "D"
                else -> null
            }
        } catch (t: Throwable) {
            recordErr(unwrapError(t))
        }

        try {
            val statDev = getBydDevice(context, "android.hardware.bydauto.statistic.BYDAutoStatisticDevice", recordErr)
            val rawFuel = readBydNumber(
                statDev,
                listOf("getFuelPercentage", "getFuelPercentageValue"),
                onError = recordErr
            )?.toInt()
            if (rawFuel != null && rawFuel in 0..100) fuelPct = rawFuel

            val rawElec = readBydNumber(
                statDev,
                listOf("getElecPercentage", "getElecPercentageValue"),
                onError = recordErr
            )?.toDouble()
            if (rawElec != null && rawElec in 0.0..100.0) evPct = rawElec.toInt()

            val rawOdo = readBydNumber(
                statDev,
                listOf("getTotalMileage", "getTotalMileageValue"),
                onError = recordErr
            )?.toInt()
            if (rawOdo != null && rawOdo in 0..999_999) totalKm = rawOdo

            val rawRange = readBydNumber(
                statDev,
                listOf(
                    "getDrivingRangeValue",
                    "getElecDrivingRangeValue",
                    "getElecDrivingRange",
                    "getFuelDrivingRangeValue",
                    "getFuelDrivingRange"
                ),
                onError = recordErr
            )?.toInt()
            if (rawRange != null && rawRange in 1..2000) rangeKm = rawRange
        } catch (t: Throwable) {
            recordErr(unwrapError(t))
        }

        try {
            val engDev = getBydDevice(context, "android.hardware.bydauto.engine.BYDAutoEngineDevice", recordErr)
            val rawRpm = readBydNumber(engDev, listOf("getEngineSpeed"), onError = recordErr)?.toInt()
            if (rawRpm != null && rawRpm in 0..12000) rpm = rawRpm

            val rawClt = readBydNumber(engDev, listOf("getEngineCoolantTemp", "getEngineCoolantTemperature"), onError = recordErr)?.toInt()
            if (rawClt != null && rawClt in -40..160) coolantC = rawClt
        } catch (t: Throwable) {
            recordErr(unwrapError(t))
        }

        try {
            val bodyDev = getBydDevice(context, "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice", recordErr)
            val rawVolt = readBydNumber(
                bodyDev,
                listOf("getBatteryVoltage", "getPowerBatteryVoltage", "getBatteryVoltageValue"),
                onError = recordErr
            )?.toFloat()
            if (rawVolt != null && rawVolt in 6f..18f) {
                volt12 = rawVolt
            } else if (rawVolt != null && rawVolt in 60f..180f) {
                volt12 = rawVolt / 10f
            }
        } catch (t: Throwable) {
            recordErr(unwrapError(t))
        }

        try {
            val energyDev = getBydDevice(context, "android.hardware.bydauto.energy.BYDAutoEnergyDevice")
            val rawMode = readBydNumber(energyDev, listOf("getEnergyMode"))?.toInt()
            energyMode = when (rawMode) {
                1 -> "EV"
                2 -> "HEV"
                else -> null
            }
        } catch (_: Throwable) {}

        try {
            val tyreDev = getBydDevice(context, "android.hardware.bydauto.tyre.BYDAutoTyreDevice")
            val fl = readBydNumber(tyreDev, listOf("getTyrePressureValue"), 1)?.toFloat()
            val fr = readBydNumber(tyreDev, listOf("getTyrePressureValue"), 2)?.toFloat()
            val rl = readBydNumber(tyreDev, listOf("getTyrePressureValue"), 3)?.toFloat()
            val rr = readBydNumber(tyreDev, listOf("getTyrePressureValue"), 4)?.toFloat()
            val list = listOf(fl, fr, rl, rr).map { v ->
                when {
                    v == null || v <= 0f -> null
                    v > 10f && v < 600f -> v / 100f // kPa -> bar
                    v in 0.5f..6.5f -> v
                    else -> null
                }
            }
            if (list.any { it != null }) {
                tpmsLabel = list.joinToString(" · ") { v ->
                    if (v != null) String.format(Locale.US, "%.1f", v) else "—"
                } + " bar"
            }
        } catch (_: Throwable) {}

        errMsg = errors.takeIf { it.isNotEmpty() }?.joinToString(" | ")

        return DirectVehicleTelemetry(
            source = "BYD DiLink Direct",
            speedKmh = speedKmh,
            rpm = rpm,
            coolantTempC = coolantC,
            fuelLevelPct = fuelPct,
            evBatteryPct = evPct,
            rangeKm = rangeKm,
            totalOdometerKm = totalKm,
            batteryVoltageV = volt12,
            gear = gear,
            energyMode = energyMode,
            tpmsLabel = tpmsLabel,
            bydApiDetected = true,
            carApiDetected = carPresent,
            lastError = errMsg
        )
    }

    private fun getCarPropertyManager(context: Context): Any? {
        cachedCarManager?.let { return it }
        if (carApiInitAttempted) return null
        carApiInitAttempted = true
        return try {
            val carCls = Class.forName("android.car.Car")
            val createCar = carCls.getMethod("createCar", Context::class.java)
            val car = createCar.invoke(null, context.applicationContext) ?: return null
            val getMgr = carCls.getMethod("getCarManager", String::class.java)
            val mgr = getMgr.invoke(car, "property")
            cachedCarManager = mgr
            mgr
        } catch (_: Throwable) {
            null
        }
    }

    private fun readCarPropNumber(mgr: Any, propId: Int): Number? {
        return try {
            val getProp = mgr.javaClass.getMethod("getProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val propVal = getProp.invoke(mgr, propId, 0) ?: return null
            val getValue = propVal.javaClass.getMethod("getValue")
            getValue.invoke(propVal) as? Number
        } catch (_: Throwable) {
            null
        }
    }

    private fun readAndroidCarTelemetry(context: Context, bydPresent: Boolean): DirectVehicleTelemetry {
        val mgr = getCarPropertyManager(context)
            ?: return DirectVehicleTelemetry(bydApiDetected = bydPresent, carApiDetected = true, lastError = "CarPropertyManager indisponible")

        val rawSpdMs = readCarPropNumber(mgr, PROP_PERF_VEHICLE_SPEED)?.toFloat()
        val speedKmh = if (rawSpdMs != null && rawSpdMs in 0f..90f) (rawSpdMs * 3.6f).toInt() else null

        val rawRpm = readCarPropNumber(mgr, PROP_ENGINE_RPM)?.toInt()
        val rpm = if (rawRpm != null && rawRpm in 0..12000) rawRpm else null

        val rawClt = readCarPropNumber(mgr, PROP_ENGINE_COOLANT_TEMP)?.toInt()
        val coolantC = if (rawClt != null && rawClt in -40..160) rawClt else null

        val rawFuel = readCarPropNumber(mgr, PROP_FUEL_LEVEL)?.toFloat()
        val fuelPct = if (rawFuel != null && rawFuel in 0f..100f) rawFuel.toInt() else null

        val rawEv = readCarPropNumber(mgr, PROP_EV_BATTERY_LEVEL)?.toFloat()
        val evPct = if (rawEv != null && rawEv in 0f..100f) rawEv.toInt() else null

        val rawOdo = readCarPropNumber(mgr, PROP_PERF_ODOMETER)?.toFloat()
        val totalKm = if (rawOdo != null && rawOdo in 0f..999_999f) rawOdo.toInt() else null

        val rawRange = readCarPropNumber(mgr, PROP_RANGE_REMAINING)?.toFloat()
        val rangeKm = if (rawRange != null && rawRange > 50f) (rawRange / 1000f).toInt() else null

        val rawGear = readCarPropNumber(mgr, PROP_CURRENT_GEAR)?.toInt()
        val gear = when (rawGear) {
            1 -> "N"
            2 -> "R"
            4 -> "P"
            8 -> "D"
            else -> null
        }

        return DirectVehicleTelemetry(
            source = "Android Car API",
            speedKmh = speedKmh,
            rpm = rpm,
            coolantTempC = coolantC,
            fuelLevelPct = fuelPct,
            evBatteryPct = evPct,
            rangeKm = rangeKm,
            totalOdometerKm = totalKm,
            gear = gear,
            bydApiDetected = bydPresent,
            carApiDetected = true
        )
    }

    /** Tente d'appliquer la température (°C) via l'API BYD DiLink si disponible et autorisée. */
    fun trySetTemperature(context: Context, tempC: Int): Boolean {
        val inst = getBydDevice(context, "android.hardware.bydauto.ac.BYDAutoAcDevice") ?: return false
        val areaMain = 1
        if (invokeBydIntMethod(inst, listOf("setTemprature", "setTemperature"), arrayOf(areaMain, tempC, 1, 1))) {
            return true
        }
        if (invokeBydIntMethod(inst, listOf("setTemprature", "setTemperature"), arrayOf(areaMain, tempC))) {
            return true
        }
        return invokeBydIntMethod(inst, listOf("setTemprature", "setTemperature"), arrayOf(tempC))
    }

    /** Lecture optionnelle de la consigne température clim BYD (°C). */
    fun tryReadAcTemperature(context: Context): Int? {
        val inst = getBydDevice(context, "android.hardware.bydauto.ac.BYDAutoAcDevice") ?: return null
        val t = readBydNumber(inst, listOf("getTemprature", "getTemperature"), 1)?.toInt()
            ?: readBydNumber(inst, listOf("getTemprature", "getTemperature"))?.toInt()
        return if (t != null && t in 14..34) t else null
    }

    /** Tente d'appliquer la vitesse de ventilation (1..7) via l'API BYD DiLink si disponible et autorisée. */
    fun trySetFanLevel(context: Context, level: Int): Boolean {
        val inst = getBydDevice(context, "android.hardware.bydauto.ac.BYDAutoAcDevice") ?: return false
        val sourceAuto = 1
        if (invokeBydIntMethod(inst, listOf("setAcWindLevel"), arrayOf(sourceAuto, level))) {
            return true
        }
        return invokeBydIntMethod(inst, listOf("setAcWindLevel"), arrayOf(level))
    }

    /** Tente d'activer/couper la clim (A/C) via l'API BYD DiLink. */
    fun trySetAcPower(context: Context, on: Boolean): Boolean {
        val inst = getBydDevice(context, "android.hardware.bydauto.ac.BYDAutoAcDevice") ?: return false
        val method = if (on) listOf("start", "setAcCompressorMode") else listOf("stop", "setAcCompressorMode")
        if (on && invokeBydIntMethod(inst, listOf("start"), arrayOf(1))) return true
        if (!on && invokeBydIntMethod(inst, listOf("stop"), arrayOf(1))) return true
        return invokeBydIntMethod(inst, method, arrayOf(if (on) 1 else 0))
    }

    /** Tente de basculer le recyclage d'air via l'API BYD DiLink. */
    fun trySetRecirculation(context: Context, recirc: Boolean): Boolean {
        val inst = getBydDevice(context, "android.hardware.bydauto.ac.BYDAutoAcDevice") ?: return false
        val mode = if (recirc) 0 else 1
        if (invokeBydIntMethod(inst, listOf("setAcCycleMode"), arrayOf(1, mode))) return true
        return invokeBydIntMethod(inst, listOf("setAcCycleMode"), arrayOf(mode))
    }

    fun resolveAcApp(prefs: SharedPreferences, apps: List<OemAppEntry>): OemAppEntry? =
        resolveApp(prefs.getString(PREF_AC_PKG, null), AC_KEYWORDS, apps)

    fun resolveModeApp(prefs: SharedPreferences, apps: List<OemAppEntry>): OemAppEntry? =
        resolveApp(prefs.getString(PREF_MODE_PKG, null), MODE_KEYWORDS, apps)

    private fun resolveApp(savedPkg: String?, keywords: List<String>, apps: List<OemAppEntry>): OemAppEntry? {
        if (!savedPkg.isNullOrBlank()) {
            apps.find { it.pkg == savedPkg }?.let { return it }
        }
        for (kw in keywords) {
            apps.find {
                val p = it.pkg.lowercase(Locale.US)
                val l = it.label.lowercase(Locale.US)
                p.contains(kw) || l.contains(kw)
            }?.let { return it }
        }
        return null
    }

    fun openAcApp(context: Context, prefs: SharedPreferences, apps: List<OemAppEntry>, notifyMissing: Boolean = true): Boolean {
        val app = resolveAcApp(prefs, apps)
        return if (app != null) {
            launchSafe(context, app)
        } else {
            if (notifyMissing) {
                Toast.makeText(
                    context,
                    "Aucune app Clim détectée — appui long sur la barre clim pour l'associer",
                    Toast.LENGTH_LONG
                ).show()
            }
            false
        }
    }

    fun openModeApp(context: Context, prefs: SharedPreferences, apps: List<OemAppEntry>, notifyMissing: Boolean = true): Boolean {
        val app = resolveModeApp(prefs, apps)
        return if (app != null) {
            launchSafe(context, app)
        } else {
            if (notifyMissing) {
                Toast.makeText(
                    context,
                    "Aucune app Véhicule/Modes détectée — appui long sur Mode Conduite pour l'associer",
                    Toast.LENGTH_LONG
                ).show()
            }
            false
        }
    }

    private fun launchSafe(context: Context, app: OemAppEntry): Boolean {
        return try {
            app.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(app.intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun showConfigDialog(
        context: Context,
        prefs: SharedPreferences,
        apps: List<OemAppEntry>,
        onChanged: () -> Unit = {}
    ) {
        val enabled = isEnabled(prefs)
        val directEnabled = isDirectTelemetryEnabled(prefs)
        val openModeTap = isModeOpenOnTap(prefs)
        val bydApi = isBydApiPresent()
        val carApi = isAndroidCarApiPresent()
        val acApp = resolveAcApp(prefs, apps)
        val modeApp = resolveModeApp(prefs, apps)

        val apiLine = when {
            bydApi -> "BYD DiLink détecté"
            carApi -> "Android Car API détectée"
            else -> "Mode universel (GPS + Apps OEM)"
        }
        val options = arrayOf(
            "Télémétrie directe sans OBD2 (BYD / Car API) : ${if (directEnabled) "ACTIVÉE ✓" else "DÉSACTIVÉE"}",
            "Diagnostic télémétrie directe (Tester ce poste)",
            "Pont Clim & Modes d'origine : ${if (enabled) "ACTIVÉ ✓" else "DÉSACTIVÉ"}",
            "Clic sur Mode Conduite ouvre l'app Véhicule : ${if (openModeTap) "OUI ✓" else "NON"}",
            "Associer l'app Climatisation (${acApp?.label ?: "Non liée"})",
            "Associer l'app Véhicule / Modes (${modeApp?.label ?: "Non liée"})",
            "Ouvrir l'app Climatisation d'origine",
            "Ouvrir l'app Véhicule / Modes d'origine",
            "Réinitialiser la détection automatique"
        )

        AlertDialog.Builder(context)
            .setTitle("Pont Véhicule · $apiLine")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val next = !directEnabled
                        prefs.edit().putBoolean(PREF_DIRECT_TELEMETRY, next).apply()
                        Toast.makeText(
                            context,
                            if (next) "Télémétrie directe sans OBD2 activée" else "Télémétrie directe désactivée",
                            Toast.LENGTH_SHORT
                        ).show()
                        onChanged()
                    }
                    1 -> showDirectTelemetryDiagnosticDialog(context)
                    2 -> {
                        val next = !enabled
                        prefs.edit().putBoolean(PREF_ENABLED, next).apply()
                        Toast.makeText(
                            context,
                            if (next) "Pont Véhicule activé" else "Pont Véhicule désactivé (affichage local seul)",
                            Toast.LENGTH_SHORT
                        ).show()
                        onChanged()
                    }
                    3 -> {
                        val next = !openModeTap
                        prefs.edit().putBoolean(PREF_MODE_OPEN_ON_TAP, next).apply()
                        Toast.makeText(
                            context,
                            if (next) "Clic sur Mode Conduite → ouvre l'app Véhicule" else "Clic sur Mode Conduite → change le mode local",
                            Toast.LENGTH_SHORT
                        ).show()
                        onChanged()
                    }
                    4 -> pickApp(context, prefs, PREF_AC_PKG, "Choisir l'app Climatisation d'origine", apps, onChanged)
                    5 -> pickApp(context, prefs, PREF_MODE_PKG, "Choisir l'app Véhicule / Modes d'origine", apps, onChanged)
                    6 -> {
                        if (!openAcApp(context, prefs, apps, notifyMissing = false)) {
                            pickApp(context, prefs, PREF_AC_PKG, "Associer l'app Climatisation d'origine", apps, onChanged)
                        }
                    }
                    7 -> {
                        if (!openModeApp(context, prefs, apps, notifyMissing = false)) {
                            pickApp(context, prefs, PREF_MODE_PKG, "Associer l'app Véhicule / Modes d'origine", apps, onChanged)
                        }
                    }
                    8 -> {
                        prefs.edit().remove(PREF_AC_PKG).remove(PREF_MODE_PKG).apply()
                        Toast.makeText(context, "Détection automatique réinitialisée", Toast.LENGTH_SHORT).show()
                        onChanged()
                    }
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    fun showDirectTelemetryDiagnosticDialog(context: Context) {
        val snap = readDirectTelemetry(context)
        val pkg = context.packageName
        val sb = StringBuilder()
        sb.append("Paquet : ").append(pkg).append("\n")
        sb.append("API BYD DiLink : ").append(if (snap.bydApiDetected) "DÉTECTÉE" else "Absente").append("\n")
        sb.append("API Android Car : ").append(if (snap.carApiDetected) "DÉTECTÉE" else "Absente").append("\n")

        if (snap.bydApiDetected) {
            val pm = context.packageManager
            val granted = mutableListOf<String>()
            val denied = mutableListOf<String>()
            for (shortName in BYD_DIAG_PERMISSIONS) {
                val ok = pm.checkPermission("android.permission.$shortName", pkg) == PackageManager.PERMISSION_GRANTED
                if (ok) granted.add(shortName.removePrefix("BYDAUTO_")) else denied.add(shortName.removePrefix("BYDAUTO_"))
            }
            sb.append("Permissions BYD : ${granted.size}/${BYD_DIAG_PERMISSIONS.size} accordées\n")
            if (denied.isNotEmpty()) {
                sb.append("Refusées : ").append(denied.take(8).joinToString(", "))
                if (denied.size > 8) sb.append(" (+${denied.size - 8})")
                sb.append("\n")
            }
            val acTemp = tryReadAcTemperature(context)
            sb.append("Lecture Clim BYD : ").append(if (acTemp != null) "${acTemp}°C" else "Restreinte").append("\n")
        }

        sb.append("\n")
        if (snap.hasAnyLiveValue()) {
            sb.append("Source active : ").append(snap.source).append("\n")
            snap.speedKmh?.let { sb.append("• Vitesse : ").append(it).append(" km/h\n") }
            snap.rpm?.let { sb.append("• RPM : ").append(it).append(" tr/min\n") }
            snap.gear?.let { sb.append("• Rapport : ").append(it).append("\n") }
            snap.fuelLevelPct?.let { sb.append("• Carburant : ").append(it).append(" %\n") }
            snap.evBatteryPct?.let { sb.append("• Batterie HV : ").append(it).append(" %\n") }
            snap.rangeKm?.let { sb.append("• Autonomie : ").append(it).append(" km\n") }
            snap.totalOdometerKm?.let { sb.append("• Odomètre : ").append(it).append(" km\n") }
            snap.coolantTempC?.let { sb.append("• LDR : ").append(it).append(" °C\n") }
            snap.batteryVoltageV?.let { sb.append("• Batterie 12V : ").append(String.format(Locale.US, "%.1f V", it)).append("\n") }
            snap.tpmsLabel?.let { sb.append("• TPMS : ").append(it).append("\n") }
        } else {
            sb.append("Aucune donnée directe lisible sans permission système.\n")
            snap.lastError?.let { sb.append("Détail : ").append(it).append("\n") }
            if (snap.bydApiDetected) {
                sb.append("\nVérif ADB :\nadb shell dumpsys package ").append(pkg).append(" | grep BYDAUTO\n")
            }
            sb.append("\nLe cockpit bascule automatiquement sur le GPS et les capteurs internes du poste (et l'OBD2 reste disponible pour les codes défauts DTC).")
        }
        AlertDialog.Builder(context)
            .setTitle("Diagnostic Lecture Directe (Sans OBD2)")
            .setMessage(sb.toString())
            .setPositiveButton("OK", null)
            .show()
    }

    private fun pickApp(
        context: Context,
        prefs: SharedPreferences,
        prefKey: String,
        title: String,
        apps: List<OemAppEntry>,
        onChanged: () -> Unit
    ) {
        if (apps.isEmpty()) {
            Toast.makeText(context, "Aucune application détectée", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = apps.map { "${it.label} (${it.pkg})" }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(title)
            .setItems(labels) { _, which ->
                val chosen = apps[which]
                prefs.edit().putString(prefKey, chosen.pkg).putBoolean(PREF_ENABLED, true).apply()
                Toast.makeText(context, "${chosen.label} lié au Pont Véhicule", Toast.LENGTH_SHORT).show()
                onChanged()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
