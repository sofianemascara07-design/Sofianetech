package dz.autoprodz.launcher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

enum class ObdTransport(val id: String, val label: String) {
    BT_CLASSIC("bt_classic", "Bluetooth SPP"),
    BLE("ble", "Bluetooth BLE"),
    WIFI("wifi", "Wi-Fi TCP")
}

data class ObdTelemetry(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val transport: ObdTransport = ObdTransport.BT_CLASSIC,
    val deviceName: String = "",
    val protocol: String = "",
    val statusText: String = "OBD2 Pro",
    val vin: String = "",
    val vinBrand: String = "",
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val coolantTempC: Int? = null,
    val oilTempC: Int? = null,
    val intakeTempC: Int? = null,
    val engineLoadPct: Int? = null,
    val fuelLevelPct: Int? = null,
    val throttlePct: Int? = null,
    val mapKpa: Int? = null,
    val mafGs: Float? = null,
    val timingAdvanceDeg: Float? = null,
    val stftPct: Float? = null,
    val ltftPct: Float? = null,
    val baroKpa: Int? = null,
    val fuelRailKpa: Int? = null,
    val ambientTempC: Int? = null,
    val batteryVoltageV: Float? = null,
    val milOn: Boolean = false,
    val dtcCount: Int? = null,
    val dtcCodes: List<String> = emptyList(),
    val pendingDtcCodes: List<String> = emptyList(),
    val dtcScanCompleted: Boolean = false
)

private interface ObdChannel {
    fun isOpen(): Boolean
    fun sendCommand(cmd: String, timeoutMs: Long): String
    fun close()
}

class Obd2ProClient(
    private val context: Context,
    private val onTelemetry: (ObdTelemetry) -> Unit
) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val running = AtomicBoolean(false)
    private val scanDtcFlag = AtomicBoolean(false)
    private val clearDtcFlag = AtomicBoolean(false)

    @Volatile
    private var workerThread: Thread? = null

    @Volatile
    private var activeChannel: ObdChannel? = null

    @Volatile
    private var current = ObdTelemetry()

    fun isConnected(): Boolean = current.connected
    fun isConnecting(): Boolean = current.connecting
    fun currentSnapshot(): ObdTelemetry = current

    fun connectBluetoothClassic(macAddress: String, deviceName: String) {
        startSession(ObdTransport.BT_CLASSIC, deviceName) {
            openBtClassicChannel(macAddress)
        }
    }

    fun connectBle(macAddress: String, deviceName: String) {
        startSession(ObdTransport.BLE, deviceName) {
            openBleChannel(macAddress)
        }
    }

    fun connectWifi(host: String, port: Int) {
        val label = "$host:$port"
        startSession(ObdTransport.WIFI, "Wi-Fi $label") {
            openWifiChannel(host, port)
        }
    }

    private fun startSession(
        transport: ObdTransport,
        deviceName: String,
        channelFactory: () -> ObdChannel
    ) {
        disconnect()
        running.set(true)
        emit(
            ObdTelemetry(
                connected = false,
                connecting = true,
                transport = transport,
                deviceName = deviceName,
                statusText = "Connexion ${transport.label}..."
            )
        )

        workerThread = Thread {
            var channel: ObdChannel? = null
            try {
                channel = channelFactory()
                activeChannel = channel

                // Initialisation ELM327 Pro (Lecture seule stricte)
                channel.sendCommand("ATZ", 1200)
                channel.sendCommand("ATE0", 450)
                channel.sendCommand("ATL0", 450)
                channel.sendCommand("ATS0", 450)
                channel.sendCommand("ATH0", 450)
                channel.sendCommand("ATAT1", 450)
                val initProtoCmd = if (LspiMonitorController.realObdMonitoringActive) "ATSP6" else "ATSP0"
                channel.sendCommand(initProtoCmd, 1000)

                val protoRaw = channel.sendCommand("ATDP", 700)
                val protocol = protoRaw.replace("AUTO,", "").trim().ifBlank { "OBD2 CAN" }

                // Lecture VIN (Mode 09 PID 02)
                val vinRaw = channel.sendCommand("0902", 1200)
                val vin = parseVin(vinRaw)
                val vinBrand = if (vin.isNotBlank()) DtcDictionary.decodeVinBrand(vin) else ""

                var latest = ObdTelemetry(
                    connected = true,
                    connecting = false,
                    transport = transport,
                    deviceName = deviceName,
                    protocol = protocol,
                    statusText = "$deviceName · $protocol",
                    vin = vin,
                    vinBrand = vinBrand
                )
                emit(latest)

                var cycle = 0
                var lastLspiMode6Ms = 0L
                var prevLspiActive = LspiMonitorController.realObdMonitoringActive
                while (running.get() && channel.isOpen()) {
                    // Sécurité stricte : aucun effacement Mode 04 autorisé en lecture seule
                    clearDtcFlag.set(false)

                    val lspiActive = LspiMonitorController.realObdMonitoringActive
                    if (lspiActive && !prevLspiActive) {
                        channel.sendCommand("ATSP6", 600)
                    }
                    prevLspiActive = lspiActive

                    if (lspiActive) {
                        val rpmRaw = channel.sendCommand("010C1", 260)
                        val loadRaw = channel.sendCommand("01041", 260)
                        val mapRaw = channel.sendCommand("010B1", 260)
                        val iatRaw = channel.sendCommand("010F1", 260)
                        val spdRaw = if (cycle % 2 == 0) channel.sendCommand("010D1", 240) else ""

                        val rpm = Elm327Mode6Parser.parseMode01Rpm(rpmRaw) ?: latest.rpm ?: 0
                        val load = Elm327Mode6Parser.parseMode01LoadPct(loadRaw) ?: latest.engineLoadPct ?: 0
                        val map = Elm327Mode6Parser.parseMode01MapKpa(mapRaw) ?: latest.mapKpa ?: 0
                        val iat = Elm327Mode6Parser.parseMode01IatC(iatRaw) ?: latest.intakeTempC ?: 0
                        val spd = if (spdRaw.isNotEmpty()) parseSingleBytePid(spdRaw, "410D") ?: latest.speedKmh else latest.speedKmh

                        val triggerPostLoad = LspiMonitorController.feedRealMode01(rpm, load, map, iat, spd ?: 0)
                        val nowMs = System.currentTimeMillis()
                        if (triggerPostLoad || (nowMs - lastLspiMode6Ms) >= 1500L) {
                            lastLspiMode6Ms = nowMs
                            val allM6 = mutableListOf<Mode06Record>()
                            for (m6Cmd in LspiElmProtocol.MODE06_MIDS) {
                                if (!LspiCommandGuard.isReadOnlyAllowed(m6Cmd)) continue
                                val rawM6 = channel.sendCommand(m6Cmd, 650)
                                allM6.addAll(Elm327Mode6Parser.parseMode06Response(rawM6, m6Cmd.takeLast(2), nowMs))
                            }
                            if (allM6.isNotEmpty()) {
                                LspiMonitorController.feedRealMode06(allM6)
                            }
                        }

                        latest = latest.copy(
                            connected = true,
                            connecting = false,
                            speedKmh = spd,
                            rpm = rpm,
                            engineLoadPct = load,
                            mapKpa = map,
                            intakeTempC = iat,
                            dtcScanCompleted = false
                        )
                        emit(latest)
                        cycle++
                        Thread.sleep(250)
                        continue
                    }

                    if (scanDtcFlag.compareAndSet(true, false)) {
                        val dtcRaw03 = channel.sendCommand("03", 1800)
                        val dtcRaw07 = channel.sendCommand("07", 1500)
                        val confirmed = parseDtcs(dtcRaw03, "43")
                        val pending = parseDtcs(dtcRaw07, "47")
                        latest = latest.copy(
                            dtcCodes = confirmed,
                            pendingDtcCodes = pending,
                            dtcCount = confirmed.size,
                            dtcScanCompleted = true
                        )
                        emit(latest)
                    }

                    // Vitesse (010D) + Régime (010C) prioritaires à chaque cycle
                    val spdHex = channel.sendCommand("010D", 450)
                    val rpmHex = channel.sendCommand("010C", 450)
                    val speed = parseSingleBytePid(spdHex, "410D")
                    val rpm = parseTwoBytePid(rpmHex, "410C") { a, b -> ((a * 256) + b) / 4 }

                    var coolant = latest.coolantTempC
                    var oil = latest.oilTempC
                    var intake = latest.intakeTempC
                    var load = latest.engineLoadPct
                    var fuel = latest.fuelLevelPct
                    var throttle = latest.throttlePct
                    var mapKpa = latest.mapKpa
                    var mafGs = latest.mafGs
                    var timingDeg = latest.timingAdvanceDeg
                    var stftPct = latest.stftPct
                    var ltftPct = latest.ltftPct
                    var baroKpa = latest.baroKpa
                    var fuelRailKpa = latest.fuelRailKpa
                    var ambient = latest.ambientTempC
                    var volts = latest.batteryVoltageV
                    var mil = latest.milOn
                    var dtcCount = latest.dtcCount

                    when (cycle % 5) {
                        0 -> {
                            parseSingleBytePid(channel.sendCommand("0105", 500), "4105")?.let { coolant = it - 40 }
                            parseVoltage(channel.sendCommand("ATRV", 450))?.let { volts = it }
                            parseSingleBytePid(channel.sendCommand("010B", 450), "410B")?.let { mapKpa = it }
                        }
                        1 -> {
                            parseSingleBytePid(channel.sendCommand("0104", 500), "4104")?.let { load = (it * 100) / 255 }
                            parseSingleBytePid(channel.sendCommand("010F", 500), "410F")?.let { intake = it - 40 }
                            parseTwoBytePid(channel.sendCommand("0110", 450), "4110") { a, b -> ((a * 256) + b) }?.let {
                                mafGs = it / 100f
                            }
                        }
                        2 -> {
                            parseSingleBytePid(channel.sendCommand("015C", 500), "415C")?.let { oil = it - 40 }
                            parseSingleBytePid(channel.sendCommand("012F", 500), "412F")?.let { fuel = (it * 100) / 255 }
                            parseSingleBytePid(channel.sendCommand("010E", 450), "410E")?.let { timingDeg = (it / 2f) - 64f }
                        }
                        3 -> {
                            parseSingleBytePid(channel.sendCommand("0111", 450), "4111")?.let { throttle = (it * 100) / 255 }
                            parseSingleBytePid(channel.sendCommand("0106", 450), "4106")?.let {
                                stftPct = (((it - 128) * 100f) / 128f)
                            }
                            parseSingleBytePid(channel.sendCommand("0107", 450), "4107")?.let {
                                ltftPct = (((it - 128) * 100f) / 128f)
                            }
                        }
                        else -> {
                            parseSingleBytePid(channel.sendCommand("0133", 450), "4133")?.let { baroKpa = it }
                            parseSingleBytePid(channel.sendCommand("010A", 450), "410A")?.let { fuelRailKpa = it * 3 }
                            parseSingleBytePid(channel.sendCommand("0146", 450), "4146")?.let { ambient = it - 40 }
                            parseMilAndDtcCount(channel.sendCommand("0101", 450))?.let { (mOn, cnt) ->
                                mil = mOn
                                dtcCount = cnt
                            }
                            if (volts == null) {
                                parseTwoBytePid(channel.sendCommand("0142", 450), "4142") { a, b ->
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
                        mapKpa = mapKpa,
                        mafGs = mafGs,
                        timingAdvanceDeg = timingDeg,
                        stftPct = stftPct,
                        ltftPct = ltftPct,
                        baroKpa = baroKpa,
                        fuelRailKpa = fuelRailKpa,
                        ambientTempC = ambient,
                        batteryVoltageV = volts,
                        milOn = mil,
                        dtcCount = dtcCount,
                        dtcScanCompleted = false
                    )
                    emit(latest)
                    cycle++
                    Thread.sleep(160)
                }
            } catch (_: SecurityException) {
                emit(ObdTelemetry(connected = false, transport = transport, statusText = "Permission requise"))
            } catch (e: Exception) {
                if (running.get()) {
                    emit(
                        ObdTelemetry(
                            connected = false,
                            transport = transport,
                            statusText = "OBD2 déconnecté (${e.javaClass.simpleName})"
                        )
                    )
                }
            } finally {
                running.set(false)
                try { channel?.close() } catch (_: Exception) {}
                activeChannel = null
            }
        }.apply {
            name = "AutoProdz-OBD2Pro"
            isDaemon = true
            start()
        }
    }

    fun requestDtcScan() {
        scanDtcFlag.set(true)
    }

    /** Conformité sécurité : OBD-II en lecture seule stricte (Mode 04 désactivé). */
    fun requestClearDtcs(): Boolean {
        clearDtcFlag.set(false)
        return false
    }

    fun disconnect() {
        running.set(false)
        try { activeChannel?.close() } catch (_: Exception) {}
        activeChannel = null
        try { workerThread?.interrupt() } catch (_: Exception) {}
        workerThread = null
        emit(ObdTelemetry(connected = false, statusText = "OBD2 Pro"))
    }

    private fun emit(t: ObdTelemetry) {
        current = t
        onTelemetry(t)
    }

    // --- TRANSPORT 1 : BLUETOOTH CLASSIC (SPP RFCOMM) ---

    @SuppressLint("MissingPermission")
    private fun openBtClassicChannel(macAddress: String): ObdChannel {
        val adapter = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()
        } catch (_: Exception) {
            null
        } ?: throw IllegalStateException("Bluetooth absent")

        try {
            adapter.cancelDiscovery()
        } catch (_: SecurityException) {}

        val device: BluetoothDevice = adapter.getRemoteDevice(macAddress)
        val btSocket: BluetoothSocket = try {
            device.createRfcommSocketToServiceRecord(sppUuid)
        } catch (_: Exception) {
            @Suppress("DEPRECATION")
            device.createInsecureRfcommSocketToServiceRecord(sppUuid)
        }
        btSocket.connect()
        return StreamChannel(btSocket.inputStream, btSocket.outputStream, { btSocket.isConnected }) {
            btSocket.close()
        }
    }

    // --- TRANSPORT 2 : WI-FI ELM327 TCP (192.168.0.10:35000) ---

    private fun openWifiChannel(host: String, port: Int): ObdChannel {
        val sock = Socket()
        sock.connect(InetSocketAddress(host, port), 5000)
        sock.soTimeout = 2000
        return StreamChannel(
            sock.getInputStream(),
            sock.getOutputStream(),
            { sock.isConnected && !sock.isClosed }
        ) {
            sock.close()
        }
    }

    private inner class StreamChannel(
        private val input: InputStream,
        private val output: OutputStream,
        private val openCheck: () -> Boolean,
        private val onClose: () -> Unit
    ) : ObdChannel {
        override fun isOpen(): Boolean = openCheck()

        override fun sendCommand(cmd: String, timeoutMs: Long): String {
            if (!LspiCommandGuard.isReadOnlyAllowed(cmd)) return ""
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

        override fun close() {
            onClose()
        }
    }

    // --- TRANSPORT 3 : BLUETOOTH LOW ENERGY (BLE GATT OBD2) ---

    @SuppressLint("MissingPermission")
    private fun openBleChannel(macAddress: String): ObdChannel {
        val adapter = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()
        } catch (_: Exception) {
            null
        } ?: throw IllegalStateException("Bluetooth absent")

        val device = adapter.getRemoteDevice(macAddress)
        val channel = BleObdChannel(device)
        channel.connectBlocking()
        return channel
    }

    @SuppressLint("MissingPermission")
    private inner class BleObdChannel(
        private val device: BluetoothDevice
    ) : ObdChannel {
        private val rxBuffer = ArrayDeque<Byte>()
        private val rxLock = Object()
        private val readyLatch = CountDownLatch(1)
        private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        @Volatile
        private var gatt: BluetoothGatt? = null

        @Volatile
        private var writeChar: BluetoothGattCharacteristic? = null

        @Volatile
        private var connectedFlag = false

        @Volatile
        private var failedFlag = false

        private val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    connectedFlag = false
                    failedFlag = true
                    readyLatch.countDown()
                    return
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connectedFlag = false
                    failedFlag = true
                    readyLatch.countDown()
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failedFlag = true
                    readyLatch.countDown()
                    return
                }
                val (rxNotify, txWrite) = findUartCharacteristics(g)
                if (rxNotify == null || txWrite == null) {
                    failedFlag = true
                    readyLatch.countDown()
                    return
                }
                writeChar = txWrite
                g.setCharacteristicNotification(rxNotify, true)
                val desc = rxNotify.getDescriptor(cccdUuid)
                if (desc != null) {
                    val enableVal = if ((rxNotify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        g.writeDescriptor(desc, enableVal)
                    } else {
                        @Suppress("DEPRECATION")
                        desc.value = enableVal
                        @Suppress("DEPRECATION")
                        g.writeDescriptor(desc)
                    }
                } else {
                    connectedFlag = true
                    readyLatch.countDown()
                }
            }

            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                connectedFlag = (status == BluetoothGatt.GATT_SUCCESS)
                if (!connectedFlag) failedFlag = true
                readyLatch.countDown()
            }

            @Deprecated("API < 33 compatibility")
            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                val data = characteristic.value ?: return
                pushBytes(data)
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                pushBytes(value)
            }
        }

        private fun pushBytes(data: ByteArray) {
            synchronized(rxLock) {
                for (b in data) {
                    rxBuffer.addLast(b)
                }
                rxLock.notifyAll()
            }
        }

        fun connectBlocking() {
            gatt = if (Build.VERSION.SDK_INT >= 23) {
                device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, false, gattCallback)
            }
            val ok = readyLatch.await(10, TimeUnit.SECONDS)
            if (!ok || !connectedFlag || failedFlag || writeChar == null) {
                close()
                throw IllegalStateException("BLE OBD2 indisponible")
            }
        }

        override fun isOpen(): Boolean = connectedFlag && !failedFlag && gatt != null

        override fun sendCommand(cmd: String, timeoutMs: Long): String {
            if (!LspiCommandGuard.isReadOnlyAllowed(cmd)) return ""
            val g = gatt ?: return ""
            val wc = writeChar ?: return ""
            synchronized(rxLock) {
                rxBuffer.clear()
            }
            val payload = (cmd + "\r").toByteArray(Charsets.US_ASCII)
            if (Build.VERSION.SDK_INT >= 33) {
                val writeType = if ((wc.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                } else {
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                }
                g.writeCharacteristic(wc, payload, writeType)
            } else {
                @Suppress("DEPRECATION")
                wc.value = payload
                @Suppress("DEPRECATION")
                g.writeCharacteristic(wc)
            }

            val sb = StringBuilder()
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline && running.get()) {
                var gotPrompt = false
                synchronized(rxLock) {
                    while (rxBuffer.isNotEmpty()) {
                        val c = rxBuffer.removeFirst().toInt().toChar()
                        if (c == '>') {
                            gotPrompt = true
                            break
                        }
                        if (c != '\r' && c != '\n') sb.append(c)
                    }
                    if (!gotPrompt && sb.isEmpty()) {
                        val waitMs = (deadline - System.currentTimeMillis()).coerceIn(1L, 40L)
                        try { rxLock.wait(waitMs) } catch (_: InterruptedException) {}
                    }
                }
                if (gotPrompt) break
                Thread.sleep(10)
            }
            return sb.toString().trim()
        }

        override fun close() {
            connectedFlag = false
            try { gatt?.disconnect() } catch (_: Exception) {}
            try { gatt?.close() } catch (_: Exception) {}
            gatt = null
        }

        private fun findUartCharacteristics(g: BluetoothGatt): Pair<BluetoothGattCharacteristic?, BluetoothGattCharacteristic?> {
            var notifyChar: BluetoothGattCharacteristic? = null
            var writeCandidate: BluetoothGattCharacteristic? = null

            val preferredServices = listOf(
                "0000fff0-0000-1000-8000-00805f9b34fb",
                "0000ffe0-0000-1000-8000-00805f9b34fb",
                "6e400001-b5a3-f393-e0a9-e50e24dcca9e",
                "e7810a71-73ae-499d-8c15-faa9aef0c3f2",
                "000018f0-0000-1000-8000-00805f9b34fb"
            )

            for (svcUuid in preferredServices) {
                val svc = g.services.find { it.uuid.toString().equals(svcUuid, ignoreCase = true) } ?: continue
                for (ch in svc.characteristics) {
                    val p = ch.properties
                    if (notifyChar == null &&
                        ((p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                            (p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0)
                    ) {
                        notifyChar = ch
                    }
                    if (writeCandidate == null &&
                        ((p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                            (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                    ) {
                        writeCandidate = ch
                    }
                }
                if (notifyChar != null && writeCandidate != null) return notifyChar to writeCandidate
            }

            // Fallback générique GATT
            for (svc in g.services) {
                for (ch in svc.characteristics) {
                    val p = ch.properties
                    if (notifyChar == null &&
                        ((p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                            (p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0)
                    ) {
                        notifyChar = ch
                    }
                    if (writeCandidate == null &&
                        ((p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                            (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                    ) {
                        writeCandidate = ch
                    }
                }
            }
            return notifyChar to writeCandidate
        }
    }

    // --- PARSEURS OBD2 PRO ---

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

    private fun parseVin(raw: String): String {
        val cleaned = raw.uppercase(Locale.US)
            .replace(Regex("[0-9A-F]:"), "")
        val hex = cleanHex(cleaned)
        val idx = hex.indexOf("4902")
        if (idx < 0) return ""
        var offset = idx + 4
        if (hex.length >= offset + 2 && hex.substring(offset, offset + 2) == "01") {
            offset += 2
        }
        val sb = StringBuilder()
        while (offset + 2 <= hex.length && sb.length < 17) {
            val byteVal = hex.substring(offset, offset + 2).toIntOrNull(16) ?: break
            offset += 2
            val c = byteVal.toChar()
            if (c in '0'..'9' || c in 'A'..'Z') {
                sb.append(c)
            }
        }
        val vin = sb.toString()
        return if (vin.length >= 11) vin else ""
    }

    private fun parseDtcs(raw: String, serviceResp: String): List<String> {
        val cleaned = raw.uppercase(Locale.US).replace(Regex("[0-9A-F]:"), "")
        val hex = cleanHex(cleaned)
        val idx = hex.indexOf(serviceResp)
        if (idx < 0 || hex.length < idx + 4) return emptyList()
        var payload = hex.substring(idx + 2)
        if (payload == "00") return emptyList()

        // Gestion format CAN ISO-15765 (1 octet compteur avant les paires DTC)
        if (payload.length >= 2 && (payload.length - 2) % 4 == 0) {
            val countByte = payload.substring(0, 2).toIntOrNull(16) ?: -1
            if (countByte * 4 == payload.length - 2) {
                payload = payload.substring(2)
            }
        }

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
