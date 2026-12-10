package dz.autopro.cockpitstudio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ArscTranslateResult(
    val bytes: ByteArray,
    val totalStrings: Int,
    val translatedCount: Int,
    val skippedStyledOrSystem: Int,
    val errorCount: Int,
    val translatedItems: List<String> = emptyList()
)

object ArscBinaryTranslator {

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_XML_TYPE = 0x0003
    private const val SORTED_FLAG = 0x0001
    private const val UTF8_FLAG = 0x0100

    fun translate(
        arscBytes: ByteArray,
        dict: DictionaryRepository,
        lang: TargetLang
    ): ArscTranslateResult {
        return translateContainer(arscBytes, RES_TABLE_TYPE, 12, dict, lang)
    }

    fun translateBinaryXml(
        xmlBytes: ByteArray,
        dict: DictionaryRepository,
        lang: TargetLang
    ): ArscTranslateResult {
        return translateContainer(xmlBytes, RES_XML_TYPE, 8, dict, lang)
    }

    fun collectUntranslatedCjk(
        containerBytes: ByteArray,
        isXml: Boolean,
        dict: DictionaryRepository,
        lang: TargetLang,
        outSet: LinkedHashSet<String>
    ) {
        val expectedType = if (isXml) RES_XML_TYPE else RES_TABLE_TYPE
        val minHeader = if (isXml) 8 else 12
        val header = parsePoolHeader(containerBytes, expectedType, minHeader) ?: return
        val buf = ByteBuffer.wrap(containerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val stringDataAbs = header.poolStart + header.stringsStart

        for (i in 0 until header.stringCount) {
            if (i < header.styleCount) continue
            val relOff = buf.getInt(header.poolStart + header.poolHeaderSize + i * 4)
            val strAbs = stringDataAbs + relOff
            if (strAbs < 0 || strAbs >= containerBytes.size) continue
            val original = if (header.isUtf8) {
                readUtf8String(containerBytes, strAbs)
            } else {
                readUtf16String(containerBytes, strAbs)
            }
            if (RegexParityGuard.shouldSkip(original)) continue
            if (dict.translate(original, lang) == null) {
                outSet.add(original)
            }
        }
    }

    private data class PoolMeta(
        val poolStart: Int,
        val poolHeaderSize: Int,
        val oldPoolSize: Int,
        val stringCount: Int,
        val styleCount: Int,
        val flags: Int,
        val stringsStart: Int,
        val stylesStart: Int,
        val isUtf8: Boolean
    )

    private fun parsePoolHeader(bytes: ByteArray, expectedContainerType: Int, minHeaderSize: Int): PoolMeta? {
        if (bytes.size < minHeaderSize + 28) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val containerType = buf.getShort(0).toInt() and 0xFFFF
        val containerHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        if (containerType != expectedContainerType || containerHeaderSize < minHeaderSize || containerHeaderSize + 28 > bytes.size) {
            return null
        }

        val poolStart = containerHeaderSize
        val poolType = buf.getShort(poolStart).toInt() and 0xFFFF
        val poolHeaderSize = buf.getShort(poolStart + 2).toInt() and 0xFFFF
        val oldPoolSize = buf.getInt(poolStart + 4)
        if (poolType != RES_STRING_POOL_TYPE || poolHeaderSize < 28 || oldPoolSize < poolHeaderSize || poolStart + oldPoolSize > bytes.size) {
            return null
        }

        val stringCount = buf.getInt(poolStart + 8)
        val styleCount = buf.getInt(poolStart + 12)
        val flags = buf.getInt(poolStart + 16)
        val stringsStart = buf.getInt(poolStart + 20)
        val stylesStart = buf.getInt(poolStart + 24)
        if (stringCount <= 0 || poolStart + poolHeaderSize + stringCount * 4 > bytes.size) {
            return null
        }

        return PoolMeta(
            poolStart = poolStart,
            poolHeaderSize = poolHeaderSize,
            oldPoolSize = oldPoolSize,
            stringCount = stringCount,
            styleCount = styleCount,
            flags = flags,
            stringsStart = stringsStart,
            stylesStart = stylesStart,
            isUtf8 = (flags and UTF8_FLAG) != 0
        )
    }

    private fun translateContainer(
        bytes: ByteArray,
        expectedContainerType: Int,
        minHeaderSize: Int,
        dict: DictionaryRepository,
        lang: TargetLang
    ): ArscTranslateResult {
        if (bytes.size < minHeaderSize) {
            return ArscTranslateResult(bytes, 0, 0, 0, 1)
        }
        val meta = parsePoolHeader(bytes, expectedContainerType, minHeaderSize)
            ?: return ArscTranslateResult(bytes, 0, 0, 0, 0)

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val stringDataAbs = meta.poolStart + meta.stringsStart
        val decodedStrings = ArrayList<String>(meta.stringCount)
        for (i in 0 until meta.stringCount) {
            val relOff = buf.getInt(meta.poolStart + meta.poolHeaderSize + i * 4)
            val strAbs = stringDataAbs + relOff
            val decoded = if (strAbs < 0 || strAbs >= bytes.size) {
                ""
            } else if (meta.isUtf8) {
                readUtf8String(bytes, strAbs)
            } else {
                readUtf16String(bytes, strAbs)
            }
            decodedStrings.add(decoded)
        }

        var translatedCount = 0
        var skippedCount = 0
        var errorCount = 0
        val outputStrings = ArrayList<String>(meta.stringCount)
        val translatedItems = ArrayList<String>()

        for (i in 0 until meta.stringCount) {
            val original = decodedStrings[i]
            // Ne jamais altérer les chaînes stylées (indices < styleCount) pour préserver les offsets spans
            if (i < meta.styleCount || RegexParityGuard.shouldSkip(original)) {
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
                    translatedItems.add("$original -> $translated")
                } else {
                    outputStrings.add(original)
                    errorCount++
                }
            } else {
                outputStrings.add(original)
            }
        }

        if (translatedCount == 0) {
            return ArscTranslateResult(bytes, meta.stringCount, 0, skippedCount, errorCount)
        }

        val newOffsets = IntArray(meta.stringCount)
        val stringsOut = ByteArrayOutputStream(meta.oldPoolSize)
        for (i in 0 until meta.stringCount) {
            newOffsets[i] = stringsOut.size()
            val encoded = if (meta.isUtf8) encodeUtf8String(outputStrings[i]) else encodeUtf16String(outputStrings[i])
            stringsOut.write(encoded)
        }
        while (stringsOut.size() % 4 != 0) {
            stringsOut.write(0)
        }
        val newStringsBlob = stringsOut.toByteArray()

        val hasStyles = meta.styleCount > 0 && meta.stylesStart > 0 && meta.stylesStart < meta.oldPoolSize
        val stylesBlob = if (hasStyles) {
            bytes.copyOfRange(meta.poolStart + meta.stylesStart, meta.poolStart + meta.oldPoolSize)
        } else {
            ByteArray(0)
        }

        val styleOffsetsLen = meta.styleCount * 4
        val headerAndOffsetsSize = meta.poolHeaderSize + meta.stringCount * 4 + styleOffsetsLen
        val newStringsStart = headerAndOffsetsSize
        val newStylesStart = if (hasStyles) newStringsStart + newStringsBlob.size else 0
        val newPoolSize = newStringsStart + newStringsBlob.size + stylesBlob.size
        val newFlags = meta.flags and SORTED_FLAG.inv()

        val newPool = ByteArray(newPoolSize)
        System.arraycopy(bytes, meta.poolStart, newPool, 0, meta.poolHeaderSize)
        val poolBuf = ByteBuffer.wrap(newPool).order(ByteOrder.LITTLE_ENDIAN)
        poolBuf.putInt(4, newPoolSize)
        poolBuf.putInt(16, newFlags)
        poolBuf.putInt(20, newStringsStart)
        poolBuf.putInt(24, newStylesStart)

        for (i in 0 until meta.stringCount) {
            poolBuf.putInt(meta.poolHeaderSize + i * 4, newOffsets[i])
        }
        if (styleOffsetsLen > 0) {
            System.arraycopy(
                bytes,
                meta.poolStart + meta.poolHeaderSize + meta.stringCount * 4,
                newPool,
                meta.poolHeaderSize + meta.stringCount * 4,
                styleOffsetsLen
            )
        }
        System.arraycopy(newStringsBlob, 0, newPool, newStringsStart, newStringsBlob.size)
        if (stylesBlob.isNotEmpty()) {
            System.arraycopy(stylesBlob, 0, newPool, newStylesStart, stylesBlob.size)
        }

        val tailStart = meta.poolStart + meta.oldPoolSize
        val tailLen = bytes.size - tailStart
        val newTotalSize = meta.poolStart + newPoolSize + tailLen
        val resultBytes = ByteArray(newTotalSize)
        System.arraycopy(bytes, 0, resultBytes, 0, meta.poolStart)
        System.arraycopy(newPool, 0, resultBytes, meta.poolStart, newPoolSize)
        if (tailLen > 0) {
            System.arraycopy(bytes, tailStart, resultBytes, meta.poolStart + newPoolSize, tailLen)
        }
        ByteBuffer.wrap(resultBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, newTotalSize)

        return ArscTranslateResult(
            bytes = resultBytes,
            totalStrings = meta.stringCount,
            translatedCount = translatedCount,
            skippedStyledOrSystem = skippedCount,
            errorCount = errorCount,
            translatedItems = translatedItems
        )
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
        val u0 = ((data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8))
        pos += 2
        val charLen = if ((u0 and 0x8000) != 0 && pos + 2 <= data.size) {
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
        writeUtf8Len(out, value.length.coerceAtMost(0x7FFF))
        writeUtf8Len(out, utf8.size.coerceAtMost(0x7FFF))
        out.write(utf8, 0, utf8.size.coerceAtMost(0x7FFF))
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
