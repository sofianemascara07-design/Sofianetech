package dz.autopro.cockpitstudio.pont

import android.content.Context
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32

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

interface AdbClient {
    fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int = 3000): Boolean
    fun connectWifi(
        host: String,
        port: Int = 5555,
        pairingCode: String? = null,
        timeoutMs: Long = 10_000L,
    ): AdbConnectResult
    fun disconnect()
    fun cancelCurrentConnection()
    fun readDeviceInfo(): DeviceInfo?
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
 * Implémentation unique du client ADB Wi-Fi partagée entre Studio et Pont.
 * Stocke la clé RSA ADB dans Context.noBackupFilesDir (exclu des sauvegardes Android).
 */
class WifiAdbClient(
    private val keyDirProvider: () -> File,
) : AdbClient {

    constructor(context: Context) : this({
        File(context.applicationContext.noBackupFilesDir, "adb_private")
    })

    private val activeSocket = AtomicReference<Socket?>(null)
    private val cancelled = AtomicBoolean(false)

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
        activeSocket.set(socket)
        val deadlineMs = System.currentTimeMillis() + timeoutMs.coerceAtLeast(1000L)
        var sentPubKeyForApproval = false
        var keepOpen = false

        return try {
            socket.connect(InetSocketAddress(cleanHost, port), timeoutMs.toInt().coerceAtLeast(1000))
            val remainingInit = (deadlineMs - System.currentTimeMillis()).toInt().coerceAtLeast(1000)
            socket.soTimeout = remainingInit

            val out = socket.getOutputStream()
            val input = socket.getInputStream()

            val banner = "host::features=shell_v2,cmd\u0000".toByteArray(Charsets.UTF_8)
            out.write(buildAdbPacket(A_CNXN, ADB_VERSION, MAX_ADB_DATA, banner))
            out.flush()

            var keyPair: KeyPair? = null
            var triedSignature = false

            while (System.currentTimeMillis() < deadlineMs) {
                if (cancelled.get()) return AdbConnectResult.Cancelled
                val rem = (deadlineMs - System.currentTimeMillis()).toInt().coerceAtLeast(250)
                socket.soTimeout = rem

                val msg = readAdbPacket(input)
                when (msg.command) {
                    A_CNXN -> {
                        val remoteLabel = parseRemoteBanner(msg.payload, "$cleanHost:$port")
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
                                out.write(buildAdbPacket(A_AUTH, ADB_AUTH_SIGNATURE, 0, signed))
                                out.flush()
                            } else if (!sentPubKeyForApproval) {
                                sentPubKeyForApproval = true
                                val pubBytes = AdbRsaKeyStore.encodeAdbPublicKey(kp.public as RSAPublicKey)
                                out.write(buildAdbPacket(A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, pubBytes))
                                out.flush()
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
        } catch (e: ConnectException) {
            if (cancelled.get()) AdbConnectResult.Cancelled
            else AdbConnectResult.Failed(AdbFailureCause.NO_ADB)
        } catch (e: SocketException) {
            if (cancelled.get()) AdbConnectResult.Cancelled
            else if (e.message?.contains("refused", ignoreCase = true) == true) {
                AdbConnectResult.Failed(AdbFailureCause.NO_ADB)
            } else {
                AdbConnectResult.Failed(AdbFailureCause.GENERIC, e.message ?: "socket")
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
                if (activeSocket.get() === socket) {
                    runCatching { socket.close() }
                    activeSocket.set(null)
                } else {
                    runCatching { socket.close() }
                }
            }
        }
    }

    override fun cancelCurrentConnection() {
        cancelled.set(true)
        disconnect()
    }

    override fun disconnect() {
        val sock = activeSocket.getAndSet(null)
        if (sock != null) {
            runCatching { sock.close() }
        }
    }

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray,
    )

    private fun buildAdbPacket(command: Int, arg0: Int, arg1: Int, payload: ByteArray): ByteArray {
        val crc = CRC32().apply { update(payload) }.value.toInt()
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(command)
        header.putInt(arg0)
        header.putInt(arg1)
        header.putInt(payload.size)
        header.putInt(crc)
        header.putInt(command xor -1)

        return ByteArrayOutputStream(24 + payload.size).apply {
            write(header.array())
            write(payload)
        }.toByteArray()
    }

    private fun readAdbPacket(input: InputStream): AdbPacket {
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

    private fun readFully(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(out, offset, count - offset)
            if (read < 0) throw EOFException("ADB stream closed")
            offset += read
        }
        return out
    }

    private fun parseRemoteBanner(payload: ByteArray, fallback: String): String {
        val text = String(payload, Charsets.UTF_8).trimEnd('\u0000')
        val modelMatch = Regex("""ro\.product\.model=([^;\s]+)""").find(text)
        if (modelMatch != null) {
            return "${modelMatch.groupValues[1]} ($fallback)"
        }
        return fallback
    }

    @Synchronized
    override fun readDeviceInfo(): DeviceInfo? {
        val sock = activeSocket.get() ?: return null
        if (sock.isClosed || !sock.isConnected) return null
        return runCatching {
            sock.soTimeout = 6000
            val out = sock.getOutputStream()
            val input = sock.getInputStream()
            val localId = 101
            val cmd = "shell:echo \"MODEL=$(getprop ro.product.model)\";echo \"PLAT=$(getprop ro.board.platform)\";echo \"REL=$(getprop ro.build.version.release)\";echo \"FP=$(getprop ro.build.fingerprint)\"\u0000"
            out.write(buildAdbPacket(A_OPEN, localId, 0, cmd.toByteArray(Charsets.UTF_8)))
            out.flush()

            var remoteId = 0
            val textOut = StringBuilder()
            val deadline = System.currentTimeMillis() + 6000L
            while (System.currentTimeMillis() < deadline) {
                val pkt = readAdbPacket(input)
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
                            out.write(buildAdbPacket(A_OKAY, localId, remoteId, ByteArray(0)))
                            out.flush()
                        }
                    }
                    A_CLSE -> {
                        if (pkt.arg1 == localId) {
                            if (remoteId != 0) {
                                out.write(buildAdbPacket(A_CLSE, localId, remoteId, ByteArray(0)))
                                out.flush()
                            }
                            break
                        }
                    }
                }
            }

            val lines = textOut.toString().lines()
            fun extract(prefix: String): String {
                return lines.firstOrNull { it.startsWith(prefix) }
                    ?.removePrefix(prefix)
                    ?.trim()
                    ?.ifEmpty { "unknown" }
                    ?: "unknown"
            }

            DeviceInfo(
                model = extract("MODEL="),
                platform = extract("PLAT="),
                androidRelease = extract("REL="),
                buildFingerprint = extract("FP="),
            )
        }.getOrNull()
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
        private const val ADB_AUTH_TOKEN = 1
        private const val ADB_AUTH_SIGNATURE = 2
        private const val ADB_AUTH_RSAPUBLICKEY = 3
    }
}
