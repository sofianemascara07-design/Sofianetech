package dz.autoprodz.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Résultat d'une recherche de station-service la plus proche (Overpass + OSRM).
 */
data class FuelStationResult(
    val name: String,
    val brand: String?,
    val roadDistanceKm: Double,
    val durationMin: Double?,
    val lat: Double,
    val lon: Double,
    val fromCache: Boolean,
    val exactRoadDistance: Boolean,
    val fetchedAtMs: Long
) {
    fun formatLabel(): String {
        val distStr = String.format(Locale.US, "%.1f km", roadDistanceKm)
        return "$name · $distStr"
    }
}

/**
 * Recherche asynchrone de la station-service la plus proche (ex. Naftal / locale).
 * - Exécuté sur un `Executors.newSingleThreadExecutor()`.
 * - Auto-déclenché si l'autonomie passe sous 60 km (ou via appel manuel).
 * - Utilise Overpass (`https://overpass-api.de`, rayon 50 km) et OSRM (`https://router.project-osrm.org`).
 * - Cache local disque + mémoire de 30 minutes pour limiter les appels réseau.
 */
class NearestFuelStationFinder(context: Context) {

    companion object {
        const val LOW_RANGE_TRIGGER_KM = 60.0f
        private const val CACHE_TTL_MS = 30L * 60L * 1000L // 30 minutes
        private const val CACHE_MOVE_INVALIDATE_KM = 5.0
        private const val OVERPASS_RADIUS_M = 50_000
        private const val OVERPASS_URL = "https://overpass-api.de/api/interpreter"
        private const val OSRM_BASE_URL = "https://router.project-osrm.org/route/v1/driving"
        private const val CACHE_FILE = "autopro_fuel_station_cache.json"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 12_000
        private const val MAX_CANDIDATES = 5
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val inFlight = AtomicBoolean(false)

    @Volatile private var cachedResult: FuelStationResult? = null
    @Volatile private var cachedOriginLat: Double = 0.0
    @Volatile private var cachedOriginLon: Double = 0.0

    init {
        loadCacheFromDisk()
    }

    /**
     * Vérifie automatiquement l'autonomie restante et déclenche une recherche uniquement si < 60 km.
     */
    fun checkLowRangeAndFind(
        rangeKm: Float?,
        lat: Double?,
        lon: Double?,
        onResult: (FuelStationResult) -> Unit,
        onError: ((String) -> Unit)? = null
    ) {
        if (rangeKm == null || rangeKm <= 0f || rangeKm >= LOW_RANGE_TRIGGER_KM) return
        if (lat == null || lon == null || !isValidCoord(lat, lon)) return
        findNearest(lat, lon, forceRefresh = false, onResult = onResult, onError = onError)
    }

    /**
     * Recherche la station-service la plus proche (en cache 30 min sauf si `forceRefresh = true`).
     */
    fun findNearest(
        lat: Double,
        lon: Double,
        forceRefresh: Boolean = false,
        onResult: (FuelStationResult) -> Unit,
        onError: ((String) -> Unit)? = null
    ) {
        if (!isValidCoord(lat, lon)) {
            mainHandler.post { onError?.invoke("Position GPS indisponible") }
            return
        }

        val now = System.currentTimeMillis()
        val cached = cachedResult
        if (!forceRefresh && cached != null && isCacheValid(cached, lat, lon, now)) {
            val copy = cached.copy(fromCache = true)
            mainHandler.post { onResult(copy) }
            return
        }

        if (!inFlight.compareAndSet(false, true)) return

        executor.execute {
            try {
                val found = queryOverpassAndOsrm(lat, lon, now)
                if (found != null) {
                    cachedResult = found
                    cachedOriginLat = lat
                    cachedOriginLon = lon
                    saveCacheToDisk(found, lat, lon)
                    mainHandler.post { onResult(found) }
                } else {
                    mainHandler.post { onError?.invoke("Aucune station trouvée dans un rayon de 50 km") }
                }
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Erreur réseau station-service"
                mainHandler.post { onError?.invoke(msg) }
            } finally {
                inFlight.set(false)
            }
        }
    }

    fun getCachedStation(): FuelStationResult? = cachedResult

    fun shutdown() {
        try {
            executor.shutdownNow()
        } catch (_: Throwable) {}
    }

    private data class Candidate(val name: String, val brand: String?, val lat: Double, val lon: Double, val straightKm: Double)

    private fun queryOverpassAndOsrm(originLat: Double, originLon: Double, nowMs: Long): FuelStationResult? {
        val query = String.format(
            Locale.US,
            "[out:json][timeout:10];(node[\"amenity\"=\"fuel\"](around:%d,%.6f,%.6f);way[\"amenity\"=\"fuel\"](around:%d,%.6f,%.6f););out center 25;",
            OVERPASS_RADIUS_M, originLat, originLon,
            OVERPASS_RADIUS_M, originLat, originLon
        )
        val body = "data=" + URLEncoder.encode(query, "UTF-8")
        val jsonText = httpPost(OVERPASS_URL, body)
        val root = JSONObject(jsonText)
        val elements = root.optJSONArray("elements") ?: return null
        if (elements.length() == 0) return null

        val candidates = mutableListOf<Candidate>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val cLat = if (el.has("lat")) {
                el.optDouble("lat", Double.NaN)
            } else {
                el.optJSONObject("center")?.optDouble("lat", Double.NaN) ?: Double.NaN
            }
            val cLon = if (el.has("lon")) {
                el.optDouble("lon", Double.NaN)
            } else {
                el.optJSONObject("center")?.optDouble("lon", Double.NaN) ?: Double.NaN
            }
            if (!isValidCoord(cLat, cLon)) continue

            val tags = el.optJSONObject("tags")
            val brand = tags?.optString("brand")?.trim()?.takeIf { it.isNotEmpty() }
            val rawName = tags?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }
            val displayName = when {
                rawName != null -> rawName
                brand != null -> brand
                else -> "Station-service"
            }
            val straightKm = haversineKm(originLat, originLon, cLat, cLon)
            candidates.add(Candidate(displayName, brand, cLat, cLon, straightKm))
        }
        if (candidates.isEmpty()) return null

        val nearest = candidates.sortedBy { it.straightKm }.take(MAX_CANDIDATES)
        var best: FuelStationResult? = null

        for (cand in nearest) {
            val osrm = tryQueryOsrm(originLat, originLon, cand.lat, cand.lon)
            val roadKm = osrm?.first ?: (cand.straightKm * 1.25)
            val durMin = osrm?.second
            val exact = osrm != null
            if (best == null || roadKm < best.roadDistanceKm) {
                best = FuelStationResult(
                    name = cand.name,
                    brand = cand.brand,
                    roadDistanceKm = roadKm,
                    durationMin = durMin,
                    lat = cand.lat,
                    lon = cand.lon,
                    fromCache = false,
                    exactRoadDistance = exact,
                    fetchedAtMs = nowMs
                )
            }
        }
        return best
    }

    /** Retourne `(distanceKm, durationMin)` via OSRM, ou `null` si indisponible. */
    private fun tryQueryOsrm(oLat: Double, oLon: Double, dLat: Double, dLon: Double): Pair<Double, Double?>? {
        return try {
            val urlStr = String.format(
                Locale.US,
                "%s/%.6f,%.6f;%.6f,%.6f?overview=false",
                OSRM_BASE_URL, oLon, oLat, dLon, dLat
            )
            val response = httpGet(urlStr)
            val root = JSONObject(response)
            if (root.optString("code") != "Ok") return null
            val routes = root.optJSONArray("routes") ?: return null
            val first = routes.optJSONObject(0) ?: return null
            val distM = first.optDouble("distance", -1.0)
            if (distM < 0.0) return null
            val durSec = first.optDouble("duration", -1.0)
            val durMin = if (durSec >= 0.0) durSec / 60.0 else null
            (distM / 1000.0) to durMin
        } catch (_: Throwable) {
            null
        }
    }

    private fun httpPost(urlStr: String, formBody: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", "AutoProdzLauncher/1.2 (Android Automotive)")
        }
        return try {
            conn.outputStream.use { os ->
                os.write(formBody.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            readResponse(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", "AutoProdzLauncher/1.2 (Android Automotive)")
        }
        return try {
            readResponse(conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun readResponse(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) throw IllegalStateException("HTTP $code")
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                sb.append(line)
            }
        }
        if (code !in 200..299) throw IllegalStateException("HTTP $code")
        return sb.toString()
    }

    private fun isCacheValid(res: FuelStationResult, lat: Double, lon: Double, nowMs: Long): Boolean {
        if ((nowMs - res.fetchedAtMs) > CACHE_TTL_MS) return false
        return haversineKm(cachedOriginLat, cachedOriginLon, lat, lon) <= CACHE_MOVE_INVALIDATE_KM
    }

    private fun isValidCoord(lat: Double, lon: Double): Boolean =
        !lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    private fun saveCacheToDisk(res: FuelStationResult, originLat: Double, originLon: Double) {
        try {
            val obj = JSONObject().apply {
                put("name", res.name)
                if (res.brand != null) put("brand", res.brand)
                put("roadDistanceKm", res.roadDistanceKm)
                if (res.durationMin != null) put("durationMin", res.durationMin)
                put("lat", res.lat)
                put("lon", res.lon)
                put("exactRoadDistance", res.exactRoadDistance)
                put("fetchedAtMs", res.fetchedAtMs)
                put("originLat", originLat)
                put("originLon", originLon)
            }
            File(appContext.filesDir, CACHE_FILE).writeText(obj.toString(), Charsets.UTF_8)
        } catch (_: Throwable) {}
    }

    private fun loadCacheFromDisk() {
        try {
            val f = File(appContext.filesDir, CACHE_FILE)
            if (!f.isFile || f.length() == 0L) return
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            val res = FuelStationResult(
                name = obj.optString("name", "Station-service"),
                brand = obj.optString("brand").takeIf { it.isNotBlank() },
                roadDistanceKm = obj.optDouble("roadDistanceKm", 0.0),
                durationMin = if (obj.has("durationMin")) obj.optDouble("durationMin") else null,
                lat = obj.optDouble("lat", 0.0),
                lon = obj.optDouble("lon", 0.0),
                fromCache = true,
                exactRoadDistance = obj.optBoolean("exactRoadDistance", false),
                fetchedAtMs = obj.optLong("fetchedAtMs", 0L)
            )
            cachedOriginLat = obj.optDouble("originLat", 0.0)
            cachedOriginLon = obj.optDouble("originLon", 0.0)
            cachedResult = res
        } catch (_: Throwable) {}
    }
}
