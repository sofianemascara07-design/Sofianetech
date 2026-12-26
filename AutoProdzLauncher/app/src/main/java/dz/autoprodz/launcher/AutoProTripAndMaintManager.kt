package dz.autoprodz.launcher

import android.content.Context
import android.location.Location
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Enregistrement d'un trajet terminé sauvegardé dans `autopro_trips.json`.
 */
data class TripRecord(
    val id: Long,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val distanceKm: Double,
    val maxSpeedKmh: Float,
    val avgSpeedKmh: Float,
    val durationSec: Long
)

/**
 * Enregistrement d'un ravitaillement carburant sauvegardé dans `autopro_fuel.json`.
 */
data class FuelRefuelRecord(
    val id: Long,
    val timestampMs: Long,
    val odometerKm: Double,
    val prevFuelPct: Float,
    val newFuelPct: Float,
    val estimatedLitersAdded: Float,
    val distanceSinceLastKm: Double,
    val avgConsumptionL100: Float?
)

/**
 * Échéance d'entretien prédictif sauvegardée dans `autopro_maint.json`.
 */
data class MaintenanceItem(
    val id: String,
    val label: String,
    val intervalKm: Double,
    val lastDoneOdoKm: Double,
    val intervalDays: Int = 0,
    val lastDoneTimeMs: Long = 0L
) {
    fun remainingKm(currentOdoKm: Double): Double? {
        if (intervalKm <= 0.0) return null
        return (lastDoneOdoKm + intervalKm) - currentOdoKm
    }

    fun remainingDays(nowMs: Long = System.currentTimeMillis()): Long? {
        if (intervalDays <= 0 || lastDoneTimeMs <= 0L) return null
        val dueMs = lastDoneTimeMs + TimeUnit.DAYS.toMillis(intervalDays.toLong())
        return TimeUnit.MILLISECONDS.toDays(dueMs - nowMs)
    }
}

data class MaintenanceAlertStatus(
    val item: MaintenanceItem,
    val remainingKm: Double?,
    val remainingDays: Long?,
    val isUrgent: Boolean,
    val displayText: String
)

data class TripAndMaintSnapshot(
    val tripActive: Boolean,
    val currentTripKm: Double,
    val currentTripDurationSec: Long,
    val currentTripMaxKmh: Float,
    val currentTripAvgKmh: Float,
    val totalAccumulatedKm: Double,
    val lastAvgConsumptionL100: Float?,
    val nextMaintenance: MaintenanceAlertStatus?,
    val recentRefuelDetected: FuelRefuelRecord? = null,
    val tripCount: Int = 0
)

/**
 * Gestionnaire local atomique des trajets, ravitaillements carburant et carnet d'entretien prédictif.
 * Stockage 100% hors-ligne dans `context.filesDir` :
 *  - `autopro_trips.json`
 *  - `autopro_maint.json`
 *  - `autopro_fuel.json`
 */
class AutoProTripAndMaintManager(
    context: Context,
    private val tankCapacityLiters: Float = 45f
) {
    companion object {
        private const val FILE_TRIPS = "autopro_trips.json"
        private const val FILE_MAINT = "autopro_maint.json"
        private const val FILE_FUEL = "autopro_fuel.json"

        private const val STOP_TIMEOUT_MS = 3L * 60L * 1000L // 3 minutes d'arrêt → fin de trajet
        private const val TRIP_START_SPEED_KMH = 3.0f
        private const val REFUEL_MIN_DELTA_PCT = 8.0f
        private const val MAINT_WARNING_KM = 500.0
        private const val MAINT_WARNING_DAYS = 15L
        private const val MAX_TRIPS_KEPT = 200
        private const val MAX_FUEL_LOGS_KEPT = 100
    }

    private val appContext = context.applicationContext
    private val lock = Any()

    // État trajets
    private val tripHistory = mutableListOf<TripRecord>()
    private var totalAccumulatedKm: Double = 0.0
    private var lastKnownOdoKm: Double? = null

    private var tripActive = false
    private var activeTripStartMs = 0L
    private var activeTripDistanceKm = 0.0
    private var activeTripMaxSpeed = 0f
    private var activeTripSpeedSum = 0.0
    private var activeTripSpeedSamples = 0L
    private var lastMovingMs = 0L
    private var lastSampleOdoKm: Double? = null
    private var lastLat: Double? = null
    private var lastLon: Double? = null

    // État carburant
    private val fuelHistory = mutableListOf<FuelRefuelRecord>()
    private var lastStableStoppedFuelPct: Float? = null
    private var lastFuelPct: Float? = null
    private var lastAvgConsumptionL100: Float? = null
    private var pendingNewRefuel: FuelRefuelRecord? = null

    // Carnet d'entretien prédictif
    private val maintenanceItems = mutableListOf<MaintenanceItem>()

    init {
        synchronized(lock) {
            loadTripsLocked()
            loadFuelLocked()
            loadMaintenanceLocked()
        }
    }

    /**
     * Reçoit un échantillon télémétrique (depuis OBD2/ELM327 en priorité ou NativeVehicleSensorEngine).
     */
    fun onTelemetrySample(
        speedKmh: Float?,
        engineRunning: Boolean,
        odometerKm: Double?,
        fuelLevelPct: Float?,
        lat: Double?,
        lon: Double?,
        nowMs: Long = System.currentTimeMillis()
    ): TripAndMaintSnapshot {
        synchronized(lock) {
            val speed = (speedKmh ?: 0f).coerceIn(0f, 360f)
            val movingOrOn = speed > TRIP_START_SPEED_KMH || engineRunning

            // 1. Calcul incrément distance (priorité odomètre véhicule, sinon GPS)
            var deltaKm = 0.0
            if (odometerKm != null && odometerKm > 0.0) {
                val prevOdo = lastSampleOdoKm
                if (prevOdo != null && odometerKm >= prevOdo) {
                    val d = odometerKm - prevOdo
                    if (d in 0.002..5.0) deltaKm = d
                }
                lastSampleOdoKm = odometerKm
                if (odometerKm > (lastKnownOdoKm ?: 0.0)) {
                    lastKnownOdoKm = odometerKm
                }
            }
            if (lat != null && lon != null && (absLatLonValid(lat, lon))) {
                val pLat = lastLat
                val pLon = lastLon
                if (deltaKm == 0.0 && pLat != null && pLon != null) {
                    val out = FloatArray(1)
                    Location.distanceBetween(pLat, pLon, lat, lon, out)
                    val meters = out[0].toDouble()
                    if (meters in 3.0..500.0 && speed > 1.5f) {
                        deltaKm = meters / 1000.0
                    }
                }
                lastLat = lat
                lastLon = lon
            }

            // 2. Machine à états de détection automatique de trajet
            if (movingOrOn) {
                if (!tripActive) {
                    tripActive = true
                    activeTripStartMs = nowMs
                    activeTripDistanceKm = 0.0
                    activeTripMaxSpeed = 0f
                    activeTripSpeedSum = 0.0
                    activeTripSpeedSamples = 0L
                }
                lastMovingMs = nowMs
                if (deltaKm > 0.0) {
                    activeTripDistanceKm += deltaKm
                    totalAccumulatedKm += deltaKm
                }
                if (speed > activeTripMaxSpeed) activeTripMaxSpeed = speed
                if (speed > 0.5f) {
                    activeTripSpeedSum += speed.toDouble()
                    activeTripSpeedSamples += 1L
                }
            } else if (tripActive) {
                // Accumule les derniers mètres d'inertie puis ferme après 3 minutes d'arrêt
                if (deltaKm > 0.0) {
                    activeTripDistanceKm += deltaKm
                    totalAccumulatedKm += deltaKm
                }
                if (lastMovingMs > 0L && (nowMs - lastMovingMs) >= STOP_TIMEOUT_MS) {
                    finalizeCurrentTripLocked(nowMs)
                }
            }

            // 3. Détection automatique des pleins (moteur arrêté + hausse >= 8 %)
            pendingNewRefuel = null
            if (fuelLevelPct != null && fuelLevelPct in 0f..100f) {
                if (!engineRunning) {
                    val refuelBase = lastStableStoppedFuelPct ?: lastFuelPct
                    if (refuelBase != null && (fuelLevelPct - refuelBase) >= REFUEL_MIN_DELTA_PCT) {
                        val addedPct = fuelLevelPct - refuelBase
                        val addedLiters = (addedPct / 100f) * tankCapacityLiters
                        val curOdo = effectiveOdometerLocked()
                        val prevRefuelOdo = fuelHistory.lastOrNull()?.odometerKm
                        val distSinceLast = if (prevRefuelOdo != null && curOdo > prevRefuelOdo) {
                            curOdo - prevRefuelOdo
                        } else {
                            0.0
                        }
                        val calcL100 = if (distSinceLast >= 25.0 && addedLiters >= 2f) {
                            ((addedLiters / distSinceLast.toFloat()) * 100f).coerceIn(2.0f, 35.0f)
                        } else {
                            null
                        }
                        if (calcL100 != null) {
                            lastAvgConsumptionL100 = calcL100
                        }
                        val record = FuelRefuelRecord(
                            id = nowMs,
                            timestampMs = nowMs,
                            odometerKm = curOdo,
                            prevFuelPct = refuelBase,
                            newFuelPct = fuelLevelPct,
                            estimatedLitersAdded = addedLiters,
                            distanceSinceLastKm = distSinceLast,
                            avgConsumptionL100 = calcL100
                        )
                        fuelHistory.add(record)
                        while (fuelHistory.size > MAX_FUEL_LOGS_KEPT) fuelHistory.removeAt(0)
                        saveFuelLocked()
                        pendingNewRefuel = record
                    }
                    lastStableStoppedFuelPct = fuelLevelPct
                }
                lastFuelPct = fuelLevelPct
            }

            return buildSnapshotLocked(nowMs)
        }
    }

    /** Sauvegarde de sécurité appelée dans onPause() pour ne perdre aucun kilomètre. */
    fun flushState() {
        synchronized(lock) {
            saveTripsLocked()
        }
    }

    fun getSnapshot(nowMs: Long = System.currentTimeMillis()): TripAndMaintSnapshot {
        synchronized(lock) {
            return buildSnapshotLocked(nowMs)
        }
    }

    fun getAllMaintenanceStatuses(nowMs: Long = System.currentTimeMillis()): List<MaintenanceAlertStatus> {
        synchronized(lock) {
            val odo = effectiveOdometerLocked()
            return maintenanceItems.map { toAlertStatus(it, odo, nowMs) }
                .sortedWith(compareBy<MaintenanceAlertStatus> { !it.isUrgent }.thenBy { it.remainingKm ?: Double.MAX_VALUE })
        }
    }

    fun markMaintenanceDone(itemId: String, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val idx = maintenanceItems.indexOfFirst { it.id == itemId }
            if (idx >= 0) {
                val cur = maintenanceItems[idx]
                maintenanceItems[idx] = cur.copy(
                    lastDoneOdoKm = effectiveOdometerLocked(),
                    lastDoneTimeMs = nowMs
                )
                saveMaintenanceLocked()
            }
        }
    }

    fun getTripHistory(): List<TripRecord> = synchronized(lock) { tripHistory.toList() }

    fun getFuelHistory(): List<FuelRefuelRecord> = synchronized(lock) { fuelHistory.toList() }

    fun resetCurrentTrip() {
        synchronized(lock) {
            activeTripDistanceKm = 0.0
            activeTripMaxSpeed = 0f
            activeTripSpeedSum = 0.0
            activeTripSpeedSamples = 0L
            activeTripStartMs = System.currentTimeMillis()
            saveTripsLocked()
        }
    }

    private fun effectiveOdometerLocked(): Double =
        max(lastKnownOdoKm ?: 0.0, totalAccumulatedKm)

    private fun finalizeCurrentTripLocked(nowMs: Long) {
        val durationSec = ((nowMs - activeTripStartMs).coerceAtLeast(0L)) / 1000L
        if (activeTripDistanceKm >= 0.05 || durationSec >= 60L) {
            val avg = if (activeTripSpeedSamples > 0L) {
                (activeTripSpeedSum / activeTripSpeedSamples).toFloat()
            } else {
                0f
            }
            tripHistory.add(
                TripRecord(
                    id = nowMs,
                    startTimeMs = activeTripStartMs,
                    endTimeMs = nowMs,
                    distanceKm = activeTripDistanceKm,
                    maxSpeedKmh = activeTripMaxSpeed,
                    avgSpeedKmh = avg,
                    durationSec = durationSec
                )
            )
            while (tripHistory.size > MAX_TRIPS_KEPT) tripHistory.removeAt(0)
        }
        tripActive = false
        activeTripStartMs = 0L
        activeTripDistanceKm = 0.0
        activeTripMaxSpeed = 0f
        activeTripSpeedSum = 0.0
        activeTripSpeedSamples = 0L
        lastMovingMs = 0L
        saveTripsLocked()
    }

    private fun buildSnapshotLocked(nowMs: Long): TripAndMaintSnapshot {
        val odo = effectiveOdometerLocked()
        val statuses = maintenanceItems.map { toAlertStatus(it, odo, nowMs) }
        val nextUrgent = statuses
            .sortedWith(compareBy<MaintenanceAlertStatus> { !it.isUrgent }.thenBy { it.remainingKm ?: Double.MAX_VALUE })
            .firstOrNull()
        val avg = if (activeTripSpeedSamples > 0L) {
            (activeTripSpeedSum / activeTripSpeedSamples).toFloat()
        } else {
            0f
        }
        val dur = if (tripActive && activeTripStartMs > 0L) {
            ((nowMs - activeTripStartMs).coerceAtLeast(0L)) / 1000L
        } else {
            0L
        }
        val refuel = pendingNewRefuel
        pendingNewRefuel = null
        return TripAndMaintSnapshot(
            tripActive = tripActive,
            currentTripKm = activeTripDistanceKm,
            currentTripDurationSec = dur,
            currentTripMaxKmh = activeTripMaxSpeed,
            currentTripAvgKmh = avg,
            totalAccumulatedKm = odo,
            lastAvgConsumptionL100 = lastAvgConsumptionL100,
            nextMaintenance = nextUrgent,
            recentRefuelDetected = refuel,
            tripCount = tripHistory.size
        )
    }

    private fun toAlertStatus(item: MaintenanceItem, curOdo: Double, nowMs: Long): MaintenanceAlertStatus {
        val remKm = item.remainingKm(curOdo)
        val remDays = item.remainingDays(nowMs)
        val urgentByKm = remKm != null && remKm <= MAINT_WARNING_KM
        val urgentByDays = remDays != null && remDays <= MAINT_WARNING_DAYS
        val urgent = urgentByKm || urgentByDays
        val txt = when {
            remKm != null && remKm <= 0.0 -> "⚠ ${item.label} : dépassée (${remKm.roundToInt()} km)"
            remKm != null && urgentByKm -> "⚠ ${item.label} : ${remKm.roundToInt()} km"
            remDays != null && remDays <= 0L -> "⚠ ${item.label} : expirée"
            remDays != null && urgentByDays -> "⚠ ${item.label} : ${remDays}j"
            remKm != null -> "${item.label} · ${remKm.roundToInt()} km"
            remDays != null -> "${item.label} · ${remDays}j"
            else -> item.label
        }
        return MaintenanceAlertStatus(item, remKm, remDays, urgent, txt)
    }

    private fun absLatLonValid(lat: Double, lon: Double): Boolean =
        lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)

    // --- Persistance JSON atomique (.tmp → fsync → renameTo) ---

    private fun writeJsonAtomic(fileName: String, obj: JSONObject) {
        val target = File(appContext.filesDir, fileName)
        val tmp = File(appContext.filesDir, "$fileName.tmp")
        try {
            val bytes = obj.toString(2).toByteArray(Charsets.UTF_8)
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                try { fos.fd.sync() } catch (_: Throwable) {}
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        } catch (_: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
        }
    }

    private fun readJson(fileName: String): JSONObject? {
        val target = File(appContext.filesDir, fileName)
        if (!target.isFile || target.length() == 0L) return null
        return try {
            JSONObject(target.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadTripsLocked() {
        val root = readJson(FILE_TRIPS) ?: return
        totalAccumulatedKm = root.optDouble("totalAccumulatedKm", 0.0).coerceAtLeast(0.0)
        if (root.has("lastKnownOdoKm")) {
            val odo = root.optDouble("lastKnownOdoKm", -1.0)
            if (odo > 0.0) lastKnownOdoKm = odo
        }
        val arr = root.optJSONArray("trips") ?: return
        tripHistory.clear()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            tripHistory.add(
                TripRecord(
                    id = o.optLong("id", 0L),
                    startTimeMs = o.optLong("startTimeMs", 0L),
                    endTimeMs = o.optLong("endTimeMs", 0L),
                    distanceKm = o.optDouble("distanceKm", 0.0),
                    maxSpeedKmh = o.optDouble("maxSpeedKmh", 0.0).toFloat(),
                    avgSpeedKmh = o.optDouble("avgSpeedKmh", 0.0).toFloat(),
                    durationSec = o.optLong("durationSec", 0L)
                )
            )
        }
    }

    private fun saveTripsLocked() {
        val arr = JSONArray()
        for (t in tripHistory) {
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("startTimeMs", t.startTimeMs)
                    put("endTimeMs", t.endTimeMs)
                    put("distanceKm", t.distanceKm)
                    put("maxSpeedKmh", t.maxSpeedKmh.toDouble())
                    put("avgSpeedKmh", t.avgSpeedKmh.toDouble())
                    put("durationSec", t.durationSec)
                }
            )
        }
        val root = JSONObject().apply {
            put("totalAccumulatedKm", totalAccumulatedKm)
            if (lastKnownOdoKm != null) put("lastKnownOdoKm", lastKnownOdoKm!!)
            put("updatedAtMs", System.currentTimeMillis())
            put("trips", arr)
        }
        writeJsonAtomic(FILE_TRIPS, root)
    }

    private fun loadFuelLocked() {
        val root = readJson(FILE_FUEL) ?: return
        if (root.has("lastAvgConsumptionL100")) {
            val avg = root.optDouble("lastAvgConsumptionL100", -1.0).toFloat()
            if (avg in 2f..35f) lastAvgConsumptionL100 = avg
        }
        val arr = root.optJSONArray("refuels") ?: return
        fuelHistory.clear()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            fuelHistory.add(
                FuelRefuelRecord(
                    id = o.optLong("id", 0L),
                    timestampMs = o.optLong("timestampMs", 0L),
                    odometerKm = o.optDouble("odometerKm", 0.0),
                    prevFuelPct = o.optDouble("prevFuelPct", 0.0).toFloat(),
                    newFuelPct = o.optDouble("newFuelPct", 0.0).toFloat(),
                    estimatedLitersAdded = o.optDouble("estimatedLitersAdded", 0.0).toFloat(),
                    distanceSinceLastKm = o.optDouble("distanceSinceLastKm", 0.0),
                    avgConsumptionL100 = if (o.has("avgConsumptionL100")) {
                        o.optDouble("avgConsumptionL100", -1.0).toFloat().takeIf { it > 0f }
                    } else {
                        null
                    }
                )
            )
        }
    }

    private fun saveFuelLocked() {
        val arr = JSONArray()
        for (f in fuelHistory) {
            arr.put(
                JSONObject().apply {
                    put("id", f.id)
                    put("timestampMs", f.timestampMs)
                    put("odometerKm", f.odometerKm)
                    put("prevFuelPct", f.prevFuelPct.toDouble())
                    put("newFuelPct", f.newFuelPct.toDouble())
                    put("estimatedLitersAdded", f.estimatedLitersAdded.toDouble())
                    put("distanceSinceLastKm", f.distanceSinceLastKm)
                    if (f.avgConsumptionL100 != null) put("avgConsumptionL100", f.avgConsumptionL100.toDouble())
                }
            )
        }
        val root = JSONObject().apply {
            if (lastAvgConsumptionL100 != null) put("lastAvgConsumptionL100", lastAvgConsumptionL100!!.toDouble())
            put("updatedAtMs", System.currentTimeMillis())
            put("refuels", arr)
        }
        writeJsonAtomic(FILE_FUEL, root)
    }

    private fun loadMaintenanceLocked() {
        val root = readJson(FILE_MAINT)
        if (root != null) {
            val arr = root.optJSONArray("items")
            if (arr != null && arr.length() > 0) {
                maintenanceItems.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    maintenanceItems.add(
                        MaintenanceItem(
                            id = o.optString("id"),
                            label = o.optString("label"),
                            intervalKm = o.optDouble("intervalKm", 0.0),
                            lastDoneOdoKm = o.optDouble("lastDoneOdoKm", 0.0),
                            intervalDays = o.optInt("intervalDays", 0),
                            lastDoneTimeMs = o.optLong("lastDoneTimeMs", 0L)
                        )
                    )
                }
                return
            }
        }
        // Carnet d'entretien par défaut (adapté BHE15-EFZ / 1.5T & 7DCT)
        val now = System.currentTimeMillis()
        val odo = effectiveOdometerLocked()
        maintenanceItems.clear()
        maintenanceItems.addAll(
            listOf(
                MaintenanceItem("oil_engine", "Vidange 0W-20/5W-30", 7_500.0, odo, 365, now),
                MaintenanceItem("oil_7dct", "Huile boîte 7DCT", 60_000.0, odo, 0, now),
                MaintenanceItem("filters", "Filtres air/huile/hab.", 15_000.0, odo, 365, now),
                MaintenanceItem("brake_pads", "Plaquettes freins", 35_000.0, odo, 0, now),
                MaintenanceItem("insurance", "Assurance", 0.0, odo, 365, now),
                MaintenanceItem("tech_ctrl", "Contrôle technique", 0.0, odo, 730, now)
            )
        )
        saveMaintenanceLocked()
    }

    private fun saveMaintenanceLocked() {
        val arr = JSONArray()
        for (m in maintenanceItems) {
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("label", m.label)
                    put("intervalKm", m.intervalKm)
                    put("lastDoneOdoKm", m.lastDoneOdoKm)
                    put("intervalDays", m.intervalDays)
                    put("lastDoneTimeMs", m.lastDoneTimeMs)
                }
            )
        }
        val root = JSONObject().apply {
            put("updatedAtMs", System.currentTimeMillis())
            put("items", arr)
        }
        writeJsonAtomic(FILE_MAINT, root)
    }

    fun formatTripKm(km: Double): String = String.format(Locale.US, "%.2f km", km)

    fun formatTotalKm(km: Double): String =
        if (km >= 100.0) String.format(Locale.US, "%.0f km", km) else String.format(Locale.US, "%.1f km", km)
}
