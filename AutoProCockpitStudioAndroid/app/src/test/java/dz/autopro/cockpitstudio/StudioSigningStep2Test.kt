package dz.autopro.cockpitstudio

import com.android.apksig.ApkVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class StudioSigningStep2Test {

    @Test
    fun stripsOldSignaturesAlignsArscAndSo16KbAndVerifiesWithApkVerifier() {
        val dict = DictionaryRepository()
        val arsc = buildMinimalUtf8Arsc(listOf("导航", "保存"))
        val manifest = buildBinaryManifest(
            packageName = "dz.autopro.step2",
            minSdk = 21,
            targetSdk = 34,
            versionCode = 12,
            versionName = "1.2.0"
        )
        val parsed = ApkManifestReader.parseBinaryManifest(manifest)
        assertEquals("dz.autopro.step2", parsed.packageName)
        assertEquals(21, parsed.minSdkVersion)
        assertEquals(34, parsed.targetSdkVersion)
        assertEquals(12L, parsed.versionCode)
        assertEquals("1.2.0", parsed.versionName)

        val dummyApk = File.createTempFile("step2_in_", ".apk")
        val workDir = File(dummyApk.parentFile, "step2_work_${System.nanoTime()}")
        try {
            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                // Anciennes signatures à supprimer impérativement
                zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
                zos.write("Manifest-Version: 1.0\n".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("META-INF/CERT.SF"))
                zos.write("Signature-Version: 1.0\n".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("META-INF/CERT.RSA"))
                zos.write(byteArrayOf(0x30, 0x82.toByte(), 0x01, 0x00))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(manifest)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(arsc)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("lib/arm64-v8a/libautopro_test.so"))
                zos.write(ByteArray(128) { (it % 127).toByte() })
                zos.closeEntry()
            }

            val p12File = File("src/main/assets/signer/autopro_apk_signer.p12")
            assertTrue("PKCS12 signer keystore must exist", p12File.exists())

            val report = p12File.inputStream().use { p12 ->
                ApkPipeline.processAndSign(dummyApk, workDir, dict, TargetLang.FR, p12)
            }

            assertTrue(report.verifiedByApkVerifier)
            assertTrue(report.v1Signed)
            assertEquals(21, report.minSdkVersion)
            assertTrue(report.signerSha256.length == 64)
            assertTrue(report.signedApkFile.exists())

            val verifyRes = ApkVerifier.Builder(report.signedApkFile)
                .setMinCheckedPlatformVersion(21)
                .build()
                .verify()
            assertTrue(
                "ApkVerifier must succeed: ${verifyRes.allErrors}",
                verifyRes.isVerified
            )

            ZipFile(report.signedApkFile).use { zf ->
                assertNull("Ancien CERT.RSA doit être supprimé", zf.getEntry("META-INF/CERT.RSA"))
                assertNull("Ancien CERT.SF doit être supprimé", zf.getEntry("META-INF/CERT.SF"))
            }

            val layouts = ApkPipeline.inspectZipEntryLayout(report.signedApkFile)
            val arscLayout = layouts.firstOrNull { it.name == "resources.arsc" }
            assertNotNull("resources.arsc layout must exist", arscLayout)
            assertEquals(ZipEntry.STORED, arscLayout!!.method)
            assertEquals("resources.arsc must be 4-byte aligned", 0L, arscLayout.dataOffset % 4L)

            val soLayout = layouts.firstOrNull { it.name == "lib/arm64-v8a/libautopro_test.so" }
            assertNotNull(".so layout must exist", soLayout)
            assertEquals(ZipEntry.STORED, soLayout!!.method)
            assertEquals(".so must be 16KB aligned (-P 16)", 0L, soLayout.dataOffset % 16384L)
        } finally {
            dummyApk.delete()
            workDir.deleteRecursively()
        }
    }

    @Test
    fun disablesV1WhenMinSdkIs24OrHigherAndEnablesV2AndV3() {
        val dict = DictionaryRepository()
        val manifest = buildBinaryManifest(
            packageName = "dz.autopro.minsdk26",
            minSdk = 26,
            targetSdk = 34,
            versionCode = 5,
            versionName = "2.0"
        )
        val dummyApk = File.createTempFile("step2_sdk26_", ".apk")
        val workDir = File(dummyApk.parentFile, "step2_sdk26_work_${System.nanoTime()}")
        try {
            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(manifest)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(buildMinimalUtf8Arsc(listOf("导航")))
                zos.closeEntry()
            }

            val p12File = File("src/main/assets/signer/autopro_apk_signer.p12")
            val report = p12File.inputStream().use { p12 ->
                ApkPipeline.processAndSign(dummyApk, workDir, dict, TargetLang.FR, p12)
            }

            assertEquals(26, report.minSdkVersion)
            assertFalse("minSdk >= 24 ne doit pas activer v1", report.v1Signed)

            val verifyRes = ApkVerifier.Builder(report.signedApkFile)
                .setMinCheckedPlatformVersion(26)
                .build()
                .verify()
            assertTrue("ApkVerifier v2+v3 doit réussir: ${verifyRes.allErrors}", verifyRes.isVerified)
            assertFalse(verifyRes.isVerifiedUsingV1Scheme)
            assertTrue(verifyRes.isVerifiedUsingV2Scheme)
            assertTrue(verifyRes.isVerifiedUsingV3Scheme)

            ZipFile(report.signedApkFile).use { zf ->
                val entries = zf.entries().toList().map { it.name.uppercase() }
                assertFalse(
                    "Aucune signature v1 META-INF ne doit être écrite pour minSdk >= 24",
                    entries.any { it.startsWith("META-INF/") && (it.endsWith(".RSA") || it.endsWith(".SF") || it.endsWith(".DSA")) }
                )
            }
        } finally {
            dummyApk.delete()
            workDir.deleteRecursively()
        }
    }

    @Test
    fun twoSuccessiveSignaturesWithSameKeyYieldIdenticalCertificate() {
        val dict = DictionaryRepository()
        val dummyApk = File.createTempFile("step2_twice_", ".apk")
        val work1 = File(dummyApk.parentFile, "step2_w1_${System.nanoTime()}")
        val work2 = File(dummyApk.parentFile, "step2_w2_${System.nanoTime()}")
        try {
            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(buildBinaryManifest("dz.autopro.samecert", minSdk = 21, targetSdk = 34))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(buildMinimalUtf8Arsc(listOf("保存")))
                zos.closeEntry()
            }

            val p12File = File("src/main/assets/signer/autopro_apk_signer.p12")
            val report1 = p12File.inputStream().use { p12 ->
                ApkPipeline.processAndSign(dummyApk, work1, dict, TargetLang.FR, p12)
            }
            val report2 = p12File.inputStream().use { p12 ->
                ApkPipeline.processAndSign(dummyApk, work2, dict, TargetLang.FR, p12)
            }

            assertEquals(report1.signerSha256, report2.signerSha256)
            val v1 = ApkVerifier.Builder(report1.signedApkFile).setMinCheckedPlatformVersion(21).build().verify()
            val v2 = ApkVerifier.Builder(report2.signedApkFile).setMinCheckedPlatformVersion(21).build().verify()
            assertTrue(v1.isVerified && v2.isVerified)
            assertEquals(v1.signerCertificates.first().encoded.toList(), v2.signerCertificates.first().encoded.toList())
        } finally {
            dummyApk.delete()
            work1.deleteRecursively()
            work2.deleteRecursively()
        }
    }

    private fun buildMinimalUtf8Arsc(strings: List<String>): ByteArray {
        val strOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = strOut.size()
            val s = strings[i]
            val utf8 = s.toByteArray(Charsets.UTF_8)
            strOut.write(s.length)
            strOut.write(utf8.size)
            strOut.write(utf8)
            strOut.write(0)
        }
        while (strOut.size() % 4 != 0) strOut.write(0)
        val stringsBlob = strOut.toByteArray()

        val poolHeaderSize = 28
        val stringsStart = poolHeaderSize + strings.size * 4
        val poolSize = stringsStart + stringsBlob.size
        val tableHeaderSize = 12
        val totalSize = tableHeaderSize + poolSize

        val out = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, 0x0002)
        bb.putShort(2, tableHeaderSize.toShort())
        bb.putInt(4, totalSize)
        bb.putInt(8, 0)
        bb.putShort(tableHeaderSize, 0x0001)
        bb.putShort(tableHeaderSize + 2, poolHeaderSize.toShort())
        bb.putInt(tableHeaderSize + 4, poolSize)
        bb.putInt(tableHeaderSize + 8, strings.size)
        bb.putInt(tableHeaderSize + 12, 0)
        bb.putInt(tableHeaderSize + 16, 0x0100)
        bb.putInt(tableHeaderSize + 20, stringsStart)
        bb.putInt(tableHeaderSize + 24, 0)
        for (i in offsets.indices) {
            bb.putInt(tableHeaderSize + poolHeaderSize + i * 4, offsets[i])
        }
        System.arraycopy(stringsBlob, 0, out, tableHeaderSize + stringsStart, stringsBlob.size)
        return out
    }

    private fun buildBinaryManifest(
        packageName: String,
        minSdk: Int,
        targetSdk: Int,
        versionCode: Int = 1,
        versionName: String = "1.0"
    ): ByteArray {
        val strings = listOf(
            "manifest",          // 0
            "uses-sdk",          // 1
            "package",           // 2
            "versionCode",       // 3
            "versionName",       // 4
            "minSdkVersion",     // 5
            "targetSdkVersion",  // 6
            packageName,         // 7
            versionName          // 8
        )
        val strOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = strOut.size()
            val s = strings[i]
            val utf16 = s.toByteArray(Charsets.UTF_16LE)
            strOut.write(s.length and 0xFF)
            strOut.write((s.length ushr 8) and 0xFF)
            strOut.write(utf16)
            strOut.write(0)
            strOut.write(0)
        }
        while (strOut.size() % 4 != 0) strOut.write(0)
        val stringsBlob = strOut.toByteArray()

        val poolHeaderSize = 28
        val stringsStart = poolHeaderSize + strings.size * 4
        val poolSize = stringsStart + stringsBlob.size

        val startManifestSize = 16 + 20 + 3 * 20
        val startSdkSize = 16 + 20 + 2 * 20
        val endElemSize = 24
        val totalSize = 8 + poolSize + startManifestSize + startSdkSize + endElemSize * 2

        val out = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        bb.putShort(0, 0x0003)
        bb.putShort(2, 8)
        bb.putInt(4, totalSize)

        val poolOff = 8
        bb.putShort(poolOff, 0x0001)
        bb.putShort(poolOff + 2, poolHeaderSize.toShort())
        bb.putInt(poolOff + 4, poolSize)
        bb.putInt(poolOff + 8, strings.size)
        bb.putInt(poolOff + 12, 0)
        bb.putInt(poolOff + 16, 0)
        bb.putInt(poolOff + 20, stringsStart)
        bb.putInt(poolOff + 24, 0)
        for (i in offsets.indices) {
            bb.putInt(poolOff + poolHeaderSize + i * 4, offsets[i])
        }
        System.arraycopy(stringsBlob, 0, out, poolOff + stringsStart, stringsBlob.size)

        fun writeStartElem(off: Int, elemNameIdx: Int, attrs: List<Triple<Int, Int, Int>>) {
            val size = 16 + 20 + attrs.size * 20
            bb.putShort(off, 0x0102)
            bb.putShort(off + 2, 16)
            bb.putInt(off + 4, size)
            bb.putInt(off + 8, 1)
            bb.putInt(off + 12, -1)
            bb.putInt(off + 16, -1)
            bb.putInt(off + 20, elemNameIdx)
            bb.putShort(off + 24, 20)
            bb.putShort(off + 26, 20)
            bb.putShort(off + 28, attrs.size.toShort())
            bb.putShort(off + 30, 0)
            bb.putShort(off + 32, 0)
            bb.putShort(off + 34, 0)
            attrs.forEachIndexed { idx, (nameIdx, type, data) ->
                val aOff = off + 36 + idx * 20
                bb.putInt(aOff, -1)
                bb.putInt(aOff + 4, nameIdx)
                bb.putInt(aOff + 8, if (type == 0x03) data else -1)
                bb.putShort(aOff + 12, 8)
                bb.put(aOff + 14, 0)
                bb.put(aOff + 15, type.toByte())
                bb.putInt(aOff + 16, data)
            }
        }

        fun writeEndElem(off: Int, elemNameIdx: Int) {
            bb.putShort(off, 0x0103)
            bb.putShort(off + 2, 16)
            bb.putInt(off + 4, endElemSize)
            bb.putInt(off + 8, 1)
            bb.putInt(off + 12, -1)
            bb.putInt(off + 16, -1)
            bb.putInt(off + 20, elemNameIdx)
        }

        var cursor = poolOff + poolSize
        writeStartElem(
            cursor,
            0,
            listOf(
                Triple(2, 0x03, 7),
                Triple(3, 0x10, versionCode),
                Triple(4, 0x03, 8)
            )
        )
        cursor += startManifestSize

        writeStartElem(
            cursor,
            1,
            listOf(
                Triple(5, 0x10, minSdk),
                Triple(6, 0x10, targetSdk)
            )
        )
        cursor += startSdkSize

        writeEndElem(cursor, 1)
        cursor += endElemSize
        writeEndElem(cursor, 0)

        return out
    }
}
