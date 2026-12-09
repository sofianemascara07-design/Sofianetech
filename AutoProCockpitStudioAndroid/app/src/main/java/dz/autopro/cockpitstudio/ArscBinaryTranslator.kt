package dz.autopro.cockpitstudio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ArscTranslateResult(
    val bytes: ByteArray,
    val totalStrings: Int,
    val translatedCount: Int,
    val skippedStyledOrSystem: Int,
    val errorCount: Int
)

object ArscBinaryTranslator {

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_TABLE_TYPE = 0x0002
    private const val SORTED_FLAG = 0x0001
    private const val UTF8_FLAG = 0x0100

    fun translate(
        arscBytes: ByteArray,
        dict: DictionaryRepository,
        lang: TargetLang
    ): ArscTranslateResult {
        if (arscBytes.size < 12) {
            return ArscTranslateResult(arscBytes, 0, 0, 0, 1)
        }
        val buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN)
        val tableType = buf.getShort(0).toInt() and 0xFFFF
        val tableHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        if (tableType != RES_TABLE_TYPE || tableHeaderSize < 12 || tableHeaderSize >= arscBytes.size) {
            return ArscTranslateResult(arscBytes, 0, 0, 0, 1)
        }

        val poolStart = tableHeaderSize
        if (poolStart + 28 > arscBytes.size) {
            return ArscTranslateResult(arscBytes, 0, 0, 0, 1)
        }
        val poolType = buf.getShort(poolStart).toInt() and 0xFFFF
        val poolHeaderSize = buf.getShort(poolStart + 2).toInt() and 0xFFFF
        val oldPoolSize = buf.getInt(poolStart + 4)
        if (poolType != RES_STRING_POOL_TYPE || poolHeaderSize < 28 || poolStart + oldPoolSize > arscBytes.size) {
            return ArscTranslateResult(arscBytes, 0, 0, 0, 1)
        }

        val stringCount = buf.getInt(poolStart + 8)
        val styleCount = buf.getInt(poolStart + 12)
        val flags = buf.getInt(poolStart + 16)
        val stringsStart = buf.getInt(poolStart + 20)
        val stylesStart = buf.getInt(poolStart + 24)
        val isUtf8 = (flags and UTF8_FLAG) != 0

        if (stringCount <= 0) {
            return ArscTranslateResult(arscBytes, 0, 0, 0, 0)
        }

        val stringDataAbs = poolStart + stringsStart
        val decodedStrings = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val relOff = buf.getInt(poolStart + poolHeaderSize + i * 4)
            val strAbs = stringDataAbs + relOff
            val decoded = if (isUtf8) readUtf8String(arscBytes, strAbs) else readUtf16String(arscBytes, strAbs)
            decodedStrings.add(decoded)
        }

        var translatedCount = 0
        var skippedCount = 0
        var errorCount = 0
        val outputStrings = ArrayList<String>(stringCount)

        for (i in 0 until stringCount) {
            val original = decodedStrings[i]
            // Ne jamais altérer les chaînes stylées (indices < styleCount) pour préserver les offsets spans
            if (i < styleCount || RegexParityGuard.shouldSkip(original)) {
                outputStrings.add(original)
                skippedCount++
                continue
            }
            val translated = dict.translate(original, lang)
            if (translated != null && translated != original) {
                val (ok, _) = RegexParityGuard.verifyParity(original, translated)
                if (ok) {
                    outputStrings.add(translated)
                    translatedCount++
                } else {
                    outputStrings.add(original)
                    errorCount++
                }
            } else {
                outputStrings.add(original)
            }
        }

        if (translatedCount == 0) {
            return ArscTranslateResult(arscBytes, stringCount, 0, skippedCount, errorCount)
        }

        // Reconstruire le bloc stringsData + mise à jour des offsets
        val newOffsets = IntArray(stringCount)
        val stringsOut = ByteArrayOutputStream(oldPoolSize)
        for (i in 0 until stringCount) {
            newOffsets[i] = stringsOut.size()
            val encoded = if (isUtf8) encodeUtf8String(outputStrings[i]) else encodeUtf16String(outputStrings[i])
            stringsOut.write(encoded)
        }
        while (stringsOut.size() % 4 != 0) {
            stringsOut.write(0)
        }
        val newStringsBlob = stringsOut.toByteArray()

        val hasStyles = styleCount > 0 && stylesStart > 0 && stylesStart < oldPoolSize
        val stylesBlob = if (hasStyles) {
            arscBytes.copyOfRange(poolStart + stylesStart, poolStart + oldPoolSize)
        } else {
            ByteArray(0)
        }

        val styleOffsetsLen = styleCount * 4
        val headerAndOffsetsSize = poolHeaderSize + stringCount * 4 + styleOffsetsLen
        val newStringsStart = headerAndOffsetsSize
        val newStylesStart = if (hasStyles) newStringsStart + newStringsBlob.size else 0
        val newPoolSize = newStringsStart + newStringsBlob.size + stylesBlob.size
        val newFlags = flags and SORTED_FLAG.inv()

        val newPool = ByteArray(newPoolSize)
        // Copie header original (inclut d'éventuels octets > 28)
        System.arraycopy(arscBytes, poolStart, newPool, 0, poolHeaderSize)
        val poolBuf = ByteBuffer.wrap(newPool).order(ByteOrder.LITTLE_ENDIAN)
        poolBuf.putInt(4, newPoolSize)
        poolBuf.putInt(16, newFlags)
        poolBuf.putInt(20, newStringsStart)
        poolBuf.putInt(24, newStylesStart)

        for (i in 0 until stringCount) {
            poolBuf.putInt(poolHeaderSize + i * 4, newOffsets[i])
        }
        if (styleOffsetsLen > 0) {
            System.arraycopy(
                arscBytes,
                poolStart + poolHeaderSize + stringCount * 4,
                newPool,
                poolHeaderSize + stringCount * 4,
                styleOffsetsLen
            )
        }
        System.arraycopy(newStringsBlob, 0, newPool, newStringsStart, newStringsBlob.size)
        if (stylesBlob.isNotEmpty()) {
            System.arraycopy(stylesBlob, 0, newPool, newStylesStart, stylesBlob.size)
        }

        val tailStart = poolStart + oldPoolSize
        val tailLen = arscBytes.size - tailStart
        val newTotalSize = poolStart + newPoolSize + tailLen
        val resultBytes = ByteArray(newTotalSize)
        System.arraycopy(arscBytes, 0, resultBytes, 0, poolStart)
        System.arraycopy(newPool, 0, resultBytes, poolStart, newPoolSize)
        if (tailLen > 0) {
            System.arraycopy(arscBytes, tailStart, resultBytes, poolStart + newPoolSize, tailLen)
        }
        ByteBuffer.wrap(resultBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, newTotalSize)

        return ArscTranslateResult(
            bytes = resultBytes,
            totalStrings = stringCount,
            translatedCount = translatedCount,
            skippedStyledOrSystem = skippedCount,
            errorCount = errorCount
        )
    }

    private fun readUtf8String(data: ByteArray, offset: Int): String {
        var pos = offset
        // Skip utf16Len (1 or 2 bytes)
        val b0 = data[pos++].toInt() and 0xFF
        if ((b0 and 0x80) != 0) pos++
        // Read utf8 byte len
        var byteLen = data[pos++].toInt() and 0xFF
        if ((byteLen and 0x80) != 0) {
            val b2 = data[pos++].toInt() and 0xFF
            byteLen = ((byteLen and 0x7F) shl 8) or b2
        }
        val safeLen = byteLen.coerceAtMost((data.size - pos).coerceAtLeast(0))
        return String(data, pos, safeLen, Charsets.UTF_8)
    }

    private fun readUtf16String(data: ByteArray, offset: Int): String {
        var pos = offset
        val u0 = ((data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8))
        pos += 2
        val charLen = if ((u0 and 0x8000) != 0) {
            val u1 = ((data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8))
            pos += 2
            ((u0 and 0x7FFF) shl 16) or u1
        } else {
            u0
        }
        val byteLen = (charLen * 2).coerceAtMost((data.size - pos).coerceAtLeast(0))
        return String(data, pos, byteLen, Charsets.UTF_16LE)
    }

    private fun encodeUtf8String(value: String): ByteArray {
        val utf8 = value.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(utf8.size + 5)
        writeUtf8Len(out, value.length)
        writeUtf8Len(out, utf8.size)
        out.write(utf8)
        out.write(0)
        return out.toByteArray()
    }

    private fun encodeUtf16String(value: String): ByteArray {
        val utf16 = value.toByteArray(Charsets.UTF_16LE)
        val out = ByteArrayOutputStream(utf16.size + 6)
        val len = value.length
        if (len >= 0x8000) {
            val hi = (len ushr 16) or 0x8000
            val lo = len and 0xFFFF
            out.write(hi and 0xFF)
            out.write((hi ushr 8) and 0xFF)
            out.write(lo and 0xFF)
            out.write((lo ushr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len ushr 8) and 0xFF)
        }
        out.write(utf16)
        out.write(0)
        out.write(0)
        return out.toByteArray()
    }

    private fun writeUtf8Len(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x80) {
            out.write(((len ushr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len and 0x7F)
        }
    }
}
