package dz.autopro.cockpitstudio.pont

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import dz.autopro.cockpitstudio.R
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32

enum class PontConnectMode {
    USB_OTG,
    WIFI,
}

data class UsbInterfaceDescriptor(
    val interfaceIndex: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val hasBulkIn: Boolean,
    val hasBulkOut: Boolean,
)

data class UsbOtgDeviceSummary(
    val deviceKey: String,
    val displayName: String,
    val vendorId: Int,
    val productId: Int,
    val hasAdbInterface: Boolean,
    val permissionGranted: Boolean,
)

object UsbAdbProtocol {
    const val ADB_CLASS = 0xFF
    const val ADB_SUBCLASS = 0x42
    const val ADB_PROTOCOL = 0x01

    fun findAdbInterfaceIndex(interfaces: List<UsbInterfaceDescriptor>): Int? {
        return interfaces.firstOrNull { iface ->
            iface.interfaceClass == ADB_CLASS &&
                iface.interfaceSubclass == ADB_SUBCLASS &&
                iface.interfaceProtocol == ADB_PROTOCOL &&
                iface.hasBulkIn &&
                iface.hasBulkOut
        }?.interfaceIndex
    }

    fun formatUsbDeviceLabel(
        productName: String?,
        manufacturerName: String?,
        vendorId: Int,
        productId: Int,
    ): String {
        val label = listOfNotNull(
            manufacturerName?.trim()?.takeIf { it.isNotEmpty() },
            productName?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" ")
        val vidPid = "%04X:%04X".format(vendorId and 0xFFFF, productId and 0xFFFF)
        return if (label.isNotEmpty()) "$label (USB $vidPid)" else "Poste USB-OTG ($vidPid)"
    }
}

enum class AdbFailureCause {
    TIMEOUT,
    UNAUTHORIZED,
    NO_ADB,
    GENERIC,
}

sealed class AdbConnectResult {
    data class Connected(val deviceLabel: String) : AdbConnectResult()
    data class Failed(val cause: AdbFailureCause, val detail: String = "") : AdbConnectResult()
    object Cancelled : AdbConnectResult()
}

data class PontConnectErrorUi(
    val messageResId: Int,
    val formatArg: String? = null,
)

fun mapAdbFailureToStringRes(cause: AdbFailureCause, detail: String = ""): PontConnectErrorUi {
    return when (cause) {
        AdbFailureCause.TIMEOUT -> PontConnectErrorUi(R.string.pont_connect_fail_timeout)
        AdbFailureCause.UNAUTHORIZED -> PontConnectErrorUi(R.string.pont_connect_fail_unauthorized)
        AdbFailureCause.NO_ADB -> PontConnectErrorUi(R.string.pont_connect_fail_no_adb)
        AdbFailureCause.GENERIC -> PontConnectErrorUi(
            R.string.pont_connect_fail_generic,
            detail.ifBlank { "-" },
        )
    }
}

data class InstalledPackageInfo(
    val packageName: String,
    val versionName: String,
    val apkPath: String,
)

sealed class AdbTransferResult {
    object Ok : AdbTransferResult()
    data class Failed(val detail: String) : AdbTransferResult()
}

sealed class AdbInstallResult {
    object Success : AdbInstallResult()
    object InsufficientSpace : AdbInstallResult()
    object SignatureConflict : AdbInstallResult()
    data class Failed(val detail: String) : AdbInstallResult()
}

interface AdbClient {
    fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int = 3000): Boolean
    fun connectWifi(
        host: String,
        port: Int = 5555,
        pairingCode: String? = null,
        timeoutMs: Long = 10_000L,
    ): AdbConnectResult
    fun listUsbOtgDevices(): List<UsbOtgDeviceSummary> = emptyList()
    fun connectUsbOtg(
        deviceKey: String? = null,
        timeoutMs: Long = 20_000L,
    ): AdbConnectResult = AdbConnectResult.Failed(AdbFailureCause.NO_ADB, "usb_unsupported")
    fun disconnect()
    fun cancelCurrentConnection()
    fun readDeviceInfo(): DeviceInfo?
    fun getInstalledPackageInfo(packageName: String): InstalledPackageInfo?
    fun getFreeSpaceKb(remoteDir: String = "/data/local/tmp"): Long?
    fun pullFile(remotePath: String, localFile: File): AdbTransferResult
    fun pushFile(localFile: File, remotePath: String): AdbTransferResult
    fun installRemoteApk(remoteApkPath: String): AdbInstallResult
    fun removeRemoteTempFile(remotePath: String)
    fun sendSafeKeyEvent(keyCode: Int): Boolean = false
    fun countInstalledPackages(): Int? = null
    fun listThirdPartyPackages(): List<String> = emptyList()
    fun uninstallThirdPartyPackage(packageName: String): Boolean = false
    fun executeReadOnlyShell(command: String, timeoutMs: Long = 10_000L): String? = null
}

object AdbRsaKeyStore {

    private const val PRIVATE_FILE = "adbkey.pkcs8"
    private const val PUBLIC_FILE = "adbkey.x509"

    @Synchronized
    fun loadOrCreateKeyPair(keyDir: File): KeyPair {
        if (!keyDir.exists()) {
            keyDir.mkdirs()
        }
        val privFile = File(keyDir, PRIVATE_FILE)
        val pubFile = File(keyDir, PUBLIC_FILE)
        if (privFile.isFile && pubFile.isFile) {
            runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                return KeyPair(pub, priv)
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()
        privFile.writeBytes(kp.private.encoded)
        pubFile.writeBytes(kp.public.encoded)
        privFile.setReadable(false, false)
        privFile.setReadable(true, true)
        return kp
    }

    @Synchronized
    fun deleteKeyPair(keyDir: File): Boolean {
        val privDeleted = runCatching { File(keyDir, PRIVATE_FILE).delete() }.getOrDefault(true)
        val pubDeleted = runCatching { File(keyDir, PUBLIC_FILE).delete() }.getOrDefault(true)
        return privDeleted || pubDeleted
    }

    fun signToken(token: ByteArray, privateKey: PrivateKey): ByteArray {
        val sig = Signature.getInstance("SHA1withRSA")
        sig.initSign(privateKey)
        sig.update(token)
        return sig.sign()
    }

    /**
     * Format binaire Android RSAPublicKey (64 mots LE) + Base64 + " autopro@pont\0".
     */
    fun encodeAdbPublicKey(publicKey: RSAPublicKey): ByteArray {
        val modulus = publicKey.modulus
        val numWords = 64
        val two32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = two32.subtract(modulus.modInverse(two32)).mod(two32).toLong().toInt()
        val rr = BigInteger.ONE.shiftLeft(numWords * 32 * 2).mod(modulus)

        val buf = ByteBuffer.allocate(4 + 4 + numWords * 4 + numWords * 4 + 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(numWords)
        buf.putInt(n0inv)
        writeLittleEndianWords(buf, modulus, numWords)
        writeLittleEndianWords(buf, rr, numWords)
        buf.putInt(publicKey.publicExponent.toInt())

        val base64 = encodeBase64(buf.array())
        return "$base64 autopro@pont\u0000".toByteArray(Charsets.US_ASCII)
    }

    private fun writeLittleEndianWords(buf: ByteBuffer, value: BigInteger, words: Int) {
        var rem = value
        val mask = BigInteger.valueOf(0xFFFFFFFFL)
        for (i in 0 until words) {
            buf.putInt(rem.and(mask).toLong().toInt())
            rem = rem.shiftRight(32)
        }
    }

    private fun encodeBase64(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(alphabet[(triple ushr 18) and 0x3F])
            sb.append(alphabet[(triple ushr 12) and 0x3F])
            sb.append(if (i + 1 < data.size) alphabet[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (i + 2 < data.size) alphabet[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }
}

/**
 * Client ADB unifié (Wi-Fi TCP et câble USB-OTG Host) partagé entre Studio et Pont.
 * Stocke la clé RSA ADB dans Context.noBackupFilesDir (exclu des sauvegardes Android).
 */
class WifiAdbClient(
    private val keyDirProvider: () -> File,
    private val appContext: Context? = null,
) : AdbClient {

    constructor(context: Context) : this(
        keyDirProvider = { File(context.applicationContext.noBackupFilesDir, "adb_private") },
        appContext = context.applicationContext,
    )

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray,
    )

    private interface ActiveAdbTransport {
        val isOpen: Boolean
        fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray, timeoutMs: Int)
        fun readPacket(timeoutMs: Int): AdbPacket
        fun close()
    }

    private inner class TcpSocketTransport(private val socket: Socket) : ActiveAdbTransport {
        private val out = socket.getOutputStream()
        private val input = socket.getInputStream()

        override val isOpen: Boolean
            get() = !socket.isClosed && socket.isConnected

        override fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray, timeoutMs: Int) {
            socket.soTimeout = timeoutMs.coerceAtLeast(250)
            out.write(buildAdbPacket(command, arg0, arg1, payload))
            out.flush()
        }

        override fun readPacket(timeoutMs: Int): AdbPacket {
            socket.soTimeout = timeoutMs.coerceAtLeast(250)
            val headerBytes = readFully(input, 24)
            val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = buf.int
            val arg0 = buf.int
            val arg1 = buf.int
            val len = buf.int.coerceIn(0, MAX_ADB_DATA)
            buf.int // crc
            buf.int // magic
            val payload = if (len > 0) readFully(input, len) else ByteArray(0)
            return AdbPacket(cmd, arg0, arg1, payload)
        }

        override fun close() {
            runCatching { socket.close() }
        }

        private fun readFully(input: InputStream, count: Int): ByteArray {
            val outBuf = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val read = input.read(outBuf, offset, count - offset)
                if (read < 0) throw EOFException("ADB stream closed")
                offset += read
            }
            return outBuf
        }
    }

    private inner class UsbBulkTransport(
        private val connection: UsbDeviceConnection,
        private val usbInterface: UsbInterface,
        private val inEndpoint: UsbEndpoint,
        private val outEndpoint: UsbEndpoint,
    ) : ActiveAdbTransport {

        private val closed = AtomicBoolean(false)
        private val rxChunkSize = maxOf(512, inEndpoint.maxPacketSize)
        private val leftover = ByteArray(16384)
        private var leftoverStart = 0
        private var leftoverEnd = 0

        override val isOpen: Boolean
            get() = !closed.get()

        override fun writePacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray, timeoutMs: Int) {
            if (closed.get()) throw EOFException("USB ADB closed")
            val header = buildAdbHeader(command, arg0, arg1, payload)
            bulkWriteAll(header, timeoutMs.coerceAtLeast(500))
            if (payload.isNotEmpty()) {
                bulkWriteAll(payload, timeoutMs.coerceAtLeast(500))
            }
        }

        override fun readPacket(timeoutMs: Int): AdbPacket {
            val headerBytes = readUsbExact(24, timeoutMs)
            val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = buf.int
            val arg0 = buf.int
            val arg1 = buf.int
            val len = buf.int.coerceIn(0, MAX_ADB_DATA)
            buf.int // crc
            buf.int // magic
            val payload = if (len > 0) readUsbExact(len, timeoutMs) else ByteArray(0)
            return AdbPacket(cmd, arg0, arg1, payload)
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                runCatching { connection.releaseInterface(usbInterface) }
                runCatching { connection.close() }
            }
        }

        private fun bulkWriteAll(data: ByteArray, timeoutMs: Int) {
            var offset = 0
            while (offset < data.size) {
                if (closed.get() || cancelled.get()) throw EOFException("USB write cancelled")
                val sliceLen = minOf(USB_TRANSFER_LIMIT, data.size - offset)
                val slice = if (offset == 0 && sliceLen == data.size) {
                    data
                } else {
                    data.copyOfRange(offset, offset + sliceLen)
                }
                val written = connection.bulkTransfer(outEndpoint, slice, slice.size, timeoutMs)
                if (written < 0) {
                    throw IOException("USB bulkTransfer write failed")
                }
                if (written == 0) {
                    throw IOException("USB bulkTransfer write returned 0")
                }
                offset += written
            }
        }

        private fun readUsbExact(count: Int, timeoutMs: Int): ByteArray {
            val out = ByteArray(count)
            var outOff = 0
            val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(500)

            while (outOff < count) {
                if (closed.get() || cancelled.get()) throw EOFException("USB read closed")

                val avail = leftoverEnd - leftoverStart
                if (avail > 0) {
                    val toCopy = minOf(avail, count - outOff)
                    System.arraycopy(leftover, leftoverStart, out, outOff, toCopy)
                    leftoverStart += toCopy
                    outOff += toCopy
                    if (leftoverStart == leftoverEnd) {
                        leftoverStart = 0
                        leftoverEnd = 0
                    }
                    continue
                }

                val remainingMs = (deadline - System.currentTimeMillis()).toInt()
                if (remainingMs <= 0) {
                    throw SocketTimeoutException("USB bulk read timeout")
                }
                val sliceTimeout = remainingMs.coerceIn(250, 2000)
                val tmp = ByteArray(maxOf(rxChunkSize, count - outOff))
                val read = connection.bulkTransfer(inEndpoint, tmp, tmp.size, sliceTimeout)
                if (read > 0) {
                    val directCopy = minOf(read, count - outOff)
                    System.arraycopy(tmp, 0, out, outOff, directCopy)
                    outOff += directCopy
                    val remRead = read - directCopy
                    if (remRead > 0) {
                        if (remRead > leftover.size) {
                            throw IOException("USB read overflow: $remRead")
                        }
                        System.arraycopy(tmp, directCopy, leftover, 0, remRead)
                        leftoverStart = 0
                        leftoverEnd = remRead
                    }
                } else if (read < 0) {
                    if (closed.get() || cancelled.get()) throw EOFException("USB closed")
                    if (System.currentTimeMillis() >= deadline) {
                        throw SocketTimeoutException("USB bulk read timeout")
                    }
                }
            }
            return out
        }
    }

    private val activeTransport = AtomicReference<ActiveAdbTransport?>(null)
    private val peerMaxData = AtomicInteger(SYNC_CHUNK_SIZE)
    private val cancelled = AtomicBoolean(false)
    private val usbPermLatchRef = AtomicReference<CountDownLatch?>(null)

    override fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty() || port !in 1..65535) return false
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(cleanHost, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    override fun listUsbOtgDevices(): List<UsbOtgDeviceSummary> {
        val ctx = appContext ?: return emptyList()
        val usbManager = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        return usbManager.deviceList.entries.map { (key, dev) ->
            val ifaceDescs = extractUsbInterfaceDescriptors(dev)
            val hasAdb = UsbAdbProtocol.findAdbInterfaceIndex(ifaceDescs) != null
            UsbOtgDeviceSummary(
                deviceKey = key,
                displayName = UsbAdbProtocol.formatUsbDeviceLabel(
                    productName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) dev.productName else null,
                    manufacturerName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) dev.manufacturerName else null,
                    vendorId = dev.vendorId,
                    productId = dev.productId,
                ),
                vendorId = dev.vendorId,
                productId = dev.productId,
                hasAdbInterface = hasAdb,
                permissionGranted = usbManager.hasPermission(dev),
            )
        }.sortedByDescending { it.hasAdbInterface }
    }

    override fun connectUsbOtg(deviceKey: String?, timeoutMs: Long): AdbConnectResult {
        val ctx = appContext ?: return AdbConnectResult.Failed(AdbFailureCause.NO_ADB, "Contexte USB indisponible")
        val usbManager = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return AdbConnectResult.Failed(AdbFailureCause.NO_ADB, "Service USB indisponible")

        cancelled.set(false)
        disconnect()

        val devices = usbManager.deviceList
        if (devices.isEmpty()) {
            return AdbConnectResult.Failed(AdbFailureCause.NO_ADB, "Aucun appareil USB-OTG détecté")
        }

        val targetPair: Pair<UsbDevice, Int>? = if (!deviceKey.isNullOrBlank()) {
            devices[deviceKey]?.let { dev ->
                val idx = UsbAdbProtocol.findAdbInterfaceIndex(extractUsbInterfaceDescriptors(dev))
                if (idx != null) dev to idx else null
            }
        } else {
            devices.values.firstNotNullOfOrNull { dev ->
                val idx = UsbAdbProtocol.findAdbInterfaceIndex(extractUsbInterfaceDescriptors(dev))
                if (idx != null) dev to idx else null
            }
        }

        if (targetPair == null) {
            return AdbConnectResult.Failed(AdbFailureCause.NO_ADB, "Interface ADB absente sur USB-OTG")
        }

        val (device, ifaceIndex) = targetPair
        val label = UsbAdbProtocol.formatUsbDeviceLabel(
            productName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) device.productName else null,
            manufacturerName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) device.manufacturerName else null,
            vendorId = device.vendorId,
            productId = device.productId,
        )

        if (!usbManager.hasPermission(device)) {
            val granted = requestUsbPermissionBlocking(ctx, usbManager, device, timeoutMs)
            if (cancelled.get()) return AdbConnectResult.Cancelled
            if (!granted) {
                return AdbConnectResult.Failed(AdbFailureCause.UNAUTHORIZED, "Permission USB-OTG refusée")
            }
        }

        val usbInterface = device.getInterface(ifaceIndex)
        var inEp: UsbEndpoint? = null
        var outEp: UsbEndpoint? = null
        for (i in 0 until usbInterface.endpointCount) {
            val ep = usbInterface.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
                if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
            }
        }
        if (inEp == null || outEp == null) {
            return AdbConnectResult.Failed(AdbFailureCause.NO_ADB, "Endpoints bulk ADB introuvables")
        }

        val conn = usbManager.openDevice(device)
            ?: return AdbConnectResult.Failed(AdbFailureCause.GENERIC, "Impossible d’ouvrir le périphérique USB")

        if (!conn.claimInterface(usbInterface, true)) {
            runCatching { conn.close() }
            return AdbConnectResult.Failed(AdbFailureCause.GENERIC, "Interface USB occupée par une autre app")
        }

        val transport = UsbBulkTransport(conn, usbInterface, inEp, outEp)
        return performHandshake(transport, label, timeoutMs.coerceAtLeast(5000L))
    }

    override fun connectWifi(
        host: String,
        port: Int,
        pairingCode: String?,
        timeoutMs: Long,
    ): AdbConnectResult {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty() || port !in 1..65535) {
            return AdbConnectResult.Failed(AdbFailureCause.GENERIC, "$cleanHost:$port")
        }

        cancelled.set(false)
        disconnect()

        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(cleanHost, port), timeoutMs.toInt().coerceAtLeast(1000))
            val transport = TcpSocketTransport(socket)
            performHandshake(transport, "$cleanHost:$port", timeoutMs)
        } catch (e: SocketTimeoutException) {
            runCatching { socket.close() }
            if (cancelled.get()) AdbConnectResult.Cancelled
            else AdbConnectResult.Failed(AdbFailureCause.TIMEOUT)
        } catch (e: ConnectException) {
            runCatching { socket.close() }
            if (cancelled.get()) AdbConnectResult.Cancelled
            else AdbConnectResult.Failed(AdbFailureCause.NO_ADB)
        } catch (e: SocketException) {
            runCatching { socket.close() }
            if (cancelled.get()) AdbConnectResult.Cancelled
            else if (e.message?.contains("refused", ignoreCase = true) == true) {
                AdbConnectResult.Failed(AdbFailureCause.NO_ADB)
            } else {
                AdbConnectResult.Failed(AdbFailureCause.GENERIC, e.message ?: "socket")
            }
        } catch (e: IOException) {
            runCatching { socket.close() }
            if (cancelled.get()) AdbConnectResult.Cancelled
            else AdbConnectResult.Failed(AdbFailureCause.GENERIC, e.message ?: "io")
        }
    }

    private fun performHandshake(
        transport: ActiveAdbTransport,
        fallbackLabel: String,
        timeoutMs: Long,
    ): AdbConnectResult {
        activeTransport.set(transport)
        val deadlineMs = System.currentTimeMillis() + timeoutMs.coerceAtLeast(1000L)
        var sentPubKeyForApproval = false
        var keepOpen = false

        return try {
            val banner = "host::features=shell_v2,cmd\u0000".toByteArray(Charsets.UTF_8)
            val initRem = (deadlineMs - System.currentTimeMillis()).toInt().coerceAtLeast(1000)
            transport.writePacket(A_CNXN, ADB_VERSION, MAX_ADB_DATA, banner, initRem)

            var keyPair: KeyPair? = null
            var triedSignature = false

            while (System.currentTimeMillis() < deadlineMs) {
                if (cancelled.get()) return AdbConnectResult.Cancelled
                val rem = (deadlineMs - System.currentTimeMillis()).toInt().coerceAtLeast(250)
                val msg = transport.readPacket(rem)
                when (msg.command) {
                    A_CNXN -> {
                        val remoteMax = if (msg.arg1 >= 4096) minOf(SYNC_CHUNK_SIZE, msg.arg1) else SYNC_CHUNK_SIZE
                        peerMaxData.set(remoteMax)
                        val remoteLabel = parseRemoteBanner(msg.payload, fallbackLabel)
                        keepOpen = true
                        return AdbConnectResult.Connected(remoteLabel)
                    }
                    A_AUTH -> {
                        if (msg.arg0 == ADB_AUTH_TOKEN) {
                            val kp = keyPair ?: AdbRsaKeyStore.loadOrCreateKeyPair(keyDirProvider()).also {
                                keyPair = it
                            }
                            if (!triedSignature) {
                                triedSignature = true
                                val signed = AdbRsaKeyStore.signToken(msg.payload, kp.private)
                                transport.writePacket(A_AUTH, ADB_AUTH_SIGNATURE, 0, signed, rem)
                            } else if (!sentPubKeyForApproval) {
                                sentPubKeyForApproval = true
                                val pubBytes = AdbRsaKeyStore.encodeAdbPublicKey(kp.public as RSAPublicKey)
                                transport.writePacket(A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, pubBytes, rem)
                            } else {
                                return AdbConnectResult.Failed(AdbFailureCause.UNAUTHORIZED)
                            }
                        }
                    }
                }
            }

            if (sentPubKeyForApproval) {
                AdbConnectResult.Failed(AdbFailureCause.UNAUTHORIZED)
            } else {
                AdbConnectResult.Failed(AdbFailureCause.TIMEOUT)
            }
        } catch (e: SocketTimeoutException) {
            if (cancelled.get()) {
                AdbConnectResult.Cancelled
            } else if (sentPubKeyForApproval) {
                AdbConnectResult.Failed(AdbFailureCause.UNAUTHORIZED)
            } else {
                AdbConnectResult.Failed(AdbFailureCause.TIMEOUT)
            }
        } catch (e: EOFException) {
            if (cancelled.get()) AdbConnectResult.Cancelled
            else if (sentPubKeyForApproval) AdbConnectResult.Failed(AdbFailureCause.UNAUTHORIZED)
            else AdbConnectResult.Failed(AdbFailureCause.NO_ADB)
        } catch (e: IOException) {
            if (cancelled.get()) AdbConnectResult.Cancelled
            else AdbConnectResult.Failed(AdbFailureCause.GENERIC, e.message ?: "io")
        } finally {
            if (!keepOpen) {
                if (activeTransport.get() === transport) {
                    transport.close()
                    activeTransport.set(null)
                } else {
                    transport.close()
                }
            }
        }
    }

    private fun extractUsbInterfaceDescriptors(device: UsbDevice): List<UsbInterfaceDescriptor> {
        val list = ArrayList<UsbInterfaceDescriptor>(device.interfaceCount)
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            var hasIn = false
            var hasOut = false
            for (j in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(j)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN) hasIn = true
                    if (ep.direction == UsbConstants.USB_DIR_OUT) hasOut = true
                }
            }
            list.add(
                UsbInterfaceDescriptor(
                    interfaceIndex = i,
                    interfaceClass = iface.interfaceClass,
                    interfaceSubclass = iface.interfaceSubclass,
                    interfaceProtocol = iface.interfaceProtocol,
                    hasBulkIn = hasIn,
                    hasBulkOut = hasOut,
                )
            )
        }
        return list
    }

    private fun requestUsbPermissionBlocking(
        ctx: Context,
        usbManager: UsbManager,
        device: UsbDevice,
        timeoutMs: Long,
    ): Boolean {
        val action = "${ctx.packageName}.PONT_USB_ADB_PERMISSION"
        val latch = CountDownLatch(1)
        usbPermLatchRef.set(latch)
        var granted = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == action) {
                    granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    latch.countDown()
                }
            }
        }
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        return try {
            val piIntent = Intent(action).setPackage(ctx.packageName)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(ctx, device.deviceId, piIntent, flags)
            usbManager.requestPermission(device, pendingIntent)
            latch.await(timeoutMs.coerceIn(5000L, 25_000L), TimeUnit.MILLISECONDS)
            !cancelled.get() && (granted || usbManager.hasPermission(device))
        } finally {
            usbPermLatchRef.compareAndSet(latch, null)
            runCatching { ctx.unregisterReceiver(receiver) }
        }
    }

    override fun cancelCurrentConnection() {
        cancelled.set(true)
        usbPermLatchRef.getAndSet(null)?.countDown()
        disconnect()
    }

    override fun disconnect() {
        val transport = activeTransport.getAndSet(null)
        transport?.close()
    }

    private fun buildAdbHeader(command: Int, arg0: Int, arg1: Int, payload: ByteArray): ByteArray {
        val crc = CRC32().apply { update(payload) }.value.toInt()
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(command)
        header.putInt(arg0)
        header.putInt(arg1)
        header.putInt(payload.size)
        header.putInt(crc)
        header.putInt(command xor -1)
        return header.array()
    }

    private fun buildAdbPacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray): ByteArray {
        val hdr = buildAdbHeader(command, arg0, arg1, payload)
        return ByteArrayOutputStream(24 + payload.size).apply {
            write(hdr)
            write(payload)
        }.toByteArray()
    }

    private fun parseRemoteBanner(payload: ByteArray, fallback: String): String {
        val text = String(payload, Charsets.UTF_8).trimEnd('\u0000')
        val modelMatch = Regex("""ro\.product\.model=([^;\s]+)""").find(text)
        if (modelMatch != null) {
            return "${modelMatch.groupValues[1]} ($fallback)"
        }
        return fallback
    }

    private val nextLocalStreamId = AtomicInteger(100)

    @Synchronized
    private fun executeShell(command: String, timeoutMs: Long = 8000L): String? {
        val transport = activeTransport.get() ?: return null
        if (!transport.isOpen) return null
        return runCatching {
            val tMs = timeoutMs.toInt().coerceAtLeast(1000)
            val localId = nextLocalStreamId.incrementAndGet()
            val payload = "shell:$command\u0000".toByteArray(Charsets.UTF_8)
            transport.writePacket(A_OPEN, localId, 0, payload, tMs)

            var remoteId = 0
            val textOut = StringBuilder()
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val rem = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(250)
                val pkt = transport.readPacket(rem)
                when (pkt.command) {
                    A_OKAY -> {
                        if (pkt.arg1 == localId && remoteId == 0) {
                            remoteId = pkt.arg0
                        }
                    }
                    A_WRTE -> {
                        if (pkt.arg1 == localId) {
                            if (remoteId == 0) remoteId = pkt.arg0
                            textOut.append(String(pkt.payload, Charsets.UTF_8))
                            transport.writePacket(A_OKAY, localId, remoteId, ByteArray(0), tMs)
                        }
                    }
                    A_CLSE -> {
                        if (pkt.arg1 == localId) {
                            if (remoteId != 0) {
                                transport.writePacket(A_CLSE, localId, remoteId, ByteArray(0), 2000)
                            }
                            break
                        }
                    }
                }
            }
            textOut.toString()
        }.getOrNull()
    }

    @Synchronized
    override fun readDeviceInfo(): DeviceInfo? {
        val raw = executeShell(
            "echo \"MODEL=\$(getprop ro.product.model)\";echo \"PLAT=\$(getprop ro.board.platform)\";echo \"REL=\$(getprop ro.build.version.release)\";echo \"FP=\$(getprop ro.build.fingerprint)\"",
            timeoutMs = 6000L,
        ) ?: return null

        val lines = raw.lines()
        fun extract(prefix: String): String {
            return lines.firstOrNull { it.startsWith(prefix) }
                ?.removePrefix(prefix)
                ?.trim()
                ?.ifEmpty { "unknown" }
                ?: "unknown"
        }

        return DeviceInfo(
            model = extract("MODEL="),
            platform = extract("PLAT="),
            androidRelease = extract("REL="),
            buildFingerprint = extract("FP="),
        )
    }

    @Synchronized
    override fun getInstalledPackageInfo(packageName: String): InstalledPackageInfo? {
        if (!PACKAGE_NAME_REGEX.matches(packageName)) return null
        val output = executeShell(
            "pm path $packageName; dumpsys package $packageName | grep -m1 versionName",
            timeoutMs = 8000L,
        ) ?: return null
        val pathLine = output.lines()
            .map { it.trim() }
            .firstOrNull { it.startsWith("package:") && it.endsWith(".apk") }
            ?: return null
        val apkPath = pathLine.removePrefix("package:").trim()
        val versionLine = output.lines()
            .map { it.trim() }
            .firstOrNull { it.contains("versionName=") }
        val versionName = versionLine
            ?.substringAfter("versionName=")
            ?.trim()
            ?.substringBefore(' ')
            ?.ifEmpty { "unknown" }
            ?: "unknown"
        return InstalledPackageInfo(
            packageName = packageName,
            versionName = versionName,
            apkPath = apkPath,
        )
    }

    @Synchronized
    override fun getFreeSpaceKb(remoteDir: String): Long? {
        if (!SAFE_TMP_DIR_REGEX.matches(remoteDir)) return null
        val output = executeShell("df -k $remoteDir", timeoutMs = 6000L) ?: return null
        val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return null
        val parts = lines.last().split(Regex("\\s+"))
        val availToken = if (parts.size >= 4) parts[3] else return null
        return availToken.removeSuffix("K").toLongOrNull()
    }

    @Synchronized
    override fun countInstalledPackages(): Int? {
        val output = executeShell("pm list packages", timeoutMs = 8000L) ?: return null
        return output.lines().count { it.trim().startsWith("package:") }
    }

    @Synchronized
    override fun sendSafeKeyEvent(keyCode: Int): Boolean {
        if (keyCode !in setOf(3, 4, 85, 87, 88)) return false
        return executeShell("input keyevent $keyCode", timeoutMs = 4000L) != null
    }

    @Synchronized
    override fun listThirdPartyPackages(): List<String> {
        val output = executeShell("pm list packages -3", timeoutMs = 8000L) ?: return emptyList()
        return output.lines()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .filter { isSafeThirdPartyPackage(it) }
            .sorted()
    }

    @Synchronized
    override fun uninstallThirdPartyPackage(packageName: String): Boolean {
        if (!isSafeThirdPartyPackage(packageName)) return false
        val thirdParty = listThirdPartyPackages()
        if (packageName !in thirdParty) return false
        val output = executeShell("pm uninstall $packageName", timeoutMs = 15_000L) ?: return false
        return output.contains("Success", ignoreCase = true)
    }

    @Synchronized
    override fun executeReadOnlyShell(command: String, timeoutMs: Long): String? {
        val lower = command.lowercase(Locale.US)
        val forbidden = listOf(
            "rm ", "dd ", "reboot", "pm install", "pm uninstall", "pm clear",
            "settings put", "settings delete", "setprop", "mount -o rw",
            "chmod ", "chown ", "mkfs", "flash", "format"
        )
        if (forbidden.any { lower.contains(it) }) return null
        return executeShell(command, timeoutMs = timeoutMs.coerceIn(2_000L, 25_000L))
    }

    @Synchronized
    override fun pullFile(remotePath: String, localFile: File): AdbTransferResult {
        if (!SAFE_READABLE_APK_REGEX.matches(remotePath)) {
            return AdbTransferResult.Failed("Chemin APK distant refusé")
        }
        val transport = activeTransport.get() ?: return AdbTransferResult.Failed("Non connecté")
        if (!transport.isOpen) return AdbTransferResult.Failed("Connexion fermée")

        return runCatching {
            val localId = nextLocalStreamId.incrementAndGet()
            val remoteId = openSyncStream(transport, localId)
                ?: return@runCatching AdbTransferResult.Failed("Ouverture sync impossible")

            try {
                val pathBytes = remotePath.toByteArray(Charsets.UTF_8)
                sendSyncChunk(transport, localId, remoteId, buildSyncFrame("RECV", pathBytes.size, pathBytes))

                localFile.parentFile?.mkdirs()
                val reader = SyncStreamReader(transport, localId, remoteId)
                localFile.outputStream().buffered().use { fos ->
                    while (true) {
                        val tagBytes = reader.readBytes(4)
                        val tag = String(tagBytes, Charsets.US_ASCII)
                        val len = ByteBuffer.wrap(reader.readBytes(4)).order(ByteOrder.LITTLE_ENDIAN).int
                        when (tag) {
                            "DATA" -> {
                                if (len < 0 || len > MAX_ADB_DATA) {
                                    throw IOException("Taille DATA sync invalide: $len")
                                }
                                if (len > 0) {
                                    fos.write(reader.readBytes(len))
                                }
                            }
                            "DONE" -> break
                            "FAIL" -> {
                                val msg = if (len in 1..4096) String(reader.readBytes(len), Charsets.UTF_8) else "FAIL"
                                return@runCatching AdbTransferResult.Failed(msg)
                            }
                            else -> throw IOException("Trame sync inattendue: $tag")
                        }
                    }
                }
                sendSyncQuit(transport, localId, remoteId)
                AdbTransferResult.Ok
            } finally {
                closeSyncStream(transport, localId, remoteId)
            }
        }.getOrElse { exc ->
            runCatching { localFile.delete() }
            AdbTransferResult.Failed(exc.message ?: "pull")
        }
    }

    @Synchronized
    override fun pushFile(localFile: File, remotePath: String): AdbTransferResult {
        if (!SAFE_TMP_APK_REGEX.matches(remotePath)) {
            return AdbTransferResult.Failed("Destination refusée")
        }
        if (!localFile.isFile || localFile.length() <= 0L) {
            return AdbTransferResult.Failed("Fichier APK local introuvable")
        }
        val transport = activeTransport.get() ?: return AdbTransferResult.Failed("Non connecté")
        if (!transport.isOpen) return AdbTransferResult.Failed("Connexion fermée")

        return runCatching {
            val localId = nextLocalStreamId.incrementAndGet()
            val remoteId = openSyncStream(transport, localId)
                ?: return@runCatching AdbTransferResult.Failed("Ouverture sync impossible")

            try {
                val specBytes = "$remotePath,33188".toByteArray(Charsets.UTF_8)
                sendSyncChunk(transport, localId, remoteId, buildSyncFrame("SEND", specBytes.size, specBytes))

                val chunkSize = peerMaxData.get().coerceIn(4096, SYNC_CHUNK_SIZE)
                val buf = ByteArray(chunkSize)
                localFile.inputStream().use { fis ->
                    while (true) {
                        val read = fis.read(buf)
                        if (read <= 0) break
                        val slice = if (read == buf.size) buf else buf.copyOf(read)
                        sendSyncChunk(transport, localId, remoteId, buildSyncFrame("DATA", read, slice))
                    }
                }
                val mtime = (localFile.lastModified() / 1000L).toInt()
                sendSyncChunk(transport, localId, remoteId, buildSyncFrame("DONE", mtime, ByteArray(0)))

                val reader = SyncStreamReader(transport, localId, remoteId)
                val tag = String(reader.readBytes(4), Charsets.US_ASCII)
                val len = ByteBuffer.wrap(reader.readBytes(4)).order(ByteOrder.LITTLE_ENDIAN).int
                if (tag == "OKAY") {
                    sendSyncQuit(transport, localId, remoteId)
                    AdbTransferResult.Ok
                } else {
                    val msg = if (tag == "FAIL" && len in 1..4096) {
                        String(reader.readBytes(len), Charsets.UTF_8)
                    } else {
                        tag
                    }
                    AdbTransferResult.Failed(msg)
                }
            } finally {
                closeSyncStream(transport, localId, remoteId)
            }
        }.getOrElse { exc ->
            AdbTransferResult.Failed(exc.message ?: "push")
        }
    }

    @Synchronized
    override fun installRemoteApk(remoteApkPath: String): AdbInstallResult {
        if (!SAFE_TMP_APK_REGEX.matches(remoteApkPath)) {
            return AdbInstallResult.Failed("Chemin temporaire invalide")
        }
        val primaryOutput = executeShell("pm install -r \"$remoteApkPath\"", timeoutMs = 120_000L)
            ?: return AdbInstallResult.Failed("Connexion interrompue pendant pm install")
        val primaryResult = parsePmInstallOutput(primaryOutput.trim())
        if (primaryResult == AdbInstallResult.Success ||
            primaryResult == AdbInstallResult.InsufficientSpace ||
            primaryResult == AdbInstallResult.SignatureConflict
        ) {
            return primaryResult
        }

        val remoteSizeBytes = queryRemoteFileSizeBytes(remoteApkPath)
        val fallbackCommands = buildPmInstallFallbackCommands(remoteApkPath, remoteSizeBytes)
        var bestFailure = primaryResult
        for (cmd in fallbackCommands) {
            if (activeTransport.get()?.isOpen != true) break
            val out = executeShell(cmd, timeoutMs = 120_000L) ?: continue
            val parsed = parsePmInstallOutput(out.trim())
            when (parsed) {
                AdbInstallResult.Success -> return AdbInstallResult.Success
                AdbInstallResult.InsufficientSpace,
                AdbInstallResult.SignatureConflict -> return parsed
                is AdbInstallResult.Failed -> {
                    if (bestFailure is AdbInstallResult.Failed &&
                        (bestFailure as AdbInstallResult.Failed).detail == "pm install failed" &&
                        out.isNotBlank()
                    ) {
                        bestFailure = parsed
                    }
                }
            }
        }
        return bestFailure
    }

    private fun queryRemoteFileSizeBytes(remoteApkPath: String): Long? {
        if (!SAFE_TMP_APK_REGEX.matches(remoteApkPath)) return null
        val out = executeShell(
            "stat -c %s \"$remoteApkPath\" 2>/dev/null || wc -c < \"$remoteApkPath\" 2>/dev/null",
            timeoutMs = 5000L,
        ) ?: return null
        return out.trim()
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it.all(Char::isDigit) }
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
    }

    @Synchronized
    override fun removeRemoteTempFile(remotePath: String) {
        if (!SAFE_TMP_APK_REGEX.matches(remotePath)) return
        executeShell("rm -f \"$remotePath\"", timeoutMs = 5000L)
    }

    private fun openSyncStream(
        transport: ActiveAdbTransport,
        localId: Int,
    ): Int? {
        transport.writePacket(A_OPEN, localId, 0, "sync:\u0000".toByteArray(Charsets.UTF_8), 6000)
        val deadline = System.currentTimeMillis() + 6000L
        while (System.currentTimeMillis() < deadline) {
            val pkt = transport.readPacket(6000)
            if (pkt.arg1 != localId) continue
            if (pkt.command == A_OKAY) return pkt.arg0
            if (pkt.command == A_CLSE) return null
        }
        return null
    }

    private fun sendSyncChunk(
        transport: ActiveAdbTransport,
        localId: Int,
        remoteId: Int,
        data: ByteArray,
    ) {
        val maxPacket = peerMaxData.get().coerceIn(4096, SYNC_CHUNK_SIZE)
        var offset = 0
        while (offset < data.size) {
            val len = minOf(maxPacket, data.size - offset)
            val chunk = data.copyOfRange(offset, offset + len)
            transport.writePacket(A_WRTE, localId, remoteId, chunk, 45_000)
            while (true) {
                val pkt = transport.readPacket(45_000)
                if (pkt.arg1 != localId) continue
                if (pkt.command == A_OKAY) break
                if (pkt.command == A_CLSE) throw IOException("Flux ADB sync fermé par le poste")
            }
            offset += len
        }
    }

    private fun sendSyncQuit(transport: ActiveAdbTransport, localId: Int, remoteId: Int) {
        runCatching {
            transport.writePacket(A_WRTE, localId, remoteId, buildSyncFrame("QUIT", 0, ByteArray(0)), 3000)
        }
    }

    private fun closeSyncStream(transport: ActiveAdbTransport, localId: Int, remoteId: Int) {
        runCatching {
            transport.writePacket(A_CLSE, localId, remoteId, ByteArray(0), 3000)
        }
    }

    private fun buildSyncFrame(id: String, arg: Int, data: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(8 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        header.put(id.toByteArray(Charsets.US_ASCII), 0, 4)
        header.putInt(arg)
        if (data.isNotEmpty()) header.put(data)
        return header.array()
    }

    private inner class SyncStreamReader(
        private val transport: ActiveAdbTransport,
        private val localId: Int,
        private val remoteId: Int,
    ) {
        private var currentChunk: ByteArray = ByteArray(0)
        private var offset: Int = 0

        fun readBytes(count: Int): ByteArray {
            val result = ByteArray(count)
            var filled = 0
            while (filled < count) {
                if (offset >= currentChunk.size) {
                    val pkt = readNextWrte()
                    currentChunk = pkt
                    offset = 0
                }
                val avail = currentChunk.size - offset
                val toCopy = minOf(avail, count - filled)
                System.arraycopy(currentChunk, offset, result, filled, toCopy)
                offset += toCopy
                filled += toCopy
            }
            return result
        }

        private fun readNextWrte(): ByteArray {
            while (true) {
                val pkt = transport.readPacket(30_000)
                if (pkt.arg1 != localId) continue
                when (pkt.command) {
                    A_WRTE -> {
                        transport.writePacket(A_OKAY, localId, remoteId, ByteArray(0), 30_000)
                        if (pkt.payload.isNotEmpty()) return pkt.payload
                    }
                    A_CLSE -> throw EOFException("ADB sync fermé")
                }
            }
        }
    }

    companion object {
        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257
        private const val ADB_VERSION = 0x01000001
        private const val MAX_ADB_DATA = 262144
        private const val SYNC_CHUNK_SIZE = 65536
        private const val USB_TRANSFER_LIMIT = 16384
        private const val ADB_AUTH_TOKEN = 1
        private const val ADB_AUTH_SIGNATURE = 2
        private const val ADB_AUTH_RSAPUBLICKEY = 3

        private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z0-9_.]+$")
        private val SAFE_TMP_DIR_REGEX = Regex("^/data/local/tmp$")
        private val SAFE_TMP_APK_REGEX = Regex("^/data/local/tmp/[A-Za-z0-9_.-]+\\.apk$")
        private val SAFE_READABLE_APK_REGEX =
            Regex("^/(data|system|product|vendor|apex|oem)/[A-Za-z0-9_.@=~-]+(/[A-Za-z0-9_.@=~-]+)*\\.apk$")

        fun isSafeThirdPartyPackage(pkg: String): Boolean {
            if (!PACKAGE_NAME_REGEX.matches(pkg)) return false
            val lower = pkg.lowercase()
            if (lower == "android" || lower.startsWith("com.android.") || lower.startsWith("com.google.android.gms")) {
                return false
            }
            val forbiddenSubstrings = listOf("mcu", "canbus", "bootloader", "modem", "telephony", "systemui")
            if (forbiddenSubstrings.any { lower.contains(it) }) return false
            val segments = lower.split('.')
            if (segments.any { it == "radio" }) return false
            return true
        }

        fun buildPmInstallFallbackCommands(
            remoteApkPath: String,
            remoteSizeBytes: Long?,
        ): List<String> = buildList {
            if (!SAFE_TMP_APK_REGEX.matches(remoteApkPath)) return@buildList
            add("pm install -r -i com.android.vending \"$remoteApkPath\"")
            add("pm install -r -i com.android.shell \"$remoteApkPath\"")
            add("cmd package install -r -i com.android.vending -g \"$remoteApkPath\"")
            add("cmd package install -r -i com.android.shell -g \"$remoteApkPath\"")
            if (remoteSizeBytes != null && remoteSizeBytes > 0L) {
                add("cat \"$remoteApkPath\" | pm install -r -S $remoteSizeBytes")
                add("cat \"$remoteApkPath\" | cmd package install -r -i com.android.vending -S $remoteSizeBytes")
            }
        }

        fun parsePmInstallOutput(output: String): AdbInstallResult {
            val upper = output.uppercase()
            return when {
                upper.contains("SUCCESS") -> AdbInstallResult.Success
                upper.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") ||
                    upper.contains("NO SPACE LEFT") -> AdbInstallResult.InsufficientSpace
                upper.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") ||
                    upper.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES") ||
                    upper.contains("INSTALL_FAILED_VERSION_DOWNGRADE") -> AdbInstallResult.SignatureConflict
                upper.contains("INSTALL_FAILED_USER_RESTRICTED") ||
                    upper.contains("USER_RESTRICTED") -> AdbInstallResult.Failed(
                    "Installation ADB bloquée par le poste OEM (USER_RESTRICTED). Activez l'option « Installer via USB » / sources inconnues dans les paramètres développeur ou ingénierie du véhicule, puis réessayez."
                )
                upper.contains("INSTALL_FAILED_VERIFICATION_FAILURE") -> AdbInstallResult.Failed(
                    "Vérification d'installation bloquée par le système du poste (INSTALL_FAILED_VERIFICATION_FAILURE). Désactivez la vérification des applications via USB sur le poste si disponible."
                )
                else -> AdbInstallResult.Failed(output.ifBlank { "pm install failed" })
            }
        }
    }
}
