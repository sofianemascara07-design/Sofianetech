package dz.autoprodz.launcher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class ObdTelemetry(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val deviceName: String = "",
    val protocol: String = "",
    val statusText: String = "Non connecté",
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val coolantTempC: Int? = null,
    val oilTempC: Int? = null,
    val intakeTempC: Int? = null,
    val engineLoadPct: Int? = null,
    val fuelLevelPct: Int? = null,
    val throttlePct: Int? = null,
    val ambientTempC: Int? = null,
    val batteryVoltageV: Float? = null,
    val milOn: Boolean = false,
    val dtcCount: Int? = null,
    val dtcCodes: List<String> = emptyList()
)

class Obd2BluetoothClient(
    private val onTelemetry: (ObdTelemetry) -> Unit
) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val running = AtomicBoolean(false)
    private val scanDtcFlag = AtomicBoolean(false)
    private val clearDtcFlag = AtomicBoolean(false)

    @Volatile
    private var workerThread: Thread? = null

    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var current = ObdTelemetry()

    fun isConnected(): Boolean = current.connected
    fun currentSnapshot(): ObdTelemetry = current

    @SuppressLint("MissingPermission")
    fun connect(macAddress: String, deviceName: String) {
        disconnect()
        val adapter = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()
        } catch (_: Exception) {
            null
        } ?: run {
            emit(ObdTelemetry(connected = false, statusText = "Bluetooth indisponible"))
            return
        }

        running.set(true)
        emit(
            ObdTelemetry(
                connected = false,
                connecting = true,
                deviceName = deviceName,
                statusText = "Connexion $deviceName..."
            )
        )

        workerThread = Thread {
            var btSocket: BluetoothSocket? = null
            try {
                try {
                    adapter.cancelDiscovery()
                } catch (_: SecurityException) {}

                val device: BluetoothDevice = adapter.getRemoteDevice(macAddress)
                btSocket = try {
                    device.createRfcommSocketToServiceRecord(sppUuid)
                } catch (_: Exception) {
                    @Suppress("DEPRECATION")
                    device.createInsecureRfcommSocketToServiceRecord(sppUuid)
                }
                socket = btSocket
                btSocket.connect()

                val input = btSocket.inputStream
                val output = btSocket.outputStream

                // Initialisation ELM327 standard
                sendRawCommand(input, output, "ATZ", 1200)
                sendRawCommand(input, output, "ATE0", 400)
                sendRawCommand(input, output, "ATL0", 400)
                sendRawCommand(input, output, "ATS0", 400)
                sendRawCommand(input, output, "ATAT1", 400)
                sendRawCommand(input, output, "ATSP0", 900)
                val protoRaw = sendRawCommand(input, output, "ATDP", 600)
                val protocol = protoRaw.replace("AUTO,", "").trim().ifBlank { "OBD2 CAN" }

                var latest = ObdTelemetry(
                    connected = true,
                    connecting = false,
                    deviceName = deviceName,
                    protocol = protocol,
                    statusText = "$deviceName · $protocol"
                )
                emit(latest)

                var cycle = 0
                while (running.get() && btSocket.isConnected) {
                    // Demande manuelle lecture / effacement défauts ECU
                    if (clearDtcFlag.compareAndSet(true, false)) {
                        sendRawCommand(input, output, "04", 1500)
                        latest = latest.copy(milOn = false, dtcCount = 0, dtcCodes = emptyList())
                        emit(latest)
                    }
                    if (scanDtcFlag.compareAndSet(true, false)) {
                        val dtcRaw = sendRawCommand(input, output, "03", 1800)
                        val codes = parseDtcMode03(dtcRaw)
                        latest = latest.copy(
                            dtcCodes = codes,
                            dtcCount = codes.size
                        )
                        emit(latest)
                    }

                    // 1. Vitesse (010D) + Régime (010C) à chaque cycle
                    val spdHex = sendRawCommand(input, output, "010D", 450)
                    val rpmHex = sendRawCommand(input, output, "010C", 450)
                    val speed = parseSingleBytePid(spdHex, "410D")
                    val rpm = parseTwoBytePid(rpmHex, "410C") { a, b -> ((a * 256) + b) / 4 }

                    // 2. Capteurs moteur & batterie en rotation fluide
                    var coolant = latest.coolantTempC
                    var oil = latest.oilTempC
                    var intake = latest.intakeTempC
                    var load = latest.engineLoadPct
                    var fuel = latest.fuelLevelPct
                    var throttle = latest.throttlePct
                    var ambient = latest.ambientTempC
                    var volts = latest.batteryVoltageV
                    var mil = latest.milOn
                    var dtcCount = latest.dtcCount

                    when (cycle % 4) {
                        0 -> {
                            val cltHex = sendRawCommand(input, output, "0105", 500)
                            parseSingleBytePid(cltHex, "4105")?.let { coolant = it - 40 }
                            val voltRaw = sendRawCommand(input, output, "ATRV", 450)
                            parseVoltage(voltRaw)?.let { volts = it }
                        }
                        1 -> {
                            val loadHex = sendRawCommand(input, output, "0104", 500)
                            parseSingleBytePid(loadHex, "4104")?.let { load = (it * 100) / 255 }
                            val iatHex = sendRawCommand(input, output, "010F", 500)
                            parseSingleBytePid(iatHex, "410F")?.let { intake = it - 40 }
                        }
                        2 -> {
                            val oilHex = sendRawCommand(input, output, "015C", 500)
                            parseSingleBytePid(oilHex, "415C")?.let { oil = it - 40 }
                            val fuelHex = sendRawCommand(input, output, "012F", 500)
                            parseSingleBytePid(fuelHex, "412F")?.let { fuel = (it * 100) / 255 }
                        }
                        else -> {
                            val tpsHex = sendRawCommand(input, output, "0111", 500)
                            parseSingleBytePid(tpsHex, "4111")?.let { throttle = (it * 100) / 255 }
                            val ambHex = sendRawCommand(input, output, "0146", 500)
                            parseSingleBytePid(ambHex, "4146")?.let { ambient = it - 40 }
                            val milHex = sendRawCommand(input, output, "0101", 500)
                            parseMilAndDtcCount(milHex)?.let { (mOn, cnt) ->
                                mil = mOn
                                dtcCount = cnt
                            }
                            if (volts == null) {
                                val modVHex = sendRawCommand(input, output, "0142", 500)
                                parseTwoBytePid(modVHex, "4142") { a, b ->
                                    ((a * 256) + b)
                                }?.let { mv -> volts = mv / 1000f }
                            }
                        }
                    }

                    latest = latest.copy(
                        connected = true,
                        connecting = false,
                        speedKmh = speed ?: latest.speedKmh,
                        rpm = rpm ?: latest.rpm,
                        coolantTempC = coolant,
                        oilTempC = oil,
                        intakeTempC = intake,
                        engineLoadPct = load,
                        fuelLevelPct = fuel,
                        throttlePct = throttle,
                        ambientTempC = ambient,
                        batteryVoltageV = volts,
                        milOn = mil,
                        dtcCount = dtcCount
                    )
                    emit(latest)
                    cycle++
                    Thread.sleep(220)
                }
            } catch (_: SecurityException) {
                emit(ObdTelemetry(connected = false, statusText = "Permission Bluetooth requise"))
            } catch (e: Exception) {
                if (running.get()) {
                    emit(
                        ObdTelemetry(
                            connected = false,
                            statusText = "OBD2 déconnecté (${e.javaClass.simpleName})"
                        )
                    )
                }
            } finally {
                running.set(false)
                try { btSocket?.close() } catch (_: Exception) {}
                socket = null
            }
        }.apply {
            name = "AutoProdz-OBD2"
            isDaemon = true
            start()
        }
    }

    fun requestDtcScan() {
        scanDtcFlag.set(true)
    }

    fun requestClearDtcs() {
        clearDtcFlag.set(true)
    }

    fun disconnect() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        try { workerThread?.interrupt() } catch (_: Exception) {}
        workerThread = null
        emit(ObdTelemetry(connected = false, statusText = "Connecter OBD2"))
    }

    private fun emit(t: ObdTelemetry) {
        current = t
        onTelemetry(t)
    }

    private fun sendRawCommand(
        input: InputStream,
        output: OutputStream,
        cmd: String,
        timeoutMs: Long
    ): String {
        while (input.available() > 0) {
            input.read()
        }
        output.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
        output.flush()

        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && running.get()) {
            if (input.available() > 0) {
                val b = input.read()
                if (b < 0) break
                val c = b.toChar()
                if (c == '>') break
                if (c != '\r' && c != '\n') sb.append(c)
            } else {
                Thread.sleep(15)
            }
        }
        return sb.toString().trim()
    }

    private fun cleanHex(raw: String): String {
        val up = raw.uppercase(Locale.US)
        if (up.contains("NO DATA") || up.contains("ERROR") || up.contains("UNABLE") || up.contains("?")) {
            return ""
        }
        return up.replace(Regex("[^0-9A-F]"), "")
    }

    private fun parseSingleBytePid(raw: String, prefix: String): Int? {
        val hex = cleanHex(raw)
        val idx = hex.indexOf(prefix)
        if (idx < 0 || hex.length < idx + prefix.length + 2) return null
        return hex.substring(idx + prefix.length, idx + prefix.length + 2).toIntOrNull(16)
    }

    private fun parseTwoBytePid(raw: String, prefix: String, calc: (Int, Int) -> Int): Int? {
        val hex = cleanHex(raw)
        val idx = hex.indexOf(prefix)
        if (idx < 0 || hex.length < idx + prefix.length + 4) return null
        val a = hex.substring(idx + prefix.length, idx + prefix.length + 2).toIntOrNull(16) ?: return null
        val b = hex.substring(idx + prefix.length + 2, idx + prefix.length + 4).toIntOrNull(16) ?: return null
        return calc(a, b)
    }

    private fun parseVoltage(raw: String): Float? {
        val m = Regex("(\\d{1,2}\\.\\d{1,2})").find(raw) ?: return null
        return m.groupValues[1].toFloatOrNull()
    }

    private fun parseMilAndDtcCount(raw: String): Pair<Boolean, Int>? {
        val byteA = parseSingleBytePid(raw, "4101") ?: return null
        val milOn = (byteA and 0x80) != 0
        val count = byteA and 0x7F
        return milOn to count
    }

    private fun parseDtcMode03(raw: String): List<String> {
        val hex = cleanHex(raw)
        val idx = hex.indexOf("43")
        if (idx < 0 || hex.length < idx + 6) return emptyList()
        val payload = hex.substring(idx + 2)
        val codes = mutableListOf<String>()
        var i = 0
        while (i + 4 <= payload.length) {
            val pair = payload.substring(i, i + 4)
            i += 4
            if (pair == "0000") continue
            val firstNibble = pair[0].digitToIntOrNull(16) ?: continue
            val letter = when ((firstNibble shr 2) and 0x03) {
                0 -> 'P'
                1 -> 'C'
                2 -> 'B'
                else -> 'U'
            }
            val secondDigit = firstNibble and 0x03
            val code = "$letter$secondDigit${pair.substring(1)}"
            if (code !in codes) codes.add(code)
        }
        return codes
    }
}
