package dz.autoprodz.launcher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.util.Locale
import kotlin.math.roundToInt

enum class TirePos(val key: String, val shortLabel: String, val fullLabel: String) {
    FL("fl", "AV-G", "Avant Gauche (AV-G)"),
    FR("fr", "AV-D", "Avant Droit (AV-D)"),
    RL("rl", "AR-G", "Arrière Gauche (AR-G)"),
    RR("rr", "AR-D", "Arrière Droit (AR-D)")
}

data class TireReading(
    val pos: TirePos,
    val mac: String = "",
    val pressureBar: Float? = null,
    val tempC: Int? = null,
    val batteryPct: Int? = null,
    val alarm: Boolean = false,
    val updatedAtMs: Long = 0L
) {
    val isAlert: Boolean
        get() = alarm || (pressureBar != null && (pressureBar < 1.80f || pressureBar > 3.20f))
}

data class DetectedTpmsBeacon(
    val mac: String,
    val name: String,
    val rssi: Int,
    val pressureBar: Float?,
    val tempC: Int?,
    val batteryPct: Int?,
    val suggestedPos: TirePos?
)

class TpmsLiteClient(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val onUpdate: (Map<TirePos, TireReading>) -> Unit
) {
    private var scanner: BluetoothLeScanner? = null
    private var scanning = false

    private val readings = mutableMapOf<TirePos, TireReading>().apply {
        TirePos.values().forEach { pos ->
            put(pos, TireReading(pos = pos, mac = savedMac(pos)))
        }
    }

    private val discoveredBeacons = LinkedHashMap<String, DetectedTpmsBeacon>()
    private var onBeaconFound: ((List<DetectedTpmsBeacon>) -> Unit)? = null

    fun savedMac(pos: TirePos): String =
        prefs.getString("tpms_mac_${pos.key}", "")?.uppercase(Locale.US) ?: ""

    fun hasAnyPairedSensor(): Boolean =
        TirePos.values().any { savedMac(it).isNotBlank() }

    fun snapshot(): Map<TirePos, TireReading> = readings.toMap()

    fun pairSensor(pos: TirePos, mac: String) {
        val clean = mac.trim().uppercase(Locale.US)
        prefs.edit().putString("tpms_mac_${pos.key}", clean).apply()
        readings[pos] = (readings[pos] ?: TireReading(pos)).copy(mac = clean)
        val cached = discoveredBeacons[clean]
        if (cached?.pressureBar != null) {
            readings[pos] = TireReading(
                pos = pos,
                mac = clean,
                pressureBar = cached.pressureBar,
                tempC = cached.tempC,
                batteryPct = cached.batteryPct,
                updatedAtMs = System.currentTimeMillis()
            )
        }
        onUpdate(snapshot())
    }

    fun clearAllPairs() {
        val ed = prefs.edit()
        TirePos.values().forEach { pos ->
            ed.remove("tpms_mac_${pos.key}")
            readings[pos] = TireReading(pos = pos)
        }
        ed.apply()
        onUpdate(snapshot())
    }

    @SuppressLint("MissingPermission")
    fun startBackgroundListenIfPaired(): Boolean {
        if (!hasAnyPairedSensor()) return false
        return startScan(lowLatency = false, beaconListener = null)
    }

    @SuppressLint("MissingPermission")
    fun startDiscoveryScan(beaconListener: (List<DetectedTpmsBeacon>) -> Unit): Boolean {
        discoveredBeacons.clear()
        return startScan(lowLatency = true, beaconListener = beaconListener)
    }

    @SuppressLint("MissingPermission")
    private fun startScan(
        lowLatency: Boolean,
        beaconListener: ((List<DetectedTpmsBeacon>) -> Unit)?
    ): Boolean {
        onBeaconFound = beaconListener
        if (scanning) {
            beaconListener?.invoke(discoveredBeacons.values.toList())
            return true
        }
        val adapter = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()
        } catch (_: Exception) {
            null
        } ?: return false
        if (!adapter.isEnabled) return false

        val bleScanner = try {
            adapter.bluetoothLeScanner
        } catch (_: Exception) {
            null
        } ?: return false

        val mode = if (lowLatency) {
            ScanSettings.SCAN_MODE_LOW_LATENCY
        } else {
            ScanSettings.SCAN_MODE_LOW_POWER
        }

        return try {
            val settings = ScanSettings.Builder().setScanMode(mode).build()
            scanner = bleScanner
            scanning = true
            bleScanner.startScan(null, settings, scanCallback)
            true
        } catch (_: Exception) {
            scanning = false
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        onBeaconFound = null
        if (!scanning) return
        scanning = false
        try {
            scanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val mac = (device.address ?: return).uppercase(Locale.US)
            val name = try {
                result.scanRecord?.deviceName ?: device.name ?: ""
            } catch (_: SecurityException) {
                result.scanRecord?.deviceName ?: ""
            }

            val parsed = parseTpmsAdvertisement(result, name)
            val pairedPos = TirePos.values().find { savedMac(it) == mac }

            if (pairedPos != null && parsed != null) {
                readings[pairedPos] = TireReading(
                    pos = pairedPos,
                    mac = mac,
                    pressureBar = parsed.pressureBar,
                    tempC = parsed.tempC,
                    batteryPct = parsed.batteryPct,
                    alarm = parsed.alarm,
                    updatedAtMs = System.currentTimeMillis()
                )
                onUpdate(snapshot())
            }

            if (onBeaconFound != null && (parsed != null || looksLikeTpmsName(name))) {
                discoveredBeacons[mac] = DetectedTpmsBeacon(
                    mac = mac,
                    name = name.ifBlank { "Capteur BLE TPMS" },
                    rssi = result.rssi,
                    pressureBar = parsed?.pressureBar,
                    tempC = parsed?.tempC,
                    batteryPct = parsed?.batteryPct,
                    suggestedPos = suggestPosFromName(name) ?: parsed?.suggestedPos
                )
                onBeaconFound?.invoke(discoveredBeacons.values.toList())
            }
        }
    }

    private fun looksLikeTpmsName(name: String): Boolean {
        val up = name.uppercase(Locale.US)
        return up.contains("TPMS") || up.contains("TYRE") || up.contains("TIRE") ||
            up.startsWith("BR") || up.contains("DEELIFE") || up.contains("JANSITE")
    }

    private fun suggestPosFromName(name: String): TirePos? {
        val up = name.uppercase(Locale.US)
        return when {
            up.contains("TPMS1") || up.contains("_FL") || up.contains("FL_") -> TirePos.FL
            up.contains("TPMS2") || up.contains("_FR") || up.contains("FR_") -> TirePos.FR
            up.contains("TPMS3") || up.contains("_RL") || up.contains("RL_") -> TirePos.RL
            up.contains("TPMS4") || up.contains("_RR") || up.contains("RR_") -> TirePos.RR
            else -> null
        }
    }

    private data class ParsedPayload(
        val pressureBar: Float,
        val tempC: Int?,
        val batteryPct: Int?,
        val alarm: Boolean,
        val suggestedPos: TirePos?
    )

    private fun parseTpmsAdvertisement(result: ScanResult, name: String): ParsedPayload? {
        val msd = result.scanRecord?.manufacturerSpecificData ?: return null
        for (i in 0 until msd.size()) {
            val companyId = msd.keyAt(i)
            val data = msd.valueAt(i) ?: continue

            // Format A: Sysgration / BLE TPMS universel (16-18 octets: [idx, mac(6), Pa(int32 LE), Temp0.01C(int32 LE), bat, alarm])
            if (data.size >= 16 && (companyId == 0x0100 || companyId == 0x00AC || looksLikeTpmsName(name))) {
                val pRaw = leInt32(data, 7)
                val pressureBar = pRaw / 100_000f
                val tRaw = leInt32(data, 11)
                val tempC = (tRaw / 100f).roundToInt()
                val bat = data[15].toInt() and 0xFF
                val alarm = data.size >= 17 && (data[16].toInt() and 0xFF) != 0
                if (pressureBar in 0.30f..6.50f && tempC in -40..120) {
                    val idxByte = data[0].toInt() and 0xFF
                    val pos = when (idxByte) {
                        0x80, 0x01 -> TirePos.FL
                        0x81, 0x02 -> TirePos.FR
                        0x82, 0x03 -> TirePos.RL
                        0x83, 0x04 -> TirePos.RR
                        else -> null
                    }
                    return ParsedPayload(
                        pressureBar = (pressureBar * 100f).roundToInt() / 100f,
                        tempC = tempC,
                        batteryPct = if (bat in 0..100) bat else null,
                        alarm = alarm,
                        suggestedPos = pos
                    )
                }
            }

            // Format B: Compact 8-12 octets utilisé par certains capteurs BLE TPMS
            if (data.size in 8..15 && (companyId == 0x0100 || looksLikeTpmsName(name))) {
                val pKpa = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
                val bar = pKpa / 100f
                val temp = (data[4].toInt() and 0xFF) - 40
                val bat = data[5].toInt() and 0xFF
                if (bar in 0.40f..6.00f && temp in -30..110) {
                    return ParsedPayload(
                        pressureBar = (bar * 100f).roundToInt() / 100f,
                        tempC = temp,
                        batteryPct = if (bat in 0..100) bat else null,
                        alarm = false,
                        suggestedPos = null
                    )
                }
            }
        }
        return null
    }

    private fun leInt32(b: ByteArray, offset: Int): Int {
        return (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)
    }
}
