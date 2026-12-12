package dz.autopro.cockpitstudio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

data class ApkManifestInfo(
    val packageName: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L,
    val minSdkVersion: Int = 21,
    val targetSdkVersion: Int = 21,
    val sharedUserId: String = ""
)

object ApkManifestReader {

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_TYPE = 0x0003
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val UTF8_FLAG = 0x0100

    private const val ATTR_SHARED_USER_ID = 0x0101000b
    private const val ATTR_MIN_SDK_VERSION = 0x0101020c
    private const val ATTR_TARGET_SDK_VERSION = 0x01010270
    private const val ATTR_VERSION_CODE = 0x0101021b
    private const val ATTR_VERSION_NAME = 0x0101021c
    private const val ATTR_VERSION_CODE_MAJOR = 0x01010576

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11

    fun readFromApk(apkFile: File): ApkManifestInfo {
        ZipFile(apkFile).use { zf ->
            val entry = zf.getEntry("AndroidManifest.xml") ?: return ApkManifestInfo()
            val bytes = zf.getInputStream(entry).use { it.readBytes() }
            return parseBinaryManifest(bytes)
        }
    }

    fun parseBinaryManifest(bytes: ByteArray): ApkManifestInfo {
        if (bytes.size < 16) return ApkManifestInfo()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val containerType = buf.getShort(0).toInt() and 0xFFFF
        val containerHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        if (containerType != RES_XML_TYPE || containerHeaderSize < 8 || containerHeaderSize > bytes.size) {
            return ApkManifestInfo()
        }

        var strings: List<String> = emptyList()
        var resIds = IntArray(0)
        var packageName = ""
        var versionName = ""
        var versionCodeLow = 0L
        var versionCodeHigh = 0L
        var hasVersionCode = false
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var sharedUserId = ""

        var pos = containerHeaderSize
        while (pos + 8 <= bytes.size) {
            val chunkType = buf.getShort(pos).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(pos + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 8 || pos + chunkSize > bytes.size) break

            when (chunkType) {
                RES_STRING_POOL_TYPE -> {
                    strings = parseStringPool(bytes, buf, pos, chunkHeaderSize, chunkSize)
                }
                RES_XML_RESOURCE_MAP_TYPE -> {
                    val count = ((chunkSize - chunkHeaderSize) / 4).coerceAtLeast(0)
                    resIds = IntArray(count)
                    for (i in 0 until count) {
                        resIds[i] = buf.getInt(pos + chunkHeaderSize + i * 4)
                    }
                }
                RES_XML_START_ELEMENT_TYPE -> {
                    if (pos + chunkHeaderSize + 20 <= pos + chunkSize) {
                        val extBase = pos + chunkHeaderSize
                        val nameIdx = buf.getInt(extBase + 4)
                        val elemName = strings.getOrNull(nameIdx).orEmpty()
                        if (elemName == "manifest" || elemName == "uses-sdk") {
                            val attrStart = buf.getShort(extBase + 8).toInt() and 0xFFFF
                            val attrSize = buf.getShort(extBase + 10).toInt() and 0xFFFF
                            val attrCount = buf.getShort(extBase + 12).toInt() and 0xFFFF
                            val attrsBase = extBase + attrStart
                            if (attrSize >= 20) {
                                for (i in 0 until attrCount) {
                                    val attrOff = attrsBase + i * attrSize
                                    if (attrOff + 20 > pos + chunkSize) break
                                    val attrNameIdx = buf.getInt(attrOff + 4)
                                    val rawValIdx = buf.getInt(attrOff + 8)
                                    val dataType = buf.get(attrOff + 15).toInt() and 0xFF
                                    val data = buf.getInt(attrOff + 16)

                                    val attrName = strings.getOrNull(attrNameIdx).orEmpty()
                                    val attrResId = if (attrNameIdx in resIds.indices) resIds[attrNameIdx] else 0

                                    fun strVal(): String? {
                                        if (rawValIdx >= 0 && rawValIdx < strings.size) return strings[rawValIdx]
                                        if (dataType == TYPE_STRING && data >= 0 && data < strings.size) return strings[data]
                                        return null
                                    }

                                    fun intVal(): Int? {
                                        return when (dataType) {
                                            TYPE_INT_DEC, TYPE_INT_HEX -> data
                                            TYPE_STRING -> strVal()?.trim()?.toIntOrNull()
                                            else -> null
                                        }
                                    }

                                    if (elemName == "manifest") {
                                        when {
                                            attrName == "package" -> strVal()?.let { packageName = it }
                                            attrName == "sharedUserId" || attrResId == ATTR_SHARED_USER_ID ->
                                                strVal()?.let { sharedUserId = it }
                                            attrName == "versionCode" || attrResId == ATTR_VERSION_CODE ->
                                                intVal()?.let { versionCodeLow = it.toLong() and 0xFFFFFFFFL; hasVersionCode = true }
                                            attrName == "versionCodeMajor" || attrResId == ATTR_VERSION_CODE_MAJOR ->
                                                intVal()?.let { versionCodeHigh = it.toLong(); hasVersionCode = true }
                                            attrName == "versionName" || attrResId == ATTR_VERSION_NAME ->
                                                strVal()?.let { versionName = it }
                                        }
                                    } else if (elemName == "uses-sdk") {
                                        when {
                                            attrName == "minSdkVersion" || attrResId == ATTR_MIN_SDK_VERSION ->
                                                intVal()?.let { if (it > 0) minSdk = it }
                                            attrName == "targetSdkVersion" || attrResId == ATTR_TARGET_SDK_VERSION ->
                                                intVal()?.let { if (it > 0) targetSdk = it }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            pos += chunkSize
        }

        val resolvedMin = (minSdk ?: 21).coerceAtLeast(1)
        val resolvedTarget = (targetSdk ?: resolvedMin).coerceAtLeast(resolvedMin)
        val fullVersionCode = if (hasVersionCode) (versionCodeHigh shl 32) or versionCodeLow else 0L

        return ApkManifestInfo(
            packageName = packageName,
            versionName = versionName,
            versionCode = fullVersionCode,
            minSdkVersion = resolvedMin,
            targetSdkVersion = resolvedTarget,
            sharedUserId = sharedUserId
        )
    }

    private fun parseStringPool(
        bytes: ByteArray,
        buf: ByteBuffer,
        poolStart: Int,
        poolHeaderSize: Int,
        poolSize: Int
    ): List<String> {
        if (poolHeaderSize < 28 || poolStart + 28 > bytes.size) return emptyList()
        val stringCount = buf.getInt(poolStart + 8)
        val flags = buf.getInt(poolStart + 16)
        val stringsStart = buf.getInt(poolStart + 20)
        if (stringCount <= 0 || poolStart + poolHeaderSize + stringCount * 4 > poolStart + poolSize) {
            return emptyList()
        }
        val isUtf8 = (flags and UTF8_FLAG) != 0
        val dataBase = poolStart + stringsStart
        val out = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val relOff = buf.getInt(poolStart + poolHeaderSize + i * 4)
            val absOff = dataBase + relOff
            if (absOff < 0 || absOff >= poolStart + poolSize) {
                out.add("")
            } else if (isUtf8) {
                out.add(readUtf8String(bytes, absOff))
            } else {
                out.add(readUtf16String(bytes, absOff))
            }
        }
        return out
    }

    private fun readUtf8String(data: ByteArray, offset: Int): String {
        var pos = offset
        if (pos >= data.size) return ""
        val b0 = data[pos++].toInt() and 0xFF
        if ((b0 and 0x80) != 0 && pos < data.size) pos++
        if (pos >= data.size) return ""
        var byteLen = data[pos++].toInt() and 0xFF
        if ((byteLen and 0x80) != 0 && pos < data.size) {
            val b2 = data[pos++].toInt() and 0xFF
            byteLen = ((byteLen and 0x7F) shl 8) or b2
        }
        val safeLen = byteLen.coerceAtMost((data.size - pos).coerceAtLeast(0))
        return String(data, pos, safeLen, Charsets.UTF_8)
    }

    private fun readUtf16String(data: ByteArray, offset: Int): String {
        var pos = offset
        if (pos + 2 > data.size) return ""
        val u0 = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
        pos += 2
        val charLen = if ((u0 and 0x8000) != 0 && pos + 2 <= data.size) {
            val u1 = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            ((u0 and 0x7FFF) shl 16) or u1
        } else {
            u0
        }
        val byteLen = (charLen * 2).coerceAtMost((data.size - pos).coerceAtLeast(0))
        return String(data, pos, byteLen, Charsets.UTF_16LE)
    }
}
